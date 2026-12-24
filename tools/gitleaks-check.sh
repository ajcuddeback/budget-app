#!/usr/bin/env bash
# Prove the repository's gitleaks config does what .gitleaks.toml says, with the gitleaks CI runs.
#
#   tools/gitleaks-check.sh --selfcheck   needs gitleaks on PATH (or $GITLEAKS); CI installs it
#
# .gitleaks.toml extends gitleaks' default rules with one narrow exception (#109). Whether a rule
# entry with only an allowlist MERGES with the default rule of that id, or replaces it, depends on
# the gitleaks version, and a replaced rule would silently stop finding generic keys everywhere.
# So this scans a throwaway repository, in history mode as CI does, holding:
#   (a) a made-up generic key in ordinary code             -> must be reported
#   (b) an `itemKey` of the wrong shape in a fixture       -> must be reported (a key alone, and
#       one dressed as `bill.<key>.<date>`, which a looser exception let through)
#   (c) a real planner `itemKey` in a fixture              -> must NOT be reported
# and, as the control, (c) again under the default rules alone, which must report it, or the
# exception is not what keeps it quiet.
set -uo pipefail
cd "$(dirname "$0")/.." || exit 1
ROOT="$PWD"

PINNED=8.24.3 # GITLEAKS_VERSION and the go install in .github/workflows/ci.yml; keep all three in step

if [ "${1:-}" != "--selfcheck" ]; then
  sed -n '2,4p' "$0" | sed 's/^# \{0,1\}//'
  exit 2
fi

GITLEAKS="${GITLEAKS:-$(command -v gitleaks || true)}"
if [ -z "$GITLEAKS" ]; then
  echo "gitleaks is not installed; nothing was checked." >&2
  exit 1
fi
command -v python3 >/dev/null || { echo "the self-check needs python3" >&2; exit 1; }
# The module version the binary was built from, as Go recorded it; a binary built by hand from
# a checkout says "(devel)". `gitleaks version` prints whatever the build stamped, so it is used
# only when Go is not here to ask.
if command -v go >/dev/null; then
  version=$(go version -m "$GITLEAKS" 2>/dev/null | awk '$1 == "mod" { print $3; exit }')
else
  version=$("$GITLEAKS" version 2>/dev/null | tr -d '[:space:]')
fi
version=${version#v}
if [ "$version" != "$PINNED" ]; then
  if [ -n "${CI:-}" ]; then
    echo "FAIL: gitleaks ${version:-of unknown version}, not the pinned $PINNED." >&2
    exit 1
  fi
  echo "note: gitleaks ${version:-of unknown version}, not the pinned $PINNED; CI's may differ." >&2
fi

work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
repo="$work/repo"
mkdir -p "$repo/src" "$repo/mobile/test/fixtures"
cp "$ROOT/.gitleaks.toml" "$repo/.gitleaks.toml"
# A made-up value with the entropy of a real key. It is not, and never was, a credential.
# Two of them: gitleaks reports one secret once per file.
fake="a8F3kd9Qz7LmP2xWv5RtYb4N"
other="Q7mZ2pL9xK4vB8nR3tW6yH1c"
printf 'class Config {\n    String apiKey = "%s";\n}\n' "$fake" >"$repo/src/Config.java"
# The field name and the real keys are assembled here, never written out whole, or this script
# would itself be a finding outside the exempt path (it was, in b180bec2).
k="item""Key"
rent="bill.bill-""rent.2026-07-01"
numbered="bill.bil-""0005.2026-08-01"
cat >"$repo/mobile/test/fixtures/planner.generated.json" <<EOF
{
  "rows" : [ {
    "$k" : "$rent",
    "$k" : "$numbered",
    "$k" : "$fake",
    "$k" : "bill.$other.2026-07-01"
  } ]
}
EOF
git -C "$repo" init -q
git -C "$repo" -c user.name=check -c user.email=check@example.invalid add -A
git -C "$repo" -c user.name=check -c user.email=check@example.invalid commit -qm fixture

scan() { # scan <config> <report>
  "$GITLEAKS" git --no-banner --exit-code 0 -c "$1" --report-format json --report-path "$2" \
    "$repo" >/dev/null 2>&1
}

printf '[extend]\nuseDefault = true\n' >"$work/default.toml"
scan "$repo/.gitleaks.toml" "$work/ours.json" || { echo "FAIL: gitleaks did not run" >&2; exit 1; }
scan "$work/default.toml" "$work/default.json" || { echo "FAIL: gitleaks did not run" >&2; exit 1; }

# And the repository itself, as CI's nightly scan reads it: every commit, with its own
# .gitleaks.toml and .gitleaksignore. A finding here fails the self-check locally, before CI.
"$GITLEAKS" git --no-banner --exit-code 0 -c "$ROOT/.gitleaks.toml" --report-format json \
  --report-path "$work/repo-scan.json" "$ROOT" >/dev/null 2>&1 \
  || { echo "FAIL: gitleaks did not run on the repository" >&2; exit 1; }

python3 - "$work/ours.json" "$work/default.json" "$work/repo-scan.json" <<'PY'
import json, sys

def found(path):
    return {(f["File"], f["StartLine"]) for f in json.load(open(path))}

ours, default = found(sys.argv[1]), found(sys.argv[2])
repo_findings = json.load(open(sys.argv[3]))
fixture = "mobile/test/fixtures/planner.generated.json"
checks = [
    ("(a) a fake generic key in code is reported", ("src/Config.java", 2) in ours),
    ("(b) a wrongly shaped itemKey in a fixture is reported",
        (fixture, 5) in ours and (fixture, 6) in ours),
    ("(c) a real planner itemKey is not reported", (fixture, 3) not in ours
        and (fixture, 4) not in ours),
    ("control: the default rules alone report that itemKey", (fixture, 3) in default),
    ("the repository's own history scans clean", not repo_findings),
]
for f in repo_findings:
    print("  finding: " + f["Fingerprint"])
failed = 0
for name, ok in checks:
    print(("ok: " if ok else "FAIL: ") + name)
    failed += not ok
sys.exit(1 if failed else 0)
PY
