#!/usr/bin/env bash
# The nightly user-guide recapture, which .github/workflows/userguide-nightly.yml runs on main.
#
#   tools/userguide-nightly.sh [--changes FILE]   recapture, then list what changed
#   tools/userguide-nightly.sh --restamp-only [--changes FILE]
#                                                 only steps 3 and 5, over images already captured
#
# Screenshots are off the feature and release path (ADR-0012, amended for issue #195): a change
# ships its guide's words and capture spec, and this job redraws the pictures from main.
#
#   1. Every web screenshot, against the fixtures on localhost (tools/userguide-capture.sh --serve;
#      it refuses any other target, ADR-0013).
#   2. Every phone screenshot, copied from the committed goldens (tools/userguide-mobile.sh).
#   3. The manifest: an image whose bytes did not change keeps its old entry, so the change holds
#      only what moved. Its stamp is renewed only when it predates the last change to what it shows
#      (frontend/, or mobile/ for a phone copy): a byte-identical recapture proves it current, and
#      the renewed date keeps tools/userguide-check.sh from calling it stale.
#   4. tools/userguide-check.sh, which must pass.
#   5. The paths under userguide/images/ that were added, changed or deleted, one per line, to FILE
#      (default: standard output). Nothing listed means there is nothing to propose.
set -euo pipefail
cd "$(dirname "$0")/.."

CHANGES=/dev/stdout
RESTAMP_ONLY=0
while [ $# -gt 0 ]; do
  case "$1" in
    --changes) CHANGES="$2"; shift 2 ;;
    --restamp-only) RESTAMP_ONLY=1; shift ;;
    -h|--help) sed -n '2,20p' "$0" | sed 's/^# \{0,1\}//'; exit 0 ;;
    *) echo "unknown option: $1" >&2; exit 2 ;;
  esac
done

IMAGES=userguide/images
MANIFEST=$IMAGES/manifest.json

if [ "$RESTAMP_ONLY" -eq 0 ]; then
  tools/userguide-capture.sh --serve >&2
  tools/userguide-mobile.sh >&2
fi

web_changed=$(git log -1 --format=%cs -- frontend/ 2>/dev/null || true)
mobile_changed=$(git log -1 --format=%cs -- mobile/ 2>/dev/null || true)
before=$(mktemp "${TMPDIR:-/tmp}/userguide-manifest.XXXXXX")
trap 'rm -f "$before"' EXIT
git show "HEAD:$MANIFEST" > "$before" 2>/dev/null || echo '[]' > "$before"
moved=$(git status --porcelain --untracked-files=all -- "$IMAGES" | sed -E 's/^...//; s/.* -> //' \
  | grep -E '[.]png$' || true)

python3 -I - "$before" "$MANIFEST" "$web_changed" \
  "$mobile_changed" "$moved" <<'PY'
import json, sys

before_path, manifest, web_changed, mobile_changed, moved = sys.argv[1:]
moved = set(filter(None, moved.splitlines()))
with open(before_path, encoding='utf-8') as f:
    before = {e['name']: e for e in json.load(f)}
with open(manifest, encoding='utf-8') as f:
    after = json.load(f)

STAMP = ('capturedAt', 'commit')
kept = renewed = 0
out = []
for entry in after:
    old = before.get(entry['name'])
    same = (old is not None and entry['file'] not in moved
            and {k: v for k, v in old.items() if k not in STAMP}
             == {k: v for k, v in entry.items() if k not in STAMP})
    if not same:
        out.append(entry)
        continue
    changed = mobile_changed if old.get('source', '').startswith('mobile/') else web_changed
    if changed and old['capturedAt'] < changed:
        out.append(entry)          # current, but its old date would read as stale
        renewed += 1
    else:
        out.append(old)            # nothing about it moved
        kept += 1
with open(manifest, 'w', encoding='utf-8') as f:
    f.write(json.dumps(out, indent=2, ensure_ascii=False) + '\n')
print(f'manifest: {kept} entries unchanged, {renewed} re-stamped, {len(moved)} images changed',
      file=sys.stderr)
PY

tools/userguide-check.sh >&2

git status --porcelain --untracked-files=all -- "$IMAGES" | sed -E 's/^...//; s/.* -> //' > "$CHANGES"
