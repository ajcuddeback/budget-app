# Design

The visual source of truth for Budget Owl, exported from Claude Design.

> **Never put real financial data in here.** The design tool allows file uploads, and an export
> carries them along. See [What must not land here](#what-must-not-land-here).

## What is in here

```
fonts/                          Self-hosted webfonts — see Fonts below
logo/
  budget-owl-mark.svg           The app icon: the owl on olive. Source of every icon
  budget-owl-mark-small.svg     Heavier lines for 16–48 px (browser tab)
canvas/
  Budget Owl.dc.html            The canvas — 26 artboards across three sections
  support.js                    Canvas runtime (needed to open the file in a browser)
  thumbnail.html                Project cover
  sync-state.md                 What the design was built from, and when (was github.md)
  design-project-conventions.md The design project's own rules (was CLAUDE.md — see below)
  _ds/organic-…/                The "Organic" design system
    styles.css                  The token sheet — colours, type, spacing, radii, shadows
    readme.md                   How the system is meant to be used
    _ds_manifest.json           Card index for the Design System pane
```

The logo is not from the canvas, which has none; the owner picked it on 2026-11-28. Every icon
the web app, Android and iOS ship is rendered from `logo/` by `tools/ui/make-icons.ts`, except
Android's adaptive icon (`res/drawable/ic_launcher_foreground.xml`), which redraws the same shapes
as a vector. Change the SVG, run the script, and redraw the vector if the shapes moved.

Open `canvas/Budget Owl.dc.html` in a browser to look at the designs. The relative paths inside
it are why the export's directory structure is preserved verbatim.

**One file was renamed.** The export ships a `CLAUDE.md` describing the _design project's_
conventions. A second `CLAUDE.md` inside this repository would be picked up as agent instructions
and quietly compete with the root one, so it is here as `design-project-conventions.md`. Its
content is unchanged, and its two rules are real requirements — see below.

## Source of truth, and what is derived

This matters more than it sounds. The canvas is a 465 KB single-file HTML document; nothing should
read it wholesale, and nothing should be _built_ from it by eye twice.

| Artefact                          | Status                     | Who reads it                                                     |
| --------------------------------- | -------------------------- | ---------------------------------------------------------------- |
| `canvas/Budget Owl.dc.html`       | **Source** — visual intent | A human, in a browser. Not an agent, not wholesale               |
| `canvas/_ds/organic-…/styles.css` | **Source** — the tokens    | Extracted once into the app's stylesheet in slice 1              |
| The app's token stylesheet        | Derived                    | Every component, via `var(--color-*)` etc.                       |
| Per-screen layout notes           | Derived                    | Written into `docs/features/<feature>.md` as each slice is built |

So: a feature slice reads its **feature doc**, which describes its screens in words, and consumes
**tokens** as CSS variables. It does not open the canvas. If a feature doc does not describe the
screen, that is the gap to fix — in the doc.

Colours, spacing, type sizes and radii are **never hard-coded** in application code. If a value
you need is not in the token sheet, that is a design-system question, not a licence to write a hex.

## The two rules from the design project

1. **Every screen ships both viewports.** Any screen, state, dialog or action gets a mobile view
   _and_ a desktop view — same fields, same order, same numbers. The canvas holds both for all 26
   artboards; keep it that way, and note that this also feeds the Flutter app (ADR-0019).
2. **Dark mode is first-class**, not an afterthought — warm near-black grounds (`#1a1613` /
   `#241e19` / `#2d2620`), accents stepping up to their 400 tints.

## Copy

Budget Owl is read at a glance, usually by someone tired. The page carries numbers; words are
there to label them. These rules apply to every string on the web and the phone (issue #60).

- **A hint is one sentence of about 10 words or fewer.** No string on the page is over 90
  characters.
- **How a number is worked out does not sit on the page.** It goes behind an **ⓘ "How is this
  worked out?"** toggle, or into the user guide. On the web that is `<app-help-toggle>`
  (`shared/components/help-toggle.component.ts`); on the phone, `HelpToggle`
  (`mobile/lib/core/help_toggle.dart`). The long text lives under a key ending in **`.help`**.
- **No first person, no lecturing.** Not "my arithmetic", "I have assumed", "Keep in mind". Say
  what the thing is: *Solved* is **Estimated**.
- **Numbers first, words second.** Lead with the figure; the label is short.
- **A safety disclosure keeps a short phrase on the page.** An estimate says "Estimate" where
  it is shown, and the full explanation sits behind ⓘ. The page must never read as the lender's
  figure when it is ours.
- **Meaning does not change when words are cut.** If cutting would change what a sentence
  promises (what an optional integration sends, who can see your data), keep the sentence and put
  the key on the allowlist in `tools/copy-check.mjs`, with the reason.

`tools/copy-check.sh` enforces the length on `frontend/src/i18n/en.json` and
`mobile/l10n/mobile.en.json`, and `tools/verify.sh` runs it. A key ending in `.help` is exempt.

## Known gaps

These are recorded rather than fixed, because the frontend does not exist yet (slice 1).

- **There is no type scale in the token sheet.** It carries font _families_ and a heading weight,
  but no size tokens — and neither does the design system's own `styles.css`, so this is not an
  extraction we got wrong. Non-negotiable #10 says type sizes come from tokens; today they cannot,
  and there are 17 hard-coded `font-size` declarations across `frontend/src/` as a result. A
  reviewer flagging one of them as an accounts defect is a symptom: every component is in the same
  position. Fixing it means defining a scale in the design project (so a re-export keeps it) and
  then replacing all 17 in one pass — not patching whichever one a review happens to land on.

- **Dark mode is not in the token sheet.** `styles.css` carries only the light theme; the dark
  palette exists as inline styles inside the canvas's dark-mode artboards. The tokens need a dark
  block before any component is written against them, or every screen will re-invent it.
- **No token carries a progress-bar track on a dark ground** (slice 11, goals). The canvas draws
  the goal bar's track in the colour of `--color-neutral-300` on a light ground and has no dark
  goal artboard. The app's `tokens.css` therefore carries a role alias, `--color-goal-track`, which
  is `--color-neutral-300` in light and `--color-divider` in dark. It composes existing tokens and
  invents no value. Settle a real track token in the design project, so a re-export keeps it, then
  point the alias at it.
- **Neither font covers a non-Latin script.** Caprasimo and Figtree ship `latin` and
  `latin-ext` only — no Cyrillic, Greek, Hebrew, Arabic, Devanagari, Thai or CJK. ADR-0023 asks
  for as many languages as possible, so `fonts/fonts.css` falls through to Noto and then the
  system UI font for anything they cannot draw. A Russian or Greek speaker gets a readable page
  in a different face rather than a page of boxes, which is the right trade, but the _heading_
  face is Latin-only and there is no getting around that — a Cyrillic UI will not look like the
  designs. Worth deciding before launch whether that matters enough to change the display face.
- **The design-system export is partial.** `readme.md` refers to `theme.json`, `components/*.html`,
  `foundations/*.html`, `templates/` and `assets/photo.jpg`; the export contains none of them. The
  token sheet and the written guidance are the parts that matter, so this is not blocking.
- **`sync-state.md` refers to `docs/features/accounts-and-auth.md`**, which has since been renamed
  to `authentication-and-households.md`. The designs were built against the older document.
- **Metal colours.** The canvas has no colour per precious metal, and a chart of gold, silver,
  platinum and palladium reads best when each line is its metal's colour. `tokens.css` adds
  `--color-metal-gold`, `--color-metal-silver`, `--color-metal-platinum` and
  `--color-metal-palladium`, light and dark. Platinum leans cool and palladium warm, so the two
  greys stay apart, and each holds 3:1 against the background, surface and card colours in both
  themes (WCAG 1.4.11).

## What must not land here

The Claude Design project had a spreadsheet of **real personal finances** attached to it —
household bills, loan balances, real names. It came down inside the export and was deliberately
**not** committed.

This is not a small thing. Budget Owl's entire premise is that a person's financial data stays on
their own machine (ADR-0016); shipping the maintainer's own budget in a public repository would
be an unusually direct contradiction, and git history is permanent.

`tools/verify.sh` fails if a spreadsheet or data file is tracked under `design/`, and
`.gitignore` excludes the export's `uploads/` directory. Neither is a reason to relax: strip
attachments _before_ handing an export over.

Screens are populated with invented figures. If a design ever needs realistic data, take it from
`tools/ui/fixtures/demo-data.ts` — the same fixtures the UI harness and the user guide render
against (ADR-0013).

## Fonts

`fonts/` holds the two families **served from the instance**, never from a CDN:

```
fonts/
  fonts.css                       @font-face rules + the token overrides. Import this.
  caprasimo-latin.woff2           Display face, headings
  caprasimo-latin-ext.woff2
  figtree-variable-latin.woff2    Body face — ONE variable file covers 400-700
  figtree-variable-latin-ext.woff2
  OFL-Caprasimo.txt               SIL Open Font License 1.1
  OFL-Figtree.txt
```

53 KB total. The design system's `styles.css` `@import`s these from `fonts.googleapis.com`;
`fonts.css` replaces that import and must be loaded **before** it. Loading them from Google would
make opening your own budget require the public internet and hand a third party your IP address
every time — non-negotiable #9, and a privacy leak rather than merely an availability one.

`tools/verify.sh` fails on any webfont CDN reference outside `design/canvas/`. The canvas is
exempt because it is a verbatim export and a refresh would reintroduce the link there; the check
is what stops it spreading into application code.

This directory is **ours**, outside `canvas/`, so re-exporting the design project does not touch it.

## Refreshing the designs

There is no automatic sync. `DesignSync` is for design-_system_ projects and pushes the wrong
direction; a claude.ai/code session cannot authenticate to Claude Design at all.

Export the project and replace `canvas/` wholesale, **minus any `uploads/`**, then re-read
[Known gaps](#known-gaps) — an export overwrites `styles.css`, so a dark-mode block or a
self-hosted font fix applied here will be lost unless it was made in the design project instead.
That is the argument for making those two fixes upstream rather than locally.
