#!/usr/bin/env bash
# The built app must run under the CSP frontend/nginx.conf sends (security-model.md, "Headers and
# transport"). Two things break that, and no other check notices either:
#
#   1. An inline script, or an on*= handler, in the built index.html. `script-src 'self'` blocks it.
#      Angular's critical-CSS inlining adds one (it swaps the stylesheet from media="print" to
#      "all"), which is why angular.json sets inlineCritical: false: with it, production is
#      unstyled while ng serve, which sends no CSP, looks fine.
#   2. 'unsafe-inline' or 'unsafe-eval' in script-src, the obvious wrong fix for 1.
#
# Usage: tools/csp-check.sh [<built index.html>]   (default: frontend/dist/frontend/browser/index.html)
#        tools/csp-check.sh --selfcheck            prove it fails on what it should
set -euo pipefail
cd "$(dirname "$0")/.."

check_html() { # check_html <file> -> prints offending tags, exit 1 if any
  node -e '
    const html = require("fs").readFileSync(process.argv[1], "utf8");
    const bad = [];
    for (const m of html.matchAll(/<script\b([^>]*)>/gi)) {
      if (!/\bsrc\s*=/i.test(m[1])) bad.push(m[0]);
    }
    for (const m of html.matchAll(/<[a-z][^>]*\son[a-z]+\s*=[^>]*>/gi)) bad.push(m[0]);
    for (const tag of bad) console.log("    " + tag.slice(0, 120));
    process.exit(bad.length ? 1 : 0);
  ' "$1"
}

check_policy() { # check_policy <nginx.conf>
  local script_src
  script_src=$(sed -n "s/.*Content-Security-Policy \"[^\"]*\(script-src [^;\"]*\).*/\1/p" "$1")
  [ -n "$script_src" ] || { echo "    no script-src found in $1"; return 1; }
  if grep -qE "'unsafe-(inline|eval)'" <<<"$script_src"; then
    echo "    $script_src"
    return 1
  fi
}

if [ "${1:-}" = "--selfcheck" ]; then
  work=$(mktemp -d)
  trap 'rm -rf "$work"' EXIT
  failed=0
  expect() { # expect <pass|fail> <label> <command...>
    local want="$1" label="$2"; shift 2
    if "$@" >/dev/null 2>&1; then got=pass; else got=fail; fi
    if [ "$got" = "$want" ]; then printf '  ok   %s\n' "$label"; else printf '  FAIL %s\n' "$label"; failed=1; fi
  }
  printf '<html><head><script src="main.js" type="module"></script></head></html>' > "$work/ok.html"
  printf '<html><head><script>document.title="x"</script></head></html>' > "$work/inline.html"
  printf '<link rel="stylesheet" href="s.css" media="print" onload="this.media=%s">' "'all'" > "$work/onload.html"
  printf 'add_header Content-Security-Policy "default-src %s; script-src %s; style-src %s" always;\n' \
    "'self'" "'self'" "'self' 'unsafe-inline'" > "$work/ok.conf"
  printf 'add_header Content-Security-Policy "default-src %s; script-src %s %s" always;\n' \
    "'self'" "'self'" "'unsafe-inline'" > "$work/bad.conf"
  expect pass "a page with only external scripts passes" check_html "$work/ok.html"
  expect fail "an inline <script> fails" check_html "$work/inline.html"
  expect fail "an onload= handler fails" check_html "$work/onload.html"
  expect pass "style-src 'unsafe-inline' alone passes" check_policy "$work/ok.conf"
  expect fail "script-src 'unsafe-inline' fails" check_policy "$work/bad.conf"
  exit "$failed"
fi

index="${1:-frontend/dist/frontend/browser/index.html}"
[ -f "$index" ] || { echo "no built index.html at $index — build the frontend first" >&2; exit 1; }
status=0
if ! check_html "$index"; then
  echo "  the built index.html has an inline script or handler, which the CSP blocks" >&2
  status=1
fi
if ! check_policy frontend/nginx.conf; then
  echo "  frontend/nginx.conf allows inline or eval'd script" >&2
  status=1
fi
exit "$status"
