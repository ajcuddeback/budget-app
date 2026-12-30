# shellcheck shell=bash disable=SC2016
# Shared by deploy/backup.sh, deploy/restore.sh and deploy/upgrade.sh. Sourced, never run.
#
# THE ONE RULE THIS FILE EXISTS TO KEEP: no database credential ever appears on this host's
# command line, in a process listing, or in shell history. Every database command runs INSIDE the
# `db` container through `docker compose exec`, over the container's local socket, as the role the
# container's own POSTGRES_USER names. The official postgres image trusts local-socket connections,
# so no password is involved at all, and the scripts that use this never read one.
#
# Script bodies passed to the container are single-quoted on this side, so "$POSTGRES_USER" and
# friends are expanded by the container's shell from the container's environment, never by ours.

DB_SERVICE="${DB_SERVICE:-db}"
API_SERVICE="${API_SERVICE:-api}"
WEB_SERVICE="${WEB_SERVICE:-web}"

log() { printf '%s\n' "$*" >&2; }
die() { # die <exit-code> <message...>
  local code="$1"; shift
  printf 'error: %s\n' "$*" >&2
  exit "$code"
}

dc() { docker compose "$@"; }

require_docker() {
  command -v docker >/dev/null 2>&1 || die 1 "docker is not installed or not on PATH"
  docker compose version >/dev/null 2>&1 \
    || die 1 "the Docker Compose plugin is missing ('docker compose version' failed)"
  [ -f docker-compose.yml ] || die 1 "no docker-compose.yml in $(pwd)"
}

service_running() { dc ps --status running --services 2>/dev/null | grep -qx "$1"; }

# db_sh <script> [args...] — run a POSIX sh script in the db container; args arrive as $1...
db_sh() {
  local script="$1"; shift
  dc exec -T "$DB_SERVICE" sh -c "$script" sh "$@"
}

# db_psql <database-or-empty> [psql args...] — psql as the owning role. Empty means POSTGRES_DB.
db_psql() {
  local db="$1"; shift
  dc exec -T -e BO_DB="$db" -e PGOPTIONS='-c client_min_messages=warning' "$DB_SERVICE" \
    sh -c 'exec psql -X -q -w -v ON_ERROR_STOP=1 -U "$POSTGRES_USER" -d "${BO_DB:-$POSTGRES_DB}" "$@"' \
    sh "$@"
}

# db_admin_sql — SQL on stdin, run in the maintenance database `postgres`, with this install's
# database name available as :'target' (from the container's own POSTGRES_DB).
db_admin_sql() {
  dc exec -T -e PGOPTIONS='-c client_min_messages=warning' "$DB_SERVICE" \
    sh -c 'exec psql -X -q -w -At -v ON_ERROR_STOP=1 -U "$POSTGRES_USER" -d postgres --set=target="$POSTGRES_DB"'
}

# ---------------------------------------------------------------- settings shared with the timer
# /etc/budgetowl/backup.env is what budgetowl-backup.service reads. backup.sh, restore.sh and
# upgrade.sh read it too, so a backup taken by hand or before an upgrade is encrypted and signed
# exactly like the nightly one. It is PARSED, never sourced: only these keys, only KEY=value.
# Anything already in the environment wins, EVEN WHEN EMPTY: `BACKUP_AGE_RECIPIENT= backup.sh`
# really does mean "no recipient", rather than quietly taking the file's.
#
# It decides where backups go, which key encrypts them and which signs them, so it is a trust
# anchor: it must belong to root or to you, and nobody else may be able to change it.
BACKUP_ENV_FILE="${BACKUP_ENV_FILE:-/etc/budgetowl/backup.env}"
load_backup_env() {
  local key value
  [ -e "$BACKUP_ENV_FILE" ] || return 0
  check_trust_file "$BACKUP_ENV_FILE" "the backup settings file" 1
  for key in BACKUP_DIR BACKUP_KEEP BACKUP_KEEP_WEEKLY BACKUP_KEEP_MONTHLY \
             BACKUP_AGE_RECIPIENT BACKUP_GPG_RECIPIENT BACKUP_SIGNING_KEY; do
    [ -z "${!key+set}" ] || continue
    value=$(sed -n "s/^${key}=//p" "$BACKUP_ENV_FILE" | tail -1)
    value="${value%\"}"; value="${value#\"}"
    [ -z "$value" ] || printf -v "$key" '%s' "$value"
  done
}

# ---------------------------------------------------------------- who may own what
# owned_by_us_or_root <path> — root, or the account running this.
owned_by_us_or_root() {
  local owner
  owner=$(stat -L -c %u -- "$1")
  [ "$owner" = 0 ] || [ "$owner" = "$(id -u)" ]
}

