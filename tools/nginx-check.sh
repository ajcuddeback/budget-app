#!/usr/bin/env bash
# Sends a request body just under and just over the import cap through the REAL frontend/nginx.conf,
# in the nginx image the frontend ships on (docs/features/file-import.md rule 3, layer a).
#
# Why this exists: nginx's default client_max_body_size is 1 MiB, and a statement of up to 5 MiB is
# ~7 MiB as base64 in JSON. Without the `location /api/imports` block every real import would get
# nginx's own 413 page — and `ng serve`'s proxy would never show it. A limit in a config file is a
# claim; this is the evidence (docs/memory/gotchas.md, "a tool that silently discards unknown
# configuration").
#
# A stand-in upstream named `api` runs beside it on a private Docker network, so the config's
# resolver and proxy_pass are exercised as Compose would: under the cap the body reaches it (200),
# over the cap nginx answers 413 with the API's own problem code — with and without Content-Length
# — and other /api routes keep the 1 MiB default.
#
# It also proves invitation links never reach nginx's logs: the access log drops every request that
# carries one (in the path, the query or the Referer) while still logging ordinary requests, and an
# upstream failure on the accept route writes no error line with the token in it.
set -euo pipefail
cd "$(dirname "$0")/.."

image=$(sed -n 's/^FROM \(nginx:[^ ]*\).*/\1/p' frontend/Dockerfile | head -1)
[ -n "$image" ] || { echo "could not read the nginx image from frontend/Dockerfile" >&2; exit 1; }

name="budgetowl-nginx-check-$$"
upstream="budgetowl-nginx-check-api-$$"
network="budgetowl-nginx-check-$$"
work=$(mktemp -d)
trap 'docker rm -f "$name" "$upstream" >/dev/null 2>&1 || true; docker network rm "$network" >/dev/null 2>&1 || true; rm -rf "$work"' EXIT

