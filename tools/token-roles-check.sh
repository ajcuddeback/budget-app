#!/usr/bin/env bash
# Components read colour ROLES, never a ramp step (design/README.md, "Direction A tokens").
#
#   tools/token-roles-check.sh              check frontend/src and mobile/lib
#   tools/token-roles-check.sh --selfcheck  prove the check refuses what it should
#
# It also checks that the web sheet still carries every declaration of design/tokens/warm.css, the
# source it is copied from: a value changed in one and not the other is how the two drift.
#
# A ramp (--olive-700, --cream-200, the 0.8.0 --color-neutral-500 …) exists only to feed a role in
# frontend/src/styles/tokens.css. A component that reads one directly is right in one theme only:
# ramps do not change with the theme, roles do. That is how 0.8.0's Insights drew a 2.5:1 line on
# the dark card. On the phone the same rule covers RampTokens outside lib/core/theme/.
set -euo pipefail
cd "$(dirname "$0")/.."

# The ramp names: direction A's five, and 0.8.0's three (removed in phase 0; a revert would bring
# them back, so they stay refused).
WEB_RAMP='var\(--(olive|apricot|cream|stone|cocoa)-[0-9]+\)|var\(--color-(neutral|accent|accent-2)-[0-9]{3}\)'
# The 0.8.0 names that phase 0 aliased onto the roles. Phase 8 deleted the aliases, so a read of
# one draws nothing; the metal colours keep their 0.8.0 names on purpose and are not here.
OLD_NAMES='var\(--(color-(bg|surface|card|text|muted|divider|accent|accent-2|accent-text|accent-text-hover|accent-2-text|primary|primary-hover|primary-active|on-primary|goal-track)|field-border|font-heading|font-heading-weight|shadow-(sm|md|lg))[,)]'
PHONE_RAMP='RampTokens\.'

# check <web-dir> <tokens-sheet> <phone-dir> <phone-theme-dir>: prints offenders, fails if any.
check() {
  local web="$1" sheet="$2" phone="$3" theme="$4" found=0
  if [ -d "$web" ]; then
    if grep -rnE "$WEB_RAMP" "$web" --include='*.css' --include='*.ts' --include='*.html' \
         | grep -v "^$sheet:"; then
      found=1
    fi
    if grep -rnE "$OLD_NAMES" "$web" --include='*.css' --include='*.ts' --include='*.html'; then
      echo "A 0.8.0 token name (above) no longer exists: read its role (design/README.md, Mapping)." >&2
      found=1
    fi
  fi
  if [ -d "$phone" ]; then
    if grep -rnE "$PHONE_RAMP" "$phone" --include='*.dart' | grep -v "^$theme/"; then
      found=1
    fi
  fi
  if [ "$found" -ne 0 ]; then
    echo "A component reads a ramp token directly (above). Read a role instead: --surface, --ink," >&2
    echo "--brand, --negative, --chart-1 … (design/README.md, Direction A tokens)." >&2
    return 1
  fi
}

if [ "${1:-}" = "--selfcheck" ]; then
  tmp=$(mktemp -d)
  trap 'rm -rf "$tmp"' EXIT
  mkdir -p "$tmp/web/styles" "$tmp/web/app" "$tmp/phone/core/theme" "$tmp/phone/features"
  printf ':root { --olive-700: #56633f; --brand: var(--olive-700); }\n' >"$tmp/web/styles/tokens.css"
  printf '.ok { color: var(--brand); stroke: var(--color-metal-gold); }\n' >"$tmp/web/app/ok.css"
  printf 'const a = RampTokens.olive700;\n' >"$tmp/phone/core/theme/app_theme.dart"
  printf 'final b = context.colors.brand;\n' >"$tmp/phone/features/ok.dart"
  args=("$tmp/web" "$tmp/web/styles/tokens.css" "$tmp/phone" "$tmp/phone/core/theme")
  check "${args[@]}" >/dev/null 2>&1 || { echo "selfcheck: a clean tree was refused" >&2; exit 1; }
  for bad in 'color: var(--olive-700);' 'background: var(--cream-200);' \
             'stroke: var(--color-accent-2-600);' 'color: var(--color-neutral-500);' \
             'color: var(--color-muted);' 'border-color: var(--field-border);' \
             'box-shadow: var(--shadow-sm);'; do
    printf '.bad { %s }\n' "$bad" >"$tmp/web/app/bad.css"
    if check "${args[@]}" >/dev/null 2>&1; then
      echo "selfcheck: '$bad' in a component was not refused" >&2
      exit 1
    fi
    rm "$tmp/web/app/bad.css"
  done
  printf 'final c = RampTokens.olive700;\n' >"$tmp/phone/features/bad.dart"
  if check "${args[@]}" >/dev/null 2>&1; then
    echo "selfcheck: RampTokens in a phone widget was not refused" >&2
    exit 1
  fi
  echo "selfcheck: every ramp read was refused, the clean tree passed"
  exit 0
fi

# Each `--name: value;` of a sheet, comments dropped, one per line.
declarations() {
  sed 's#/\*.*\*/##g' "$1" | grep -oE -- '--[a-z0-9-]+:[^;]+;' | sed -E 's/:[[:space:]]+/: /' | sort -u
}

status=0
check frontend/src frontend/src/styles/tokens.css mobile/lib mobile/lib/core/theme || status=1
drift=$(comm -23 <(declarations design/tokens/warm.css) <(declarations frontend/src/styles/tokens.css))
if [ -n "$drift" ]; then
  echo "$drift"
  echo "frontend/src/styles/tokens.css lacks these declarations of design/tokens/warm.css (above):" >&2
  echo "copy the changed block in again." >&2
  status=1
fi
exit "$status"