# whose <path> — who owns it, said so that the fix is obvious. Run as root (or under sudo), the
# usual mistake is the user, not the file: the operator's own files are "another user's" to root.
# operator_name — the account this install is run as: BUDGETOWL_OPERATOR, else the VM's
# BUDGETOWL_USER (/etc/budgetowl/bootstrap.conf, parsed), else whoever owns the signing key.
operator_name() {
  local n="${BUDGETOWL_OPERATOR:-}" key
  if [ -z "$n" ] && [ -r /etc/budgetowl/bootstrap.conf ]; then
    n=$(sed -n 's/^BUDGETOWL_USER=//p' /etc/budgetowl/bootstrap.conf | tail -1)
  fi
  if [ -z "$n" ]; then
    key=$(signing_key_path)
    [ ! -e "$key" ] || n=$(stat -L -c %U -- "$key" 2>/dev/null || true)
  fi
  printf '%s' "$n"
}

whose() {
  local name uid op
  name=$(stat -L -c %U -- "$1" 2>/dev/null || echo '?')
  uid=$(stat -L -c %u -- "$1" 2>/dev/null || echo '?')
  op=$(operator_name)
  if { [ "$(id -u)" = 0 ] || [ -n "${SUDO_USER:-}" ]; } && [ -n "$op" ] && [ "$name" = "$op" ]; then
    # Only then is "you are the wrong user" the likely mistake, and the fix safe to suggest.
    printf 'It belongs to %s. Run this as the operator (%s), not root: sudo -u %s %s' \
      "$name" "$name" "$name" "${0##*/}"
  elif [ -n "$op" ] && [ "$name" != "$op" ]; then
    printf 'It belongs to %s (uid %s), which is neither root nor this install'"'"'s operator (%s).' \
      "$name" "$uid" "$op"
  else
    printf 'It belongs to another user, %s (uid %s), not to you.' "$name" "$uid"
  fi
}

# Filesystems whose owners and modes are whatever the far end says they are. BUDGETOWL_EXTRA_NETWORK_FS
# can ADD types (space separated, as `stat -f -c %T` prints them); nothing can remove one.
# on_network_fs <path> [strict] — prints the type and succeeds if it is one of them. With
# "strict" (trust files), a type stat cannot name ("UNKNOWN (0x…)") counts as one too: a trust
# anchor has to be somewhere we know owners mean something.
on_network_fs() {
  local t extra
  t=$(stat -f -c %T -- "$1" 2>/dev/null || echo unknown)
  case "$t" in nfs*|cifs|smb*|fuse*|9p|ceph|glusterfs|afs|lustre|ocfs2|gfs2|gfs2meta)
    printf '%s' "$t"; return 0 ;; esac
  if [ "${2:-}" = strict ]; then
    case "$t" in UNKNOWN*|unknown) printf '%s' "$t"; return 0 ;; esac
  fi
  for extra in ${BUDGETOWL_EXTRA_NETWORK_FS:-}; do
    [ "$t" = "$extra" ] && { printf '%s' "$t"; return 0; }
  done
  return 1
}

# check_parents <path> <what> <exit-code> — as sshd's StrictModes does: every folder above must be
# root's or yours, and writable by nobody else unless it is root's and sticky (/tmp). Whoever can
# rename entries in a parent can put their own file or folder in the place of yours.
check_parents() {
  local path="$1" what="$2" code="${3:-1}" up
  up=$(dirname "$path")
  while :; do
    owned_by_us_or_root "$up" || die "$code" "$up, which holds $what ($path), is not root's or yours.
       $(whose "$up") Its owner could move $what aside and put their own in its place."
    if writable_by_others "$up" && ! root_sticky "$up"; then
      die "$code" "$up, which holds $what ($path), is writable by other users (mode $(stat -c %a -- "$up")).
       They could move it aside and put their own in its place. Fix it: chmod go-w $up"
    fi
    [ "$up" = / ] && break
    up=$(dirname "$up")
  done
}

