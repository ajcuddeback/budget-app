#!/usr/bin/env bash
# Prove a backup restores, and that a restore refuses what it must. Brings the real Compose stack
# up from nothing, sets up a household through the API, backs it up, DESTROYS the database
# volume, restores onto a "new server" with its own signing key, and checks the data came back.
# Then the refusals: data present without --replace, a damaged checksum, a forged or re-signed
# backup, a backup newer than this version, a database left by an interrupted restore. Then
# rotation, encryption of safety backups, and test-restore.sh. A restore nobody has tested is a
# hope.
#
#   tools/deploy-check.sh                 # build the images if they are not there, then check
#   tools/deploy-check.sh --remove-images # remove this run's two app images when done
#   tools/deploy-check.sh --upgrade-only  # only upgrade.sh's disk guard and clean-up, against a
#                                         # stand-in docker: needs no Docker daemon, takes seconds
#
# It runs as its OWN Compose project (COMPOSE_PROJECT_NAME, default budgetowl-deploycheck) with
# its own env file of throwaway random passwords and its own signing keys, so it never reads your
# .env or /etc/budgetowl and never touches your real stack or its volume. It refuses any project
# name without "check" in it, because it deletes that project's volumes. Published on
# 127.0.0.1:${WEB_PORT:-8480}; test-restore.sh's copy on the next port up.
#
# Images: ghcr.io/ajcuddeback/budget-owl-{api,web}:${BUDGET_OWL_VERSION:-deploycheck}. If they
# are not present locally they are built with `docker compose build`.

# Commands passed to the db container are single-quoted on purpose; its shell expands them.
# shellcheck disable=SC2016
set -euo pipefail
cd "$(dirname "$0")/.."

remove_images=0
upgrade_only=0
while [ $# -gt 0 ]; do
  case "$1" in
    --remove-images) remove_images=1; shift ;;
    --upgrade-only) upgrade_only=1; shift ;;
    --keep-images) remove_images=0; shift ;;
    -h|--help) sed -n '2,/^[^#]/{/^#/!q;s/^# \{0,1\}//;p;}' "$0"; exit 0 ;;
    *) echo "unknown option: $1" >&2; exit 2 ;;
  esac
done

export COMPOSE_PROJECT_NAME="${COMPOSE_PROJECT_NAME:-budgetowl-deploycheck}"
case "$COMPOSE_PROJECT_NAME" in
  *check*) ;;
  *) echo "refusing: COMPOSE_PROJECT_NAME '$COMPOSE_PROJECT_NAME' has no 'check' in it, and this" \
          "deletes that project's volumes" >&2; exit 2 ;;
esac
port="${WEB_PORT:-8480}"
test_port=$((port + 1))
version="${BUDGET_OWL_VERSION:-deploycheck}"
base="http://127.0.0.1:$port"
[ "$upgrade_only" -eq 1 ] || for tool in age age-keygen ssh-keygen python3 curl openssl; do
  command -v "$tool" >/dev/null 2>&1 || { echo "deploy check needs $tool" >&2; exit 2; }
done

# Nothing from the caller's shell, .env or /etc/budgetowl leaks in: only what is written below.
unset DB_NAME DB_USER DB_PASSWORD DB_APP_USER DB_APP_PASSWORD BIND_ADDRESS WEB_PORT \
      BUDGET_OWL_VERSION BACKUP_DIR BACKUP_KEEP BACKUP_KEEP_WEEKLY BACKUP_KEEP_MONTHLY \
      BACKUP_AGE_RECIPIENT BACKUP_GPG_RECIPIENT BACKUP_SIGNING_KEY
work=$(mktemp -d)
chmod 700 "$work"
export BACKUP_ENV_FILE="$work/no-backup.env"   # does not exist: no settings file
# Everything the scripts make with mktemp (restore.sh's private copy) lands here, where it can be seen.
mkdir -m 700 "$work/tmp"; export TMPDIR="$work/tmp"
export XDG_STATE_HOME="$work/state"
# "Server 1" made the backups. Its key is made on first use, as on any non-VM install.
export BACKUP_SIGNING_KEY="$work/server1/backup-signing-key"
server1_signers="$work/server1/backup-signing-key.allowed_signers"
export COMPOSE_ENV_FILES="$work/check.env"
# Throwaway credentials, generated per run; nothing secret is in this file or the repository.
{
  printf 'DB_PASSWORD=%s\n' "$(openssl rand -hex 24)"
  printf 'DB_APP_USER=budgetowl_app\n'
  printf 'DB_APP_PASSWORD=%s\n' "$(openssl rand -hex 24)"
  printf 'WEB_PORT=%s\n' "$port"
  printf 'BUDGET_OWL_VERSION=%s\n' "$version"
} > "$COMPOSE_ENV_FILES"
chmod 600 "$COMPOSE_ENV_FILES"

# shellcheck disable=SC2329  # invoked by the EXIT trap
cleanup() {
  [ -z "${netfs:-}" ] || rm -rf -- "$netfs"
  if [ "$upgrade_only" -eq 0 ]; then
    docker compose down -v --remove-orphans >/dev/null 2>&1 || true
    # test-restore.sh's copy, whatever state it was left in: compose only needs a DB_PASSWORD to
    # read the file, not the right one.
    printf 'DB_PASSWORD=teardown-only\n' > "$work/teardown.env"
    COMPOSE_PROJECT_NAME=budgetowl-restore-test COMPOSE_ENV_FILES="$work/teardown.env" \
      docker compose down -v --remove-orphans >/dev/null 2>&1 || true
  fi
  if [ "$remove_images" -eq 1 ]; then
    docker rmi "ghcr.io/ajcuddeback/budget-owl-api:$version" \
               "ghcr.io/ajcuddeback/budget-owl-web:$version" >/dev/null 2>&1 || true
  fi
  # This checkout's own System health notes go back as they were: the check's backups wrote them.
  if [ -n "${status_kept+set}" ]; then
    for note in last-backup last-backup-failure; do
      if [ -f "$work/kept/$note" ]; then
        cp -p -- "$work/kept/$note" "deploy/status/$note" 2>/dev/null || true
      else
        rm -f -- "deploy/status/$note"
      fi
    done
  fi
  chmod -R u+w "$work" 2>/dev/null || true
  rm -rf -- "$work"
}
trap cleanup EXIT
mkdir -m 700 "$work/kept"
for note in last-backup last-backup-failure; do
  [ ! -f "deploy/status/$note" ] || cp -p -- "deploy/status/$note" "$work/kept/$note"
done
status_kept=yes

failed=0
ok()   { printf '  ok   %s\n' "$1"; }
bad()  { printf '  FAIL %s\n' "$1"; failed=1; }
check() { if [ "$2" = ok ]; then ok "$1"; else bad "$1"; fi; }
step() { printf '\n%s\n' "$1"; }
quiet() { "$@" >"$work/last.log" 2>&1 || { sed 's/^/       /' "$work/last.log" | tail -30; return 1; }; }
# expect <exit> <log> <command...> — run it, keep its output, and say whether it exited <exit>.
expect() {
  local want="$1" logf="$2" code; shift 2
  set +e; "$@" >"$logf" 2>&1; code=$?; set -e
  [ "$code" = "$want" ] && return 0
  { echo "       | exit $code, wanted $want: $*"; tail -12 "$logf" | sed 's/^/       | /'; } >&2
  return 1
}

wait_api() { # wait_api [base-url]
  local url="${1:-$base}"
  for _ in $(seq 1 100); do
    curl -fsS -o /dev/null "$url/api/setup/status" 2>/dev/null && return 0
    sleep 3
  done
  return 1
}
json() { python3 -c "import json,sys; d=json.load(sys.stdin); print($1)"; }
token() { # token [base-url]
  curl -fsS -H 'Content-Type: application/json' \
    -d '{"email":"owner@example.com","password":"deploy-check-not-a-real-password","deviceLabel":"deploy-check"}' \
    "${1:-$base}/api/auth/token" | json 'd["token"]'
}
account_names() { # account_names <token> [base-url]
  curl -fsS -H "Authorization: Bearer $1" "${2:-$base}/api/accounts" \
    | json '",".join(sorted(a["name"] + "=" + a["balance"] for a in d["content"]))'
}
add_account() { # add_account <token> <name> <balance>
  curl -fsS -o /dev/null -H "Authorization: Bearer $1" -H 'Content-Type: application/json' \
    -d "{\"name\":\"$2\",\"type\":\"CHECKING\",\"currency\":\"USD\",\"openingBalance\":\"$3\"}" \
    "$base/api/accounts"
}
db_query() { # db_query <<SQL — as the owning role, inside the db container
  docker compose exec -T db sh -c 'exec psql -X -At -w -v ON_ERROR_STOP=1 -U "$POSTGRES_USER" -d "$POSTGRES_DB"'
}
admin_query() { # admin_query <<SQL — in the maintenance database, with :'target'
  docker compose exec -T db sh -c 'exec psql -X -At -w -v ON_ERROR_STOP=1 -U "$POSTGRES_USER" -d postgres --set=target="$POSTGRES_DB"'
}
pool_role() { # the role(s) the api's connection pool is connected as right now
  db_query <<'SQL'
SELECT coalesce(string_agg(DISTINCT usename, ','), 'none') FROM pg_stat_activity
 WHERE datname = current_database() AND backend_type = 'client backend'
   AND pid <> pg_backend_pid();
SQL
}
in_toc() { # in_toc <dump> <table> — whether the dump holds that table's rows. The listing is read
  # whole before grep sees it: grep -q stopping early would fail the pipe under pipefail.
  local toc
  toc=$(docker compose exec -T db pg_restore --list < "$1")
  grep -q "TABLE DATA public $2 " <<<"$toc"
}
meta_get() { sed -n "s/^$2=//p" "$1"; }

