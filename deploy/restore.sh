#!/usr/bin/env bash
# Restore Budget Owl's database from a backup made by deploy/backup.sh.
#
#   deploy/restore.sh BACKUP                       # onto a new, empty install
#   deploy/restore.sh BACKUP --replace             # over a database that has data in it
#   deploy/restore.sh BACKUP.age --age-identity ~/budgetowl-backup-key.txt
#   deploy/restore.sh BACKUP --signers old-server.allowed_signers   # made by another server
#
# Options:
#   --replace                 allow replacing a database that already has Budget Owl in it.
#                             A safety backup of what is there now is taken first.
#   --signers FILE            the allowed_signers line(s) of the server(s) whose backups you
#                             trust (default: this server's own, from its signing key).
#                             Read once, so --signers <(pass show budgetowl/signers) works too.
#   --allow-unsigned          restore a backup with no valid signature. ONLY for a file you
#                             know you made yourself: its contents run as the database superuser.
#   --age-identity FILE       the age PRIVATE key that decrypts an .age backup. Read once, so
#                             --age-identity <(cat /media/usb/key.txt) works.
#   --safety-out DIR          where the safety backup goes (default: beside BACKUP).
#   --safety-age-recipient K  encrypt the safety backup to this age public key,
#   --safety-gpg-recipient K  ...or to this gpg key. Default: like the backup being restored
#                             (the identity's own public key for an .age), else as backup.env says.
#   --no-start                leave the app stopped afterwards.
#   --skip-version-check      restore even if this version's app image cannot be read to check
#                             that the backup is not newer than it. Avoid.
#   --accept-date-mismatch    restore even though the date inside the backup and the date in its
#                             name are more than a day apart (a renamed old backup, usually).
#   -h, --help                this text.
#
# What it does, in order. Nothing that is there now is changed until step 8.
#   0. copies BACKUP and its .sig and .sha256, ONCE, into a private folder on this machine; from
#      then on only that copy is read, so the share cannot show one file to the check and
#      another to the restore. (For a plaintext backup the copy is plaintext, on the same disk
#      as the database it is about to become; it is deleted when this ends.)
#   1. checks the copy's signature against the signers you trust — before reading anything in it;
#   2. checks BACKUP against BACKUP.sha256;
#   3. checks for a database left behind by an interrupted restore;
#   4. checks pg_restore can read it, and that the date it was made (inside the signed bytes)
#      matches the date in its name;
#   5. refuses if the database already holds Budget Owl, unless you gave --replace;
#   6. stops the app, and restores into a separate scratch database;
#   7. checks what came back: a Budget Owl schema, not newer than this version understands;
#   8. with --replace, takes a safety backup; then, in ONE transaction, renames the live database
#      to budgetowl_restore_previous and the restored one into its place;
#   9. re-applies the application role's grants (ADR-0030), starts the app, and drops the
#      previous database only once the app is healthy on the restored one.
#
# Exit codes: 2 usage, 3 checksum, 4 has data (no --replace), 5 newer than this version,
# 6 signature or an untrustworthy signers file, 7 left over from an interrupted restore,
# 8 the backup's own date and its name disagree, 1 anything else.

# Database commands are single-quoted on purpose: the CONTAINER's shell expands them (lib.sh).
# shellcheck disable=SC2016
set -euo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"
cd "$HERE/.."
# shellcheck source=deploy/lib.sh
. "$HERE/lib.sh"
load_backup_env

SCRATCH=budgetowl_restore_scratch
PREVIOUS=budgetowl_restore_previous
FAILED=budgetowl_restore_failed

go_back() {
  log "The database from before the restore is kept as $PREVIOUS. To go back to it:"
  log "  docker compose stop $API_SERVICE $WEB_SERVICE"
  log "  docker compose exec db psql -U <DB_USER> -d postgres \\"
  log "    -c 'ALTER DATABASE <DB_NAME> RENAME TO budgetowl_restore_failed' \\"
  log "    -c 'ALTER DATABASE $PREVIOUS RENAME TO <DB_NAME>'"
  log "  docker compose up -d"
}

backup=""
replace=0
identity=""
signers=""
allow_unsigned=0
safety_out=""
safety_args=()
start=1
skip_version_check=0
accept_date_mismatch=0

