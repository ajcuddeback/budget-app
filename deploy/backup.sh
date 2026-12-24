#!/usr/bin/env bash
# Back up Budget Owl's database: everything your household has ever recorded.
#
#   deploy/backup.sh --out /mnt/backups/budgetowl
#   deploy/backup.sh --out DIR --age-recipient age1...        # encrypted with age
#   deploy/backup.sh --out DIR --gpg-recipient KEY-ID         # encrypted with gpg
#   deploy/backup.sh --out DIR --keep 14 --keep-weekly 8 --keep-monthly 12
#   deploy/backup.sh --print-signing-key                      # the line for your password manager
#
# Options:
#   --out DIR                   where to write. Created 0700 if missing.
#   --age-recipient KEY         encrypt to an age PUBLIC key (age1...). Repeatable.
#   --age-recipients-file FILE  encrypt to every age public key in FILE.
#   --gpg-recipient KEY         encrypt to a gpg PUBLIC key already in your keyring.
#   --keep N                    after a good backup, keep the newest N nightly backups (N >= 1;
#                               leave it out for no rotation at all)...
#   --keep-weekly N             ...plus the newest from each of the last N weeks (0 = none)...
#   --keep-monthly N            ...plus the newest from each of the last N months (0 = none),
#                               and delete the other nightly backups OF THIS INSTALL that THIS
#                               SERVER signed. Labelled backups (pre-upgrade, pre-restore),
#                               other installs', unsigned ones and oddly named ones are never
#                               deleted, or counted.
#   --label NAME                add NAME to the file name (up to 64 lower-case letters,
#                               digits and dashes).
#   --allow-plaintext           write an unencrypted backup into a folder that holds encrypted
#                               ones. Refused otherwise: it is usually a forgotten setting.
#   --print-signing-key         print this server's allowed_signers line (making the key if
#                               needed) and exit.
#   -h, --help                  this text.
#
# Settings also come from /etc/budgetowl/backup.env (the nightly timer's file) and the
# environment: BACKUP_DIR, BACKUP_KEEP, BACKUP_KEEP_WEEKLY, BACKUP_KEEP_MONTHLY,
# BACKUP_AGE_RECIPIENT, BACKUP_GPG_RECIPIENT, BACKUP_SIGNING_KEY. Options win.
#
# Writes budgetowl-<UTC time>-<version>-schema<N>[-label].dump (.age or .gpg when encrypted),
# mode 0600, and beside it: .sha256 (damage), .sig (made by THIS server: restore refuses anything
# else) and .meta (which install it came from, for --keep). The plain dump never touches the disk
# when you encrypt. The last line on stdout is the backup's path.
#
# Signing key: BACKUP_SIGNING_KEY, else /etc/budgetowl/backup-signing-key, else
# ~/.config/budgetowl/backup-signing-key — made on first use, mode 0600, never in DIR.
#
# Run it from the folder that holds docker-compose.yml. It reads the database through
# `docker compose exec`, as the role that owns it, and never needs a password.

# Database commands are single-quoted on purpose: the CONTAINER's shell expands them (lib.sh).
# shellcheck disable=SC2016
set -euo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"
cd "$HERE/.."
# shellcheck source=deploy/lib.sh
. "$HERE/lib.sh"
load_backup_env

out="${BACKUP_DIR:-}"
keep="${BACKUP_KEEP:-}"
keep_weekly="${BACKUP_KEEP_WEEKLY:-}"
keep_monthly="${BACKUP_KEEP_MONTHLY:-}"
label=""
allow_plaintext=0
age_args=()
[ -z "${BACKUP_AGE_RECIPIENT:-}" ] || age_args=(-r "$BACKUP_AGE_RECIPIENT")
gpg_recipient="${BACKUP_GPG_RECIPIENT:-}"

while [ $# -gt 0 ]; do
  case "$1" in
    --out) out="${2:?--out needs a directory}"; shift 2 ;;
    --age-recipient) age_args+=(-r "${2:?--age-recipient needs a key}"); shift 2 ;;
    --age-recipients-file) age_args+=(-R "${2:?--age-recipients-file needs a file}"); shift 2 ;;
    --gpg-recipient) gpg_recipient="${2:?--gpg-recipient needs a key}"; shift 2 ;;
    --keep) keep="${2:?--keep needs a number}"; shift 2 ;;
    --keep-weekly) keep_weekly="${2:?--keep-weekly needs a number}"; shift 2 ;;
    --keep-monthly) keep_monthly="${2:?--keep-monthly needs a number}"; shift 2 ;;
    --label) label="${2:?--label needs a name}"; shift 2 ;;
    --allow-plaintext) allow_plaintext=1; shift ;;
    --print-signing-key)
      key=$(ensure_signing_key)
      cat -- "$key.allowed_signers"
      exit 0 ;;
    -h|--help) print_help "$0"; exit 0 ;;
    *) die 2 "unknown option: $1 (see --help)" ;;
  esac