step "An upgrade checks for disk space first, and cleans up only after it is healthy (stand-in docker)"
# upgrade.sh, run from a copy of deploy/ whose backup.sh is a stand-in, against a stand-in docker,
# df and sleep. Each records what it was asked to do in one events file, in order, so a check can
# say what ran, what did not, and what came first. Nothing here reaches a real Docker.
u="$work/upgrade"
mkdir -m 700 "$u" "$u/bin" "$u/co" "$u/co/deploy"
cp deploy/upgrade.sh deploy/lib.sh "$u/co/deploy/"
: > "$u/co/docker-compose.yml"
cat > "$u/co/deploy/backup.sh" <<'SH'
#!/bin/sh
echo BACKUP >> "$UPGRADE_STUB/events"
echo "$UPGRADE_STUB/backups/budgetowl-20261230T030000Z-check-schema42-pre-upgrade.dump"
SH
# Its world is files in $UPGRADE_STUB: free (KiB free, as df's "avail"), free-after-prune (what a
# build-cache prune leaves), backup-free (the backup folder on a disk of its own), dev-name and
# mnt-name (df's device and mount point), and switches: no-root, build-fails, unhealthy,
# prune-fails, docker-27 (no --max-used-space), no-name and bad-name (what `compose config` says
# the project is), gone-after-prune (df and stat -f stop answering once the cache is cleared),
# df-old (a df with no --output, so stat -f answers), prune-hangs and prune-slow.
cat > "$u/bin/docker" <<'SH'
#!/usr/bin/env bash
st="$UPGRADE_STUB"
printf 'docker %s\n' "$*" >> "$st/events"
on() { [ -e "$st/$1" ]; }
case "$*" in
  "compose version") ;;
  "context inspect"*) echo unix:///var/run/docker.sock ;;
  "info --format"*) on no-root && exit 1; echo "$st/docker-root" ;;
  "compose config --format json") echo '{}' ;;
  "compose config")
    if on no-name; then printf 'services: {}\n'
    elif on bad-name; then printf 'name: "x y"\nservices: {}\n'
    else printf 'name: budget-owl\nservices: {}\n'; fi ;;
  "compose ps --status running --services") echo db ;;
  "compose ps -q "*) echo "id-${!#}" ;;
  "inspect -f "*) if [ "${!#}" = id-api ] && on unhealthy; then echo starting; else echo healthy; fi ;;
  "compose exec "*) case "$*" in *to_regclass*) echo t ;; *) echo 42 ;; esac ;;
  "compose build"*) if on build-fails; then exit 1; fi ;;
  "compose pull"*|"compose up"*) ;;
  "builder prune"*)
    on prune-fails && { echo "Error response from daemon: no" >&2; exit 1; }
    case "$*" in *--max-used-space*) on docker-27 && { echo "unknown flag: --max-used-space" >&2; exit 125; } ;; esac
    ! on free-after-prune || cp "$st/free-after-prune" "$st/free"
    ! on gone-after-prune || : > "$st/df-gone"
    printf 'Total:\t3.2GB\n' ;;
  "image prune"*)
    on prune-fails && exit 1
    ! on prune-hangs || "$REAL_SLEEP" 30
    ! on prune-slow || "$REAL_SLEEP" 2
    echo "Total reclaimed space: 512MB" ;;
  *) echo "stand-in docker: not expected: $*" >&2; exit 3 ;;
esac
SH
# GNU df's --output: one field per line, as lib.sh asks for it.
cat > "$u/bin/df" <<'SH'
#!/bin/sh
st="$UPGRADE_STUB"; field=""; p=""
for a; do case "$a" in --output=*) field="${a#--output=}" ;; esac; p="$a"; done
[ ! -e "$st/df-old" ] || { echo "df: unrecognized option '--output=$field'" >&2; exit 1; }
[ ! -e "$st/df-gone" ] || { echo "df: cannot read the filesystem" >&2; exit 1; }
dev=$(cat "$st/dev-name" 2>/dev/null || echo /dev/stub); mnt=$(cat "$st/mnt-name" 2>/dev/null || echo /srv)
free=$(cat "$st/free")
case "$p" in "$st"/backups*) [ ! -e "$st/backup-free" ] || { dev=/dev/stub2; mnt=/mnt/backups; free=$(cat "$st/backup-free"); } ;; esac
case "$field" in
  avail) printf ' Avail\n%s\n' "$free" ;;
  source) printf 'Filesystem\n%s\n' "$dev" ;;
  target) printf 'Mounted on\n%s\n' "$mnt" ;;
  *) exit 1 ;;
esac
SH
# stat -f answers from the same world (1 KiB blocks); every other stat is the real one.
cat > "$u/bin/stat" <<'SH'
#!/bin/sh
st="$UPGRADE_STUB"
if [ "$1" = -f ]; then
  [ ! -e "$st/df-gone" ] || exit 1
  echo "$(cat "$st/free") 1024"; exit 0
fi
exec "$REAL_STAT" "$@"
SH
printf '#!/bin/sh\nexit 0\n' > "$u/bin/sleep"
chmod 700 "$u/bin/"* "$u/co/deploy/"*.sh
real_sleep=$(command -v sleep); real_stat=$(command -v stat)
gb() { echo $(($1 * 1048576)); }
# world <name> <free GB> [switch...] — a fresh stand-in machine. urun <name> <exit> [args...]
world() {
  local w="$u/$1" f; mkdir -p "$w/docker-root" "$w/backups"; : > "$w/events"; gb "$2" > "$w/free"; shift 2
  for f; do case "$f" in *=*) gb "${f#*=}" > "$w/${f%%=*}" ;; *) : > "$w/$f" ;; esac; done
}
urun() {
  local w="$u/$1" want="$2"; shift 2
  expect "$want" "$w/out.log" env PATH="$u/bin:$PATH" UPGRADE_STUB="$w" GIT_DIR="$u/no-git" \
    REAL_SLEEP="$real_sleep" REAL_STAT="$real_stat" \
    "$u/co/deploy/upgrade.sh" --backup-dir "$w/backups" --no-pull "$@"
}
ev() { grep -c -- "$2" "$u/$1/events" || true; }          # ev <name> <pattern> — how many times
line() { grep -n -m1 -- "$2" "$u/$1/events" | cut -d: -f1; } # line <name> <pattern> — first time
changed_nothing() { # <name>: no backup, no build, no start, no image removed
  ! grep -qE '^BACKUP|^docker compose (build|pull|up|exec)|^docker image prune' "$u/$1/events"
}

world low 2
check "2 GB free of 5: the build cache is cleared, then it stops before the backup, exit 1" \
  "$(urun low 1 && [ "$(ev low '^docker builder prune --force$')" = 1 ] && changed_nothing low && echo ok)"
check "  ... saying how much is free, how much is needed, that nothing else changed, and what to free" \
  "$(grep -q '/srv: 2.0 GB free, 5 GB needed' "$u/low/out.log" && grep -q 'Nothing else was changed' "$u/low/out.log" \
     && grep -q 'label=com.docker.compose.project=budget-owl' "$u/low/out.log" \
     && grep -q 'Never remove a Docker volume' "$u/low/out.log" && echo ok)"
world recovered 2 free-after-prune=40
check "2 GB free, 40 after clearing the build cache: it goes on, and the backup comes after the clearing" \
  "$(urun recovered 0 && [ "$(line recovered '^docker builder prune --force$')" -lt "$(line recovered '^BACKUP')" ] \
     && grep -q 'Upgraded:' "$u/recovered/out.log" && echo ok)"
world healthy 50
check "a healthy upgrade: nothing pruned before it, then this project's dangling images and the cache" \
  "$(urun healthy 0 && [ "$(ev healthy prune)" = 2 ] \
     && [ "$(line healthy '^docker compose up -d$')" -lt "$(line healthy '^docker image prune')" ] \
     && [ "$(line healthy '^docker image prune')" -lt "$(line healthy '^docker builder prune')" ] \
     && [ "$(ev healthy '^docker image prune --force --filter label=com.docker.compose.project=budget-owl$')" = 1 ] \
     && [ "$(ev healthy '^docker builder prune --force --max-used-space 2gb$')" = 1 ] && echo ok)"
check "  ... and it says how much each gave back" \
  "$(grep -q 'old budget-owl images: reclaimed 512MB' "$u/healthy/out.log" \
     && grep -q 'build cache: reclaimed 3.2GB' "$u/healthy/out.log" && echo ok)"
check "  ... after the backup's path and the way back are on screen, and it exits 0" \
  "$([ "$(grep -n -m1 'Pre-upgrade backup:' "$u/healthy/out.log" | cut -d: -f1)" -lt \
       "$(grep -n -m1 'To go back' "$u/healthy/out.log" | cut -d: -f1)" ] \
     && [ "$(grep -n -m1 'To go back' "$u/healthy/out.log" | cut -d: -f1)" -lt \
          "$(grep -n -m1 'Cleaning up' "$u/healthy/out.log" | cut -d: -f1)" ] && echo ok)"
world docker27 50 docker-27
check "a Docker without --max-used-space (24 to 27) keeps the cache with --keep-storage instead" \
  "$(urun docker27 0 && [ "$(ev docker27 '^docker builder prune --force --keep-storage 2gb$')" = 1 ] && echo ok)"
world buildfails 50 build-fails
check "a failed build: exit 1, and nothing pruned" "$(urun buildfails 1 && [ "$(ev buildfails prune)" = 0 ] && echo ok)"
world unhealthy 50 unhealthy
check "an api that never becomes healthy: exit 1, and nothing pruned" \
  "$(urun unhealthy 1 && [ "$(ev unhealthy prune)" = 0 ] && grep -q 'did not become healthy' "$u/unhealthy/out.log" && echo ok)"