# check_trust_file <file> <what> <exit-code> — a file that decides what is trusted (backup.env,
# an allowed_signers file) must be root's or yours, writable by nobody else, in folders nobody
# else can rearrange, and on a local disk: on NFS and the like a file's owner is whatever its
# writer claimed, so an owner check there proves nothing. Otherwise whoever can write it chooses
# which signatures a restore accepts.
check_trust_file() {
  local f="$1" what="$2" code="${3:-1}" t real
  [ -r "$f" ] || die "$code" "cannot read $what ($f)"
  # The whole path resolved, symlinks included, so a symlinked file is judged by where it
  # really is, and so are the folders above it.
  real=$(readlink -f -- "$f") || die "$code" "cannot resolve $what ($f)"
  if t=$(on_network_fs "$real" strict); then
    die "$code" "$what ($f) is on a network filesystem ($t), where who owns a file is whatever the
       machine that wrote it said. It decides what is trusted, so keep it on this machine's own
       disk (your home folder, or /etc/budgetowl)."
  fi
  owned_by_us_or_root "$real" || die "$code" "$what ($f) is not root's or yours. $(whose "$real")
       It decides what is trusted, so it must be root's or yours."
  if [ -n "$(find -L "$real" -maxdepth 0 -perm /022 2>/dev/null)" ]; then
    die "$code" "$what ($f) can be changed by other users (mode $(stat -L -c %a -- "$real")).
       It decides what is trusted. Fix it: chmod go-w $f"
  fi
  check_parents "$real" "$what" "$code"
}

# name_epoch <backup name> — the UTC time in a backup's name, as seconds; nothing if the name
# does not hold a real one. Never fails: a hostile name must not stop a nightly job.
name_epoch() {
  local n="${1##*/}" t
  [[ "$n" =~ ^budgetowl-([0-9]{4})([0-9]{2})([0-9]{2})T([0-9]{2})([0-9]{2})([0-9]{2})Z- ]] || return 0
  t="${BASH_REMATCH[1]}-${BASH_REMATCH[2]}-${BASH_REMATCH[3]}T${BASH_REMATCH[4]}:${BASH_REMATCH[5]}:${BASH_REMATCH[6]}Z"
  date -u -d "$t" +%s 2>/dev/null || true
}

# ---------------------------------------------------------------- folders and private keys
writable_by_others() { [ -n "$(find "$1" -maxdepth 0 -perm /022 2>/dev/null)" ]; }
root_sticky() {
  [ -n "$(find "$1" -maxdepth 0 -perm -1000 2>/dev/null)" ] && [ "$(stat -c %u -- "$1")" = 0 ]
}

# check_backup_folder <dir> — <dir> must already be absolute and physical (pwd -P).
# Anyone who can write to the folder, or to any folder above it, can replace a backup or its
# checksum, or swap the whole folder for one of their own. /tmp-style folders (root's, sticky)
# are the one safe exception above it: nobody can rename another user's entry in them.
check_backup_folder() {
  local dir="$1" up fstype
  if writable_by_others "$dir"; then
    die 1 "$dir is writable by other users (mode $(stat -c %a -- "$dir")). Fix it: chmod 700 $dir"
  fi
  owned_by_us_or_root "$dir" || die 1 "$dir is not root's or yours. $(whose "$dir")
       Whoever owns it can change its permissions back at any time."
  check_parents "$dir" "the backup folder" 1
  if fstype=$(on_network_fs "$dir"); then
    log "warning: $dir is on a network filesystem ($fstype). Its permissions are enforced by the"
    log "         server, if at all: limit the share to this machine's address, and encrypt."
  fi
}

# refuse_private_keys <dir> — the key that undoes encryption, or the key that signs, must never
# sit beside the backups. Every small file is read, whatever it is called; only the dumps
# themselves (large, binary) are skipped.
refuse_private_keys() {
  local leaked
  leaked=$(find "$1" -maxdepth 1 -type f -size -64k \
      ! -name '*.dump' ! -name '*.dump.age' ! -name '*.dump.gpg' \
      -exec grep -l -s -e 'AGE-SECRET-KEY-' -e 'BEGIN PGP PRIVATE KEY BLOCK' \
                       -e 'BEGIN OPENSSH PRIVATE KEY' {} + 2>/dev/null || true)
  [ -z "$leaked" ] || die 1 "a PRIVATE key is in the backup folder:
$(printf '         %s\n' "$leaked")
       Move it somewhere else. With the age key beside them, anyone who can read the backups
       can read the household's whole history; with the signing key, anyone can forge one."
}

# ---------------------------------------------------------------- signing (ssh-keygen -Y)
# Every backup is signed by a key only this server holds. A restore runs the backup's contents
# as the database SUPERUSER, so "who made this file" matters as much as "is it intact": a
# checksum beside the file proves only the second, and an age file proves neither — anyone can
# encrypt to a public key. The operator keeps the public half (one allowed_signers line) in
# their password manager, next to the age key.
SIGNING_NAMESPACE=budgetowl-backup
SIGNING_PRINCIPAL=budgetowl-backup
# A .meta is signed in a namespace of its own, so a .meta and its .sig can never pass for a dump
# and its .sig: renamed, they fail verification as a backup.
META_NAMESPACE=budgetowl-backup-meta

