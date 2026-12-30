# Design

The visual source of truth for Nightjar Budget.

> **From 0.9.0, direction A ("Warm & friendly") is the visual intent** (issue #180, ADR-0085). Its
> token sheet, `tokens/warm.css`, and the per-screen *Redesign (A), 0.9.0* sections of the feature
> docs supersede the "Organic" canvas. The canvas stays here as history: read it for what 0.8.0
> looked like, never to build a 0.9.0 screen. The build order is `docs/plans/redesign-a.md`.

> **Never put real financial data in here.** The design tool allows file uploads, and an export
> carries them along. See [What must not land here](#what-must-not-land-here).

## What is in here

```
tokens/
  warm.css                      Direction A's token sheet: THE SOURCE from 0.9.0 (see below)
fonts/                          Self-hosted webfonts — see Fonts below
icons/                          Direction A's icon set: 72 SVGs, 24-unit grid, 2-unit round stroke
mascot/                         The nightjar in four moods (calm, happy, sleepy, wink), from the logo's shapes
logo/
  nightjar-mark.svg             The app icon: the half-moon nightjar on olive. Source of every icon
  nightjar-mark-small.svg       Heavier shapes for 16–48 px (browser tab, the smallest app icons)
  nightjar-wordmark-light.svg   The name, Fraunces 600 outlined to paths, for a light surface
  nightjar-wordmark-dark.svg    The same for a dark surface
  nightjar-lockup-light.svg     The small mark beside the full name, light surface
  nightjar-lockup-dark.svg      The same for a dark surface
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

The logo is not from the canvas, which has none. The owner picked direction C, *Half-moon*, for
0.10.0: a geometric nightjar, a half-disc with a flat head and round eyes, on a straight branch
under a coin for a moon. Every shape is a circle, whole or cut. Every icon the web app, Android
and iOS ship is rendered from `logo/` by `tools/ui/make-icons.ts` (the full mark from 49 px up,
the small mark at 48 px and under), except Android's adaptive icon, which redraws the same shapes
as two vectors: `res/drawable/ic_launcher_foreground.xml` (scaled so the moon stays inside the
66 dp safe circle) and `ic_launcher_monochrome.xml` (the themed icon: one colour, the face cut
out of the body). Change the SVG, run the script, and redraw the vectors if the shapes moved.

The wordmark and lockup files are outlined, so they draw without the font. Their apricot dot is
decoration: the name reads without it. The app's own screens set the name in text, not from
these files.

Open `canvas/Budget Owl.dc.html` in a browser to look at the designs. The relative paths inside
it are why the export's directory structure is preserved verbatim.

**One file was renamed.** The export ships a `CLAUDE.md` describing the _design project's_
conventions. A second `CLAUDE.md` inside this repository would be picked up as agent instructions
and quietly compete with the root one, so it is here as `design-project-conventions.md`. Its
content is unchanged, and its two rules are real requirements — see below.

## Source of truth, and what is derived

This matters more than it sounds. The canvas is a 465 KB single-file HTML document; nothing should
read it wholesale, and nothing should be _built_ from it by eye twice.

| Artefact                                   | Status                                 | Who reads it                                                           |
| ------------------------------------------ | -------------------------------------- | ---------------------------------------------------------------------- |
| `tokens/warm.css`                          | **Source** — the tokens, from 0.9.0    | Copied into the app's stylesheet in phase 0 of `docs/plans/redesign-a.md` |
| *Redesign (A), 0.9.0* in each feature doc  | **Source** — visual intent, in words   | Every agent building a screen                                          |
| `docs/plans/redesign-a/*.png`              | Reference — the intended result        | A human or an agent checking a built screen against the mockup         |
| `canvas/Budget Owl.dc.html`                | History — 0.8.0's visual intent        | A human, in a browser. Not an agent, not wholesale                     |
| `canvas/_ds/organic-…/styles.css`          | History — 0.8.0's tokens               | Nobody, once phase 0 lands                                             |
| The app's token stylesheet                 | Derived                                | Every component, via `var(--…)`                                        |
| `mobile/lib/core/theme/tokens.dart`        | Derived, by `tools/mobile-tokens.sh`   | Every Flutter widget, through the theme                                |

So: a feature slice reads its **feature doc**, which describes its screens in words, and consumes
**tokens** as CSS variables. It does not open the canvas, and it does not open the direction A
mockups either: they lived in a session scratchpad, and the screenshots that matter are copied to
`docs/plans/redesign-a/`. If a feature doc does not describe the
screen, that is the gap to fix — in the doc.

Colours, spacing, type sizes and radii are **never hard-coded** in application code. If a value
you need is not in the token sheet, that is a design-system question, not a licence to write a hex.

## The two rules from the design project

1. **Every screen ships both viewports.** Any screen, state, dialog or action gets a mobile view
   _and_ a desktop view — same fields, same order, same numbers. The canvas holds both for all 26
   artboards; keep it that way, and note that this also feeds the Flutter app (ADR-0019).
2. **Dark mode is first-class**, not an afterthought — warm near-black grounds (`#1a1613` /
   `#241e19` / `#2d2620`), accents stepping up to their 400 tints.

## Direction A tokens (`tokens/warm.css`)

The sheet direction A was mocked up in, made buildable: semantic roles, both themes, every ratio
measured, and a block that maps today's names onto the new roles. Components read **roles**,
never ramps and never hex. Light is `:root`; dark is `:root[data-theme='dark']`, repeated under
`prefers-color-scheme` for "follow the device", the app's three-state rule.

### Palette and contrast

Ratios are WCAG 2.x relative-luminance contrast, measured with the sheet's own values. Text needs
4.5:1 (AA), large text and graphics 3:1 (1.4.3, 1.4.11). "Surface" is a card; "bg" is the page.

| Role | Use | Light | Ratio | Dark | Ratio |
| --- | --- | --- | --- | --- | --- |
| `--bg` | the page | `#faf5ec` | — | `#191512` | — |
| `--surface` | cards, sheets | `#fffcf7` | — | `#231d18` | — |
| `--surface-sunk` | wells, inputs at rest | `#f3ebdd` | — | `#2c251f` | — |
| `--surface-raised` | popovers, the jump bar | `#ffffff` | — | `#362e26` | — |
| `--ink` | body text | `#2b2722` | 14.5 on surface, 12.5 on sunk | `#f4ecdf` | 14.2, 12.9 |
| `--ink-2` | secondary text | `#5f5649` | 7.0 / 6.1 | `#c9bca8` | 8.9 / 8.1 |
| `--ink-3` | hints, times | `#6e6453` | 5.7 / 4.9 | `#a89b87` | 6.1 / 5.5 |
| `--line-strong` | control edges (graphic) | `#8f8370` | 3.6 | `#7d705e` | 3.5 |
| `--line` | decorative dividers only | `#e9dfcd` | 1.3 (never an edge) | `#3a322a` | — |
| `--brand` | links, primary fill, active nav | `#56633f` | 6.3 | `#aebf92` | 8.5 |
| `--on-brand` | text on a brand fill | `#fffcf7` | 6.3 on brand | `#1b1f14` | 8.5 on brand |
| `--accent` | the mascot's beak, feet and moon: decoration only | `#f6a06b` | 2.0 (never text) | `#f6a06b` | 8.1 |
| `--accent-ink` on `--accent-soft` | the Needs-you count, mascot notes | `#8e4318` on `#fde8d7` | 6.0 | `#f7b58a` on `#3e2a1e` | 7.7 |
| `--positive` on `--positive-soft` | Paid, Reached, Matches your bank | `#46522f` on `#e7edd8` | 7.0 | `#c3d1ab` on `#333b27` | 7.3 |
| `--negative` | Over by, Overdue, errors | `#a23b1f` | 6.4 on surface, 5.4 on its soft | `#f4a38c` | 8.3 / 6.9 |
| `--warning` | Estimate, Pending, Waiting | `#7a5200` | 6.8 on surface, 6.0 on its soft | `#ecc66e` | 10.2 / 8.1 |
| `--info` | a neutral notice | `#34508a` | 7.7 on surface, 6.5 on its soft | `#b8c6ef` | 9.8 / 8.0 |
| `--bank` on `--bank-soft` | From your bank, Bank · 6:00 AM | `#2f5466` on `#dfebf1` | 6.7 | `#a9cde0` on `#1f2e36` | 8.3 |
| `--by-hand` on `--by-hand-soft` | By hand, Kept by hand | `#5c4a2e` on `#f1e6d2` | 6.9 | `#e3cfa8` on `#3a3024` | 8.4 |
| `--jar-fill` | an envelope's liquid (graphic) | `#7e8f5b` | 3.4 | `#8fa073` | 5.9 |
| `--jar-low` | under a fifth left (graphic) | `#c77436` | 3.4 | `#f6a06b` | 8.1 |
| `--jar-over` | the over-budget outline | = `--negative` | 6.4 | = `--negative` | 8.3 |
| `--chart-1/2/3` | chart series | `#56633f` `#c77436` `#6f8fa3` | 6.3 / 3.4 / 3.4 | `#aebf92` `#f6a06b` `#8fb3c8` | 8.5 / 8.1 / 7.5 |
| `--chart-4/5/6` | more series: plum, teal, navy (Home's month bar) | `#6d4494` `#22685e` `#0b3c67` | 7.1 / 6.4 / 11.1 | `#966cb0` `#2d9570` `#4a94db` | 4.0 / 4.5 / 5.2 |
| `--focus` | the focus ring | `#3b5bdb` | 5.5 | `#9db4ff` | 8.3 |

**Rules that ride on the palette.**

- **Olive is the brand and means "done".** Terracotta is retired as the primary colour: olive
  already reads as success across the app, and a primary that also meant "over" was the confusion
  Bills worked around (`dashboard.md`). `--negative` is a brick red, distinct from the apricot
  beak, so "Over by" never looks like decoration.
- **No meaning by colour alone.** Each of positive, negative, warning, info, bank and by-hand is
  always an icon plus words: a check and *Paid*, a triangle and *Over by $11.20*, a link and
  *From your bank*, a pencil and *By hand*.
- **Negatives differ by sign and style, not colour only.** A money-out figure carries a true minus
  (U+2212); money in carries a plus and `--weight-bold`. Only *Over by* and *Overdue* use
  `--negative`; ordinary spending is `--ink`.
- **`--accent` is never text.** It is 2.0:1 on a light card. It fills the beak, the mascot's feet
  and moon, and nothing that carries meaning.

### Type

**Fraunces** (variable; `SOFT` 100 and `WONK` 0 through `--display-axes`) for page titles, card
titles and a lone hero figure. **Nunito** (variable) for everything else. Both SIL OFL 1.1, in
`fonts/`, served by the instance.

| Token | rem | px | Face | Use |
| --- | --- | --- | --- | --- |
| `--text-hero` | 2.75 (2.25 phone) | 44 (36) | Fraunces | Budget's *Still free* figure |
| `--text-hero-sentence` | 2.25 (1.75 phone) | 36 (28) | Fraunces, `--weight-hero` | Home's reassuring sentence |
| `--text-display` | 2 (1.75 phone) | 32 (28) | Fraunces | page titles |
| `--text-title` | 1.5 | 24 | Fraunces | a card's figure, the detail panel's amount |
| `--text-heading` | 1.1875 | 19 | Fraunces | card titles |
| `--text-body-lg` | 1.0625 | 17 | Nunito | lead lines, payee and account names |
| `--text-body` | 0.9375 | 15 | Nunito | default |
| `--text-small` | 0.8125 | 13 | Nunito | meta lines, chips |
| `--text-micro` | 0.75 | 12 | Nunito | chart axes only |

Weights `--weight-regular` 450, `--weight-medium` 600, `--weight-bold` 750, `--weight-display`
600, `--weight-hero` 560. Leading `--leading-tight` 1.15, `--leading-snug` 1.3, `--leading-body`
1.5. Every size is rem, so 200 % text scales the page and the avatars with it.

**Tabular figures.** `--numeric: tabular-nums` goes on every element that sets money or a count.
Nunito's digits are tabular by default (every digit is 600 units wide), so columns line up even
where the property is missing. **Fraunces' digits are proportional and its subset has no `tnum`,**
so a column, a list or a table of money is always Nunito. Fraunces sets one figure on its own:
the hero sentence's amount, *Still free*, a detail panel's amount.

### Space, radii, elevation, motion

- **Space**, 4 px base: `--space-1` 4, `-2` 8, `-3` 12, `-4` 16, `-5` 20, `-6` 24, `-8` 32,
  `-10` 40, `-14` 56. Card padding `--space-6` (phone `--space-5`), gap between cards `--space-5`.
- **Radii**: `--radius-xs` 6 (avatar badge), `-sm` 10 (inputs, avatars), `-md` 16 (a card in a
  card, a jar), `-lg` 24 (cards), `-xl` 32 (the hero, sheets, the side panel), `-pill` (buttons,
  chips, tabs, the phone's bottom bar).
- **Elevation**: `--shadow-1` rows and chips, `--shadow-2` cards, `--shadow-3` sheets and the
  panel, all two-layer and tinted brown (`rgb(74 56 32)`), never grey. Every card also carries
  `--ring-card`, a 6 % hairline. Dark mode deepens the shadows to black and keeps a 6 % cream
  hairline, because a shadow alone vanishes on a near-black ground.
- **Motion**: `--dur-fast` 120 ms (press), `--dur-base` 200 ms (hover, toggles, tabs),
  `--dur-slow` 420 ms (a sheet rising, a jar or bar filling). `--ease-out` for state changes,
  `--ease-gentle` (a small soft overshoot) for things arriving. **Under
  `prefers-reduced-motion` every duration is 0**; nothing moves on its own, and a filled jar is
  drawn full at once. The phone reads `MediaQuery.disableAnimations` for the same switch.

### Sizes

| Token | Value | Use |
| --- | --- | --- |
| `--touch` / `--touch-lg` | 44 / 48 px | smallest target / inputs and phone rows |
| `--bottom-bar-h` | 56 px | the phone's bottom bar |
| `--sidebar-w` / `--panel-w` / `--content-max` | 248 px / 26 rem / 1120 px | desktop shell |
| `--avatar-sm` / `-md` / `-lg` | 2 / 2.75 / 4.5 rem | list in a card / transaction row / detail header |
| `--avatar-badge` | 1.125 rem | the bank-link or pencil badge on an avatar's corner |
| `--chip-h`, `--chip-pad-x`, `--chip-icon` | 1.75 rem, 12 px, 0.875 rem | a chip; a tappable chip pads its hit area to `--touch` |
| `--jar-sm-w` × `--jar-sm-h` | 3.5 × 5.25 rem | Home's envelope strip |
| `--jar-lg-w` × `--jar-lg-h` | 5 × 7.5 rem | a Budget envelope card |
| `--jar-edge` | 2 px | the over-budget outline; an amount-less jar's dashed edge |
| `--bar-h` | 8 px | a progress bar |
| `--mascot-sm` / `--mascot-lg` | 2.5 / 7.5 rem | the mascot in a note / on the Home hero or an empty state |

Breakpoints are constants (a custom property cannot sit in a media query): **phone** below 48 rem
(one column, app bar, bottom bar, sheets rise from the bottom), **tablet** 48–64 rem (two columns,
same bars), **desktop** from 64 rem (sidebar, the detail panel on the right).

### Monograms

A row with no category icon shows the payee's initials on one of the eight `--mono-N-bg` /
`--mono-N-ink` pairs (light 5.9–6.8:1, dark 7.3–8.5:1). Web and phone must pick the same pair for
the same payee, so the rule is exact:

1. **Key**: the payee name as shown (`payeeName`; with none, the account name), trimmed,
   Unicode NFC, lower-cased without a locale (`toLowerCase()` in JS and Dart, not the locale form).
2. **Hash**: `h = 0`; for each Unicode **code point** `c` of the key, `h = (h × 31 + c) mod 2³²`.
   In JS iterate with `for…of` and `codePointAt(0)`, and keep `h` unsigned with `>>> 0`; in Dart
   iterate `runes` and mask with `& 0xFFFFFFFF`.
3. **Pair**: `(h mod 8) + 1`.
4. **Initials**: split the shown name on anything that is not a letter or digit; the first code
   point of the first two words, or the first two of a single word; upper-cased; `?` when empty.

Test vectors, which both clients' unit tests assert: `Greenfield Market` → 6, `Lantern Cafe` → 8,
`CORNER BAKERY 0441` → 7, `Corner Bakery` → 4, `Northpeak Mobile` → 7, `Zoë’s Café` → 2, empty → 1.
(The mockups hashed without lower-casing, so a few of their colours differ. The rule wins.)

The avatar is `aria-hidden`: the payee's name is always text beside it. Its corner badge (link for
`synced`, pencil otherwise) is decorative too; the row's chip or meta line says *From your bank*
or *By hand* in words.

### Category icons

There is no icon field on a category. Until there is one (an API gap, `docs/plans/redesign-a.md`),
the client picks an icon from `icons/` by a keyword match on the category's **name, then its parent's
name**, case-insensitive, first match wins, and falls back to the payee monogram. Both clients carry
the same table, in this order:

| Keywords (whole words) | Icon | Pair |
| --- | --- | --- |
| grocer, grocery, groceries, food shop, supermarket | `cart` | 1 |
| eating out, restaurant, takeaway, dining, coffee, cafe | `fork` | 2 |
| transport, transit, bus, train, parking | `bus` | 3 |
| fuel, gas, petrol, charging | `fuel` | 7 |
| car, vehicle, auto | `car` | 3 |
| utilities, electric, power, water, energy | `bolt` | 5 |
| rent, mortgage, housing, home | `house` | 4 |
| phone, mobile, internet, broadband | `phone` | 8 |
| insurance | `shield` | 3 |
| streaming, subscriptions, entertainment | `play` | 8 |
| pets, vet | `paw` | 7 |
| gifts, gift | `gift` | 7 |
| travel, holiday, vacation | `globe` | 3 |
| savings, saving | `piggy` | 6 |
| salary, wages, pay, income | `briefcase` | 6 |
| tax, taxes, bills | `receipt` | 4 |
| health, medical, pharmacy | `heart` | 7 |
| cleaning, cleaner, household | `sparkle` | 6 |

The table is English, so another language falls back to monograms until a category can carry its own
icon. A transfer row always shows `repeat`; a balance correction `pencil`; an account its type's icon
(`bank` checking, `piggy` savings, `card` credit card, `wallet` cash, `chart` investment).

### Icons and the mascot

`icons/` and `mascot/` are drawn by both clients from these same files. `tools/icons.mjs` turns them
into `frontend/src/app/shared/components/icons.generated.ts` (typed shape data the web's `app-icon`
builds as SVG elements, never innerHTML) and copies them to `mobile/assets/` with a Dart enum,
`BoIcons`, for `flutter_svg`. Change a file here, run `node tools/icons.mjs`; `tools/verify.sh`
fails while the copies are stale. Icon strokes are `currentColor`. The mascot names roles, each with
its light value as a fallback so a file opened on its own still draws: `var(--brand,#56633f)` for
the body, `var(--on-brand,…)` for closed eyes (cream in light, near-black on the lighter dark-theme
olive), `var(--accent,…)` for beak, feet, cheeks and moon, `var(--line-strong,…)` for the branch and
`var(--ink-2,…)` for the sleepy *z*. The open eyes (cream `#fffcf7`, pupil `#2b2722`) and the moon's
rim (`#c77436`) are fixed, so the face reads the same in both themes. The web sets the roles as
styles; the phone writes the theme's colours into the text before parsing (`flutter_svg` reads
`var()` as no colour), and a test there fails on a role it does not know. The mascot is 160 × 128,
not square: it sits centred in the 1em (web) or `size` (phone) box. The phone hashes monograms without the NFC step (Dart has no normaliser); bank sync
and import store names in NFC and keyboards type composed letters, so the two agree.

### Shared components

Every redesigned screen is built from these, one per client under the same name
(`docs/plans/redesign-a.md`, *Shared components, twin names*). Web: `frontend/src/app/shared/components/`.
Phone: `mobile/lib/shared/widgets/`. They are presentational: the screen passes words and figures
already translated and formatted, and owns every request. Use them rather than restyling a copy.

- **`app-icon` / `BoIcon`**: `name` (`IconName`, the file's name: `'cart'`, `'mascot-calm'`) /
  `BoIcon(BoIcons.cart, size:, color:)`. Always decorative (`aria-hidden`, excluded from
  semantics): put the meaning in words beside it. Web: 1em square, takes the text colour; size it
  with `font-size`. Phone: `size` defaults to the ambient icon size, `color` to the icon colour.
  `<app-icon name="calendar" />` · `BoIcon(BoIcons.calendar)`
- **`app-avatar` / `PayeeAvatar`**: `name` (the payee, else the account), `category`,
  `parentCategory`, `icon` (a fixed icon on `--surface-sunk`: `repeat` for a transfer, an account
  type), `size` `sm | md | lg` (`AvatarSize`), `source` `bank | hand` (`AvatarSource`) for the
  corner badge. Shows the category's icon on its pair, else the initials on the name's pair
  (*Monograms*, *Category icons*). Decorative; scales with text.
  `<app-avatar [name]="t.payeeName" [category]="t.categoryName" source="bank" />`
- **`app-chip` / `StatusChip`**: `tone` `positive | negative | warning | info | bank | by-hand |
  brand | accent` (`ChipTone.byHand` on the phone), the words as content / `label`, `icon` to
  replace the tone's (check, alert, clock, info, link, pencil, none, sparkle). `accent` is the
  Needs-you colour, for a question waiting on a row. Not a control.
  `<app-chip tone="negative">Over by {{ over | money: c }}</app-chip>` ·
  `StatusChip(tone: ChipTone.bank, label: …)`
- **`app-jar` / `Jar`**: `remaining`, `amount` (wire strings), `size` `sm | lg` (default `lg`).
  States from `jarLevel()` (exported on both): `full`, `part`, `low` (under a fifth, `--jar-low`),
  `empty`, `over` (outline and alert, no liquid), `unset` (amount zero: dashed glass; the card says
  *"No amount set"*). Rises once when first drawn; never under reduced motion. Decorative: the
  figure beside it is the meaning. `<app-jar [remaining]="e.remaining" [amount]="e.amount" size="sm" />`
- **`app-mascot-note` / `MascotNote`**: `title`, `text` (one line, optional), `mood` `calm | happy |
  sleepy | wink`, `tone` `accent` (something to act on, default) `| brand` (a quiet pointer); buttons
  as content / `actions`. One per screen at most.
  `<app-mascot-note [title]="…" [text]="…"><button class="btn btn-primary">…</button></app-mascot-note>`
- **`app-hero` / `HeroCard`**: the screen's own content inside; `mascot` (a mood, default `calm`;
  `null` for none) shown from 48 rem (phone: a 768-wide screen). `--radius-xl`, `--shadow-2`,
  `--ring-card`; padding `--space-8`, `--space-5` on a phone. The `h1` is the screen's.
  `<app-hero><h1>…</h1></app-hero>` · `HeroCard(child: …)`
- **`app-inbox-item` / `InboxItem`**: on an `li` in the caller's `ul`
  (`<li app-inbox-item …>`). `title`, `detail`, `amount` (formatted), `actions`
  (`{id, label, primary}`, at most two shown) with `(acted)` emitting the id, `note` (what the
  primary answer moves; tied to it with `aria-describedby`; the phone gives it as the button's
  hint), `canAnswer` (false: no buttons and no note), `busy`; a leading avatar projected with the
  `inboxLead` attribute / `leading`; anything else as content / `child`. The amount drops under the
  words when they would have less than 12 rem.
- **`app-sheet` / `showBoSheet`**: web, shown with `@if` and removed on `(closed)` (close button,
  Escape, a tap on the scrim); `label` names it. From 64 rem it is a non-modal panel in the page's
  flow (`--panel-w`, sticky: lay it out beside the list), below a modal sheet up to 92 % high.
  Focus returns to the opener. Phone: `showBoSheet(context, label:, builder: (context, controller)
  => ListView(controller: controller, …), initialHeight: 0.6)`, draggable up to 92 %.
- **`app-month-switcher` / `MonthSwitcher`**: `period` (`YYYY-MM`) with `(periodChange)` /
  `month` (`YearMonth`) with `onChanged`. The screen owns the month. Buttons named *Previous
  month*, *Next month*; the month is a polite live label.
  `<app-month-switcher [period]="period()" (periodChange)="period.set($event)" />`
- **Place tabs** (`PlaceTabs` on the phone, the shell's `.place-tabs` nav on the web): a sunk pill
  track, the current page raised. Web, links with `aria-current="page"`, current by place (a
  page beneath a tab keeps it current). Phone, `labels`, `selected` (index) and `onSelected`; each
  tab a selected-or-not button. Drawn by the shell on both clients, never by a page.

### Mapping the 0.8.0 names onto the roles

Phase 0 swapped **values** first, with a compatibility block that pointed every 0.8.0 name at a
role; phase 8 moved every reader onto the role and deleted the block, on both clients. The table
is what each old name became. `tools/token-roles-check.sh` (run by `tools/verify.sh`) fails when a
component reads a ramp directly or an old name below, or when the app's sheet stops carrying a
declaration of `warm.css`. On the phone the old names are gone from `ColorTokens`, so a read of
one does not compile.

| 0.8.0 name | Role | Notes |
| --- | --- | --- |
| `--color-bg` | `--bg` | pure swap |
| `--color-surface` | `--surface` | pure swap |
| `--color-card` (dark only today) | `--surface` | now defined in light too |
| `--color-text` | `--ink` | pure swap |
| `--color-muted` | `--ink-2` | hints that were muted move to `--ink-3` as screens are rebuilt |
| `--color-divider` | `--line` | a divider that is a control's only edge moves to `--line-strong` |
| `--field-border` | `--line-strong` | pure swap |
| `--color-accent` | `--brand` | focus outlines move to `--focus-ring` in phase 0 |
| `--color-accent-2` | `--jar-fill` | goal and envelope bars |
| `--color-accent-text` | `--brand` **and** `--negative` | **not a pure swap.** Today it colours links and active tabs (→ `--brand`) *and* negatives: *Over by*, *Overdue*, `is-negative`, `.btn-danger`, `.field-error`, `aria-invalid` (→ `--negative`). Phase 0 moves those selectors to `--negative` in the same change, or an overspent envelope turns olive, which reads as success |
| `--color-accent-text-hover` | `--brand-strong` | |
| `--color-accent-2-text` | `--positive` | |
| `--color-primary`, `-hover`, `-active` | `--brand`, `--brand-strong`, `--brand-strong` | |
| `--color-on-primary` | `--on-brand` | |
| `--color-goal-track` | `--bar-track` | closes the Known gap below |
| `--color-metal-*` | unchanged | keep the four metal tokens; they hold 3:1 on the new grounds |
| `--color-neutral-100…900` | `--cream-50…400`, `--stone-500…900` | ramps; replace each direct use with a role |
| `--color-accent-100…900` | `--apricot-*` | ramps; replace each direct use with a role |
| `--color-accent-2-100…900` | `--olive-*` | ramps; replace each direct use with a role |
| `--font-heading`, `--font-heading-weight` | `--font-display`, `--weight-display` | |
| `--font-body` | `--font-body` | new value: Nunito |
| `--shadow-sm`, `-md`, `-lg` | `--shadow-1`, `-2`, `-3` | |
| `--space-1…8` | `--space-1…8` | same names, 4 px base (was 4.4) |
| `--radius-sm`, `-md`, `-lg` | same names | 10 / 16 / 24 (was 8 / 16 / 28) |
| `--chart-tone-*`, `--insights-*`, `--gutter`, `--band`, `--plot-h` | component-local | not tokens; repoint them at `--chart-*` when Insights is rebuilt |

The phone follows from the same sheet: `tools/mobile-tokens.sh` generates `tokens.dart` from the
app's `tokens.css`, so phase 0 teaches its generator the role names and the new font files.

## Copy

Nightjar Budget is read at a glance, usually by someone tired. The page carries numbers; words are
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

**Direction A closed three of them in phase 0** (`docs/plans/redesign-a.md`):
`tokens/warm.css` has a type scale (the first bullet), a dark block (the second) and a track token,
`--bar-track` (the third), and the app's sheet now carries all three. The three bullets are kept as
the history of why; the hard-coded `font-size` declarations in components move onto the scale as
each screen is rebuilt. The font bullet stays true: Fraunces and Nunito are shipped as
latin and latin-ext only. Nunito also publishes Cyrillic and Vietnamese subsets and Fraunces a
Vietnamese one; adding them is a file and a `@font-face` each, when a translation needs them.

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
- **Neither font covers a non-Latin script.** Fraunces and Nunito ship `latin` and
  `latin-ext` only — no Cyrillic, Greek, Hebrew, Arabic, Devanagari, Thai or CJK. ADR-0023 asks
  for as many languages as possible, so the font stacks fall through to Noto and then the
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

This is not a small thing. Nightjar's entire premise is that a person's financial data stays on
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
  fonts-warm.css                    @font-face rules for direction A (the web's copy is fonts.css)
  fraunces-variable-latin.woff2     Display face: opsz 9-144, wght 100-900, SOFT 0-100, WONK 0-1
  fraunces-variable-latin-ext.woff2
  nunito-variable-latin.woff2       Body face: wght 200-1000, tabular digits by default
  nunito-variable-latin-ext.woff2
  OFL-Fraunces.txt                  SIL Open Font License 1.1
  OFL-Nunito.txt
```

Loading them from Google would make opening your own budget require the public internet and hand
a third party your IP address every time — non-negotiable #9, and a privacy leak rather than
merely an availability one. `tools/verify.sh` fails on any webfont CDN reference outside
`design/canvas/`. The canvas is exempt because it is a verbatim export and a refresh would
reintroduce the link there; the check is what stops it spreading into application code.

This directory is **ours**, outside `canvas/`, so re-exporting the design project does not touch it.

About 298 KB in all, unmodified Fontsource 6.0.0 builds. Fraunces is most of it (224 KB) because
it carries all four axes; pinning `WONK` to 0 and `opsz` to auto with `fontTools.varLib.instancer`
would roughly halve it, and is a phase 0 option, not a requirement: the files are cached after the
first load. Phase 0 copied the four files and `fonts-warm.css` (as `fonts.css`) into
`frontend/src/assets/fonts/`. The 0.8 faces, Caprasimo and Figtree, were deleted in phase 8.
The phone bundles the same files as TrueType through `tools/mobile-tokens.sh` (Flutter cannot
read WOFF2) and reaches the `SOFT` axis with `FontVariation('SOFT', 100)`.

## Refreshing the designs

There is no automatic sync. `DesignSync` is for design-_system_ projects and pushes the wrong
direction; a claude.ai/code session cannot authenticate to Claude Design at all.

Export the project and replace `canvas/` wholesale, **minus any `uploads/`**, then re-read
[Known gaps](#known-gaps) — an export overwrites `styles.css`, so a dark-mode block or a
self-hosted font fix applied here will be lost unless it was made in the design project instead.
That is the argument for making those two fixes upstream rather than locally.