world noprune 50
check "--no-prune: a healthy upgrade that prunes nothing, and says so" \
  "$(urun noprune 0 --no-prune && [ "$(ev noprune prune)" = 0 ] && grep -q -- '--no-prune' "$u/noprune/out.log" && echo ok)"
world prunefails 50 prune-fails
check "every prune failing still exits 0, with warnings" \
  "$(urun prunefails 0 && grep -q 'warning: could not clear' "$u/prunefails/out.log" \
     && grep -q 'Upgraded:' "$u/prunefails/out.log" && echo ok)"
check "  ... and a failure that is not an unknown flag is not retried in another form" \
  "$([ "$(ev prunefails '^docker builder prune')" = 1 ] \
     && grep -q 'docker builder prune failed: Error response from daemon' "$u/prunefails/out.log" && echo ok)"
world noname 50 no-name
check "no project name from compose config: no image is pruned, and it says why" \
  "$(urun noname 0 && [ "$(ev noname '^docker image prune')" = 0 ] \
     && grep -q "could not read this install's Compose project name" "$u/noname/out.log" && echo ok)"
world badname 50 bad-name
check "  ... nor from a name Compose would not accept (\"x y\")" \
  "$(urun badname 0 && [ "$(ev badname '^docker image prune')" = 0 ] \
     && grep -q "could not read this install's Compose project name" "$u/badname/out.log" && echo ok)"
world badref 2
check "a bad --ref on a short disk is refused first (exit 2), pruning nothing" \
  "$(urun badref 2 --ref -oops && [ "$(ev badref prune)" = 0 ] && changed_nothing badref && echo ok)"
world negmin 2
check "  ... and so is --min-free-gb -1" \
  "$(urun negmin 2 --min-free-gb -1 && [ "$(ev negmin prune)" = 0 ] && changed_nothing negmin && echo ok)"
world spaces 2
printf '/dev/mapper/my disk\n' > "$u/spaces/dev-name"; printf '/srv/my data\n' > "$u/spaces/mnt-name"
check "a device and mount point with spaces in their names are read whole, and the shortage found" \
  "$(urun spaces 1 && changed_nothing spaces && grep -q '/srv/my data: 2.0 GB free, 5 GB needed' "$u/spaces/out.log" && echo ok)"
world negative 50; echo -2048 > "$u/negative/free"
check "a negative free space counts as none: it stops" \
  "$(urun negative 1 && changed_nothing negative && grep -q ': 0.0 GB free, 5 GB needed' "$u/negative/out.log" && echo ok)"
world dfold 2 df-old
check "a df with no --output: stat -f measures instead, and the shortage is still found" \
  "$(urun dfold 1 && changed_nothing dfold && grep -q '2.0 GB free, 5 GB needed' "$u/dfold/out.log" && echo ok)"
world gone 2 gone-after-prune
check "short, then unmeasurable once the cache is cleared: it stops, not goes on" \
  "$(urun gone 1 && changed_nothing gone && grep -q 'could not measure free disk space again' "$u/gone/out.log" && echo ok)"
world hang 50 prune-hangs
check "a clean-up that hangs is stopped after its time limit, and the upgrade still exits 0" \
  "$(CLEANUP_TIMEOUT=2 urun hang 0 && grep -q 'did not finish within 2 seconds' "$u/hang/out.log" \
     && grep -q 'Pre-upgrade backup:' "$u/hang/out.log" && echo ok)"
world interrupt 50 prune-slow
# Ctrl-C at a terminal: SIGINT to the whole foreground process group, here the one setsid made.
set +e
setsid env PATH="$u/bin:$PATH" UPGRADE_STUB="$u/interrupt" GIT_DIR="$u/no-git" REAL_SLEEP="$real_sleep" \
  REAL_STAT="$real_stat" "$u/co/deploy/upgrade.sh" --backup-dir "$u/interrupt/backups" --no-pull \
  > "$u/interrupt/out.log" 2>&1 &
ipid=$!
for _ in $(seq 1 50); do grep -q '^docker image prune' "$u/interrupt/events" && break; "$real_sleep" 0.1; done
kill -INT -- "-$ipid" 2>/dev/null
wait "$ipid"; icode=$?
set -e
check "Ctrl-C during the clean-up: the upgrade still exits 0, and the clean-up finishes" \
  "$([ "$icode" = 0 ] && grep -q 'Pre-upgrade backup:' "$u/interrupt/out.log" \
     && [ "$(ev interrupt '^docker builder prune')" = 1 ] && echo ok)"
world noroot 50 no-root
check "a Docker data folder it cannot see is a warning, and the upgrade goes on" \
  "$(urun noroot 0 && grep -q 'could not see how much space is free where Docker' "$u/noroot/out.log" && echo ok)"
world backupshort 50 backup-free=1
check "a backup folder short on a disk of its own: stops before the backup, clearing nothing" \
  "$(urun backupshort 1 && [ "$(ev backupshort prune)" = 0 ] && changed_nothing backupshort \
     && grep -q '/mnt/backups: 1.0 GB free, 5 GB needed' "$u/backupshort/out.log" && echo ok)"
world lowered 2
check "--min-free-gb 1 with 2 GB free: no clearing first, and it goes on" \
  "$(urun lowered 0 --min-free-gb 1 && [ "$(line lowered '^docker builder prune')" -gt "$(line lowered '^BACKUP')" ] && echo ok)"
world badflag 50
check "--min-free-gb that is not a whole number is refused (exit 2), changing nothing" \
  "$(urun badflag 2 --min-free-gb lots && changed_nothing badflag && echo ok)"
