#!/usr/bin/env bash
# Prints one version's CHANGELOG.md section, without its heading line: the notes of that
# version's GitHub Release. Fails, printing nothing, when the file has no
# `## [X.Y.Z] - YYYY-MM-DD` heading for it or the section is empty.
#
#   tools/release-notes.sh X.Y.Z [changelog-file]
#   tools/release-notes.sh --selfcheck
set -uo pipefail
cd "$(dirname "$0")/.." || exit 1

notes() { # notes <version> <file>
  local version="$1" file="$2" out
  if ! [[ "$version" =~ ^[0-9]+\.[0-9]+\.[0-9]+$ ]]; then
    echo "'$version' is not MAJOR.MINOR.PATCH" >&2
    return 1
  fi
  if ! out=$(awk -v want="## [$version] - " '
    /^## / {
      if (inside) exit
      inside = (index($0, want) == 1 && substr($0, length(want) + 1) ~ /^[0-9][0-9][0-9][0-9]-[0-9][0-9]-[0-9][0-9]$/)
      found = found || inside
      next
    }
    inside { lines[++n] = $0 }
    END {
      if (!found) exit 2
      first = 1; while (first <= n && lines[first] ~ /^[[:space:]]*$/) first++
      last = n; while (last >= first && lines[last] ~ /^[[:space:]]*$/) last--
      for (i = first; i <= last; i++) print lines[i]
    }' "$file"); then
    echo "$file has no '## [$version] - YYYY-MM-DD' section" >&2
    return 1
  fi
  if [ -z "$out" ]; then
    echo "The $version section of $file is empty" >&2
    return 1
  fi
  printf '%s\n' "$out"
}

selfcheck() {
  local failed=0 got
  tmp=$(mktemp -d "${TMPDIR:-/tmp}/release-notes.XXXXXX")
  trap 'rm -rf "$tmp"' EXIT
  cat > "$tmp/CHANGELOG.md" <<'EOF'
# Changelog

## [Unreleased]

- not yet

## [1.2.3] - 2026-01-02

### Fixed

- one

## [1.2.30] - 2026-01-01

- other

## [1.2.4] - 2026-01-03

## [1.2.5] - 20260104

- no date
EOF
  expect() { # expect <name> <version> <want output, or FAIL>
    if got=$(notes "$2" "$tmp/CHANGELOG.md" 2>/dev/null); then :; else got=FAIL; fi
    if [ "$got" = "$3" ]; then printf '  ok: %s\n' "$1"; else printf '  WRONG: %s (got %s)\n' "$1" "$got"; failed=1; fi
  }
  expect "the section, without its heading, up to the next" 1.2.3 $'### Fixed\n\n- one'
  expect "1.2.3 is not a prefix match for 1.2.30" 1.2.30 "- other"
  expect "a missing version" 9.9.9 FAIL
  expect "an empty section" 1.2.4 FAIL
  expect "a heading without a real date" 1.2.5 FAIL
  expect "Unreleased is not a version" Unreleased FAIL
  return "$failed"
}

if [ "${1:-}" = "--selfcheck" ]; then
  selfcheck
else
  [ $# -ge 1 ] || { echo "usage: tools/release-notes.sh X.Y.Z [changelog-file]" >&2; exit 2; }
  notes "$1" "${2:-CHANGELOG.md}"
fi