while [ $# -gt 0 ]; do
  case "$1" in
    --replace) replace=1; shift ;;
    --signers) signers="${2:?--signers needs a file}"; shift 2 ;;
    --allow-unsigned) allow_unsigned=1; shift ;;
    --age-identity) identity="${2:?--age-identity needs a file}"; shift 2 ;;
    --safety-out) safety_out="${2:?--safety-out needs a directory}"; shift 2 ;;
    --safety-age-recipient) safety_args=(--age-recipient "${2:?needs a key}"); shift 2 ;;
    --safety-gpg-recipient) safety_args=(--gpg-recipient "${2:?needs a key}"); shift 2 ;;
    --no-start) start=0; shift ;;
    --skip-version-check) skip_version_check=1; shift ;;
    --accept-date-mismatch) accept_date_mismatch=1; shift ;;
    -h|--help) print_help "$0"; exit 0 ;;
    -*) die 2 "unknown option: $1 (see --help)" ;;
    *) [ -z "$backup" ] || die 2 "one backup at a time"; backup="$1"; shift ;;
  esac
done

[ -n "$backup" ] || die 2 "say which backup to restore (see --help)"
[ -f "$backup" ] || die 2 "no such file: $backup"
backup="$(cd "$(dirname "$backup")" && pwd -P)/$(basename "$backup")"
case "$backup" in *.partial|*.sha256|*.sig|*.meta) die 2 "that is not a backup: $backup" ;; esac
[ -n "$safety_out" ] || safety_out="$(dirname "$backup")"
share_backup="$backup"
share_dir="$(dirname "$backup")"

# 0. One read of the share, and only one. Everything below reads the private copy: a NAS (or a
#    co-tenant of the share) that shows the real file to the signature check could otherwise
#    show a forgery to the restore, minutes later, after the database has been started and the
#    app stopped.
umask 077
# Where the copy goes must be this machine's own disk, and not the share it is copied from.
tmp_root="${TMPDIR:-/tmp}"
tmp_real=$(cd "$tmp_root" 2>/dev/null && pwd -P) || die 1 "cannot use TMPDIR ($tmp_root)"
if fs=$(on_network_fs "$tmp_real"); then
  die 1 "TMPDIR ($tmp_root) is on a network filesystem ($fs). The private copy of the backup must
       be on this machine's own disk, or the share could still change it. Unset TMPDIR, or point
       it at a local folder."
fi
# And nobody else may rearrange it: anyone who can rename entries in TMPDIR can move the private
# copy's folder aside right after the signature check, and put a forgery in its place (or read a
# plaintext copy). Root's and sticky, like /tmp, is fine; so is a folder of your own.
owned_by_us_or_root "$tmp_real" || die 1 "TMPDIR ($tmp_root) is not root's or yours. $(whose "$tmp_real")
       Point TMPDIR at a folder of your own, or unset it."
if writable_by_others "$tmp_real" && ! root_sticky "$tmp_real"; then
  die 1 "TMPDIR ($tmp_root) is writable by other users (mode $(stat -c %a -- "$tmp_real")) and not
       sticky. Anyone with an account here could swap the private copy of the backup for their
       own after it has been checked. Point TMPDIR at a folder of your own, or unset it."
