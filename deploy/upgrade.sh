#!/usr/bin/env bash
# Upgrade Nightjar Budget: back up, get the new version, rebuild, start, and wait until it is
# healthy.
#
#   deploy/upgrade.sh --backup-dir /mnt/backups/budgetowl
#   deploy/upgrade.sh --backup-dir DIR --ref v0.2.0      # a specific tag, branch or commit
#   deploy/upgrade.sh --backup-dir DIR --no-pull         # you already updated the code yourself
#   deploy/upgrade.sh --backup-dir DIR --age-recipient age1...   # encrypt the pre-upgrade backup
#
# Options:
#   --backup-dir DIR        where the pre-upgrade backup goes. Required (or BACKUP_DIR in
#                           /etc/budgetowl/backup.env): there is no upgrade without one. It is
#                           encrypted and signed exactly like the nightly backups.
#   --ref REF               check out REF (fetched from origin) instead of pulling this branch.
#   --no-pull               do not touch the code; rebuild and restart what is checked out.
#   --no-build              do not build; use the images already on this machine (you built or
#                           loaded them yourself).
#   --age-recipient KEY     passed to deploy/backup.sh,
#   --gpg-recipient KEY     ...as is this.
#   --min-free-gb N         free space needed, in GB, checked before the backup (default 5): on the
#                           disk Docker keeps its images and the database on, and on the backup
#                           folder's. If Docker's disk is short, its build cache is cleared first;
#                           if that is not enough, it stops before the backup, having changed
#                           nothing else. 0 skips the check.
#   --no-prune              after a healthy upgrade, leave Docker's build cache and this install's
#                           old (dangling) images alone. Without it they are removed then, and only
#                           then, so the disk does not fill a little more with every upgrade.
#   -h, --help              this text.
#
# It never rolls back by itself: whether to go back is a decision about your data, so it prints
# the exact commands instead. Migrations cannot be undone, so going back always means the
# previous code AND the pre-upgrade backup, together.

# shellcheck disable=SC2016
set -euo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"
cd "$HERE/.."
# shellcheck source=deploy/lib.sh
. "$HERE/lib.sh"
# The nightly backup's settings (folder, encryption, signing key) apply to the pre-upgrade one.
load_backup_env

backup_dir="${BACKUP_DIR:-}"
ref=""
pull=1
build=1
prune=1
min_free_gb=5
backup_args=()

while [ $# -gt 0 ]; do
  case "$1" in
    --backup-dir) backup_dir="${2:?--backup-dir needs a directory}"; shift 2 ;;
    --ref) ref="${2:?--ref needs a tag, branch or commit}"; shift 2 ;;
    --no-pull) pull=0; shift ;;
    --no-build) build=0; shift ;;
    --no-prune) prune=0; shift ;;
    --min-free-gb) min_free_gb="${2:?--min-free-gb needs a number of GB}"; shift 2
      [[ "$min_free_gb" =~ ^[0-9]{1,4}$ ]] || die 2 "--min-free-gb must be a whole number of GB, such as 5"
      min_free_gb=$((10#$min_free_gb)) ;;
    --age-recipient|--gpg-recipient) backup_args+=("$1" "${2:?$1 needs a key}"); shift 2 ;;
    -h|--help) print_help "$0"; exit 0 ;;
    *) die 2 "unknown option: $1 (see --help)" ;;
  esac
done
[ -n "$backup_dir" ] || die 2 "say where the pre-upgrade backup goes: --backup-dir DIR"
# A ref reaches git as an argument; hold it to the shape of a branch, tag or commit so it can
# never be read as an option.
if [ -n "$ref" ] && { ! [[ "$ref" =~ ^[A-Za-z0-9][A-Za-z0-9._/-]*$ ]] || [[ "$ref" == *..* ]]; }; then
  die 2 "--ref must be a branch, tag or commit name"
fi

require_docker
if [ "$pull" -eq 1 ]; then
  git rev-parse --git-dir >/dev/null 2>&1 \
    || die 1 "this folder is not a git checkout. Update the code yourself and use --no-pull."
  # Your .env is ignored by git; anything else changed here would be overwritten or merged into.
  [ -z "$(git status --porcelain --untracked-files=no)" ] \
    || die 1 "files in this checkout have been changed locally (git status). Commit or undo them first."
fi
# The new version refuses to start with BCRYPT_STRENGTH below 12: say so before anything changes.
check_bcrypt_strength
old_rev=$(git rev-parse --short HEAD 2>/dev/null || echo unknown)
old_schema=""

# 0. Room to work. A disk that fills during an upgrade stops Postgres and leaves the app down, so
#    this comes before the backup, which writes to disk. It may clear Docker's build cache, and
#    nothing else; see check_disk_space in lib.sh.
check_disk_space "$min_free_gb" "$backup_dir"