signing_key_path() {
  if [ -n "${BACKUP_SIGNING_KEY:-}" ]; then printf '%s\n' "$BACKUP_SIGNING_KEY"
  elif [ -e /etc/budgetowl/backup-signing-key ]; then printf '%s\n' /etc/budgetowl/backup-signing-key
  else printf '%s\n' "${XDG_CONFIG_HOME:-$HOME/.config}/budgetowl/backup-signing-key"
  fi
}

require_ssh_keygen() {
  command -v ssh-keygen >/dev/null 2>&1 \
    || die 1 "ssh-keygen is needed to sign and check backups (Debian/Ubuntu: apt install openssh-client)"
}

# check_private_file <file> — ours, and readable by nobody else.
check_private_file() {
  local f="$1" mode
  [ "$(stat -L -c %u -- "$f")" = "$(id -u)" ] || die 1 "$f must be yours. $(whose "$f")"
  mode=$(stat -L -c %a -- "$f")
  case "$mode" in 600|400) ;; *) die 1 "$f is mode $mode; it must be readable by you only: chmod 600 $f" ;; esac
}

# allowed_signers_line <public key file>
allowed_signers_line() {
  printf '%s namespaces="%s,%s" %s\n' "$SIGNING_PRINCIPAL" "$SIGNING_NAMESPACE" "$META_NAMESPACE" \
    "$(cut -d' ' -f1,2 -- "$1")"
}

# ensure_signing_key — the key's path; made on first use (mode 0600, no passphrase, so the nightly
# timer can use it unattended).
ensure_signing_key() {
  local key
  key=$(signing_key_path)
  require_ssh_keygen
  if [ ! -e "$key" ]; then
    ( umask 077 && mkdir -p -- "$(dirname "$key")" )
    ssh-keygen -q -t ed25519 -N '' -C "budgetowl-backup@$(hostname)" -f "$key" </dev/null >/dev/null
    chmod 600 -- "$key"
    allowed_signers_line "$key.pub" > "$key.allowed_signers"
    chmod 644 -- "$key.pub" "$key.allowed_signers"
    log "Made this server's backup-signing key: $key"
    log "Keep this line in your password manager, next to your age key. A restore on a new"
    log "server needs it (restore.sh --signers):"
    log "  $(cat -- "$key.allowed_signers")"
  fi
  check_private_file "$key"
  printf '%s\n' "$key"
}

# verify_signature <file> <allowed-signers file> [namespace] — 0 only for a good signature by a
# listed key, in that namespace (a backup's, unless told otherwise).
verify_signature() {
  ssh-keygen -Y verify -f "$2" -I "$SIGNING_PRINCIPAL" -n "${3:-$SIGNING_NAMESPACE}" -s "$1.sig" \
    < "$1" >/dev/null 2>&1
}

# wait_healthy <service> [timeout-seconds] — 0 once the container reports healthy.
wait_healthy() {
  local svc="$1" timeout="${2:-240}" waited=0 id status
  while :; do
    id=$(dc ps -q "$svc" 2>/dev/null || true)
    if [ -n "$id" ]; then
      status=$(docker inspect -f '{{if .State.Health}}{{.State.Health.Status}}{{else}}{{.State.Status}}{{end}}' \
        "$id" 2>/dev/null || echo unknown)
      [ "$status" = healthy ] && return 0
    fi
    [ "$waited" -ge "$timeout" ] && return 1
    sleep 3
    waited=$((waited + 3))
  done
}

ensure_db_up() {
  if ! service_running "$DB_SERVICE"; then
    log "Starting the '$DB_SERVICE' service..."
    dc up -d "$DB_SERVICE" >&2
  fi
  wait_healthy "$DB_SERVICE" 120 || die 1 "the '$DB_SERVICE' service did not become healthy"
}

# schema_version <database-or-empty> — the last successful Flyway version, or nothing.
schema_version() {
  local present
  present=$(db_psql "$1" -At -c "SELECT to_regclass('public.flyway_schema_history') IS NOT NULL")
  [ "$present" = t ] || return 0
  db_psql "$1" -At -c "SELECT coalesce(max(version::int)::text, '') FROM flyway_schema_history
                        WHERE success AND version ~ '^[0-9]+\$'"
}