fi
check_parents "$tmp_real" "TMPDIR" 1
case "$tmp_real/" in
  "$share_dir"/*) die 1 "TMPDIR ($tmp_root) is inside the backup folder. The private copy must be
       somewhere the share cannot reach. Unset TMPDIR, or point it at a local folder." ;;
esac
# Copies left by restores that were killed before they could clean up: ours, and no longer in use.
# A plaintext backup's copy is the household's data, so it does not get to linger.
# A process is its pid AND its start time: a pid alone can be reused by something else.
proc_start() { # proc_start <pid> — field 22 of /proc/<pid>/stat, or nothing
  local stat
  stat=$(cat -- "/proc/$1/stat" 2>/dev/null) || return 0
  stat="${stat##*) }"   # the command name, in parentheses, may itself hold spaces
  awk '{print $20}' <<<"$stat"
}
# A restore makes its folder, then writes its pid file inside it under another name, then renames
# that to `pid`: for a moment the folder has no pid file. A folder like that is in use while it is
# NEW (younger than this), not a dead restore's. It does not hold the backup yet: the copy is made
# only once the pid file is in. (Restores before round 6 wrote the pid file in TMPDIR itself, as
# .budgetowl-restore-pid.*; one killed at that moment left it there. Those go by the same rule.)
NEW_SECONDS=60
# in_use <pid-file> <entry> — whether <entry> (a private copy's folder, or an old-style pid file
# left beside them) belongs to a restore that is still running.
in_use() {
  local pid start mtime
  if [ ! -s "$1" ]; then
    mtime=$(stat -c %Y -- "$2" 2>/dev/null) || return 0   # gone already: nothing to remove
    [ $(( $(date +%s) - mtime )) -lt "$NEW_SECONDS" ]
    return
  fi
  read -r pid start < "$1" 2>/dev/null || return 1
  [[ "$pid" =~ ^[0-9]+$ ]] && kill -0 "$pid" 2>/dev/null \
    && { [ -z "$start" ] || [ "$(proc_start "$pid")" = "$start" ]; }
}
ours() { [ ! -L "$1" ] && [ "$(stat -c %u -- "$1" 2>/dev/null)" = "$(id -u)" ]; }
for old in "$tmp_real"/budgetowl-restore.*; do
  if [ ! -d "$old" ] || ! ours "$old" || in_use "$old/pid" "$old"; then continue; fi
  rm -rf -- "$old"
  log "Removed a private copy left behind by an earlier restore that did not finish: $old"
done
for old in "$tmp_real"/.budgetowl-restore-pid.*; do
  if [ ! -f "$old" ] || ! ours "$old" || in_use "$old" "$old"; then continue; fi
  rm -f -- "$old"
  log "Removed a pid file left behind by an earlier restore that did not finish: $old"
done
private=$(mktemp -d "$tmp_real/budgetowl-restore.XXXXXXXX")
chmod 700 -- "$private"
private_id=$(stat -c '%d:%i' -- "$private")
# Still OUR folder? Had this restore stalled a minute before its pid file arrived, another restore
# could have taken it for a dead one's and deleted it, and someone else could have made a folder of
# that name in /tmp. Checked before anything is written into it, and again (with its pid file)
# before the copy goes in. Until then no EXIT trap is armed, so a folder that turns out not to be
# ours is never removed by this restore; one of ours left empty goes by the 60 s rule above.
private_is_ours() {
  ours "$private" && [ "$(stat -c '%d:%i %a' -- "$private" 2>/dev/null)" = "$private_id 700" ]
}
not_ours() {
  die 1 "the private folder $private changed under this restore (it was removed, or is not the one
       made for it). Nothing was copied into it, restored, or changed. Run the restore again."
}
private_is_ours || not_ours
# The pid file is the first thing in the folder, and arrives whole: written inside it under another
# name, never through anything already there (noclobber), then renamed, so a cleanup never reads
# half of one.
me="$$ $(proc_start "$$")"
( set -C; printf '%s\n' "$me" > "$private/pid.new" ) || not_ours
mv -- "$private/pid.new" "$private/pid"
# Ours, 0700, the same inode, AND still holding our own pid file: an inode number alone can be
# handed straight back to a folder made again.
if ! private_is_ours || ! ours "$private/pid" || [ "$(cat -- "$private/pid" 2>/dev/null)" != "$me" ]; then
  not_ours
fi
private_cleanup() { rm -rf -- "$private"; }
trap private_cleanup EXIT
# The copy has a folder of its own, so no backup's name can land on the pid file (or anything else).
mkdir -m 700 -- "$private/copy"
copy="$private/copy/$(basename "$share_backup")"
cp -- "$share_backup" "$copy" || die 1 "could not copy $share_backup"
for side in .sig .sha256; do
  if [ -f "$share_backup$side" ]; then cp -- "$share_backup$side" "$copy$side"; fi
done
backup="$copy"

# 1. The signature, over the exact bytes of the file, before anything reads what is inside it.
#    A restore runs the backup's SQL as the database superuser; a file anyone could have written
#    is a way in, and a checksum beside it (or an age file, which anyone can encrypt to your
#    public key) proves nothing about who made it.
if [ "$allow_unsigned" -eq 1 ]; then
  log "WARNING: --allow-unsigned. This backup's signature is NOT being checked. Restoring runs"
  log "         everything in it as the database SUPERUSER. Only go on with a file you know you"
  log "         made yourself and that nobody else could have changed."
else
  require_ssh_keygen
  if [ -z "$signers" ]; then
    signers="$(signing_key_path).allowed_signers"
    [ -r "$signers" ] || die 6 "there is no signing key on this server to check the backup against.
       Give the allowed_signers line of the server that made it: --signers FILE
       (backup.sh --print-signing-key prints it; keep it in your password manager)."
  fi
  signers_label="$signers"
  # The signers file decides whose backups run as superuser: it must be beyond the reach of
  # whoever can write to the backups. Judged by the folder the operator named AND by where that
  # resolves to, before anything below replaces the path.
  for where in "$(cd "$(dirname "$signers")" 2>/dev/null && pwd -P)/" \
               "$(dirname "$(readlink -f -- "$signers" 2>/dev/null || echo /)")/"; do
    case "$where" in
      "$share_dir"/*) die 6 "the signers file ($signers) is in the backup folder. Anyone who can
       write a backup there could write the list of who to trust too. Keep it somewhere else." ;;
    esac
  done
  # <(…) from the password manager: read ONCE, from this process's own descriptor (never by
  # reopening a path), into the private folder, and judged there. Only the path as written
  # counts: /dev/fd/N, /proc/self/fd/N or /dev/stdin. A symlink to a pipe, another process's
  # descriptor, or a named FIFO is none of these, and trusted_path refuses every pipe.
  if fd=$(own_pipe_fd "$signers"); then
    head -c 65537 <&"$fd" > "$private/signers.from-pipe" || die 6 "cannot read $signers"
    [ "$(stat -c %s -- "$private/signers.from-pipe")" -le 65536 ] \
      || die 6 "the signers given on $signers are over 64 KiB; an allowed_signers line is one line."
    signers="$private/signers.from-pipe"
    signers_label="the signers given on $signers_label"
  fi
  # From here on, the one path that was checked is the one that is read (trusted_path prints it).
  signers=$(trusted_path "$signers" "the signers file" 6) || exit "$?"
  # And the one that will be read is judged too, not only another resolution of the same name.
  case "$(dirname "$signers")/" in
    "$share_dir"/*) die 6 "the signers file ($signers_label) is in the backup folder. Anyone who can
       write a backup there could write the list of who to trust too. Keep it somewhere else." ;;
  esac
  [ -f "$backup.sig" ] || die 6 "the backup has no signature ($share_backup.sig), so there is no
       telling who made it. Nothing was restored, and nothing was changed.
       (If you made it yourself before backups were signed: --allow-unsigned.)"
  verify_signature "$backup" "$signers" || die 6 "BAD SIGNATURE: $share_backup was not signed by a
       server in $signers_label, or has been changed since. Nothing was restored, and nothing
       was changed. A backup from another server needs that server's line: --signers FILE"
  log "Signature good: made by a server in $signers_label."
fi

# 2. The checksum. Read from the .sha256 file but compared by hash alone, so a renamed backup
#    still verifies and a swapped one does not.
sumfile="$backup.sha256"
[ -f "$sumfile" ] || die 3 "no checksum beside the backup ($share_backup.sha256). Without one there is no way
       to tell a damaged file from a good one, so this will not restore it."
expected=$(awk 'NR==1 {print $1}' "$sumfile")
actual=$(sha256sum < "$backup" | awk '{print $1}')
if [ "$expected" != "$actual" ]; then
  die 3 "CHECKSUM MISMATCH: $share_backup is not the file its checksum was made from.
       It is damaged or has been changed. Nothing was restored, and nothing was changed."
fi
log "Checksum matches."

# The age key is read ONCE, into memory, so a process substitution works and the file can be
# put away (or deleted) as soon as this starts.
identity_key=""
case "$backup" in
  *.age)
    command -v age >/dev/null 2>&1 || die 1 "this backup is encrypted with age; install age"
    [ -n "$identity" ] || die 2 "this backup is encrypted: give the private key with --age-identity FILE"
    identity_key=$(cat -- "$identity") || die 2 "cannot read $identity"
    grep -q 'AGE-SECRET-KEY-' <<<"$identity_key" || die 2 "$identity is not an age private key"
    # The safety backup of what is replaced is encrypted to the same key, so a restore of an
    # encrypted backup never leaves an unencrypted one behind.
    [ ${#safety_args[@]} -gt 0 ] \
      || safety_args=(--age-recipient "$(age-keygen -y <(printf '%s\n' "$identity_key"))") ;;
  *.gpg)
    command -v gpg >/dev/null 2>&1 || die 1 "this backup is encrypted with gpg; install gpg" ;;
esac

stream() { # the backup as a stream; the decrypted dump is never written to disk
  case "$backup" in
    *.age) age -d -i <(printf '%s\n' "$identity_key") -- "$backup" ;;
    *.gpg) gpg --quiet --decrypt -- "$backup" ;;
    *) cat -- "$backup" ;;
  esac
}

require_docker
ensure_db_up

# 3. Anything an interrupted restore left behind is somebody's data. Say where, and stop.
read -r has_target has_scratch has_previous has_failed < <(db_admin_sql <<SQL | tr '|' ' '
SELECT (SELECT count(*) FROM pg_database WHERE datname = :'target'),
       (SELECT count(*) FROM pg_database WHERE datname = '$SCRATCH'),
       (SELECT count(*) FROM pg_database WHERE datname = '$PREVIOUS'),
       (SELECT count(*) FROM pg_database WHERE datname = '$FAILED');
SQL
)
if [ "$has_target" -eq 0 ]; then
  if [ "$has_previous" -gt 0 ]; then
    die 7 "Budget Owl's database is missing, and the one from before an interrupted restore is
       still here as $PREVIOUS. Put it back, then start the app:
         docker compose exec db psql -U <DB_USER> -d postgres -c 'ALTER DATABASE $PREVIOUS RENAME TO <DB_NAME>'
         docker compose up -d"
  elif [ "$has_scratch" -gt 0 ]; then
    die 7 "Budget Owl's database is missing; an interrupted restore left its data in $SCRATCH.
       Check it, then: ALTER DATABASE $SCRATCH RENAME TO <DB_NAME>;  and docker compose up -d"
  fi
  die 1 "Budget Owl's database does not exist in the '$DB_SERVICE' container."
fi
if [ "$has_failed" -gt 0 ]; then
  die 7 "$FAILED is still here: the restored database you set aside when you went back to the
       previous one. Look at it if you want to, then drop it:
         docker compose exec db psql -U <DB_USER> -d postgres -c 'DROP DATABASE $FAILED'
       Nothing was changed."
fi
if [ "$has_previous" -gt 0 ]; then
  die 7 "$PREVIOUS is still here: the database from before an earlier restore, kept because the
       app was not confirmed healthy afterwards. If the restored data is right, drop it:
         docker compose exec db psql -U <DB_USER> -d postgres -c 'DROP DATABASE $PREVIOUS'
       Nothing was changed."
fi

# 4. Can pg_restore read it at all? And when was it really made? The signature covers the bytes,
#    not the name: an old signed backup renamed to tonight's name still verifies. The archive's
#    own "created at", inside the signed bytes, is what to believe.
toc=$(stream | db_sh 'pg_restore --list; s=$?; cat >/dev/null; exit $s' 2>/dev/null) \
  || die 1 "pg_restore cannot read this backup (wrong key, or not a Budget Owl backup). Nothing was changed."
created=$(sed -n 's/^;[[:space:]]*Archive created at //p' <<<"$toc" | head -1)
created_epoch=$(date -u -d "$created" +%s 2>/dev/null || true)
named_epoch=$(name_epoch "$share_backup")
log "Made at ${created:-an unknown time} (from inside the backup)."
if [ -z "$created_epoch" ] || [ -z "$named_epoch" ]; then
  [ "$accept_date_mismatch" -eq 1 ] || die 8 "cannot compare the date inside the backup
       (${created:-unreadable}) with the date in its name. If you renamed it yourself and know
       what it is: --accept-date-mismatch. Nothing was changed."
elif [ $(( created_epoch > named_epoch ? created_epoch - named_epoch : named_epoch - created_epoch )) -gt 86400 ]; then
  [ "$accept_date_mismatch" -eq 1 ] || die 8 "the backup was made at $created, but its name says
       $(date -u -d "@$named_epoch" '+%Y-%m-%d %H:%M:%S UTC'). An old backup under a new name is
       how someone would roll your data back without you noticing. If you renamed it yourself:
       --accept-date-mismatch. Nothing was changed."
  log "warning: --accept-date-mismatch: the name's date and the backup's own date disagree."
fi

# 5. Is there something here to lose?
tables=$(db_psql "" -At -c "SELECT count(*) FROM pg_tables WHERE schemaname = 'public'")
if [ "$tables" -gt 0 ] && [ "$replace" -ne 1 ]; then
  die 4 "the database already has Budget Owl in it ($tables tables). Restoring would replace
       everything in it. Nothing was changed.

       If that is what you want, run this again with --replace. A safety backup of what is
       there now is taken first, into $safety_out.

       (A brand-new install that has been started once has empty tables, and this applies to it
       too: --replace is safe there, and the safety backup will simply be small.)"
fi

# 6. Stop what writes to the database, remembering what was running so a failure puts it back.
was_running=()
for svc in "$API_SERVICE" "$WEB_SERVICE"; do
  if service_running "$svc"; then was_running+=("$svc"); fi
done
swapped=0
cleanup() {
  status=$?
  if [ "$swapped" -eq 0 ]; then
    db_admin_sql <<<"DROP DATABASE IF EXISTS $SCRATCH WITH (FORCE);" >/dev/null 2>&1 || true
    if [ ${#was_running[@]} -gt 0 ] && [ "$status" -ne 0 ]; then
      log "Starting ${was_running[*]} again on the database it had."
      dc start "${was_running[@]}" >/dev/null 2>&1 \
        || log "Budget Owl is STOPPED and did not start again. Start it: docker compose up -d"
    fi
  elif [ "$status" -ne 0 ]; then
    log "The restore stopped after the restored database was swapped in."
    log "Budget Owl may be STOPPED. Check with: docker compose ps"
    go_back
  fi
}
trap 'cleanup; private_cleanup' EXIT

if [ ${#was_running[@]} -gt 0 ]; then
  log "Stopping ${was_running[*]} while the restore runs..."
  dc stop "${was_running[@]}" >/dev/null 2>&1
fi

# The scratch database. Its name is fixed (not derived from anything you typed) so the cleanup
# above can only ever drop this one.
db_admin_sql >/dev/null <<SQL
DROP DATABASE IF EXISTS $SCRATCH WITH (FORCE);
CREATE DATABASE $SCRATCH;
SQL

log "Restoring into a scratch database..."
# --single-transaction + --exit-on-error: all of it, or none of it.
# --no-owner: objects belong to whoever this install's owning role is, even if it has a
#   different name from the one that made the backup.
# --no-privileges: the backup's grants name a role that may not exist here. Step 9 re-applies
#   them from the same script that created them, so they always match this install.
stream | db_sh 'exec pg_restore --no-owner --no-privileges --exit-on-error --single-transaction \
                  -w -U "$POSTGRES_USER" -d budgetowl_restore_scratch' \
  || die 1 "the restore failed. The database you had is untouched."

# 7. Is it a Budget Owl database, and one this version can run?
restored=$(schema_version "$SCRATCH")
[ -n "$restored" ] || die 1 "the backup holds no Budget Owl schema history. Nothing was changed."
failed=$(db_psql "$SCRATCH" -At -c "SELECT count(*) FROM flyway_schema_history WHERE NOT success")
[ "$failed" -eq 0 ] || die 1 "the backup records $failed failed migration(s); it was taken from a
       broken database. Choose an earlier backup. Nothing was changed."
shipped=$(image_schema_version)
if [ -z "$shipped" ] && [ "$skip_version_check" -eq 1 ]; then
  log "warning: --skip-version-check: not checking the backup against this version's migrations."
elif [ -z "$shipped" ]; then
  # Closed, not open: restoring a newer backup under older code is the downgrade that cannot be
  # undone, so "could not tell" is a refusal.
  die 5 "could not read which migrations this version's app image ships, so cannot tell whether
       this backup (schema $restored) is newer than it. Build the images first
       (docker compose build), or, if you are sure, run again with --skip-version-check.
       Nothing was changed."
elif [ "$restored" -gt "$shipped" ]; then
  die 5 "this backup was made by a NEWER Budget Owl (schema $restored); the version here only
       knows up to schema $shipped. Migrations cannot be undone, so this version cannot run it.
       Check out the version that made the backup (its name is in the file name), build it,
       and restore again. Nothing was changed."
fi

summary() { # summary <database>
  db_psql "$1" -At -F ' ' -c "SELECT
      (SELECT count(*) FROM users), (SELECT count(*) FROM households),
      (SELECT count(*) FROM accounts), (SELECT count(*) FROM transactions)"
}
read -r users households accounts transactions < <(summary "$SCRATCH")
log "The backup holds schema $restored: $users people, $households household, $accounts accounts, $transactions transactions."
[ "$users" -gt 0 ] || log "warning: the backup has no people in it. It restores a new, unset-up server."

# 8. Only now is anything that was there before touched.
if [ "$tables" -gt 0 ]; then
  log "Taking a safety backup of what is there now..."
  safety=$("$HERE/backup.sh" --out "$safety_out" --label pre-restore "${safety_args[@]}" | tail -1) \
    || die 1 "the safety backup failed, so nothing was replaced."
  log "Safety backup: $safety"
fi

# One transaction: either both renames happen or neither does, so there is never a moment with
# no database under Budget Owl's name. The old one is kept, renamed, until the app is healthy.
swapped=1
db_admin_sql >/dev/null <<SQL || { swapped=0; die 1 "swapping the restored database in failed; nothing was changed."; }
SELECT pg_terminate_backend(pid, 5000) FROM pg_stat_activity WHERE datname IN (:'target', '$SCRATCH');
BEGIN;
SELECT format('ALTER DATABASE %I RENAME TO $PREVIOUS', :'target') \gexec
SELECT format('ALTER DATABASE $SCRATCH RENAME TO %I', :'target') \gexec
COMMIT;
SQL

# 9. The application role and its grants (ADR-0030), from the script that made them on first start.
if db_sh '[ -x /docker-entrypoint-initdb.d/10-create-app-role.sh ]'; then
  if role_out=$(db_sh '/docker-entrypoint-initdb.d/10-create-app-role.sh' 2>&1); then
    printf '%s\n' "$role_out" | grep '^ADR-0030' >&2 || true
  else
    printf '%s\n' "$role_out" >&2
    log "warning: re-applying the application role's grants failed (above). The data is restored;"
    log "         fix the cause and run: docker compose exec db /docker-entrypoint-initdb.d/10-create-app-role.sh"
  fi
else
  log "warning: deploy/db-init is not mounted in the '$DB_SERVICE' container, so the application"
  log "         role's grants were not re-applied. See deploy/db-init/10-create-app-role.sh."
fi

read -r users households accounts transactions < <(summary "")
log "Restored: $users people, $households household, $accounts accounts, $transactions transactions."
log "Everybody signs in again, on the web and on phones. Then check Devices for anything unexpected."

if [ "$start" -eq 1 ]; then
  log "Starting Budget Owl..."
  dc up -d >&2
  if wait_healthy "$API_SERVICE" 300; then
    db_admin_sql <<<"DROP DATABASE IF EXISTS $PREVIOUS WITH (FORCE);" >/dev/null
    log "Budget Owl is running on the restored data."
  else
    log "Budget Owl did NOT come up healthy on the restored data. Look at: docker compose logs $API_SERVICE"
    [ -z "${safety:-}" ] || log "A safety backup of what was there is also in $safety"
    # The EXIT trap prints how to go back to the previous database.
    exit 1
  fi
else
  log "Budget Owl is STOPPED (--no-start). Start it with: docker compose up -d"
  log "Once it is healthy on the restored data, drop the old database:"
  log "  docker compose exec db psql -U <DB_USER> -d postgres -c 'DROP DATABASE $PREVIOUS'"
  go_back
fi
