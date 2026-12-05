#!/usr/bin/env bash
# Release notes people will actually read. Checks CHANGELOG.md's Unreleased section and every
# release:
#   - each line is one bullet of at most 200 characters, with no wrapped continuation lines;
#   - at most 12 bullets under What's new, and 6 under Fixed;
#   - What's new and Fixed are shown in the app to everyone in the household, so they carry no
#     code, routes, status codes, migrations or field names. Technical detail belongs in the PR
#     and the feature doc; what the person running the server must do goes under Upgrading.
# The rule is in docs/guides/releasing.md ("Writing the notes").
#   tools/changelog-check.sh              check CHANGELOG.md
#   tools/changelog-check.sh --selfcheck  prove the check refuses what it should
set -euo pipefail
cd "$(dirname "$0")/.."

check() {
  python3 -I - "$1" <<'PY'
import re, sys

MAX_LEN, MAX_NEW, MAX_FIXED = 200, 12, 6
FIRST_CHECKED = (0, 0, 0)
TECHNICAL = [
    (re.compile(r"`"), "code formatting (backticks)"),
    (re.compile(r"/api/"), "an API route"),
    (re.compile(r"\b(GET|POST|PUT|PATCH|DELETE)\b"), "an HTTP method"),
    (re.compile(r"\b[1-5]\d\d [a-z][a-z-]+\b"), "an HTTP status code"),
    (re.compile(r"\bmigrations?\s+V\d+", re.I), "a migration name"),
    (re.compile(r"\b[a-z]+[A-Z][A-Za-z]*\b"), "a camelCase field name"),
    (re.compile(r"\bendpoints?\b", re.I), "the word endpoint"),
]

def checked(title):
    if title == "Unreleased":
        return True
    m = re.fullmatch(r"(\d+)\.(\d+)\.(\d+)", title)
    return bool(m) and tuple(map(int, m.groups())) >= FIRST_CHECKED

errors, release, sub, counts = [], None, None, {}
for n, line in enumerate(open(sys.argv[1], encoding="utf-8"), 1):
    line = line.rstrip("\n")
    m = re.match(r"## \[([^\]]+)\]", line)
    if m:
        release, sub = (m.group(1) if checked(m.group(1)) else None), None
        continue
    if release is None:
        continue
    m = re.match(r"### (.+)", line)
    if m:
        sub = m.group(1).strip()
        counts[(release, sub)] = 0
        continue
    if not line.strip():
        continue
    where = f"CHANGELOG.md:{n} ({release}, {sub or 'no heading'})"
    if not line.startswith("- "):
        errors.append(f"{where}: one bullet per line; wrap no text onto a second line")
        continue
    counts[(release, sub)] = counts.get((release, sub), 0) + 1
    if len(line) > MAX_LEN:
        errors.append(f"{where}: {len(line)} characters, over {MAX_LEN}; say it in one short sentence")
    if sub in ("What's new", "Fixed"):
        text = re.sub(r"\(#\d+(, #\d+)*\)", "", line)
        for pattern, what in TECHNICAL:
            if pattern.search(text):
                errors.append(f"{where}: mentions {what}; the app shows this to everyone, so keep it plain")
                break

for (release, sub), count in counts.items():
    limit = {"What's new": MAX_NEW, "Fixed": MAX_FIXED}.get(sub)
    if limit and count > limit:
        errors.append(f"CHANGELOG.md ({release}, {sub}): {count} bullets, over {limit}; keep the ones people notice")

for e in errors:
    print(e, file=sys.stderr)
sys.exit(1 if errors else 0)
PY
}

if [ "${1:-}" = "--selfcheck" ]; then
  tmp=$(mktemp -d)
  trap 'rm -rf "$tmp"' EXIT
  good='## [Unreleased]

### What'"'"'s new

- **Planner.** Try changes to your plan side by side with the real one. (#54)

## [0.5.0] - 2026-01-01

### What'"'"'s new

- **Debt types.** Pick a type for each debt, such as credit card or mortgage. (#37)

### Upgrading

- Upgrade the server before the phone, then set BUDGETOWL_EXAMPLE in .env.
'
  printf '%s' "$good" > "$tmp/good.md"
  check "$tmp/good.md" || { echo "selfcheck: a plain changelog was refused" >&2; exit 1; }
  printf '## [0.5.0] - 2026-01-01\n\n### What'"'"'s new\n\n- An old release says `GET /api/anything`.\n' > "$tmp/old.md"
  if check "$tmp/old.md" 2>/dev/null; then
    echo "selfcheck: an old release was exempt from the check" >&2
    exit 1
  fi
  long=$(printf 'x%.0s' $(seq 1 210))
  for bad in \
    "- $long" \
    '- New `GET /api/things` route.' \
    '- Refused with 400 metal-quantity-negative.' \
    '- Migration V53 is additive.' \
    '- Sends recordDeposit when ticked.' \
    $'- A sentence that\n  wraps onto a second line.'; do
    printf '## [Unreleased]\n\n### What'"'"'s new\n\n%s\n' "$bad" > "$tmp/bad.md"
    if check "$tmp/bad.md" 2>/dev/null; then
      echo "selfcheck: accepted what it should refuse: $bad" >&2
      exit 1
    fi
  done
  { printf '## [Unreleased]\n\n### Fixed\n\n'; for i in 1 2 3 4 5 6 7; do echo "- Fix $i."; done; } > "$tmp/many.md"
  if check "$tmp/many.md" 2>/dev/null; then
    echo "selfcheck: accepted 7 Fixed bullets" >&2
    exit 1
  fi
  echo "changelog-check selfcheck: ok"
  exit 0
fi

check CHANGELOG.md