# The stand-in API: accepts any body of any size and answers 200, reading it all.
cat > "$work/api.conf" <<'CONF'
server {
    listen 8080;
    client_max_body_size 0;
    location / { proxy_pass http://127.0.0.1:8081; }
}
server {
    listen 8081;
    client_max_body_size 0;
    location / { return 200 'upstream'; }
}
CONF
chmod 644 "$work/api.conf"

docker network create "$network" >/dev/null
docker run -d --rm --name "$upstream" --network "$network" --network-alias api \
  -v "$work/api.conf:/etc/nginx/conf.d/default.conf:ro" "$image" >/dev/null
docker run -d --rm --name "$name" --network "$network" \
  -v "$PWD/frontend/nginx.conf:/etc/nginx/conf.d/default.conf:ro" \
  -p 127.0.0.1::8080 "$image" >/dev/null
docker exec "$name" nginx -t -q

port=$(docker port "$name" 8080/tcp | head -1 | sed 's/.*://')
for _ in $(seq 1 50); do
  curl -s -o /dev/null "http://127.0.0.1:$port/index.html" && break
  sleep 0.1
done

body() { # body <bytes> <file>
  head -c "$1" /dev/zero | tr '\0' 'A' > "$2"
}
status() { # status <path> <file> [curl args...]
  local path="$1" file="$2"; shift 2
  curl -s -o "$work/out" -w '%{http_code}' -X POST -H 'Content-Type: application/json' \
    --data-binary "@$file" "$@" "http://127.0.0.1:$port$path"
}

failed=0
check() { # check <label> <condition-result>
  if [ "$2" = ok ]; then printf '  ok   %s\n' "$1"; else printf '  FAIL %s\n' "$1"; failed=1; fi
}

body $((7 * 1024 * 1024 - 4096)) "$work/under"
body $((7 * 1024 * 1024 + 1)) "$work/over"
body $((1024 * 1024 + 4096)) "$work/elsewhere"

code=$(status /api/imports/preview "$work/under")
check "just under the cap reaches the API (got $code)" "$([ "$code" = 200 ] && echo ok)"

code=$(status /api/imports/preview "$work/under" -H 'Transfer-Encoding: chunked')
check "just under the cap, chunked, reaches the API (got $code)" "$([ "$code" = 200 ] && echo ok)"

code=$(status /api/imports/preview "$work/over")
check "just over the cap is 413 (got $code)" "$([ "$code" = 413 ] && echo ok)"
check "  ... with the API's own problem code" "$(grep -q '"code":"import-file-too-large"' "$work/out" && echo ok)"

code=$(status /api/imports "$work/over" -H 'Transfer-Encoding: chunked')
check "just over the cap with no Content-Length is 413 (got $code)" "$([ "$code" = 413 ] && echo ok)"

code=$(status /api/accounts "$work/elsewhere")
check "every other route keeps the 1 MiB default (got $code)" "$([ "$code" = 413 ] && echo ok)"

spooled=$(docker exec "$name" sh -c 'find /var/cache/nginx /tmp -type f 2>/dev/null | wc -l')
check "nothing spooled to /var/cache/nginx ($spooled files)" "$([ "$spooled" -eq 0 ] && echo ok)"

# A spooled body is deleted when the request ends, so an empty directory afterwards proves little.
# nginx says so in its error log at the moment it does it: "a client request body is buffered to a
# temporary file". With proxy_request_buffering off on /api/imports, that line never appears for
# an import, however large the body. (Found by sabotage: turning buffering back on passed the
# directory check above.)
buffered=$(docker logs "$name" 2>&1 | grep -c 'buffered to a temporary file' || true)
check "no import body was buffered to a temporary file ($buffered log lines)" \
  "$([ "$buffered" -eq 0 ] && echo ok)"

# Invitation links are credentials (security-model.md, "Logging and errors"). Each request below
# carries a token-shaped marker; none may appear in the container's output, stdout or stderr. The
# ordinary requests must, or the log being empty would pass this vacuously.
token="InviteTokenCheck$$"
logs() { docker logs "$name" 2>&1; }
get() { curl -s -o /dev/null "$@"; }

get "http://127.0.0.1:$port/join/${token}A"
get -X POST -H 'Content-Type: application/json' --data '{}' \
  "http://127.0.0.1:$port/api/invitations/${token}B/accept"
get "http://127.0.0.1:$port/JOIN/${token}C"
get "http://127.0.0.1:$port//join/${token}D"
get "http://127.0.0.1:$port/sign-in?returnUrl=%2Fjoin%2F${token}E"
get -H "Referer: http://budgetowl.local/join/${token}F" "http://127.0.0.1:$port/index.html"
get "http://127.0.0.1:$port/index.html?ordinary-$$"
# A request line too long for nginx's buffers is a 414 with an empty $request_uri, but still logged.
get "http://127.0.0.1:$port/join/${token}L?x=$(head -c 9000 /dev/zero | tr '\0' a)"
get "http://127.0.0.1:$port/api/accounts?ordinary-$$"
sleep 0.5

leaked=$(logs | grep -c "$token" || true)
check "no invitation link in the access log ($leaked lines)" "$([ "$leaked" -eq 0 ] && echo ok)"
check "  ... while ordinary requests are still logged" \
  "$([ "$(logs | grep -c "ordinary-$$")" -ge 2 ] && echo ok)"

# The document every SPA route is served from carries the server's security headers as well as
# its own Cache-Control. A location's own add_header used to drop them all: no CSP on the app, and
# no Referrer-Policy, so the browser sent the join link as the Referer on every request the page
# made, and nginx copies a Referer into its error log.
header() { # header <path> <name> -> its value, or "DUPLICATED" if sent more than once
  local values
  values=$(curl -s -D - -o /dev/null "http://127.0.0.1:$port$1" | tr -d '\r' \
    | { grep -i "^$2:" || true; } | sed 's/^[^:]*: *//')
  if [ "$(printf '%s' "$values" | grep -c '')" -gt 1 ]; then echo DUPLICATED; else echo "$values"; fi
}
for path in "/join/${token}R" / /index.html; do
  check "$path sends Referrer-Policy: no-referrer" \
    "$([ "$(header "$path" Referrer-Policy)" = no-referrer ] && echo ok)"
  check "$path sends the CSP" \
    "$(header "$path" Content-Security-Policy | grep -q "script-src 'self';" && echo ok)"
  check "$path sends nosniff and COOP" \
    "$([ "$(header "$path" X-Content-Type-Options)" = nosniff ] \
        && [ "$(header "$path" Cross-Origin-Opener-Policy)" = same-origin ] && echo ok)"
  # With add_header_inherit merge a location ADDS to the server's headers, so one that set its own
  # CSP would send two, and a browser enforces both.
  # Captured first: `grep -q` in a pipe exits on the first match, the writer dies of SIGPIPE, and
  # under pipefail that read as "no match" and passed.
  values=$(for h in Content-Security-Policy Referrer-Policy X-Content-Type-Options \
             Cross-Origin-Opener-Policy Cache-Control; do header "$path" "$h"; done)
  check "$path sends each of them once" "$(grep -q DUPLICATED <<<"$values" || echo ok)"
  check "$path is still never cached" \
    "$([ "$(header "$path" Cache-Control)" = no-cache ] && echo ok)"
done

# An upstream failure is logged at `error` with the request line. Take the API away, then show
# that such a line is written for an ordinary route and not for the accept route.
docker rm -f "$upstream" >/dev/null
get -X POST -H 'Content-Type: application/json' --data '{}' \
  "http://127.0.0.1:$port/api/invitations/${token}G/accept"
get "http://127.0.0.1:$port/api/accounts?upstream-gone-$$"
sleep 0.5
check "an upstream failure on an ordinary route is in the error log" \
  "$(logs | grep "upstream-gone-$$" | grep -q '\[error\]' && echo ok)"
leaked=$(logs | grep -c "$token" || true)
check "an upstream failure on the accept route logs no link ($leaked lines)" \
  "$([ "$leaked" -eq 0 ] && echo ok)"

exit "$failed"
