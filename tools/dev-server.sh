#!/usr/bin/env bash
# Start and stop the Angular dev server for a script's own run, without leaking it.
#
#   . tools/dev-server.sh           # in a script: dev_server_start / dev_server_stop
#   tools/dev-server.sh --selfcheck # prove a stop frees the port, with no app needed
#
# The server runs in its OWN PROCESS GROUP and the whole group is stopped. `( npm start ) &` with
# `kill $!` leaks: $! is the subshell, npm spawns `sh -c ng serve`, which spawns `ng serve`, and
# SIGTERM to the subshell leaves both running, reparented to init, still holding the port and every
# file descriptor they inherited, a caller's flock included. See docs/memory/gotchas.md.

DEV_SERVER_PGID=""

# The port a URL names, for messages: http://localhost:4200/ -> 4200.
dev_server_port() {
  local rest=${1#*://}
  rest=${rest%%/*}
  case "$rest" in
    *:*) echo "${rest##*:}" ;;
    *) case "$1" in https://*) echo 443 ;; *) echo 80 ;; esac ;;
  esac
}

# dev_server_start <log file> <directory> [command...]: runs the command (default `npm start`) in
# <directory>, as the leader of a new process group. The directory is an argument, never part of
# a command string, so no path is ever parsed by a shell.
dev_server_start() {
  local log=$1 dir=$2
  shift 2
  [ $# -gt 0 ] || set -- npm start
  setsid sh -c 'cd "$1" && shift && exec "$@"' sh "$dir" "$@" >"$log" 2>&1 &
  DEV_SERVER_PGID=$!
}

# dev_server_stop <url>: stops the whole group, then waits up to 15 s for <url> to stop answering.
# Returns 1, and says so, if it still answers: a leak, or something else on the port.
dev_server_stop() {
  local group=$DEV_SERVER_PGID
  [ -n "$group" ] || return 0
  DEV_SERVER_PGID=""
  # A negative pid is the process group: setsid made the child its leader, so they are one number.
  # Signal 0 asks only whether the group still has a member; a group that has gone is not killed.
  if kill -0 -- "-$group" 2>/dev/null; then
    kill -- "-$group" 2>/dev/null
  fi
  for _ in $(seq 1 15); do
    curl -fsS --max-time 1 "$1" >/dev/null 2>&1 || return 0
    sleep 1
  done
  local port
  port=$(dev_server_port "$1")
  echo "Port $port still answers after this run stopped its dev server (process group $group)." >&2
  echo "Stop that group before the next run: kill -- -$group" >&2
  echo "If the group has gone, see what holds the port: ss -ltnp 'sport = :$port'" >&2
  return 1
}

# Refuses to start a server where one already answers: it would be somebody else's build.
dev_server_refuse_existing() {
  if curl -fsS --max-time 2 "$1" >/dev/null 2>&1; then
    local port
    port=$(dev_server_port "$1")
    echo "--serve was asked for, but something already answers on port $port." >&2
    echo "That is usually a dev server leaked by an earlier run, and this run would use ITS" >&2
    echo "build, not yours, so it is refused. See what holds the port and stop its process" >&2
    echo "group: ss -ltnp 'sport = :$port', then kill -- -<its group id>" >&2
    return 1
  fi
}

if [ "${BASH_SOURCE[0]}" = "$0" ]; then
  set -uo pipefail
  [ "${1:-}" = "--selfcheck" ] || { sed -n '2,5p' "$0" | sed 's/^# \{0,1\}//'; exit 2; }
  command -v python3 >/dev/null || { echo "the self-check needs python3" >&2; exit 1; }
  port=$((40000 + RANDOM % 20000))
  url="http://127.0.0.1:$port/"
  work=$(mktemp -d)
  stand_in=""
  # Every exit path stops the stand-in's whole group, whatever failed first.
  trap '[ -n "$stand_in" ] && kill -- "-$stand_in" 2>/dev/null; rm -rf "$work"' EXIT
  # Shaped like npm start: a shell whose CHILD holds the port, so killing only the shell leaks it.
  dev_server_start "$work/log" "$work" \
    sh -c "python3 -m http.server $port --bind 127.0.0.1 & wait"
  stand_in=$DEV_SERVER_PGID
  for _ in $(seq 1 30); do curl -fsS --max-time 1 "$url" >/dev/null 2>&1 && break; sleep 0.2; done
  if ! curl -fsS --max-time 1 "$url" >/dev/null 2>&1; then
    echo "FAIL: the stand-in server never answered on $url" >&2; exit 1
  fi
  # The control: killing only the shell, as the old code did, must leave the port answering, or
  # this stand-in is not shaped like npm start and proves nothing.
  kill "$stand_in" 2>/dev/null
  sleep 1
  if ! curl -fsS --max-time 1 "$url" >/dev/null 2>&1; then
    echo "FAIL: the stand-in stopped with its shell, so it cannot show a leak" >&2; exit 1
  fi
  echo "ok: killing only the shell leaves the port answering (the old leak)"
  if dev_server_refuse_existing "$url" 2>/dev/null; then
    echo "FAIL: a port that answers was not refused" >&2; exit 1
  fi
  echo "ok: a port that already answers is refused"
  if ! dev_server_stop "$url" 2>/dev/null; then
    echo "FAIL: $url still answered after dev_server_stop" >&2; exit 1
  fi
  stand_in=""
  echo "ok: the stand-in server's whole group stopped and $url is free"
  if ! dev_server_refuse_existing "$url" 2>/dev/null; then
    echo "FAIL: a free port was refused" >&2; exit 1
  fi
  echo "ok: a free port is not refused"
  DEV_SERVER_PGID=99999999
  if ! dev_server_stop "$url" 2>/dev/null; then
    echo "FAIL: stopping a group that has gone was not a quiet no-op" >&2; exit 1
  fi
  echo "ok: a group that has already gone is left alone"
fi