done

# -------------------------------------------------------------------------- failure record
# From here on, a backup that does not finish leaves deploy/status/last-backup-failure for
# Admin -> System health (docs/features/system-health.md): WHEN it failed, and at which STAGE,
# as one fixed word from this list. Never the error message, a path or a key: what went wrong
# is in this script's own output. The exit code is the script's, unchanged. A good backup
# removes the note. (A mistyped option above is not an attempt, so it records nothing.)
#   settings  a setting or the backup folder was refused before anything was read
#   database  Docker or the database container was not there
#   dump      pg_dump failed, or wrote nothing
#   check     the dump could not be read back
#   sign      signing, the checksum or the .meta failed
#   rotation  the backup is good, but removing old ones failed
stage=settings
partial=""
final=""
work=""
cleanup_files() {
  if [ -n "$partial" ]; then
    rm -f -- "$partial" "$partial.sig" "$final.sha256.partial" "$final.meta.partial" \
      "$final.meta.partial.sig"
  fi
  [ -z "$work" ] || rm -rf -- "$work"
}
record_failure() {
  local dir="$HERE/status"
  mkdir -p -- "$dir" && chmod 755 -- "$dir" || return 1
  {
    printf '# Written by deploy/backup.sh when a backup fails. Read by Admin -> System health.\n'
    printf 'format=1\n'
    printf 'failed_at=%s\n' "$(date -u +%Y-%m-%dT%H:%M:%SZ)"
    printf 'reason=%s\n' "$1"
  } > "$dir/.last-backup-failure.partial" || return 1
  chmod 644 -- "$dir/.last-backup-failure.partial" \
    && mv -f -- "$dir/.last-backup-failure.partial" "$dir/last-backup-failure"
}
on_exit() {
  local code="$1"
  cleanup_files
  if [ "$code" -ne 0 ]; then
    record_failure "$stage" 2>/dev/null \
      || log "warning: could not write deploy/status/last-backup-failure."
  fi
  exit "$code"
}
trap 'on_exit $?' EXIT

[ -n "$out" ] || die 2 "say where to write the backup: --out DIR (see --help)"
for n in "$keep" "$keep_weekly" "$keep_monthly"; do
  [ -z "$n" ] || [[ "$n" =~ ^[0-9]+$ ]] || die 2 "--keep, --keep-weekly and --keep-monthly take whole numbers"
done
# --keep 0 would mean "delete every nightly backup but tonight's". Nobody means that; leaving
# --keep out is how to say "no rotation".
if [[ "$keep" =~ ^0+$ ]]; then
  die 2 "--keep 0 would delete every nightly backup except this one. Leave --keep out for no rotation."
fi
if [ -z "$keep" ] && [ -n "$keep_weekly$keep_monthly" ]; then
  die 2 "--keep-weekly and --keep-monthly need --keep (how many nightly backups to keep)"
fi
# At most 64 characters: the shape System health reads the label back in (BackupRecordReader),
# so a label it would refuse is refused here instead of making the record unreadable.
[ -z "$label" ] || [[ "$label" =~ ^[a-z0-9][a-z0-9-]{0,63}$ ]] \
  || die 2 "--label takes up to 64 lower-case letters, digits and dashes"
