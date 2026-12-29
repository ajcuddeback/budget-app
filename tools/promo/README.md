# Promo video

`tools/promo.sh` makes a 51-second promo video of Nightjar Budget: 1920x1080 at 60 frames a second,
with a soundtrack, and a second copy without one.

```bash
tools/promo.sh                  # capture the screens, then render (about 35 minutes)
tools/promo.sh --skip-capture   # render again from the screens already captured
tools/promo.sh --fps 30         # a faster draft
```

The videos land in `tools/promo/out/`, which is not committed. Neither are the captured screens
in `tools/promo/assets/`.

It needs `node`, `ffmpeg`, `python3` with `numpy`, and Flutter (for the phone screens).

## Where the pictures come from

Every screen is the real app showing the **demo household**, never anyone's own data:

- **Desktop** screens come from the Angular app behind the UI harness's mock API
  (`tools/ui/helpers/mock-api.ts`), the same fixtures `tools/ui-check.sh` uses. `capture.ts`
  refuses a target that is not local (ADR-0013).
- **Phone** screens are the Flutter golden tests, drawn at three times their usual size so they
  stay sharp. `--dart-define=GOLDEN_PIXEL_RATIO=3` does that
  (`mobile/test/support/harness.dart`); without it every golden is drawn as before. The script
  draws them over `mobile/test/goldens/png`, copies the ones it needs, and puts the committed
  files back. It will not start if that folder has uncommitted changes.

The web fixtures and the phone fixtures are two different demo households, so a figure on a
desktop screen will not match the same figure on a phone. The video never shows the same figure
from both at once. Keep it that way when you change a scene.

## How it is built

| File | What it does |
|---|---|
| `promo.html` | The whole video as one page: eleven scenes on one GSAP timeline. `window.__seek(seconds)` draws any moment, and nothing runs on a clock. |
| `render.mjs` | Opens the page in Chromium, seeks frame by frame and pipes the frames to `ffmpeg`. The same input gives the same video on any machine. |
| `music.py` | Writes the soundtrack with `numpy`: 120 BPM, with a hit on every scene change. |
| `capture.ts` | Takes the desktop screenshots. |

Scenes change on a two-second grid (one bar at 120 BPM), so the cuts land on the music. If you
move a scene boundary in `promo.html` (`const T`), move the matching hit in `music.py` (`CUTS`
and `SOFT`).

To check one scene without rendering everything:

```bash
node tools/promo/render.mjs stills 9.5,18.3 tools/promo/out/stills
```

## Changing what it says

The words on screen are claims about the product. Before changing one, check it against
`README.md` and `docs/product/vision.md`. The video says "web and phone", not iOS, because the
README promises an Android app only. The debt figures are the demo household's own, and the
scene says so.

The colours, the fonts and the nightjar come from `design/`. GSAP is the only dependency of this
folder; it is used to build the video and ships nowhere.
