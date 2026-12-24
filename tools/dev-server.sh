#!/usr/bin/env bash
# Start and stop the Angular dev server for a script's own run, without leaking it.
#
#   . tools/dev-server.sh           # in a script: dev_server_start / dev_server_stop
#   tools/dev-server.sh --selfcheck # prove a stop frees the port, with no app needed
#
# The server runs in its OWN PROCESS GROUP and the whole group is stopped. `( npm start ) &` with
# `kill $!` leaks: $! is the subshell, npm spawns `sh -c ng serve`, which spawns `ng serve`, and
# SIGTERM to the subshell leaves both running, reparented to init, still holding the port. They
# also keep every file descriptor they inherited, so a leaked server started under
# `flock /tmp/budgetowl-ui.lock` held that lock for an hour on 2026-12-24 and served its build to
# other worktrees' runs. tools/ui-check.sh learnt this on 2026-11-22; userguide-capture.sh had not.

DEV_SERVER_PGID=""

# dev_server_start <log file> <command>: runs <command> with sh, as the leader of a new group.
dev_server_start() {
  setsid sh -c "$2" >"$1" 2>&1 &
  DEV_SERVER_PGID=$!
}

# dev_server_stop <url>: stops the whole group, then waits up to 15 s for <url> to stop answering.
# Returns 1, and says so, if it still answers: a leak, or something else on the port.
dev_server_stop() {
  [ -n "$DEV_SERVER_PGID" ] || return 0
  # A negative pid is the process group: setsid made the child its leader, so they are one number.
  kill -- "-$DEV_SERVER_PGID" 2>/dev/null
  DEV_SERVER_PGID=""
  for _ in $(seq 1 15); do
    curl -fsS --max-time 1 "$1" >/dev/null 2>&1 || return 0
    sleep 1
  done
  echo "The dev server this run started is still answering on $1 after it was stopped." >&2
  echo "Stop it before the next run: pkill -f 'ng serve'" >&2
  return 1
}

# Refuses to start a server where one already answers: it would be somebody else's build.
dev_server_refuse_existing() {
  if curl -fsS --max-time 2 "$1" >/dev/null 2>&1; then
    echo "--serve was asked for, but something is already serving $1." >&2
    echo "That is usually a dev server leaked by an earlier run, and this run would use ITS" >&2
    echo "build, not yours, so it is refused. Stop it and try again: pkill -f 'ng serve'" >&2
    return 1
  fi
}

if [ "${BASH_SOURCE[0]}" = "$0" ]; then
  set -uo pipefail
  [ "${1:-}" = "--selfcheck" ] || { sed -n '2,5p' "$0" | sed 's/^# \{0,1\}//'; exit 2; }
  command -v python3 >/dev/null || { echo "the self-check needs python3" >&2; exit 1; }
  port=$((40000 + RANDOM % 20000))
  url="http://127.0.0.1:$port/"
  log=$(mktemp)
  trap 'rm -f "$log"' EXIT
  # Shaped like npm start: a shell whose CHILD holds the port, so killing only the shell leaks it.
  dev_server_start "$log" "python3 -m http.server $port --bind 127.0.0.1 & wait"
  for _ in $(seq 1 30); do curl -fsS --max-time 1 "$url" >/dev/null 2>&1 && break; sleep 0.2; done
  if ! curl -fsS --max-time 1 "$url" >/dev/null 2>&1; then
    echo "FAIL: the stand-in server never answered on $url" >&2; exit 1
  fi
  # The control: killing only the shell, as the old code did, must leave the port answering, or
  # this stand-in is not shaped like npm start and proves nothing.
  kill "$DEV_SERVER_PGID" 2>/dev/null
  sleep 1
  if ! curl -fsS --max-time 1 "$url" >/dev/null 2>&1; then
    kill -- "-$DEV_SERVER_PGID" 2>/dev/null
    echo "FAIL: the stand-in stopped with its shell, so it cannot show a leak" >&2; exit 1
  fi
  echo "ok: killing only the shell leaves the port answering (the old leak)"
  if dev_server_stop "$url" 2>/dev/null; then
    echo "ok: the stand-in server's whole group stopped and $url is free"
  else
    pkill -f "http.server $port" 2>/dev/null
    echo "FAIL: $url still answered after dev_server_stop" >&2; exit 1
  fi
  if dev_server_refuse_existing "$url" 2>/dev/null; then
    echo "ok: a free port is not refused"
  else
    echo "FAIL: a free port was refused" >&2; exit 1
  fi
fi