# image_schema_version — the highest migration shipped in the api image, without starting it.
# Empty if it cannot be read, including when the image is not on this machine: nothing is pulled
# or built to find out. (No `run --pull never`: Debian 13's Compose 2.26 does not accept it, and
# a caller that treated the resulting empty answer as "fine" is how this check once failed open.)
image_schema_version() {
  local image
  image=$(dc config --images 2>/dev/null | grep -m1 'budget-owl-api' || true)
  if [ -n "$image" ] && ! docker image inspect "$image" >/dev/null 2>&1; then
    return 0
  fi
  dc run --rm --no-deps -T --entrypoint sh "$API_SERVICE" -c 'unzip -l app.jar' 2>/dev/null \
    | grep -o 'db/migration/V[0-9]*__' | sed 's#db/migration/V##; s#__##' | sort -n | tail -1 \
    || true
}

# app_version — a filename-safe name for the code that is running: BUDGET_OWL_VERSION's tag on
# the api image if it is not `latest`, else the git commit of this checkout.
app_version() {
  local v
  v=$(dc config --images 2>/dev/null | grep -m1 'budget-owl-api' | sed 's/.*://' || true)
  if [ -z "$v" ] || [ "$v" = latest ]; then
    v=$(git describe --tags --always --dirty 2>/dev/null || true)
  fi
  printf '%s' "${v:-unknown}" | tr -c 'A-Za-z0-9._' '_'
}

# build_version — what a build of this checkout reports: VERSION exactly at its tag v<VERSION>,
# else VERSION+<short commit>, and VERSION alone with no git. Empty with no VERSION file.
build_version() {
  local v head
  v=$(tr -cd '0-9A-Za-z.-' 2>/dev/null < VERSION || true)
  [ -n "$v" ] || return 0
  head=$(git rev-parse --verify --quiet HEAD 2>/dev/null || true)
  if [ -n "$head" ] \
     && [ "$(git rev-parse --verify --quiet "refs/tags/v$v^{commit}" 2>/dev/null || true)" != "$head" ]; then
    v="$v+$(git rev-parse --short HEAD)"
  fi
  printf '%s' "$v"
}

# release_notes <old-version> — the sections of CHANGELOG.md (on stdin) above the one for
# <old-version>, empty ones left out. All of them when <old-version> is empty.
release_notes() {
  awk -v old="## [$1]" '
    /^## / { if (old != "## []" && index($0, old) == 1) exit
             section = 1; head = $0; gap = 0; next }
    !section { next }
    !NF { gap = 1; next }
    { if (head != "") { print ""; print head; head = ""; gap = 1 }
      if (gap) print ""
      gap = 0; print }
  '
}