if [ ${#age_args[@]} -gt 0 ] && [ -n "$gpg_recipient" ]; then
  die 2 "choose age or gpg, not both"
fi
if [ ${#age_args[@]} -gt 0 ]; then
  command -v age >/dev/null 2>&1 || die 1 "--age-recipient needs the 'age' tool installed"
fi
if [ -n "$gpg_recipient" ]; then
  command -v gpg >/dev/null 2>&1 || die 1 "--gpg-recipient needs gpg installed"
  gpg --batch --list-keys -- "$gpg_recipient" >/dev/null 2>&1 \
    || die 1 "no public key for '$gpg_recipient' in your gpg keyring (gpg --import it first)"
fi
encrypted=0
{ [ ${#age_args[@]} -gt 0 ] || [ -n "$gpg_recipient" ]; } && encrypted=1

# Everything this script creates is readable by its owner and nobody else, including the
# partial file a crash would leave behind.
umask 077
if [ ! -d "$out" ]; then
  mkdir -p -- "$out"
  chmod 700 -- "$out"
fi
out="$(cd "$out" && pwd -P)"
check_backup_folder "$out"
refuse_private_keys "$out"

signing_key=$(ensure_signing_key)
case "$(cd "$(dirname "$signing_key")" && pwd -P)/" in
  "$out"/*) die 1 "the signing key ($signing_key) is inside the backup folder. Move it out:
       anyone who can read it can sign a backup of their own." ;;
esac

if [ "$encrypted" -eq 0 ] && [ "$allow_plaintext" -eq 0 ] \
   && find "$out" -maxdepth 1 -type f \( -name 'budgetowl-*.dump.age' -o -name 'budgetowl-*.dump.gpg' \) \
        | grep -q .; then
  die 1 "$out already holds encrypted backups, and this one would not be encrypted.
       Give the same --age-recipient (or set BACKUP_AGE_RECIPIENT in $BACKUP_ENV_FILE),
       or --allow-plaintext if an unencrypted one is really what you want."
fi

stage=database
require_docker
ensure_db_up

schema=$(schema_version "")
version=$(app_version)
# Which install this is, for --keep: a hash of when its instance_settings row was created, which
# a new install never shares with an old one. Not secret, but not the timestamp itself either.
read -r instance people < <(db_psql "" -At -F ' ' -c "SELECT
    CASE WHEN to_regclass('public.instance_settings') IS NULL THEN 'none'
         ELSE coalesce((SELECT left(md5('budgetowl:' || created_at::text), 16)
                          FROM instance_settings WHERE id = 1), 'none') END,
    CASE WHEN to_regclass('public.users') IS NULL THEN 'no'
         WHEN EXISTS (SELECT 1 FROM users) THEN 'yes' ELSE 'no' END" 2>/dev/null \
  || echo "none no")
ext=""
if [ ${#age_args[@]} -gt 0 ]; then ext=".age"
elif [ -n "$gpg_recipient" ]; then ext=".gpg"
fi
# Never overwrite a backup: two taken in the same second would otherwise share a name, and the
# second would silently replace the first.
for _ in 1 2 3 4 5; do
  stamp=$(date -u +%Y%m%dT%H%M%SZ)
  name="budgetowl-${stamp}-${version}-schema${schema:-none}${label:+-$label}.dump$ext"
  [ -e "$out/$name" ] || [ -e "$out/$name.partial" ] || break
  sleep 1
done
[ ! -e "$out/$name" ] || die 1 "a backup called $name already exists; not overwriting it"
final="$out/$name"
partial="$final.partial"
work=$(mktemp -d)

encrypt() {
  if [ ${#age_args[@]} -gt 0 ]; then age "${age_args[@]}"
  elif [ -n "$gpg_recipient" ]; then gpg --batch --quiet --encrypt --recipient "$gpg_recipient" --output -
  else cat
  fi
}

log "Backing up to $final"

# --format=custom: compressed, and pg_restore can check it and restore it selectively.
# Sign-ins are left out (their rows, not their tables). A web session id is a live credential;
# a phone token row is only a hash, but restoring it would bring back a phone someone signed
# out — a lost one, say. After a restore everybody signs in again, which is the right outcome.
# Invitations are left out for the same reason: restoring one would bring back a link that was
# revoked after the backup. Membership itself lives in household_members and is kept.
# The restore marker is left out so a restored server knows it was restored: it makes a new one,
# and every bank connection waits, suspended, until an owner confirms it (bank-connections.md 4b).
#
# The stream is also read by pg_restore --list as it goes past, so a dump that pg_restore cannot
# read fails here, today, rather than on the day you need it. That check drains the rest of the
# stream after reading the table of contents, so it never cuts the pipe short.
stage=dump
db_sh 'exec pg_dump --format=custom --no-password -U "$POSTGRES_USER" -d "$POSTGRES_DB" \
         --exclude-table-data=spring_session --exclude-table-data=spring_session_attributes \
         --exclude-table-data=auth_tokens --exclude-table-data=household_invitations \
         --exclude-table-data=instance_restore_marker' \
  | tee >(db_sh 'pg_restore --list >/dev/null; s=$?; cat >/dev/null; exit $s' \
            >/dev/null 2>&1; echo $? > "$work/listed") \
  | encrypt > "$partial"
stage=check
# The check runs beside the pipeline, not in it; give it a moment to write its verdict.
for _ in 1 2 3 4 5 6 7 8 9 10; do [ -s "$work/listed" ] && break; sleep 1; done
[ "$(cat "$work/listed" 2>/dev/null)" = 0 ] \
  || die 1 "pg_restore could not read the dump that was just taken; nothing was kept"
[ -s "$partial" ] || { stage=dump; die 1 "the backup came out empty; nothing was kept"; }
chmod 600 -- "$partial"

stage=sign
# The signature is over the exact bytes on disk (after encryption), so it can be checked before
# anything is decrypted.
ssh-keygen -Y sign -q -f "$signing_key" -n "$SIGNING_NAMESPACE" "$partial" </dev/null \
  || die 1 "signing the backup failed; nothing was kept"
( cd "$out" && sha256sum -- "$(basename "$partial")" | sed "s/\.partial\$//" > "$name.sha256.partial" )
dump_sha=$(sha256sum < "$partial" | awk '{print $1}')
printf 'backup=%s\nsha256=%s\ninstance=%s\npeople=%s\n' "$name" "$dump_sha" "$instance" "$people" \
  > "$final.meta.partial"
# The .meta decides what rotation may delete, so it is signed too. It names its backup and
# carries the backup's SHA-256, so it vouches for exactly one file. It is signed in a namespace
# of its own, so a .meta and its .sig, renamed, can never pass for a backup and its .sig.
ssh-keygen -Y sign -q -f "$signing_key" -n "$META_NAMESPACE" "$final.meta.partial" </dev/null \
  || die 1 "signing the backup's .meta failed; nothing was kept"
chmod 600 -- "$partial.sig" "$final.sha256.partial" "$final.meta.partial" "$final.meta.partial.sig"
mv -- "$partial.sig" "$final.sig"
mv -- "$final.sha256.partial" "$final.sha256"
mv -- "$final.meta.partial.sig" "$final.meta.sig"
mv -- "$final.meta.partial" "$final.meta"
mv -- "$partial" "$final"

size=$(du -h -- "$final" | cut -f1)
log "Done: $size, schema version ${schema:-none}, signed, checksum in $name.sha256"
if [ "$encrypted" -eq 0 ]; then
  log "Not encrypted. Anyone who can read this file can read every transaction in it."
fi

# ------------------------------------------------------------------------- status record
# A few lines for Admin -> System health (docs/features/system-health.md): when this backup
# finished, how big it is, whether it is encrypted, and how full the database's disk and this
# folder's disk are. docker-compose.yml mounts deploy/status/ into the api READ-ONLY; the api
# never writes it. No path, no host name, no key: nothing in it is worth keeping secret, and
# nothing in it says where the backups are. Best effort: a backup that worked is not undone
# because the note about it could not be written.
# df_bytes <df -Pk output> — "free total" in bytes, from POSIX df's 1024-byte blocks.
df_bytes() { awk 'NR == 2 && $2 ~ /^[0-9]+$/ && $4 ~ /^[0-9]+$/ { printf "%d %d\n", $4 * 1024, $2 * 1024 }'; }
write_status() {
  local dir="$HERE/status" bytes db_disk backup_disk db_free="" db_total="" bk_free="" bk_total=""
  bytes=$(stat -c %s -- "$final") && [ -n "$bytes" ] || return 1
  # Inside the database container, so it is the volume the data is on, whatever the host calls it.
  db_disk=$(db_sh 'df -Pk "${PGDATA:-/var/lib/postgresql/data}"' 2>/dev/null | df_bytes) || db_disk=""
  backup_disk=$(df -Pk -- "$out" 2>/dev/null | df_bytes) || backup_disk=""
  [ -z "$db_disk" ] || read -r db_free db_total <<<"$db_disk"
  [ -z "$backup_disk" ] || read -r bk_free bk_total <<<"$backup_disk"
  mkdir -p -- "$dir" && chmod 755 -- "$dir" || return 1
  {
    printf '# Written by deploy/backup.sh after each good backup. Read by Admin -> System health.\n'
    printf 'format=1\n'
    printf 'finished_at=%s\n' "$(date -u +%Y-%m-%dT%H:%M:%SZ)"
    printf 'size_bytes=%s\n' "$bytes"
    printf 'encrypted=%s\n' "$([ "$encrypted" -eq 1 ] && echo yes || echo no)"
    printf 'label=%s\n' "$label"
    printf 'database_disk_free_bytes=%s\ndatabase_disk_total_bytes=%s\n' "$db_free" "$db_total"
    printf 'backup_disk_free_bytes=%s\nbackup_disk_total_bytes=%s\n' "$bk_free" "$bk_total"
  } > "$dir/.last-backup.partial" || return 1
  # Readable by the api's own user in its container; written whole, then swapped in, so the api
  # never reads half a record. The folder is mounted, not the file, so the rename reaches it.
  chmod 644 -- "$dir/.last-backup.partial" && mv -f -- "$dir/.last-backup.partial" "$dir/last-backup" \
    || return 1
  # This one worked, so an earlier failure is no longer the latest news.
  rm -f -- "$dir/last-backup-failure"
}
write_status || log "warning: could not write deploy/status/last-backup; System health will not show this backup."

# ------------------------------------------------------------------------------ rotation
stage=rotation
meta_get() { sed -n "s/^$2=//p" "$1" 2>/dev/null | tail -1; }

# ours <name> — a nightly backup this server signed, whose .meta (signed in the .meta namespace)
# names it, carries its exact SHA-256, and names THIS install, with a real date in its name that
# is not in the future. Anything else in the folder is not rotation's business: it is never
# counted and never deleted. Round-3 backups (.meta signed as a backup, no sha256) are not ours
# by this test, so rotation leaves them alone. Never fails.
ours() {
  local n="$1" when
  when=$(name_epoch "$n")
  [ -n "$when" ] && [ "$when" -le "$((now + 300))" ] || return 1
  [ -f "$out/$n.sig" ] && [ -f "$out/$n.meta" ] && [ -f "$out/$n.meta.sig" ] || return 1
  verify_signature "$out/$n" "$own_signers" || return 1
  verify_signature "$out/$n.meta" "$own_signers" "$META_NAMESPACE" || return 1
  [ "$(meta_get "$out/$n.meta" backup)" = "$n" ] || return 1
  [ "$(meta_get "$out/$n.meta" sha256)" = "$(sha256sum < "$out/$n" | awk '{print $1}')" ] || return 1
  [ "$(meta_get "$out/$n.meta" instance)" = "$instance" ]
}

prune() {
  local names=() candidates=() n prev="" kept_daily=0 week month i when
  local -A keep_names=() weeks=() months=()
  [ -n "$keep" ] || return 0
  # Rotation must never be the thing that loses the real history.
  if [ "$people" != yes ]; then
    log "Not removing any old backups: this one has nobody in it (a new, unset-up install?)."
    return 0
  fi
  # Nightly (unlabelled) backups, newest first; the timestamp makes names sort by time.
  mapfile -t names < <(find "$out" -maxdepth 1 -type f -printf '%f\n' \
    | grep -E '^budgetowl-[0-9]{8}T[0-9]{6}Z-.+-schema([0-9]+|none)\.dump(\.age|\.gpg)?$' \
    | sort -r || true)
  # The newest earlier backup with a real, past date: if it is not ours, stop. (One we cannot
  # vouch for is from another install, or another server, or was put there by someone else.)
  for n in "${names[@]}"; do
    [ "$n" = "$name" ] && continue
    when=$(name_epoch "$n")
    [ -n "$when" ] && [ "$when" -le "$((now + 300))" ] || continue
    prev="$n"; break
  done
  if [ -n "$prev" ] && ! ours "$prev"; then
    log "Not removing any old backups: the newest one before this ($prev) is from a different"
    log "install or server, or is not signed by this one. Restore it, or move the old backups"
    log "elsewhere, first."
    return 0
  fi
  for n in "${names[@]}"; do
    ours "$n" && candidates+=("$n")
  done
  for n in "${candidates[@]}"; do
    week=$(date -u -d "${n:10:8}" +%G-W%V 2>/dev/null) || continue
    month=${n:10:6}
    if [ "$kept_daily" -lt "$keep" ]; then keep_names[$n]=1; kept_daily=$((kept_daily + 1)); fi
    if [ -z "${weeks[$week]:-}" ] && [ "${#weeks[@]}" -lt "${keep_weekly:-0}" ]; then
      weeks[$week]=1; keep_names[$n]=1
    fi
    if [ -z "${months[$month]:-}" ] && [ "${#months[@]}" -lt "${keep_monthly:-0}" ]; then
      months[$month]=1; keep_names[$n]=1
    fi
  done
  keep_names[$name]=1
  for n in "${candidates[@]}"; do
    [ -n "${keep_names[$n]:-}" ] && continue
    log "Removing old backup $n"
    for i in "" .sha256 .sig .meta .meta.sig; do rm -f -- "$out/$n$i"; done
  done
}
now=$(date -u +%s)
# This server's own line, made fresh from its public key (an older allowed_signers file beside
# the key may not list the .meta namespace).
# The public half is derived from the private key itself, not read from the .pub beside it,
# which anyone able to write that folder could have replaced.
own_signers="$work/own.allowed_signers"
ssh-keygen -y -f "$signing_key" > "$work/own.pub" 2>/dev/null \
  || die 1 "could not read the public half of the signing key ($signing_key)"
allowed_signers_line "$work/own.pub" > "$own_signers"
prune

printf '%s\n' "$final"
