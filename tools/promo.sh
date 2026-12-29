#!/usr/bin/env bash
# Make the Nightjar Budget promo video: real app screens from the demo household, animated.
#
#   tools/promo.sh                  # capture the screens, then render (about 35 minutes)
#   tools/promo.sh --skip-capture   # render again from the screens already captured
#   tools/promo.sh --fps 30         # a faster draft
#
# Writes tools/promo/out/budget-owl-promo.mp4 (with music) and budget-owl-promo-silent.mp4.
# Needs node, ffmpeg, python3 with numpy, and Flutter for the phone screens. See tools/promo/README.md.
set -euo pipefail
# Never let the flutter or dart tool report usage from this repo's scripts (ADR-0016).
export FLUTTER_SUPPRESS_ANALYTICS=true DART_SUPPRESS_ANALYTICS=true
cd "$(dirname "$0")/.."
ROOT="$PWD"
P="$ROOT/tools/promo"
UI="$ROOT/tools/ui"

CAPTURE=1; FPS=60
while [ $# -gt 0 ]; do
  case "$1" in
    --skip-capture) CAPTURE=0; shift ;;
    --fps) FPS="$2"; shift 2 ;;
    -h|--help) sed -n '2,9p' "$0" | sed 's/^# \{0,1\}//'; exit 0 ;;
    *) echo "unknown option: $1" >&2; exit 2 ;;
  esac
done

need() { command -v "$1" >/dev/null 2>&1 || { echo "promo: $1 is required" >&2; exit 1; }; }
need node; need ffmpeg; need python3
python3 -c 'import numpy' 2>/dev/null || { echo "promo: python3 needs numpy (pip install numpy)" >&2; exit 1; }
[ -d "$UI/node_modules" ] || (cd "$UI" && npm ci --no-audit --no-fund)
[ -d "$P/node_modules/gsap" ] || (cd "$P" && npm ci --no-audit --no-fund)
mkdir -p "$P/assets/raw" "$P/out"

SERVER_PGID=""
GOLDENS_DIRTY=0
cleanup() {
  if [ -n "$SERVER_PGID" ]; then kill -TERM -- "-$SERVER_PGID" 2>/dev/null || true; fi
  # The phone screens are drawn over the repository's goldens; put those back whatever happened.
  if [ "$GOLDENS_DIRTY" -eq 1 ]; then git -C "$ROOT" checkout -- mobile/test/goldens/png; fi
}
trap cleanup EXIT

if [ "$CAPTURE" -eq 1 ]; then
  # ---------------------------------------------------------------- desktop screens
  URL="${UI_BASE_URL:-http://localhost:4200}"
  if ! curl -fsS -o /dev/null "$URL" 2>/dev/null; then
    echo "promo: starting the Angular dev server"
    # Its own process group, so the whole tree goes when this script does (see tools/ui-check.sh).
    setsid bash -c "cd '$ROOT/frontend' && exec npx ng serve --port 4200" >"$P/out/dev-server.log" 2>&1 &
    SERVER_PGID=$!
    for _ in $(seq 1 90); do curl -fsS -o /dev/null "$URL" 2>/dev/null && break; sleep 2; done
    curl -fsS -o /dev/null "$URL" || { echo "promo: the dev server did not start; see tools/promo/out/dev-server.log" >&2; exit 1; }
  fi
  echo "promo: capturing desktop screens"
  (cd "$UI" && PROMO_RAW="$P/assets/raw" UI_BASE_URL="$URL" npx tsx ../promo/capture.ts)
  # Keep the content column, from the page heading down: the nav and the margins are not the story.
  for shot in "$P"/assets/raw/*.png; do
    name="$(basename "$shot" .png)"; route="${name%--*}"; theme="${name##*--}"
    height="$(ffprobe -v error -select_streams v:0 -show_entries stream=height -of csv=p=0 "$shot")"
    crop=$(( height - 320 > 3600 ? 3600 : height - 320 ))
    ffmpeg -v error -y -i "$shot" -vf "crop=1880:${crop}:500:320" -q:v 2 "$P/assets/d-${route}-${theme}.jpg"
  done

  # ------------------------------------------------------------------ phone screens
  need flutter
  if [ -n "$(git -C "$ROOT" status --porcelain mobile/test/goldens)" ]; then
    echo "promo: mobile/test/goldens has uncommitted changes; commit or revert them first" >&2
    exit 1
  fi
  echo "promo: drawing phone screens at 3x (about 10 minutes)"
  GOLDENS_DIRTY=1
  (cd "$ROOT/mobile" && flutter test \
      test/goldens/home_golden_test.dart test/goldens/bills_golden_test.dart \
      test/goldens/envelopes_golden_test.dart test/goldens/screens_golden_test.dart \
      test/goldens/assets_golden_test.dart test/goldens/check_in_golden_test.dart \
      test/goldens/import_golden_test.dart \
      --update-goldens --dart-define=GOLDEN_PIXEL_RATIO=3 >"$P/out/phone-screens.log" 2>&1) \
    || { echo "promo: the phone screens did not draw; see tools/promo/out/phone-screens.log" >&2; exit 1; }
  G="$ROOT/mobile/test/goldens/png"
  cp "$G/home__dark.png" "$P/assets/p-home-dark.png"
  cp "$G/home__light.png" "$P/assets/p-home-light.png"
  cp "$G/bills__dark.png" "$P/assets/p-bills-dark.png"
  cp "$G/envelopes__dark.png" "$P/assets/p-envelopes-dark.png"
  cp "$G/transactions__dark.png" "$P/assets/p-transactions-dark.png"
  cp "$G/net-worth-history__dark.png" "$P/assets/p-networth-dark.png"
  cp "$G/check-in-categorize__dark.png" "$P/assets/p-checkin-dark.png"
  cp "$G/import-preview__dark.png" "$P/assets/p-import-dark.png"
  git -C "$ROOT" checkout -- mobile/test/goldens/png
  GOLDENS_DIRTY=0
fi

ls "$P"/assets/p-home-dark.png "$P"/assets/d-home-dark.jpg >/dev/null 2>&1 \
  || { echo "promo: no captured screens yet; run without --skip-capture" >&2; exit 1; }

echo "promo: writing the soundtrack"
python3 "$P/music.py" "$P/out/music.wav"

echo "promo: rendering at ${FPS} fps (about 19 minutes at 60)"
node "$P/render.mjs" video "$FPS" "$P/out/budget-owl-promo-silent.mp4"

ffmpeg -v error -y -i "$P/out/budget-owl-promo-silent.mp4" -i "$P/out/music.wav" \
  -c:v copy -c:a aac -b:a 192k -af "volume=-1.5dB" -shortest -movflags +faststart "$P/out/budget-owl-promo.mp4"
echo "promo: wrote tools/promo/out/budget-owl-promo.mp4 and budget-owl-promo-silent.mp4"