cat "$u"/*/events > "$u/all-events"
check "every build-cache prune is the plain one, or keeps 2gb with --max-used-space or --keep-storage" \
  "$([ "$(grep -c '^docker builder prune' "$u/all-events")" = \
       "$(grep -cE '^docker builder prune --force( --(max-used-space|keep-storage) 2gb)?$' "$u/all-events")" ] && echo ok)"
# forbidden: shell lines (stdin) that would remove more than the build cache and this project's
# dangling images. Comments are skipped. The one reviewed exception is test-restore.sh telling the
# operator how to remove its own throwaway copy by hand.
forbidden() {
  { grep -vE '^[[:space:]]*#' || true; } \
    | { grep -E 'system[[:space:]]+prune|volume[[:space:]]+(rm|prune)|--volumes|(image|builder)[[:space:]]+prune([^#]*[[:space:]])?(-[A-Za-z]*a[A-Za-z]*|--all)([[:space:]=]|$)' || true; } \
    | { grep -vF 'Remove them with: docker rm -f <container> and docker volume rm <volume>' || true; }
}
bad_lines='docker system prune -f
docker volume rm budget-owl_db-data
docker volume prune
docker compose down --volumes
docker image prune -a
docker image prune -af
docker image prune --force --all
docker builder prune --all
docker builder prune -fa'
good_lines='docker image prune --force --filter "label=com.docker.compose.project=$1"
docker builder prune --force --max-used-space 2gb
  # never docker system prune'
check "the rule that finds those catches each of nine forms, -af included, and passes the real ones" \
  "$([ "$(printf '%s\n' "$bad_lines" | forbidden | wc -l)" = 9 ] \
     && [ -z "$(printf '%s\n' "$good_lines" | forbidden)" ] && echo ok)"
found=$(cat deploy/*.sh deploy/proxmox/*.sh | forbidden)
check "no script in deploy/ can prune the system, a volume, or with -a or --all" \
  "$(if [ -z "$found" ]; then echo ok; else printf '%s\n' "$found" | sed 's/^/       | /' >&2; fi)"
check "no docker command, in any of these, names a volume, system prune, a container, -a or --all" \
  "$(! grep -qE 'volume|system prune|container|rmi|(^| )(-a|--all)( |=|$)' "$u/all-events" \
     && [ "$(grep -c '^docker image prune' "$u/all-events")" = \
          "$(grep -c '^docker image prune --force --filter label=com.docker.compose.project=budget-owl$' "$u/all-events")" ] \
     && echo ok)"
if [ "$upgrade_only" -eq 1 ]; then
  echo
  if [ "$failed" -eq 0 ]; then echo "upgrade checks PASSED"; else echo "upgrade checks FAILED"; fi
  exit "$failed"
fi

step "An upgrade stops, changing nothing, when the api would get BCRYPT_STRENGTH below 12"
(
  . deploy/lib.sh
  low() { printf '%s' "$1" | bcrypt_strength_too_low; }
  [ "$(low '{"services":{"api":{"environment":{"BCRYPT_STRENGTH":"10"}}}}')" = 10 ] || exit 1
  [ "$(low '{"environment":{"BCRYPT_STRENGTH": ""}}')" = "(empty)" ] || exit 2
  [ "$(low '{"environment":{"BCRYPT_STRENGTH":"twelve"}}')" = twelve ] || exit 3
  for fine in '{"environment":{"BCRYPT_STRENGTH":"12"}}' '{"environment":{"BCRYPT_STRENGTH":"014"}}' \
              '{"environment":{"BCRYPT_STRENGTH":null}}' '{"environment":{"DB_HOST":"db"}}'; do
    [ -z "$(low "$fine")" ] || exit 4
  done
  # The shipped compose file passes no BCRYPT_STRENGTH, whatever .env says; an override can.
  printf 'DB_PASSWORD=x\nBCRYPT_STRENGTH=4\n' > "$work/bcrypt.env"
  printf 'services:\n  api:\n    environment:\n      BCRYPT_STRENGTH: "${BCRYPT_STRENGTH}"\n' \
    > "$work/bcrypt-override.yml"
  shipped=$(COMPOSE_ENV_FILES="$work/bcrypt.env" docker compose config --format json)
  [ -z "$(printf '%s' "$shipped" | bcrypt_strength_too_low)" ] || exit 5
  overridden=$(COMPOSE_ENV_FILES="$work/bcrypt.env" docker compose -f docker-compose.yml \
    -f "$work/bcrypt-override.yml" config --format json)
  [ "$(printf '%s' "$overridden" | bcrypt_strength_too_low)" = 4 ] || exit 6
) && bcrypt_ok=ok || bcrypt_ok="failed $?"
check "below 12, empty or not a number refused; 12 and up, unset and the shipped file pass ($bcrypt_ok)" \
  "$([ "$bcrypt_ok" = ok ] && echo ok)"

step "Stack from nothing (project $COMPOSE_PROJECT_NAME, $base)"
docker compose down -v --remove-orphans >/dev/null 2>&1 || true
if docker image inspect "ghcr.io/ajcuddeback/budget-owl-api:$version" >/dev/null 2>&1 \
   && docker image inspect "ghcr.io/ajcuddeback/budget-owl-web:$version" >/dev/null 2>&1; then
  ok "images $version present"
else
  if quiet docker compose build; then ok "images built"; else bad "images could not be built"; exit 1; fi
fi
if quiet docker compose up -d --no-build; then ok "docker compose up"; else bad "docker compose up"; exit 1; fi
if wait_api; then ok "api healthy"; else bad "api never became healthy"; exit 1; fi

step "The server makes its own connections key, in its own volume, and never shows it"
# ADR-0077. No BUDGETOWL_CONNECTIONS_KEY in this check's env file, so the api made one at start-up.
keyfile=/var/lib/budgetowl/keys/connections.key
# `|| true`: a missing file must fail the check below, not end the script with nothing said.
facts=$(docker compose exec -T api stat -c '%a %U' /var/lib/budgetowl/keys "$keyfile" 2>/dev/null | tr '\n' ' ' || true)
check "key folder 700 and key file 600, both the app user's ($facts)" \
  "$([ "$facts" = '700 owl 600 owl ' ] && echo ok)"
if [ "$facts" != '700 owl 600 owl ' ]; then
  # Why the api made no key: its own start-up lines say (they never hold the key itself).
  docker compose logs api 2>&1 | grep -iE 'connections key|key folder|BUDGETOWL_KEY_DIR|unavailable' \
    | tail -10 | sed 's/^/       /' || true
fi
connections_key=$(docker compose exec -T api cat "$keyfile" 2>/dev/null | tr -d '\n' || true)
# With no key, each check below FAILS and says so: none passes for want of something to compare.
no_key=""; [ -n "$connections_key" ] || no_key=" (there is no key file to read)"
check "the key file holds 32 bytes of base64$no_key" \
  "$([ "$(printf '%s' "$connections_key" | base64 -d 2>/dev/null | wc -c)" -eq 32 ] && echo ok)"
check "the key is not in the api's log$no_key" \
  "$([ -n "$connections_key" ] && ! docker compose logs api 2>&1 | grep -qF -- "$connections_key" && echo ok)"
check "the key's folder is a named volume of its own (${COMPOSE_PROJECT_NAME}_budgetowl-keys)" \
  "$(docker volume ls -q | grep -qx "${COMPOSE_PROJECT_NAME}_budgetowl-keys" && echo ok)"
if quiet docker compose restart api && wait_api; then ok "api restarted"; else bad "api restarted"; fi
check "a restart keeps the same key$no_key" \
  "$([ -n "$connections_key" ] && [ "$(docker compose exec -T api cat "$keyfile" 2>/dev/null | tr -d '\n' || true)" = "$connections_key" ] && echo ok)"

step "Rotation never runs for an install with nobody in it"
mkdir -m 700 "$work/empty-rotation"
old="budgetowl-20260101T000000Z-old-schema20.dump"
touch "$work/empty-rotation/$old"; printf 'instance=0123456789abcdef\npeople=yes\n' > "$work/empty-rotation/$old.meta"
if expect 0 "$work/b0.log" deploy/backup.sh --out "$work/empty-rotation" --keep 1; then
  ok "backup of the empty install"; else bad "backup of the empty install"; fi
check "  ... keeps the older real backup (--keep 1 did not remove it)" \
  "$([ -f "$work/empty-rotation/$old" ] && grep -q 'nobody in it' "$work/b0.log" && echo ok)"
check "the signing key was made on first use, mode 0600, with its allowed_signers line" \
  "$([ "$(stat -c %a "$BACKUP_SIGNING_KEY")" = 600 ] && grep -q '^budgetowl-backup namespaces="budgetowl-backup,budgetowl-backup-meta" ssh-ed25519 ' "$server1_signers" && echo ok)"
printed=$(deploy/backup.sh --print-signing-key 2>/dev/null)
check "backup.sh --print-signing-key prints that line" \
  "$([ "$printed" = "$(cat "$server1_signers")" ] && echo ok)"

step "A household, through the API"
curl -fsS -c "$work/jar" -o /dev/null "$base/api/setup/status"
xsrf=$(awk '$6 == "XSRF-TOKEN" {print $7}' "$work/jar")
code=$(curl -sS -o /dev/null -w '%{http_code}' -b "$work/jar" -H "X-XSRF-TOKEN: $xsrf" \
  -H 'Content-Type: application/json' \
  -d '{"email":"owner@example.com","displayName":"Deploy Check","password":"deploy-check-not-a-real-password","householdName":"Deploy Check","baseCurrency":"USD"}' \
  "$base/api/setup/first-user")
check "first account created (got $code)" "$([ "$code" = 201 ] && echo ok)"
tok=$(token) || tok=""
phone_token="$tok"
add_account "$tok" "Everyday Checking" "2480.15" || bad "could not add an account"
add_account "$tok" "Rainy Day" "-17.0001" || bad "could not add an account"
before=$(account_names "$tok" || true)
check "two accounts recorded ($before)" "$([ "$before" = 'Everyday Checking=2480.1500,Rainy Day=-17.0001' ] && echo ok)"
role=$(pool_role)
check "the api's pool connects as budgetowl_app, not the owner ($role)" \
  "$([ "$role" = budgetowl_app ] && echo ok)"
# A browser sign-in, so there is a live web session for the backup to leave out.
code=$(curl -sS -o /dev/null -w '%{http_code}' -b "$work/jar" -c "$work/jar" -H "X-XSRF-TOKEN: $xsrf" \
  -H 'Content-Type: application/json' \
  -d '{"email":"owner@example.com","password":"deploy-check-not-a-real-password"}' "$base/api/auth/login")
check "browser sign-in (got $code)" "$([ "$code" = 200 ] || [ "$code" = 204 ] && echo ok)"
sessions=$(db_query <<<'SELECT count(*) FROM spring_session;')
tokens=$(db_query <<<'SELECT count(*) FROM auth_tokens;')
# A pending invitation, so there is one for the backup to leave out.
curl -fsS -o /dev/null -H "Authorization: Bearer $tok" -H 'Content-Type: application/json' \
  -d '{"email":"invited@example.com","role":"MEMBER"}' "$base/api/households/current/invitations" || true
invitations=$(db_query <<<'SELECT count(*) FROM household_invitations;')

step "Back up"
mkdir -m 700 "$work/backups"
plain=$(deploy/backup.sh --out "$work/backups" 2>"$work/backup.log" | tail -1) \
  || { sed 's/^/       /' "$work/backup.log"; bad "backup.sh"; exit 1; }
ok "backup.sh wrote $(basename "$plain")"
check "the backup does not contain the connections key$no_key" \
  "$([ -n "$connections_key" ] && ! docker compose exec -T db pg_restore -f - < "$plain" 2>/dev/null | grep -qF -- "$connections_key" && ! grep -qaF -- "$connections_key" "$plain" && echo ok)"
check "backup, .sha256, .sig and .meta are all mode 0600" "$(for x in "" .sha256 .sig .meta; do \
  [ "$(stat -c %a "$plain$x")" = 600 ] || echo no; done | grep -q no && echo no || echo ok)"
check "name carries UTC time, version and schema" \
  "$(basename "$plain" | grep -qE "^budgetowl-[0-9]{8}T[0-9]{6}Z-${version}-schema[0-9]+\.dump$" && echo ok)"
check "the signature verifies against this server's line" "$(ssh-keygen -Y verify -f "$server1_signers" \
  -I budgetowl-backup -n budgetowl-backup -s "$plain.sig" < "$plain" >/dev/null 2>&1 && echo ok)"
check "the live database holds a web session ($sessions) and phone tokens ($tokens)" \
  "$([ "$sessions" -ge 1 ] && [ "$tokens" -ge 1 ] && echo ok)"
check "  ... and the backup holds no session rows" "$(in_toc "$plain" spring_session && echo no || echo ok)"
check "  ... and no phone-token rows" "$(in_toc "$plain" auth_tokens && echo no || echo ok)"
check "  ... and no invitation rows (the live database holds $invitations)" \
  "$([ "$invitations" -ge 1 ] && ! in_toc "$plain" household_invitations && echo ok)"
check "the .meta is signed in its own namespace, names its backup and carries its SHA-256" \
  "$(ssh-keygen -Y verify -f "$server1_signers" \
  -I budgetowl-backup -n budgetowl-backup-meta -s "$plain.meta.sig" < "$plain.meta" >/dev/null 2>&1 \
  && grep -qx "backup=$(basename "$plain")" "$plain.meta" \
  && grep -qx "sha256=$(sha256sum < "$plain" | awk '{print $1}')" "$plain.meta" && echo ok)"
check "  ... but does hold the accounts" "$(in_toc "$plain" accounts && echo ok)"

# System health's record (docs/features/system-health.md): written beside the checkout, read by
# the api through a read-only mount, and holding nothing that names a path, a host or a key.
status_file=deploy/status/last-backup
check "backup.sh left a record for System health, mode 0644" \
  "$([ -f "$status_file" ] && [ "$(stat -c %a "$status_file")" = 644 ] && echo ok)"
check "  ... with this backup's size, not encrypted, and both disks" \
  "$(grep -qx 'format=1' "$status_file" && grep -qx "size_bytes=$(stat -c %s "$plain")" "$status_file" \
  && grep -qx 'encrypted=no' "$status_file" && grep -qx 'label=' "$status_file" \
  && grep -qE '^finished_at=[0-9]{4}-[0-9]{2}-[0-9]{2}T[0-9]{2}:[0-9]{2}:[0-9]{2}Z$' "$status_file" \
  && grep -qE '^database_disk_total_bytes=[1-9][0-9]*$' "$status_file" \
  && grep -qE '^backup_disk_free_bytes=[0-9]+$' "$status_file" && echo ok)"
check "  ... and no path, host name or key in it" \
  "$(grep -qiE '/|host|key|password' <<<"$(grep -v '^#' "$status_file")" && echo no || echo ok)"
health=$(curl -fsS -H "Authorization: Bearer $tok" "$base/api/admin/health" 2>/dev/null || true)
check "  ... which the api reads through its mount (Admin, System health)" \
  "$(grep -qx "RECORDED $(stat -c %s "$plain")" <<<"$(printf '%s' "$health" \
  | json 'd["backup"]["state"] + " " + str(d["backup"]["sizeBytes"])' 2>/dev/null)" && echo ok)"
check "  ... and cannot write" \
  "$(docker compose exec -T api sh -c 'touch /var/lib/budgetowl/status/probe 2>/dev/null && echo no || echo ok')"

mkdir -m 700 "$work/keys"
age-keygen -o "$work/keys/identity.txt" 2>/dev/null
recipient=$(age-keygen -y "$work/keys/identity.txt")
encrypted=$(deploy/backup.sh --out "$work/backups" --age-recipient "$recipient" 2>>"$work/backup.log" \
  | tail -1) || { bad "encrypted backup"; encrypted=""; }
check "age backup written and signed ($(basename "$encrypted"))" "$([ -s "$encrypted" ] && [ -s "$encrypted.sig" ] && echo ok)"
check "  ... and it is not a readable dump without the key" \
  "$(head -c 5 "$encrypted" | grep -q PGDMP && echo no || echo ok)"
check "  ... and System health's record says it is encrypted" \
  "$(grep -qx 'encrypted=yes' deploy/status/last-backup && echo ok)"

if expect 1 "$work/b1.log" deploy/backup.sh --out "$work/backups"; then
  check "a plaintext backup into a folder of encrypted ones is refused" \
    "$(grep -q 'already holds encrypted backups' "$work/b1.log" && echo ok)"
else bad "a plaintext backup into a folder of encrypted ones is refused"; fi
# A refused backup is a failed one, and System health hears so at once: when, and the stage as a
# fixed word. The exit code above stayed 1; nothing from the error message, no path, no key.
failure_file=deploy/status/last-backup-failure
check "  ... and leaves a failure note for System health, mode 0644, reason=settings" \
  "$([ -f "$failure_file" ] && [ "$(stat -c %a "$failure_file")" = 644 ] \
  && grep -qx 'format=1' "$failure_file" && grep -qx 'reason=settings' "$failure_file" \
  && grep -qE '^failed_at=[0-9]{4}-[0-9]{2}-[0-9]{2}T[0-9]{2}:[0-9]{2}:[0-9]{2}Z$' "$failure_file" \
  && echo ok)"
check "  ... holding nothing from the error, no path and no key" \
  "$(grep -qiE '/|encrypted backups|host|key|password' <<<"$(grep -v '^#' "$failure_file")" \
  && echo no || echo ok)"
health=$(curl -fsS -H "Authorization: Bearer $tok" "$base/api/admin/health" 2>/dev/null || true)
check "  ... which the api turns into the BACKUP_FAILED cue" \
  "$(grep -qx 'BACKUP_FAILED settings' <<<"$(printf '%s' "$health" \
  | json '[w["code"] for w in d["warnings"]][0] + " " + d["backup"]["lastFailure"]["reason"]' \
  2>/dev/null)" && echo ok)"
mkdir -m 700 "$work/mixed"; cp "$encrypted" "$work/mixed/"
check "  ... unless --allow-plaintext" "$(expect 0 "$work/b2.log" deploy/backup.sh --out "$work/mixed" --allow-plaintext && echo ok)"
check "  ... and that good backup clears the failure note" "$([ ! -e "$failure_file" ] && echo ok)"

cp "$work/keys/identity.txt" "$work/backups/budgetowl-backup-key.txt"
check "backup refuses a folder holding an age key, even one named budgetowl-backup-key.txt" \
  "$(expect 1 "$work/b3.log" deploy/backup.sh --out "$work/backups" --age-recipient "$recipient" && grep -q 'PRIVATE key' "$work/b3.log" && echo ok)"
rm -f "$work/backups/budgetowl-backup-key.txt"
cp "$BACKUP_SIGNING_KEY" "$work/backups/stray-signing-key"
check "  ... or a copy of the signing key" \
  "$(expect 1 "$work/b4.log" deploy/backup.sh --out "$work/backups" --age-recipient "$recipient" && grep -q 'PRIVATE key' "$work/b4.log" && echo ok)"
rm -f "$work/backups/stray-signing-key"

# Two backups in the same second would share a name. A `date` that never moves forces it.
mkdir -m 700 "$work/fakebin" "$work/same-second"
printf '#!/bin/sh\ncase "$*" in *%%Y%%m%%dT*) echo 20260101T000000Z ;; *) exec /bin/date "$@" ;; esac\n' \
  > "$work/fakebin/date"; chmod 700 "$work/fakebin/date"
PATH="$work/fakebin:$PATH" deploy/backup.sh --out "$work/same-second" >/dev/null 2>&1 || true
firstsum=$(sha256sum "$work/same-second/"*.dump 2>/dev/null | awk '{print $1}')
check "a second backup with the same name is refused, and the first is not overwritten" \
  "$(expect 1 "$work/b7.log" env PATH="$work/fakebin:$PATH" deploy/backup.sh --out "$work/same-second" \
     && grep -q 'not overwriting' "$work/b7.log" \
     && [ -n "$firstsum" ] && [ "$(sha256sum "$work/same-second/"*.dump | awk '{print $1}')" = "$firstsum" ] && echo ok)"

mkdir -m 777 "$work/open"; mkdir -m 700 "$work/open/backups"
check "backup refuses a folder inside one that others can write to" \
  "$(expect 1 "$work/b5.log" deploy/backup.sh --out "$work/open/backups" && grep -q 'writable by other users' "$work/b5.log" && echo ok)"
mkdir -m 700 "$work/real"; ln -s "$work/real" "$work/link"
check "a symlinked --out works" "$(expect 0 "$work/b6.log" deploy/backup.sh --out "$work/link" && echo ok)"
check "--keep 0 is refused, not taken as 'delete them all'" \
  "$(expect 2 "$work/b8.log" deploy/backup.sh --out "$work/real" --keep 0 && echo ok)"
# backup.env: read by every script, a trust anchor, and an empty variable really does override it.
mkdir -m 700 "$work/settings" "$work/from-env" "$work/override"
printf 'BACKUP_AGE_RECIPIENT=%s\n' "$recipient" > "$work/settings/backup.env"; chmod 600 "$work/settings/backup.env"
check "backup.env's recipient is used when nothing overrides it" \
  "$(BACKUP_ENV_FILE="$work/settings/backup.env" deploy/backup.sh --out "$work/from-env" 2>/dev/null | tail -1 | grep -q '\.dump\.age$' && echo ok)"
check "  ... and an EMPTY BACKUP_AGE_RECIPIENT in the environment really does override it" \
  "$(BACKUP_ENV_FILE="$work/settings/backup.env" BACKUP_AGE_RECIPIENT='' deploy/backup.sh --out "$work/override" 2>/dev/null | tail -1 | grep -q '\.dump$' && echo ok)"
chmod 666 "$work/settings/backup.env"
check "a backup.env that others can change is refused" \
  "$(expect 1 "$work/b9.log" env BACKUP_ENV_FILE="$work/settings/backup.env" deploy/backup.sh --out "$work/override" \
     && grep -q 'can be changed by other users' "$work/b9.log" && echo ok)"
chmod 600 "$work/settings/backup.env"
if [ "$(id -u)" = 0 ]; then
  mkdir -m 755 "$work/foreign"; chown 65534 "$work/foreign"; mkdir -m 700 "$work/foreign/backups"
  check "a backup folder inside one owned by another user is refused" \
    "$(expect 1 "$work/b10.log" deploy/backup.sh --out "$work/foreign/backups" && grep -q "is not root's or yours" "$work/b10.log" && echo ok)"
  check "  ... and, as its owner is not this install's operator, does not tell root to become them" \
    "$(grep -q "neither root nor this install's operator" "$work/b10.log" \
       && ! grep -q 'sudo -u nobody' "$work/b10.log" && echo ok)"
  check "  ... but when the owner IS the operator, says to run it as them instead of root" \
    "$(expect 1 "$work/b10b.log" env BUDGETOWL_OPERATOR=nobody deploy/backup.sh --out "$work/foreign/backups" \
       && grep -q 'Run this as the operator (nobody), not root: sudo -u nobody' "$work/b10b.log" && echo ok)"
else
  printf '  -    not root: the folder-owned-by-another-user case needs chown, so it is not checked\n'
fi

step "Refusals: nothing is changed"
check "restore over a database with data in it, without --replace, refuses (exit 4)" \
  "$(expect 4 "$work/r1.log" deploy/restore.sh "$plain" && grep -q -- '--replace' "$work/r1.log" && echo ok)"
check "  ... and the app is still up with the same data" \
  "$([ "$(account_names "$(token)")" = "$before" ] && echo ok)"

pname=$(basename "$plain")
forge() { # forge <case> — a folder of its own, and the path a forgery of $plain gets in it
  [ -d "$work/forged" ] || mkdir -m 700 "$work/forged"
  [ -d "$work/forged/$1" ] || mkdir -m 700 "$work/forged/$1"
  printf '%s\n' "$work/forged/$1/${2:-$pname}"
}
f=$(forge damaged)
cp "$plain" "$f"; cp "$plain.sig" "$f.sig"
# Change the checksum's first hex digit, to a value it is not (1 time in 16 it already was 0).
awk '{ c = substr($1, 1, 1); print (c == "0" ? "1" : "0") substr($1, 2) "  " $2 }' "$plain.sha256" > "$f.sha256"
check "a signed backup whose checksum does not match is refused (exit 3)" \
  "$(expect 3 "$work/r2.log" deploy/restore.sh "$f" --replace && grep -q 'CHECKSUM MISMATCH' "$work/r2.log" && echo ok)"

f=$(forge changed)
cp "$plain" "$f"; cp "$plain.sig" "$f.sig"
printf 'X' | dd of="$f" bs=1 seek=4096 conv=notrunc status=none
sha256sum "$f" > "$f.sha256"
check "a changed backup with a recomputed checksum is refused on its signature (exit 6)" \
  "$(expect 6 "$work/r3.log" deploy/restore.sh "$f" --replace && grep -q 'BAD SIGNATURE' "$work/r3.log" && echo ok)"

f=$(forge age "$(basename "$encrypted")")
age -r "$recipient" -o "$f" "$plain"; sha256sum "$f" > "$f.sha256"
check "an age file anyone could encrypt to the operator's key, with no signature, is refused (exit 6)" \
  "$(expect 6 "$work/r4.log" deploy/restore.sh "$f" --replace --age-identity "$work/keys/identity.txt" && echo ok)"
cp "$encrypted.sig" "$f.sig"
check "  ... and with a real backup's signature beside it (exit 6)" \
  "$(expect 6 "$work/r5.log" deploy/restore.sh "$f" --replace --age-identity "$work/keys/identity.txt" && echo ok)"

mkdir -m 700 "$work/attacker-key"
ssh-keygen -q -t ed25519 -N '' -C attacker -f "$work/attacker-key/key" </dev/null
f=$(forge attacker)
attacker_dump="$f"
cp "$plain" "$f"; sha256sum "$f" > "$f.sha256"
ssh-keygen -Y sign -q -f "$work/attacker-key/key" -n budgetowl-backup "$f" </dev/null
check "a backup signed by another key is refused (exit 6)" \
  "$(expect 6 "$work/r6.log" deploy/restore.sh "$f" --replace && grep -q 'BAD SIGNATURE' "$work/r6.log" && echo ok)"

# The trust anchor itself: whoever can change the signers file chooses what is trusted.
cp "$server1_signers" "$work/attacker-key/open.allowed_signers"; chmod 666 "$work/attacker-key/open.allowed_signers"
check "a signers file others can change is refused (exit 6)" \
  "$(expect 6 "$work/r6b.log" deploy/restore.sh "$plain" --replace --signers "$work/attacker-key/open.allowed_signers" \
     && grep -q 'can be changed by other users' "$work/r6b.log" && echo ok)"
cp "$server1_signers" "$work/backups/trusted.allowed_signers"
check "a signers file in the backup's own folder is refused (exit 6)" \
  "$(expect 6 "$work/r6c.log" deploy/restore.sh "$plain" --replace --signers "$work/backups/trusted.allowed_signers" \
     && grep -q 'is in the backup folder' "$work/r6c.log" && echo ok)"
rm -f "$work/backups/trusted.allowed_signers"
mkdir -m 700 "$work/open/signers"; cp "$server1_signers" "$work/open/signers/trusted.allowed_signers"
check "a signers file in a folder others can rearrange is refused (exit 6)" \
  "$(expect 6 "$work/r6e.log" deploy/restore.sh "$plain" --replace --signers "$work/open/signers/trusted.allowed_signers" \
     && grep -q 'is writable by other users' "$work/r6e.log" && echo ok)"
# A network filesystem: who owns a file there is whatever its writer said. /dev/shm (tmpfs) stands
# in for one, through BUDGETOWL_EXTRA_NETWORK_FS, which can only ADD types to the list.
netfs=$(mktemp -d -p /dev/shm budgetowl-deploycheck.XXXXXX)
cp "$server1_signers" "$netfs/trusted.allowed_signers"
check "a signers file on a network filesystem is refused (exit 6)" \
  "$(expect 6 "$work/r6f.log" env BUDGETOWL_EXTRA_NETWORK_FS=tmpfs deploy/restore.sh "$plain" --replace \
       --signers "$netfs/trusted.allowed_signers" && grep -q 'is on a network filesystem' "$work/r6f.log" && echo ok)"
check "  ... while the same file from a local disk is accepted (the stand-in, not the file, is the cause)" \
  "$(expect 4 "$work/r6g.log" deploy/restore.sh "$plain" --signers "$netfs/trusted.allowed_signers" && echo ok)"
f=$(forge metaswap)
cp "$plain.meta" "$f"; cp "$plain.meta.sig" "$f.sig"; sha256sum "$f" > "$f.sha256"
check "a .meta and its signature, renamed to look like a backup, are refused (exit 6)" \
  "$(expect 6 "$work/r6h.log" deploy/restore.sh "$f" --replace && grep -q 'BAD SIGNATURE' "$work/r6h.log" && echo ok)"
# TMPDIR: never on a network filesystem, never in the backup folder; stale copies are cleared.
check "a TMPDIR on a network filesystem is refused" \
  "$(expect 1 "$work/r6i.log" env TMPDIR="$netfs" BUDGETOWL_EXTRA_NETWORK_FS=tmpfs deploy/restore.sh "$plain" --replace \
     && grep -q 'TMPDIR .* is on a network filesystem' "$work/r6i.log" && echo ok)"
check "a TMPDIR inside the backup folder is refused" \
  "$(expect 1 "$work/r6j.log" env TMPDIR="$work/backups" deploy/restore.sh "$plain" --replace \
     && grep -q 'TMPDIR .* is inside the backup folder' "$work/r6j.log" && echo ok)"
check "a TMPDIR others can write to (and not sticky) is refused" \
  "$(expect 1 "$work/r6k.log" env TMPDIR="$work/open" deploy/restore.sh "$plain" --replace \
     && grep -q 'TMPDIR .* is writable by other users' "$work/r6k.log" && echo ok)"
mkdir -m 700 "$work/links"
ln -s "$work/open/signers/trusted.allowed_signers" "$work/links/trusted.allowed_signers"
check "a signers file reached through a symlink is judged by where it really is (exit 6)" \
  "$(expect 6 "$work/r6l.log" deploy/restore.sh "$plain" --replace --signers "$work/links/trusted.allowed_signers" \
     && grep -q 'is writable by other users' "$work/r6l.log" && echo ok)"

# The name is not signed; the archive's own creation time is. An old backup renamed to a later
# date must not pass for a newer one.
later=$(date -u -d '+3 days' +%Y%m%dT%H%M%SZ)
f=$(forge renamed "${pname/#budgetowl-????????T??????Z/budgetowl-$later}")
for x in "" .sig .sha256; do cp "$plain$x" "$f$x"; done
check "a signed backup renamed to a date three days later is refused (exit 8)" \
  "$(expect 8 "$work/r6d.log" deploy/restore.sh "$f" --replace && grep -q 'but its name says' "$work/r6d.log" && echo ok)"
check "  ... and says when it was really made" "$(grep -q '^Made at 20' "$work/r6d.log" && echo ok)"
check "  ... and no safety backup was needed for any of these, because nothing was touched" \
  "$(find "$work/backups" "$work/forged" -name '*pre-restore*' | grep -q . && echo no || echo ok)"
check "  ... and the data is as it was" "$([ "$(account_names "$(token)")" = "$before" ] && echo ok)"

f=$(forge unsigned)
cp "$plain" "$f"; sha256sum "$f" > "$f.sha256"
check "a restore whose safety backup would be plaintext among encrypted ones replaces nothing" \
  "$(expect 1 "$work/r7a.log" deploy/restore.sh "$f" --replace --allow-unsigned --safety-out "$work/backups" \
     && grep -q 'already holds encrypted backups' "$work/r7a.log" && grep -q 'nothing was replaced' "$work/r7a.log" && echo ok)"
wait_api || true
mkdir -m 700 "$work/plain-safety"
check "an unsigned backup restores with --allow-unsigned" \
  "$(expect 0 "$work/r7.log" deploy/restore.sh "$f" --replace --allow-unsigned --safety-out "$work/plain-safety" && echo ok)"
check "  ... and says plainly that it runs as the database superuser" \
  "$(grep -q 'WARNING: --allow-unsigned' "$work/r7.log" && grep -q 'SUPERUSER' "$work/r7.log" && echo ok)"
check "  ... and the database from before was dropped once the app was healthy" \
  "$([ "$(admin_query <<<"SELECT count(*) FROM pg_database WHERE datname LIKE 'budgetowl_restore_%';")" = 0 ] && echo ok)"

step "The share cannot show one file to the check and another to the restore"
# A forgery with a row the real backup does not have, then a restore of the real backup during
# which, as soon as the signature has been checked, the file on the share is swapped for it.
add_account "$(token)" "Forged Row" "999.00" || bad "could not add an account"
mkdir -m 700 "$work/forgery-src"
forgery=$(deploy/backup.sh --out "$work/forgery-src" 2>/dev/null | tail -1) || forgery=""
mkdir -m 700 "$work/share"
shared="$work/share/$pname"
for x in "" .sig .sha256; do cp "$plain$x" "$shared$x"; done
# A private copy left by a restore that was killed: a dead pid, and a plaintext dump inside.
mkdir -m 700 "$TMPDIR/budgetowl-restore.STALE1"; cp "$plain" "$TMPDIR/budgetowl-restore.STALE1/"
printf '999999999\n' > "$TMPDIR/budgetowl-restore.STALE1/pid"
# One whose pid has been reused: alive (this script), but started at a different time.
mkdir -m 700 "$TMPDIR/budgetowl-restore.REUSED"; printf '%s 1\n' "$$" > "$TMPDIR/budgetowl-restore.REUSED/pid"
# And one that really is in use: this script's pid and its real start time.
my_start=$(stat_line=$(cat /proc/$$/stat); stat_line="${stat_line##*) }"; awk '{print $20}' <<<"$stat_line")
mkdir -m 700 "$TMPDIR/budgetowl-restore.LIVE"; printf '%s %s\n' "$$" "$my_start" > "$TMPDIR/budgetowl-restore.LIVE/pid"
deploy/restore.sh "$shared" --replace --safety-out "$work/plain-safety" >"$work/r9a.log" 2>&1 &
restore_pid=$!
for _ in $(seq 1 600); do grep -q '^Signature good' "$work/r9a.log" && break; sleep 0.1; done
kill -0 "$restore_pid" 2>/dev/null && swapped_live=yes || swapped_live=no
mv "$shared" "$work/share-original.dump"; cp "$forgery" "$shared"
set +e; wait "$restore_pid"; code=$?; set -e
check "  (the forgery holds the extra row, and the swap happened while the restore was running)" \
  "$([ -s "$forgery" ] && [ "$swapped_live" = yes ] && grep -q '^Signature good' "$work/r9a.log" \
     && docker compose exec -T db sh -c 'pg_restore --data-only -t accounts -f - 2>/dev/null' < "$forgery" \
        | grep 'Forged Row' >/dev/null && echo ok)"
wait_api || true
check "a restore whose file is swapped on the share after its signature was checked restores the real one (exit $code)" \
  "$([ "$code" = 0 ] && [ "$(account_names "$(token)" || true)" = "$before" ] && echo ok)"
[ "$code" = 0 ] || tail -8 "$work/r9a.log" | sed 's/^/       | /' >&2
check "  ... and a stale private copy from a killed restore was removed at the start" \
  "$([ ! -e "$TMPDIR/budgetowl-restore.STALE1" ] && grep -q 'Removed a private copy left behind' "$work/r9a.log" && echo ok)"
check "  ... and so was one whose pid now belongs to another process (a different start time)" \
  "$([ ! -e "$TMPDIR/budgetowl-restore.REUSED" ] && echo ok)"
check "  ... but one belonging to a running process was left alone" \
  "$([ -f "$TMPDIR/budgetowl-restore.LIVE/pid" ] && echo ok)"
rm -rf "$TMPDIR/budgetowl-restore.LIVE"
check "  ... and the restore's private copy is gone afterwards" \
  "$(find "$TMPDIR" -maxdepth 1 -name 'budgetowl-restore.*' | grep -q . && echo no || echo ok)"

renamed=$(find "$work/forged/renamed" -name 'budgetowl-*.dump' | head -1)
check "the renamed backup restores with --accept-date-mismatch" \
  "$(expect 0 "$work/r9b.log" deploy/restore.sh "$renamed" --replace --accept-date-mismatch --safety-out "$work/plain-safety" && echo ok)"

step "An interrupted restore's leftovers are found, not overwritten"
docker compose stop api web >/dev/null 2>&1
admin_query >/dev/null <<'SQL'
SELECT format('ALTER DATABASE %I RENAME TO budgetowl_restore_previous', :'target') \gexec
SQL
check "restore refuses when the live database is missing but the previous one is there (exit 7)" \
  "$(expect 7 "$work/r8.log" deploy/restore.sh "$plain" --replace && grep -q 'RENAME TO' "$work/r8.log" && echo ok)"
admin_query >/dev/null <<'SQL'
SELECT format('ALTER DATABASE budgetowl_restore_previous RENAME TO %I', :'target') \gexec
SQL
docker compose start api web >/dev/null 2>&1; wait_api || true
check "  ... and after putting it back, the data is there" "$([ "$(account_names "$(token)")" = "$before" ] && echo ok)"
admin_query >/dev/null <<<'CREATE DATABASE budgetowl_restore_failed;'
check "restore refuses while a set-aside budgetowl_restore_failed is still there (exit 7)" \
  "$(expect 7 "$work/r8b.log" deploy/restore.sh "$plain" --replace && grep -q 'budgetowl_restore_failed is still here' "$work/r8b.log" && echo ok)"
admin_query >/dev/null <<<'DROP DATABASE budgetowl_restore_failed;'

step "Disaster: the database volume is destroyed, and the new server has a new signing key"
if quiet docker compose down -v; then ok "down -v (volume deleted)"; else bad "down -v (volume deleted)"; fi
check "volume is gone" "$(docker volume ls -q | grep -qx "${COMPOSE_PROJECT_NAME}_db-data" && echo no || echo ok)"
if quiet docker compose up -d db; then ok "a new, empty database"; else bad "a new, empty database"; fi
export BACKUP_SIGNING_KEY="$work/server2/backup-signing-key"
deploy/backup.sh --print-signing-key >/dev/null 2>&1
check "the old server's backup is refused by default on the new server (exit 6)" \
  "$(expect 6 "$work/r9.log" deploy/restore.sh "$plain" && echo ok)"
if expect 0 "$work/r10.log" deploy/restore.sh "$plain" --signers "$server1_signers"; then
  ok "restore.sh --signers <old server's line> onto the empty install"
else bad "restore.sh --signers <old server's line> onto the empty install"; fi
after=$(account_names "$(token)" || echo "unreadable")
check "the accounts are back, to the fourth decimal ($after)" "$([ "$after" = "$before" ] && echo ok)"
code=$(curl -sS -o /dev/null -w '%{http_code}' -H "Authorization: Bearer $phone_token" "$base/api/accounts")
check "a phone token from before the backup no longer works (got $code)" "$([ "$code" = 401 ] && echo ok)"
role=$(pool_role)
check "the api still connects as budgetowl_app after a restore ($role)" \
  "$([ "$role" = budgetowl_app ] && echo ok)"

step "Encrypted --replace over live data"
add_account "$(token)" "Added After Backup" "1.00" || bad "could not add an account"
if expect 0 "$work/r11.log" deploy/restore.sh "$encrypted" --replace --signers "$server1_signers" \
     --age-identity <(cat "$work/keys/identity.txt"); then
  ok "restore.sh --replace from the age backup, key given as <(cat …)"
else bad "restore.sh --replace from the age backup, key given as <(cat …)"; fi
check "the data is the backup's again ($(account_names "$(token)"))" \
  "$([ "$(account_names "$(token)")" = "$before" ] && echo ok)"
safety=$(find "$work/backups" -name '*-pre-restore.dump*' ! -name '*.sha256' ! -name '*.sig' ! -name '*.meta' -newer "$encrypted" | sort | tail -1)
check "the safety backup is encrypted, like the backup restored ($(basename "${safety:-none}"))" \
  "$(case "$safety" in *.age) echo ok ;; esac)"
check "  ... is mode 0600 and signed by this server" "$([ -n "$safety" ] && [ "$(stat -c %a "$safety")" = 600 ] \
  && ssh-keygen -Y verify -f "$work/server2/backup-signing-key.allowed_signers" -I budgetowl-backup \
       -n budgetowl-backup -s "$safety.sig" < "$safety" >/dev/null 2>&1 && echo ok)"
check "  ... and holds the account added after the backup" "$([ -n "$safety" ] && \
  age -d -i "$work/keys/identity.txt" "$safety" \
  | docker compose exec -T db sh -c 'pg_restore --data-only -t accounts -f - 2>/dev/null' \
  | grep -q 'Added After Backup' && echo ok)"

step "Rollback guard: a backup from a newer version is refused"
# Pretend a later version ran migration 9999, back that up, and try to restore it with this one.
db_query >/dev/null <<'SQL'
INSERT INTO flyway_schema_history
  (installed_rank, version, description, type, script, checksum, installed_by, execution_time, success)
SELECT max(installed_rank) + 1, '9999', 'from the future', 'SQL', 'V9999__from_the_future.sql', 0,
       current_user, 0, true FROM flyway_schema_history;
SQL
mkdir -m 700 "$work/future"
future=$(deploy/backup.sh --out "$work/future" --label future 2>>"$work/backup.log" | tail -1) || future=""
check "the backup's name says schema 9999 ($(basename "${future:-none}"))" \
  "$(basename "${future:-none}" | grep -q -- '-schema9999-future\.dump$' && echo ok)"
db_query >/dev/null <<<"DELETE FROM flyway_schema_history WHERE version = '9999';"
add_account "$(token)" "Still Here" "3.00" || bad "could not add an account"
expected=$(account_names "$(token)" || true)
check "restore refuses a backup newer than this version (exit 5)" \
  "$(expect 5 "$work/r12.log" deploy/restore.sh "$future" --replace && grep -q 'NEWER Nightjar Budget' "$work/r12.log" && echo ok)"
wait_api || true
check "  ... before replacing anything: the data is as it was" \
  "$([ "$(account_names "$(token)" || true)" = "$expected" ] && echo ok)"

step "test-restore.sh: a separate copy, with its own passwords"
# The renamed copy of $plain, so --accept-date-mismatch has to reach restore.sh (and
# --skip-version-check with it) for this to work at all.
if expect 0 "$work/t1.log" env BUDGET_OWL_VERSION="$version" deploy/test-restore.sh "$renamed" \
     --signers "$server1_signers" --port "$test_port" --accept-date-mismatch --skip-version-check; then
  ok "test-restore.sh brings the backup up on :$test_port"
else bad "test-restore.sh brings the backup up on :$test_port"; fi
check "  ... with the backup's accounts there" \
  "$([ "$(account_names "$(token "http://127.0.0.1:$test_port")" "http://127.0.0.1:$test_port" || true)" = "$before" ] && echo ok)"
# Compared inside this script only; neither password is printed.
test_pw=$(docker inspect -f '{{range .Config.Env}}{{println .}}{{end}}' budgetowl-restore-test-db-1 2>/dev/null \
  | sed -n 's/^POSTGRES_PASSWORD=//p')
real_pw=$(sed -n 's/^DB_PASSWORD=//p' "$COMPOSE_ENV_FILES")
check "  ... and with a database password of its own, not this install's" \
  "$([ -n "$test_pw" ] && [ "$test_pw" != "$real_pw" ] && echo ok)"
unset test_pw real_pw
check "  ... while the real one keeps its own data" \
  "$([ "$(account_names "$(token)")" = "$expected" ] && echo ok)"
rm -f "$work/state/budgetowl/restore-test.env"
expect 0 "$work/t3.log" deploy/test-restore.sh --clean || true
check "test-restore.sh --clean takes the copy down even when its settings file has gone" \
  "$(docker ps -a -q --filter label=com.docker.compose.project=budgetowl-restore-test | grep -q . && echo no || echo ok)"
check "  ... and its volume, and only then says so" \
  "$(docker volume ls -q | grep -q '^budgetowl-restore-test_' && echo no || grep -q 'are gone' "$work/t3.log" && echo ok)"
check "test-restore.sh refuses a forged backup too (exit 6)" \
  "$(expect 6 "$work/t2.log" env BUDGET_OWL_VERSION="$version" deploy/test-restore.sh "$attacker_dump" --port "$test_port" && echo ok)"
quiet deploy/test-restore.sh --clean || true

step "Rotation: daily, weekly and monthly, this install's backups only"
mkdir -m 700 "$work/rot"
first=$(deploy/backup.sh --out "$work/rot" 2>/dev/null | tail -1)
instance=$(meta_get "$first.meta" instance)
fake() { # fake <yyyymmdd> <instance> [foreign] — a small stand-in for a nightly backup
  local n="budgetowl-${1}T030000Z-old-schema20.dump" d="${work}/${dir:-rot}"
  printf 'stand-in %s\n' "$1" > "$d/$n"; sha256sum "$d/$n" > "$d/$n.sha256"
  local sha meta_ns=budgetowl-backup-meta key="$BACKUP_SIGNING_KEY"
  sha=$(sha256sum < "$d/$n" | awk '{print $1}')
  # badsha: properly signed, but its .meta vouches for some other file's bytes.
  [ "${3:-}" != badsha ] || sha=$(printf 'some other file' | sha256sum | awk '{print $1}')
  printf 'backup=%s\nsha256=%s\ninstance=%s\npeople=yes\n' "$n" "$sha" "$2" > "$d/$n.meta"
  # oldformat: round 3's .meta, signed in the backup namespace and with no sha256.
  if [ "${3:-}" = oldformat ]; then
    printf 'backup=%s\ninstance=%s\npeople=yes\n' "$n" "$2" > "$d/$n.meta"; meta_ns=budgetowl-backup
  fi
  # "foreign": signed, but by a key that is not this server's, so a .sig is there to be fooled by.
  [ "${3:-}" != foreign ] || key="$work/attacker-key/key"
  ssh-keygen -Y sign -q -f "$key" -n budgetowl-backup "$d/$n" </dev/null
  ssh-keygen -Y sign -q -f "$key" -n "$meta_ns" "$d/$n.meta" </dev/null
}
for d in 20261120 20261119 20261110 20261015 20260915 20260815 20260701 20260702; do fake "$d" "$instance"; done
fake 20260501 0000000000000000            # another install's, signed by this server
fake 20260601 "$instance" foreign        # claims to be ours, signed by another key
fake 20260602 "$instance" badsha         # signed by us, but its .meta is for different bytes
fake 20260603 "$instance" oldformat      # a round-3 backup: never pruned
fake 20261399 "$instance"                 # no such date
if expect 0 "$work/rot.log" deploy/backup.sh --out "$work/rot" --keep 2 --keep-weekly 3 --keep-monthly 4; then
  rot_ok=ok; else rot_ok=no; fi
# Exit 0 AND the backup's path as the last line: "Done" alone is printed before rotation starts.
check "a nightly run with an impossible date in the folder still succeeds, rotation included" \
  "$([ "$rot_ok" = ok ] && tail -1 "$work/rot.log" | grep -q '/rot/budgetowl-.*\.dump$' && echo ok)"
survivors=$(find "$work/rot" -name 'budgetowl-*.dump' -printf '%f\n' | sort | tr '\n' ' ')
# The policy, computed independently from the names the check made (all existed before the prune).
expected_survivors=$(python3 - "$instance" "$first" "$(sed -n 's/^Backing up to //p' "$work/rot.log")" <<'PY'
import datetime, os, sys
inst, first, second = sys.argv[1], os.path.basename(sys.argv[2]), os.path.basename(sys.argv[3])
fakes = ["20261120", "20261119", "20261110", "20261015", "20260915", "20260815", "20260701", "20260702"]
mine = sorted([first, second] + ["budgetowl-%sT030000Z-old-schema20.dump" % d for d in fakes], reverse=True)
keep, weeks, months = set(mine[:2]), [], []
for n in mine:
    day = datetime.date(int(n[10:14]), int(n[14:16]), int(n[16:18]))
    w, m = day.isocalendar()[:2], n[10:16]
    if w not in weeks and len(weeks) < 3: weeks.append(w); keep.add(n)
    if m not in months and len(months) < 4: months.append(m); keep.add(n)
# Never touched: another install's, one this server did not sign, one with no real date.
for d in ("20260501", "20260601", "20260602", "20260603", "20261399"):
    keep.add("budgetowl-%sT030000Z-old-schema20.dump" % d)
print(" ".join(sorted(keep)) + " ")
PY
)
check "keeps exactly the newest 2, one a week for 3 weeks, one a month for 4 months, and nothing it cannot vouch for" \
  "$([ "$survivors" = "$expected_survivors" ] && echo ok)"
[ "$survivors" = "$expected_survivors" ] || printf '       got:    %s\n       wanted: %s\n' "$survivors" "$expected_survivors"
check "  ... and removed each pruned backup's .sha256, .sig, .meta and .meta.sig with it" \
  "$([ ! -e "$work/rot/budgetowl-20260701T030000Z-old-schema20.dump.meta" ] \
     && [ ! -e "$work/rot/budgetowl-20260701T030000Z-old-schema20.dump.meta.sig" ] \
     && [ ! -e "$work/rot/budgetowl-20260701T030000Z-old-schema20.dump.sig" ] && echo ok)"

mkdir -m 700 "$work/rot2"
dir=rot2 fake 20261101 ffffffffffffffff
dir=rot2 fake 20261001 "$instance"
expect 0 "$work/rot2.log" deploy/backup.sh --out "$work/rot2" --keep 1 || true
check "nothing is rotated away when the newest earlier backup is from a different install" \
  "$([ -f "$work/rot2/budgetowl-20261001T030000Z-old-schema20.dump" ] && grep -q 'different' "$work/rot2.log" && echo ok)"

mkdir -m 700 "$work/rot3"
dir=rot3 fake 20261101 "$instance" foreign
dir=rot3 fake 20261001 "$instance"
expect 0 "$work/rot3.log" deploy/backup.sh --out "$work/rot3" --keep 1 || true
check "  ... or when it is one this server did not sign" \
  "$([ -f "$work/rot3/budgetowl-20261001T030000Z-old-schema20.dump" ] && grep -q 'not signed by this one' "$work/rot3.log" && echo ok)"

mkdir -m 700 "$work/rot4"
dir=rot4 fake 20991231 ffffffffffffffff
dir=rot4 fake 20261001 "$instance"
expect 0 "$work/rot4.log" deploy/backup.sh --out "$work/rot4" --keep 1 || true
check "  ... and a name dated in the future is neither counted nor removed" \
  "$([ -f "$work/rot4/budgetowl-20991231T030000Z-old-schema20.dump" ] && [ ! -f "$work/rot4/budgetowl-20261001T030000Z-old-schema20.dump" ] && echo ok)"

mkdir -m 700 "$work/rot5"
# Someone who can write to the key's folder swaps the .pub for their own and signs two backups.
cp "$BACKUP_SIGNING_KEY.pub" "$work/real-key.pub"; cp "$work/attacker-key/key.pub" "$BACKUP_SIGNING_KEY.pub"
dir=rot5 fake 20261101 "$instance" foreign
dir=rot5 fake 20261002 "$instance" foreign
# ssh-keygen -Y sign itself refuses a .pub that does not match the key, so the backup stops before
# rotation is reached; rotation also derives the public half from the private key (belt and braces).
expect 1 "$work/rot5.log" deploy/backup.sh --out "$work/rot5" --keep 1 || true
cp "$work/real-key.pub" "$BACKUP_SIGNING_KEY.pub"
check "  ... and a .pub swapped beside the signing key stops the backup, and rotates nothing away" \
  "$(grep -q "doesn't match" "$work/rot5.log" && [ -f "$work/rot5/budgetowl-20261002T030000Z-old-schema20.dump" ] \
     && [ -f "$work/rot5/budgetowl-20261101T030000Z-old-schema20.dump" ] && echo ok)"

step "Resources"
mapfile -t ids < <(docker compose ps -q)
docker stats --no-stream --format '  {{.Name}}: {{.MemUsage}}' "${ids[@]}" 2>/dev/null || true
printf '  database on disk: %s\n' \
  "$(docker compose exec -T db du -sh /var/lib/postgresql/data 2>/dev/null | cut -f1)"
printf '  backup size: %s\n' "$(du -h "$plain" | cut -f1)"

echo
if [ "$failed" -eq 0 ]; then echo "deploy check PASSED"; else echo "deploy check FAILED"; fi
exit "$failed"
