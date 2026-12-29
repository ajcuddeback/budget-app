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
# It also proves that the access and error logs keep invitation tokens out (#157), and the access
# log what a person searched for.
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

# Invitation links (#157). The token is in the path of the page and of the API call, so the access
# log must not write either, nor a Referer, nor a token in a query string; the join page must tell
# the browser not to send its URL as a Referer; and the error log must not name the accept route's
# request line when the API is down. Calendar links get the same error-log check. The token is
# fake: the alphabet and length of a real one.
fake=$(printf 'Q%.0s' $(seq 1 43))
headers=$(curl -s -D - -o /dev/null "http://127.0.0.1:$port/join/$fake")
check "the join page says Referrer-Policy: no-referrer" \
  "$(printf '%s' "$headers" | grep -qi '^referrer-policy: no-referrer' && echo ok)"
curl -s -o /dev/null -X POST -H 'Content-Type: application/json' --data '{}' \
  "http://127.0.0.1:$port/api/invitations/$fake/accept"
curl -s -o /dev/null "http://127.0.0.1:$port/api/accounts?page=1&token=$fake"
# What a person types into a search is spending, not a credential, but it stays out of the log the
# same way: the payee search, the ledger's search and the log viewer's. The marker is a payee name.
typed_marker=GracesBookshopMarker
for path in "/api/transactions/payee-choices?typed=$typed_marker" \
  "/api/transactions?page=0&size=50&search=$typed_marker&from=2026-08-01" \
  "/api/admin/logs?page=0&q=$typed_marker"; do
  curl -s -o /dev/null "http://127.0.0.1:$port$path"
done
curl -s -o /dev/null -H "Referer: http://127.0.0.1:$port/join/$fake" "http://127.0.0.1:$port/index.html"
curl -s -o /dev/null "http://127.0.0.1:$port//join/$fake"
curl -s -o /dev/null -X POST -H 'Content-Type: application/json' --data '{}' \
  "http://127.0.0.1:$port/api//invitations/$fake/accept"
# A calendar link (ADR-0075): a method other than GET is denied, which nginx writes to its error log.
curl -s -o /dev/null -X PROPFIND "http://127.0.0.1:$port/cal/$fake.ics"
docker stop "$upstream" >/dev/null
curl -s -o /dev/null -X POST -H 'Content-Type: application/json' --data '{}' \
  "http://127.0.0.1:$port/api/invitations/$fake/accept"
curl -s -o /dev/null "http://127.0.0.1:$port/cal/$fake.ics"
logged=$(docker logs "$name" 2>&1)
# Pattern matches, not grep -q in a pipe: under pipefail an early exit would read as "absent".
case "$logged" in *'"GET /join/[redacted] '*) redacted=ok ;; *) redacted= ;; esac
check "the access log still writes requests, redacted" "$redacted"
case "$logged" in *"$fake"*) absent= ;; *) absent=ok ;; esac
check "no invitation or calendar token in the access or error log" "$absent"
case "$logged" in *"$typed_marker"*) unsearched= ;; *) unsearched=ok ;; esac
check "no searched-for text (typed=, search=, q=) in the access log" "$unsearched"

exit "$failed"