# bcrypt_strength_too_low — reads `docker compose config --format json` on stdin and prints the
# BCRYPT_STRENGTH the api would be given when it is below 12 (or is not a number). From 0.8.0 the
# api refuses to start with one (docs/architecture/security-model.md), so an upgrade must stop
# before anything is rebuilt rather than leave a stack that never becomes healthy. The shipped
# docker-compose.yml does not pass BCRYPT_STRENGTH at all; only an override file or an edited
# compose file can, and `docker compose config` shows the result of all of them together.
bcrypt_strength_too_low() {
  local found value
  found=$(LC_ALL=C grep -oE '"BCRYPT_STRENGTH"[[:space:]]*:[[:space:]]*("[^"]*"|[0-9]+|null)' \
    | head -1) || true
  [ -n "$found" ] || return 0
  value=$(printf '%s' "$found" | sed -E 's/^"BCRYPT_STRENGTH"[[:space:]]*:[[:space:]]*//; s/^"(.*)"$/\1/')
  # null: listed with no value, so absent in the container and the default of 12 applies.
  [ "$value" != null ] || return 0
  if ! [[ "$value" =~ ^[0-9]{1,9}$ ]] || [ $((10#$value)) -lt 12 ]; then
    printf '%s\n' "${value:-(empty)}"
  fi
}

# check_bcrypt_strength <how things stand> — stop when the api would be given BCRYPT_STRENGTH
# below 12, before anything is rebuilt or restarted. A warning only when compose cannot show its
# settings: `docker compose up` would then fail on its own, saying why.
check_bcrypt_strength() {
  local state="${1:-nothing was changed}" config low
  if ! config=$(dc config --format json 2>/dev/null); then
    log "warning: could not read the Compose settings to check BCRYPT_STRENGTH"
    return 0
  fi
  low=$(printf '%s' "$config" | bcrypt_strength_too_low)
  [ -z "$low" ] && return 0
  log "BCRYPT_STRENGTH is set to '$low' for the api. Nightjar Budget now refuses to start with it below"
  log "12, because a lower value weakens how every new password is stored."
  log "Remove the BCRYPT_STRENGTH line from wherever you set it (docker-compose.override.yml, or"
  log "your own edit to docker-compose.yml), or set it to 12 or more, then run this again."
  die 1 "BCRYPT_STRENGTH is below 12; $state"
}

# ---------------------------------------------------------------- disk space (upgrade.sh)
# Every `docker compose build --pull` adds to Docker's build cache, and on the classic image store
# leaves the images it replaced behind as dangling (<none>) images. Nothing else removes them. On
# real installs the build cache reached 16 GB and 21.6 GB, the disk filled, Postgres stopped, and
# an upgrade left the app down.
#
# What these may remove, and nothing else (docs/features/deployment.md, rules 26a and 28a):
#   - Docker's build cache (`docker builder prune`, never --all). It only makes the next build
#     faster; nothing runs from it;
#   - DANGLING images labelled with THIS install's Compose project. `docker image prune` without
#     -a removes only dangling images, and never one that a container, running or stopped, uses.
# Never `docker system prune`, never a volume (the database lives in one), never a container, never
# `image prune -a`. A rollback rebuilds the old commit (rollback_help in upgrade.sh), so it needs
# no old image.

# The build cache kept after a good upgrade: the most recently used, so the next build reuses
# what has not changed.
BUILD_CACHE_KEEP=2gb

# docker_root — the folder Docker keeps its images, build cache and volumes in, when it is on this
# machine and Docker says where. Empty otherwise (a daemon on another machine; a Docker that will
# not say).
docker_root() {
  local host root
  host="${DOCKER_HOST:-$(docker context inspect --format '{{.Endpoints.docker.Host}}' 2>/dev/null || true)}"
  case "$host" in ''|unix://*) ;; *) return 0 ;; esac
  root=$(docker info --format '{{.DockerRootDir}}' 2>/dev/null) || return 0
  [ -n "$root" ] && [ -d "$root" ] || return 0
  printf '%s' "$root"
}

# df_field <field> <path> — one of df's --output fields (avail, source, target) for the filesystem
# holding <path>. One field per line, so a device or mount point with spaces in it cannot shift a
# column. Empty if this df cannot say (--output is GNU's).
df_field() { { df -k --output="$1" -- "$2" 2>/dev/null || true; } | awk 'NR == 2 { sub(/^[ \t]+/, ""); sub(/[ \t]+$/, ""); print }'; }

# disk_free_kb <path> — KiB free to an ordinary user on the filesystem holding <path>: df's
# "avail", else `stat -f` (free blocks times block size). A negative "avail" (root's reserve in
# use) counts as 0. Empty if neither can say. disk_mount — its mount point, else <path> itself.
# disk_fs — which filesystem it is, to tell two apart: the device number and df's device, not the
# mount point, because dockerd mounts its own data folder onto itself and the same disk would show
# up twice. None of them fails: under set -e, a failed df must not stop an upgrade.
disk_free_kb() {
  local v
  v=$(df_field avail "$1")
  if [[ "$v" =~ ^-[0-9]+$ ]]; then printf '0'; return 0; fi
  if [[ "$v" =~ ^[0-9]+$ ]]; then printf '%s' "$v"; return 0; fi
  v=$(stat -f -c '%a %S' -- "$1" 2>/dev/null || true)
  [[ "$v" =~ ^[0-9]+\ [0-9]+$ ]] || return 0
  awk -v a="${v% *}" -v s="${v#* }" 'BEGIN { printf "%.0f", a * s / 1024 }'
}
disk_fs()    { printf '%s|%s' "$(stat -c %d -- "$1" 2>/dev/null || true)" "$(df_field source "$1")"; }
disk_mount() { local m; m=$(df_field target "$1"); printf '%s' "${m:-$1}"; }
kb_as_gb()     { awk -v kb="$1" 'BEGIN { printf "%.1f", kb / 1048576 }'; }

# existing_folder <path> — <path>, or the nearest folder above it that exists: where a folder that
# backup.sh has not made yet will be.
existing_folder() {
  local p="$1"
  while [ ! -e "$p" ] && [ "$p" != / ] && [ "$p" != . ]; do p=$(dirname -- "$p"); done
  printf '%s' "$p"
}

# reclaimed <prune output> — the size Docker says a prune freed. Docker 24–27 print "Total
# reclaimed space: 1.2GB"; the buildx-based `builder prune` from 28 prints "Total: 1.2GB".
reclaimed() { printf '%s\n' "$1" | sed -n 's/^Total\( reclaimed space\)\{0,1\}:[[:space:]]*//p' | tail -1; }

# prune_build_cache [keep] — clear Docker's build cache; with <keep> (such as 2gb), keep up to that
# much of the most recently used. Prints what Docker says it reclaimed; fails only if every form
# fails. The flag for <keep> changed: --max-used-space from Docker 28, --keep-storage before it.
# (From 28, --keep-storage is an alias of --reserved-space, which on its own keeps nothing.) A
# Docker refuses a flag it does not know before it prunes anything, so the next form is tried ONLY
# when Docker said the flag is unknown, and a plain prune last. Any other failure is reported and
# nothing more is tried: a Docker that failed for another reason is not asked to prune harder.
prune_build_cache() {
  local keep="${1:-}" out flag
  if [ -n "$keep" ]; then
    for flag in --max-used-space --keep-storage; do
      if out=$(docker builder prune --force "$flag" "$keep" 2>&1); then
        reclaimed "$out"
        return 0
      fi
      if ! grep -qiE 'unknown (flag|option)|flag provided but not defined' <<<"$out"; then
        log "warning: docker builder prune failed: $(head -1 <<<"$out")"
        return 1
      fi
    done
  fi
  if ! out=$(docker builder prune --force 2>&1); then
    log "warning: docker builder prune failed: $(head -1 <<<"$out")"
    return 1
  fi
  reclaimed "$out"
}

# compose_project — this install's Compose project name, as `docker compose` works it out (-p,
# COMPOSE_PROJECT_NAME, the file's `name:`, or the folder). Empty if it cannot be read, or is not
# a name Compose would accept.
compose_project() {
  local name
  name=$(dc config 2>/dev/null | awk '/^name: / { print $2; exit }' || true)
  [[ "$name" =~ ^[a-z0-9][a-z0-9_-]*$ ]] || return 0
  printf '%s' "$name"
}

# prune_project_images <project> — remove the DANGLING images labelled with that Compose project:
# the ones a rebuild replaced. Docker never removes an image a container uses, and without -a
# never a tagged one. Prints what Docker says it reclaimed.
prune_project_images() {
  local out
  [[ "$1" =~ ^[a-z0-9][a-z0-9_-]*$ ]] || return 1
  out=$(docker image prune --force --filter "label=com.docker.compose.project=$1" 2>/dev/null) || return 1
  reclaimed "$out"
}

# check_disk_space <min-gb> <backup-dir> — before the pre-upgrade backup. The disk Docker keeps
# its images, build cache and the database on, and the backup folder's disk, must each have
# <min-gb> free (one check when they are the same disk). When Docker's is short, the build cache
# is cleared and both are measured again. Stops (exit 1) only on a shortage it measured: a disk it
# cannot measure is a warning, never a stop. 0 turns the check off.
check_disk_space() {
  local need_gb="$1" bdir="$2" need_kb root="" dfree="" bpath bfree same=0 out cleared=0 project
  [ "$need_gb" -gt 0 ] || { log "warning: --min-free-gb 0: free disk space was not checked"; return 0; }
  need_kb=$((need_gb * 1048576))
  root=$(docker_root)
  [ -z "$root" ] || dfree=$(disk_free_kb "$root")
  if [ -z "$dfree" ]; then
    log "warning: could not see how much space is free where Docker keeps its data (rootless"
    log "         Docker, or a Docker on another machine?), so that was not checked"
  fi
  bpath=$(existing_folder "$bdir")
  bfree=$(disk_free_kb "$bpath")
  [ -n "$bfree" ] || log "warning: could not see how much space is free for the backup folder ($bdir)"
  if [ -n "$dfree" ] && [ -n "$bfree" ] && [ "$(disk_fs "$root")" = "$(disk_fs "$bpath")" ]; then
    same=1
  fi

  if [ -n "$dfree" ] && [ "$dfree" -lt "$need_kb" ]; then
    log "Only $(kb_as_gb "$dfree") GB is free on $(disk_mount "$root"), where Docker keeps its images and the"
    log "database; an upgrade needs $need_gb GB. Clearing Docker's build cache first (it only makes"
    log "builds faster)..."
    if out=$(prune_build_cache); then
      log "  build cache: reclaimed ${out:-0B}"
    else
      log "warning: could not clear Docker's build cache"
    fi
    cleared=1
    # It was short a moment ago: a disk that cannot be measured now is no proof it has room.
    local had_bfree="$bfree"
    dfree=$(disk_free_kb "$root")
    [ -z "$had_bfree" ] || bfree=$(disk_free_kb "$bpath")
    if [ -z "$dfree" ] || { [ -n "$had_bfree" ] && [ -z "$bfree" ]; }; then
      log "Docker's disk was short before its build cache was cleared, and free space cannot be"
      log "measured now. Nothing else was changed: no backup was taken, and nothing was fetched,"
      log "built or restarted. Check the space with df, then run this again."
      die 1 "could not measure free disk space again; nothing was upgraded"
    fi
  fi

  local docker_short=0 backup_short=0
  [ -n "$dfree" ] && [ "$dfree" -lt "$need_kb" ] && docker_short=1
  [ "$same" -eq 0 ] && [ -n "$bfree" ] && [ "$bfree" -lt "$need_kb" ] && backup_short=1
  [ "$docker_short" -eq 1 ] || [ "$backup_short" -eq 1 ] || return 0

  log ""
  log "There is not enough free disk space to upgrade safely."
  if [ "$docker_short" -eq 1 ]; then
    log "  $(disk_mount "$root"): $(kb_as_gb "$dfree") GB free, $need_gb GB needed. Docker keeps its images, its build"
    log "  cache and the database here$([ "$same" -eq 1 ] && printf ', and the pre-upgrade backup goes here too')."
  fi
  if [ "$backup_short" -eq 1 ]; then
    log "  $(disk_mount "$bpath"): $(kb_as_gb "$bfree") GB free, $need_gb GB needed. The pre-upgrade backup goes here ($bdir)."
  fi
  if [ "$cleared" -eq 1 ]; then
    log "Docker's build cache was cleared, and that was not enough. Nothing else was changed: no"
  else
    log "Nothing was changed: no"
  fi
  log "backup was taken, and nothing was fetched, built or restarted. The version you have is still running."
  log "To make room:"
  if [ "$docker_short" -eq 1 ]; then
    project=$(compose_project)
    log "  - docker system df    shows what Docker is using."
    log "  - docker image prune --filter label=com.docker.compose.project=${project:-<project>}"
    log "                        removes old Nightjar images that no container uses."
  fi
  log "  - move old backups, or other files you no longer need, off the disk that is short."
  log "  Never remove a Docker volume: the database is in one."
  log "Then run this again. If you are sure there is room, --min-free-gb N sets a lower limit."
  die 1 "not enough free disk space; nothing was upgraded"
}

# Where this file is, so a child shell can source it (clean_up_in_child).
LIB_SH="${BASH_SOURCE[0]}"
CLEANUP_TIMEOUT="${CLEANUP_TIMEOUT:-900}"

# clean_up_in_child — clean_up_after_upgrade in a child bash under `timeout`, in a process group of
# its own (timeout without --foreground makes one), so a hung Docker or a Ctrl-C at the terminal
# cannot reach it or turn a finished upgrade into a failed one. Without `timeout`, in this shell.
clean_up_in_child() {
  local code=0
  if ! command -v timeout >/dev/null 2>&1; then
    clean_up_after_upgrade
    return 0
  fi
  timeout "$CLEANUP_TIMEOUT" bash -c '. "$1" && clean_up_after_upgrade' bash "$LIB_SH" || code=$?
  if [ "$code" -eq 124 ]; then
    log "warning: the clean-up did not finish within $CLEANUP_TIMEOUT seconds and was stopped; the"
    log "         upgrade itself is fine"
  elif [ "$code" -ne 0 ]; then
    log "warning: the clean-up stopped early (exit $code); the upgrade itself is fine"
  fi
  return 0
}

# clean_up_after_upgrade — only after a healthy upgrade. Removes this project's dangling images,
# then the build cache beyond BUILD_CACHE_KEEP (in that order: cache an old image still holds
# cannot be freed until the image is gone), and says how much space that gave back. Never fails:
# a cleanup that does not work is a warning, and the upgrade has still succeeded.
clean_up_after_upgrade() {
  local root before="" after project out
  root=$(docker_root)
  [ -z "$root" ] || before=$(disk_free_kb "$root")
  log "Cleaning up what the build left behind..."
  project=$(compose_project)
  if [ -z "$project" ]; then
    log "warning: could not read this install's Compose project name, so no old images were removed"
  elif out=$(prune_project_images "$project"); then
    log "  old $project images: reclaimed ${out:-0B}"
  else
    log "warning: could not remove old $project images; the upgrade itself is fine"
  fi
  if out=$(prune_build_cache "$BUILD_CACHE_KEEP"); then
    log "  build cache: reclaimed ${out:-0B} (up to $BUILD_CACHE_KEEP of the newest is kept, for faster builds)"
  else
    log "warning: could not clear Docker's build cache; the upgrade itself is fine"
  fi
  if [ -n "$before" ] && after=$(disk_free_kb "$root") && [ -n "$after" ]; then
    log "  $(disk_mount "$root") has $(kb_as_gb "$after") GB free ($(kb_as_gb "$(( after > before ? after - before : 0 ))") GB more)."
  fi
  return 0
}

# print_help <script> — the comment block at the top of a script, up to its first code line.
print_help() { sed -n '2,/^[^#]/{/^#/!q;s/^# \{0,1\}//;p;}' "$1"; }