# 1. The backup. If it fails, nothing else happens.
ensure_db_up
old_schema=$(schema_version "")
log "Backing up before the upgrade..."
backup=$("$HERE/backup.sh" --out "$backup_dir" --label pre-upgrade "${backup_args[@]}" | tail -1) \
  || die 1 "the backup failed, so nothing was upgraded"

rollback_help() {
  log ""
  log "To go back to the version you had (commit $old_rev, schema ${old_schema:-none}):"
  log "  git checkout $old_rev"
  log "  docker compose build"
  case "$backup" in
    *.age) log "  deploy/restore.sh --replace $backup --age-identity <your age private key>" ;;
    *) log "  deploy/restore.sh --replace $backup" ;;
  esac
  log "Restoring the backup is not optional: the new version may have changed the database in ways"
  log "the old one does not understand, and migrations cannot be run backwards."
}

# 2. The new code.
if [ "$pull" -eq 1 ]; then
  if [ -n "$ref" ]; then
    git fetch --tags origin
    if git rev-parse --verify --quiet --end-of-options "refs/remotes/origin/$ref" >/dev/null; then
      target="origin/$ref"
    else
      target=$(git rev-parse --verify --quiet --end-of-options "$ref^{commit}") \
        || die 1 "no branch, tag or commit called '$ref' in origin"
    fi
    git -c advice.detachedHead=false checkout --detach --end-of-options "$target"
  else
    git pull --ff-only
  fi
fi
new_rev=$(git rev-parse --short HEAD 2>/dev/null || echo unknown)
log "Code: $old_rev -> $new_rev"

# The bank connections key: nothing to do. The server makes and keeps its own (ADR-0077), and a
# BUDGETOWL_CONNECTIONS_KEY already in .env is left exactly as it is and still wins. Nothing is
# added to .env any more: a key added there now would replace the one the server made, and every
# connection sealed under that one would stop until it was removed again.

# Again with the new code's compose file. The version you had is still the one running.
check_bcrypt_strength "the new code is checked out, but the version you had is still running; fix it, then run this again with --no-pull"

# 3. Images. Nightjar's images are built here from the checkout; they are not published to a
#    registry yet. --pull fetches patched base images (postgres, nginx, the JRE) as it goes.
if [ "$build" -eq 1 ]; then
  # The version the app will report: VERSION, plus the commit when this is not a tagged release.
  BUDGET_OWL_BUILD_VERSION=$(build_version)
  export BUDGET_OWL_BUILD_VERSION
  log "Building ${BUDGET_OWL_BUILD_VERSION:-this checkout}..."
  dc build --pull >&2 || { log "The build failed. Nothing is running the new version."; rollback_help; exit 1; }
fi
dc pull "$DB_SERVICE" >&2 || log "warning: could not pull a newer database image; keeping the one you have"

# 4. Start. Flyway applies any new migrations as the api starts; it is healthy only after they
#    have all succeeded.
dc up -d >&2
log "Waiting for the app to become healthy (migrations run now)..."
if wait_healthy "$API_SERVICE" 300; then
  log "Upgraded: $old_rev (schema ${old_schema:-none}) -> $new_rev (schema $(schema_version ""))."
  # What changed for the person running it: the CHANGELOG sections newer than the version they
  # had. Nothing when the code, or its CHANGELOG, did not change.
  if [ "$old_rev" != unknown ] && [ "$old_rev" != "$new_rev" ] && [ -f CHANGELOG.md ] \
     && ! git diff --quiet "$old_rev" HEAD -- CHANGELOG.md 2>/dev/null; then
    old_version=$(git show "$old_rev:VERSION" 2>/dev/null | tr -cd '0-9A-Za-z.-' || true)
    notes=$(release_notes "$old_version" < CHANGELOG.md)
    if [ -n "$notes" ]; then
      log ""
      log "What changed since ${old_version:-the version you had} (from CHANGELOG.md):"
      log "$notes"
      log ""
    fi
  fi
  log "Pre-upgrade backup: $backup"
  rollback_help
  # Only now, with the new version healthy (never after a failed build or health check), and only
  # after the backup's path and the way back are on screen, so nothing here can hide them. Ctrl-C
  # is ignored from here on, and the clean-up runs in a child under a time limit, so neither a
  # hung Docker nor an interrupt can turn this upgrade into a failed one (clean_up_in_child).
  if [ "$prune" -eq 1 ]; then
    trap '' INT
    log ""
    clean_up_in_child || true
  else
    log "Left Docker's build cache and old images alone (--no-prune)."
  fi
  exit 0
else
  log "The app did not become healthy. Its log: docker compose logs $API_SERVICE"
  log "A migration that fails rolls back on its own, but migrations before it in the same upgrade"
  log "stay applied, so the database may now be between versions."
  rollback_help
  exit 1
fi
