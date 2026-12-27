# Feature: Envelopes

- **Status:** Shipped — slice 6. Mobile app: slice 15, phase 2 (`mobile-app.md`). Redesign (A)
  phase 4 (the Budget place's *This month*) built — see the end of this doc
- **Owner:** Repository owner
- **Last updated:** 2026-12-27
- **Related:** ADR-0006 (money), ADR-0017 (households), ADR-0022 (currency), ADR-0023 (i18n),
  ADR-0025 (bills are occurrences), ADR-0031 (periods and rollover), ADR-0051 (repeating
  envelopes, #51)
- **Designs:** `design/canvas/` section `spend` — Quick add, Envelope log, and Envelopes in
  Bills & Income, each at 390 and at desktop width

## Purpose

An envelope is **an amount you decided on, that you spend down**. Groceries, dining, fuel,
"adhoc" — the variable spending that a schedule cannot predict and a bill cannot describe.

This is the feature a spreadsheet does worst. In the spreadsheet that motivated it, a "Food
Expenses" column held 81 hand-entered purchases totalling $3,578, and that total was written back
into the Groceries line **at the end of the month** — by which point the number could no longer
change a decision. An envelope computes the remaining figure *as you add to it*, so the number
exists while you are still standing in the shop.

It is also the first slice that is **useful to somebody on day one**, because it needs nothing
connected to anything.

## Prerequisites

Categories (slice 4) and transactions (slice 5). Not bank connections, not file import, not the
weekly check-in — an envelope must work on an instance that has never talked to a bank.

## Rules and behaviour

### The envelope

- An envelope has a **name**, a **category**, a **period** (`YearMonth`), and a set **amount**.
- **Remaining is computed, never stored.** `amount` minus the sum of its entries. It is the
  headline on every envelope surface because it is the number a person acts on; the running total
  sits underneath it, not above.
- Envelopes are **household-scoped** like everything else (ADR-0017). Every query filters by a
  household the caller is a verified member of, and a `VIEWER` may read but never log an entry.

### Repeats every month

ADR-0051. An envelope can be set to **Repeats every month**. Each month then has its own copy —
the same name, category and amount — with its own entries and remaining; a copy is an ordinary
envelope in every other way.

- **A month gets its copy when it is looked at or planned**: listing its envelopes or reading its
  summary writes any copy it is missing, future months included (at most 24 months ahead), so
  What's left and Home are right ahead of time. The check-in's own read counts the same copies
  without writing them. `UNIQUE (series_id, period)` means two requests can never make two.
- **It fills forward only.** A new repeat is copied into the month it was made in and later months,
  never into an earlier month. A copy deleted on purpose stays deleted. A month that already has an
  envelope of the same name gets no copy.
- **Changing a copy** asks **This month only** (the default, and what an older client's edit means)
  or **This month and later**, which changes that copy, every later copy and what future months
  copy. Earlier months keep their figures.
- **Stop repeating** from a month at or after this one: the copies from then on that have nothing
  logged are deleted, any with spending are kept as single envelopes, and earlier months are never
  changed. A month before this one is a `422 envelope-period-past`.
- **Existing envelopes are single-month** after upgrading; nothing is guessed. When this month has
  no envelope named like one of last month's single envelopes, that one is offered **Repeat this
  every month?**, which makes it the first month of a repeat.
- At most 100 envelopes repeat at once per household (`409 envelope-limit-reached`), on create and
  on **Repeat**. A repeat counts while it still copies into this month or a later one, so one
  stopped from a later month counts until then. The count is taken under a lock on the household,
  so racing requests cannot pass 100.
- A change to this month and later locks the repeat before writing any month, the order a stop and
  a fill take them in, so none of them waits on another (`EnvelopeRepeatIT`).
- **No envelope name or amount is logged**, through repeat, fill, change and stop
  (`EnvelopeDisclosureIT`, at `INFO` and `DEBUG`).
- A `VIEWER` cannot create, change, repeat or stop one (`403`, checked before any lookup). A copy
  written while a `VIEWER` reads a month is the household's own plan arriving, not their write.
- Rollover is still out of scope (ADR-0031): each copy starts at the series' amount.

### Logging an entry

- **An amount alone is a valid entry.** Payee is optional, note is optional, category comes from
  the envelope. Anything that makes payee mandatory has broken the feature — this is the action
  someone takes 81 times a month, most often one-handed, in a queue.
- Quick add **opens on the keypad**, with an envelope pre-selected from the last entry. The guess
  is a convenience and must be changeable in one tap.
- Entries are **append-mostly**, like transactions: correcting one leaves a trail rather than
  silently rewriting it.

### Manual and synced entries are visibly different

Every entry records whether it was typed (`MANUAL`) or arrived from a sync (`SYNCED`), and the
log **says which on every row**. A person needs to know what they told the app from what the app
told itself; a figure you entered and a figure inferred from a bank feed are different kinds of
claim and are never presented identically.

An envelope with no connected account is not a degraded envelope. It is the default.

**Assigning spending to an envelope is user-managed.** A transaction never files itself, however
confident the category match looks. The app may surface a suggestion; the person decides. So
`SYNCED` means *the user attached this entry to a real transaction* — not that the app did it
while they were not looking. An envelope is a record of what someone decided, and an app that
quietly fills it in has taken that away.

### Envelopes are not bills

They live on the same page — Bills & Income, as a third block under bills and income — because
both feed the same left-over figure. They are not the same thing:

| | `Bill` | `Envelope` |
|---|---|---|
| Nature | Owed on a date | Chosen, spent down |
| Amount | Largely not your choice this month | Entirely your choice |
| Signal | Paid / not paid | How much is left |

### Keep envelopes narrow

Groceries and Adhoc are **separate envelopes**, not one mixed column. In the source spreadsheet's
July log, Publix and Wendy's runs sat beside a $299 Home Depot trip and a $278 vacuum — those are
not the same decision, and averaging them into one number destroys exactly the signal the
envelope exists to give. The UI should make splitting easy and merging unattractive.

## Data model

`Envelope` and `EnvelopeEntry` as defined in `../domain/model.md`. In summary:

- `Envelope`: `id`, `householdId`, `name`, `categoryId`, `period`, `amount` (`Money`),
  `archived`, `seriesId` (nullable: the repeat it is a month of)
- `EnvelopeSeries` (`V43`): `id`, `householdId`, `name`, `categoryId`, `amount`, `firstPeriod`,
  `lastPeriod` (nullable), `filledThrough` (the latest month copied into)
- `EnvelopeEntry`: `id`, `envelopeId`, `date`, `amount` (`Money`), `payeeId` (**nullable**),
  `note`, `source` (`MANUAL` | `SYNCED`), `transactionId` (nullable), `recordedTransaction`
  (whether logging it wrote that transaction — "Paid with", `money-flow.md`)

Money is `BigDecimal` / `NUMERIC(19,4)`, never a float, and an envelope's currency is its
household's — cross-currency arithmetic throws rather than coercing (ADR-0006, ADR-0022).

## API

Endpoints are household-scoped and follow `../guides/api-style.md`:

| Method | Path | Notes |
|---|---|---|
| `GET` | `/api/envelopes?period=2026-08` | List with computed `remaining`, plus the period's totals and `couldRepeat` (below). Writes the month's missing copies first |
| `GET` | `/api/envelopes/periods` | The months that have envelopes, newest first |
| `POST` | `/api/envelopes` | Create. Optional `repeats` (default `false`) |
| `GET` | `/api/envelopes/{id}` | One |
| `PATCH` | `/api/envelopes/{id}` | Rename, re-amount, re-categorise. **No `period`**. Optional `applyTo`: `THIS_MONTH` (default) or `THIS_AND_LATER` |
| `POST` | `/api/envelopes/{id}/repeat` | Repeat it every month from its own month. `409 conflict` if it already does |
| `POST` | `/api/envelopes/{id}/stop-repeating` | `{"from": "2027-01"}`: the first month without it. `204` |
| `POST` | `/api/envelopes/{id}/archive` · `/unarchive` | |
| `DELETE` | `/api/envelopes/{id}` | Takes the log, no transactions |
| `GET` | `/api/envelopes/{id}/entries` | The log |
| `POST` | `/api/envelopes/{id}/entries` | Log spend — **either** an `amount` (optionally `paidFromAccountId`) **or** a `transactionId` |
| `PATCH` | `/api/envelopes/{id}/entries/{entryId}` | Correct |
| `DELETE` | `/api/envelopes/{id}/entries/{entryId}` | Remove. A transaction it recorded goes with it, unless that is reconciled, matched to a bank line or half of a transfer: then `409 envelope-entry-transaction-linked` and nothing changes (#92) |

**The totals exclude archived envelopes**, even when the caller asked for them so it could show
them separately. A retired envelope is not part of the month's plan; counting it would overstate
the plan and understate what is left, and the figure would look perfectly reasonable. A UI test is
what caught that.

An envelope carries `repeats` (it is a month of a repeat) and `repeatsUntil` (the repeat's last
month, or `null` while it goes on). A list carries `couldRepeat`: last month's single, unarchived
envelopes that this month has no envelope named like (`id`, `name`, `amount`), for **Repeat this
every month?**.

An entry carries `paidFromAccountId` and `paidFromAccountName` — the account its linked
transaction is in — and `recordedTransaction`. "Paid with" (`paidFromAccountId` with an amount)
writes the entry and a spending transaction in that account in one save, filed under the
envelope's category; the pair then stays in step as `money-flow.md` "Linked pairs" says. So does
an entry put in the envelope from an existing transaction: when that transaction's date moves to
another month the entry moves to that month's copy of the envelope, or the save is refused with
`409 envelope-missing-in-month`. An entry's `envelopeId` can therefore change.

An entry's path names its envelope as well as the entry: an entry of the right household but the
wrong envelope is still the wrong entry for the request that asked for it, and the server answers
`404`.

## UI

The page is **Budget**, at `/budget` (`/envelopes` redirects there); its layout is *Redesign (A)*
below. Four surfaces, each at both viewports (non-negotiable #10):

1. **Quick add** — a sheet whose first field is the amount, `inputmode="decimal"` so a phone opens
   the keypad, and `type="text"` so the figure never passes through a double. Everything else says
   it is optional. **Paid with** opens on the account this person used last, with "Not from an
   account" always offered. The 81-times-a-month action. Opened with **Log spend** in an
   envelope. **Shipped.**
2. **Envelope log** — opened by tapping an envelope's card: a side panel beside the cards from
   64 rem, a bottom sheet below. Remaining as the headline, *"Spent X of Y"* beneath, then the
   writer's actions (**Log spend**, **Edit**, **Stop repeating**, **Archive**, **Delete**) and the
   entries with their source marked, each with **Edit** and **Delete**. **Shipped.**
3. **Envelopes on Bills & Income** — the **Envelopes** part of *Committed this month*
   (`bills-and-income.md`), which opens to that month's envelopes and links to `/budget?period=`
   that month. At $0 with envelopes in other months it says why: *"No envelopes for December.
   Groceries repeats from January"*, or *"No envelopes for December — add one"*.
4. **Add envelope to this month** — a quick action on Home and on the phone (`/budget?add=this-month`).
   It opens on the current month; the fields are the amount, then the name and category, then
   **Repeats every month**, switched on. One save. Budget's own header offers **New envelope**.

The screen opens on the month in `?period=`, else the current month, or — when that month has no
envelopes and an earlier one does — the most recent month that has any. The month switcher names
the month between **Previous month** and **Next month**, with **This month** to come back. A
repeating envelope's card carries an *Every month* chip and its log says *Repeats every month* (or
*Repeats until March 2027*) and offers **Stop repeating**; a single one's edit dialog has the
**Repeats every month** switch. On the current month, last month's envelopes with no copy are
offered **Repeat this every month?**.

Values come from the design tokens, never hard-coded (`design/README.md`). Dark mode is part of
the slice, not a later pass.

## Security considerations

- **Household scoping** is the whole game: an envelope or entry from another household must 404,
  and the household comes from the authenticated session, never from the request body.
- **`VIEWER` may not log entries.** A read-only member logging spend is a role-escalation bug.
- **Validate at the edge**: amount present, scale within the currency's, date sane, note length
  bounded, `envelopeId` in the path belonging to the caller's household before anything is read.
- **No amounts in logs.** An entry is financial data; log ids, not figures.

## Decided

Both questions this doc used to end with are answered in **ADR-0031**, which was written before
the slice was built rather than during it.

1. **The period is a LABEL, not a boundary.** `2026-08-01` means "the envelope for August 2026".
   An entry belongs to an envelope because somebody logged it there, not because its date falls in
   a range — `EnvelopeIT.the_period_is_a_label_not_a_bound_on_entry_dates` holds that. So when
   slice 9 makes a month start on the 25th, it changes what people log where and rewrites nothing.
2. **Rollover is not built, and there is no `rollover` column.** The designs show the affordance
   and say nothing about an *overspent* envelope, which is the half that matters for the households
   this feature is for. Unspent does not carry; an overspend shows as a negative remaining.

A third decision came out of building it: **a transaction may be attached to at most one envelope
entry, ever**, enforced by a unique index. Counting one purchase in two envelopes would overstate
spending in both and understate what is left in each, and both figures would still look plausible.

## Known gaps

- **No rollover**, as above. A household that underspends in August gets no credit for it in
  September. That is the gap the designs gestured at, and closing it needs its own ADR answering
  the overspend question first.
- **Nothing records who changed or stopped a repeat.**

## Out of scope

- **Zero-based budgeting** ("every dollar assigned"). The designs explore it as *Direction C* and
  the built home screen leads with safe-to-spend instead. Envelopes here sit alongside bills
  rather than consuming the whole income. Revisit deliberately, with an ADR, if ever.
- **Auto-suggesting envelope amounts** from history. Wanted eventually; needs reporting first.
- **Shared vs personal envelopes** within a household. Everything is household-wide for now.

## Redesign (A), 0.9.0

Issue #180, ADR-0085. Phase 4 of `../plans/redesign-a.md`. Mockups: `../plans/redesign-a/budget-*.png`.
Tokens from `design/tokens/warm.css`. Envelopes become the first tab of the new **Budget** place,
*This month* (Budget = *This month · Bills & income · Insights*, phase 1). **No rule above
changes**: remaining is still computed by the server, an envelope is still a month's copy, and
`VIEWER`s still read only.

### Layout

- **Desktop:** header; the place's tabs; the **Still free** card (full width); **Envelopes** (a
  three-column grid of envelope cards); then two cards side by side, **Spending by category** and
  **Bills this month**.
- **Phone:** one column in the same order; envelope cards one per row with the jar on the left;
  the **+** button opens *Add spending* with the envelope chips.

### Header

`h1` *"Budget"* and *"Your plan for the month, and how it's going."* The **month switcher**
(`--surface` pill, `chev-l` / `chev-r` buttons, the month in `--font-display`; `aria-label`s
*"Previous month"* / *"Next month"*) and **New envelope** (primary; not for a `VIEWER`).
**New envelope** adds to the month on screen; it is the page's only add button besides the *Add an
envelope* card, on both clients. *Add envelope to this month* (always the current month, the quick
sheet) is Home's quick action and is not repeated here (`../plans/redesign-a.md`, *Owner
decisions*, 11).

### Still free

One card, from `GET /api/periods/{M}/summary` only.

- Label *"Still free this month"*, then `left` as the hero figure (`--font-display`,
  `--text-hero`; a lone figure, so the display face is allowed): `--brand` when above zero; below zero the
  label reads *"Over plan this month"* and the figure is `−left` in `--negative` with the alert icon.
- Beside it (under it on a phone), one fact a line: *"Of $3,640.00 coming in, $3,614.10 is already
  planned."* (`income`, `committed`) and *"11 days to go."*
- **The bar**: one segment per non-zero term of `breakdown`, in its order, each as a share of
  `income` (or of `committed` when `left` is below zero): Bills (`--chart-1`), Envelopes
  (`--jar-fill-top`), Debt payments (`--chart-3`), Goals (`--chart-2`), then *Spent past the plan*
  and *Not in your plan* when non-zero, with Bills & income's existing labels, then *Still free*
  as an outlined segment. Segments meet with a 2 px `--surface` gap; ends are `--radius-pill`. The
  bar is `aria-hidden`; the **legend** under it carries everything: a swatch, the label and the
  term's `amount` for each. Nothing is summed on the client.
- **How is this worked out?** is a disclosure button (`aria-expanded`) that opens Bills & income's
  *Committed this month* parts (`app-committed-parts`), read-only.

### Envelopes

Header *"Envelopes"*, then *"$313.50 left of $700.00"* (`totalRemaining`, `totalAllocated` from
`GET /api/envelopes?period={M}`) and *"For spending that changes week to week."* (`--ink-2`).

**The owl's one fix.** When any envelope's `remaining` is below zero, one note above the grid for
the envelope furthest over (largest `−remaining`; ties by name): `owl-calm.svg` (`--owl-sm`) on
`--accent-soft`, *"Eating Out went $11.20 over."*, and *"Raising the plan moves no money. Still free
stays the same."* (ADR-0064 already counts the larger of plan and spending, so raising the plan to
what was spent leaves `left` unchanged; the note says so, CLAUDE.md #13.) Buttons: **Raise to
$41.20** (the envelope's `spent`; `PATCH /api/envelopes/{id}` with `amount` and `applyTo:
THIS_MONTH`) and **Leave it** (hides the note for this envelope and month on this device). After a
raise, *"Eating Out's plan is now $41.20."* with **Undo** (the same `PATCH` with the old amount). A
`VIEWER` sees the note's two lines and no buttons. The mockup offered *"Raise to $45"*, a rounded
figure no field carries, and said *"No harm done"*; both are cut.

**An envelope card** (`--surface`, `--radius-lg`, `--shadow-2`, padding `--space-5`; the whole card
opens the envelope's log):

- the **jar** (`--jar-lg-w` × `--jar-lg-h`) on the left;
- the category icon on its monogram pair and the `name` (`--font-display`, `--text-heading`);
- the figure: *"$116.70 left"* (`remaining`, `--font-display`, `--text-title`, with *"left"* in
  `--text-small`) or *"Over by $11.20"* in `--negative` with the alert icon;
- *"Spent $283.30 of $400.00"* (`spent`, `amount`), or *"Nothing spent yet"* when `spent` is zero;
- chips: *Every month* (`repeat` icon) when `repeats`; and *"3 entries"* from `entryCount` as plain
  meta when it is above zero.

An over-budget card adds a `--negative-soft` ring. After the cards, an **Add an envelope** card
(dashed `--line-strong` edge, a `plus` in a `--brand-soft` circle, *"Groceries, fuel, a night
out…"*), not for a `VIEWER`. Under the grid: *"A jar shows what's left: full means untouched, empty
means spent."* (`--text-small`, `--ink-3`).

**Last month's envelopes, in a month that already has some.** When `couldRepeat` is not empty and
the month has envelopes, the *Repeat this every month?* offer (ADR-0051: one row per envelope with
its amount and **Repeat {name} every month**) comes after the grid and its note, not above it, so
the owl's fix is the one thing between Still free and the jars. Not for a `VIEWER`. Decided by the
lead on the owner's instruction, 2026-12-27 (`../plans/redesign-a.md`, *Owner decisions*, 10).

### The jar

One component on each client (`app-jar`; Flutter `Jar`, a `CustomPainter`), used here and on Home.

- **Fill** is `amountFraction(remaining, amount)` clamped to 0..1: the liquid's height. Full means
  untouched, empty means spent. Liquid `--jar-fill` with a `--jar-fill-top` band; glass
  `--jar-track`; corners `--radius-md`.
- **Low** (under a fifth left): the liquid is `--jar-low`. A second cue only; the figure says it.
- **Over** (`remaining` below zero): no liquid; a `--jar-edge` outline in `--jar-over` on
  `--negative-soft`, the `alert` icon in the middle.
- **No amount** (`amount` zero, `amountFraction` null): an empty glass with a dashed edge and the
  card says *"No amount set"*.
- **Motion:** the liquid rises from empty to its level once, over `--dur-slow` with
  `--ease-gentle`, the first time the card is drawn; never again on refresh. None at all under
  reduced motion.
- `aria-hidden`: the text beside it carries the meaning.

### Spending by category and Bills this month

- **Spending by category** is Home's card (`dashboard.md`, #142), same endpoint and rules, with
  **Insights** as its link.
- **Bills this month** reads `GET /api/bills?period={M}`: *"$608.00 still to pay of $2,301.10"*
  (`outstanding`, `total`) and a bar of the paid share (`1 − amountFraction(outstanding, total)`,
  `aria-hidden`); then up to three unpaid occurrences, overdue first, each as on Bills & income
  (icon, name, *Overdue* chip, *"Due Aug 10"*, amount). **All bills** opens the Bills & income tab.

### States

- **A month with no envelopes:** the grid becomes one card. *"September is a fresh page"* (`h2`),
  *"Envelopes hold money for spending that changes week to week."* When `couldRepeat` is not empty:
  *"August had 4."*, a chip per envelope with its amount, **Repeat August's 4 envelopes**, and
  **Start from scratch** (New envelope). The repeat button calls `POST /api/envelopes/{id}/repeat`
  for each, one after another; on a failure it stops and says which were repeated. No new endpoint.
  With nothing to repeat, only **Add an envelope**. A `VIEWER` sees the sentence only.
- **Loading:** the Still free card and three envelope cards as `--surface-sunk` shapes.
- **Error:** each card on its own, *"Couldn't load this"* and **Try again**.
- **VIEWER:** everything readable; no New envelope, Raise, Leave it, Add an envelope or +.

### Accessibility

The Still free figure is in the card's `h2` text (*"Still free this month: $25.90"*). The bar and jars
are `aria-hidden`. Each envelope card is a button (it opens the log in place) named *"Eating Out, over by $11.20, spent $41.20 of
$30.00"*. The month switcher's buttons have names; the month is an `aria-live="polite"` label.

### Phone

`envelopes_screen.dart` becomes the Budget tab's first page (phase 1 moves the tab). The jar is a
`CustomPainter` reading `tokens.dart`; `MediaQuery.disableAnimations` skips the rise. Same copy keys.

### Tests

Jar states (full, half, low, empty, over, no amount) as web unit tests and Flutter goldens; the fix
note picks the furthest-over envelope, sends `spent` and `THIS_MONTH`, and offers Undo; a `VIEWER`
sees no buttons; the repeat-all button stops on a failure. Goldens: Budget and its empty month,
light and dark, both widths. `tools/ui/specs/app/envelopes.spec.ts` and `money-flow.spec.ts` move
to the Budget tab. User guide: *set-up-an-envelope*, *log-spend-in-an-envelope*,
*change-what-you-set-aside*, *see-whats-left-this-month* have their words updated; their
screenshots are recaptured once phases 1–4 are on one branch (the capture runs against the shell
phase 1 owns).

### As built (phase 4)

- **Web:** `features/envelopes/pages/envelopes.page.*` with `still-free-card`, `envelope-card`,
  `envelope-log` (wraps `app-sheet`), `bills-month-card` and `fresh-month` beside it. The
  choices (furthest over, the bar's segments, unpaid bills, days to go, repeat-all) are pure
  functions in `data/budget.ts`, and their Dart twin is `mobile/lib/features/envelopes/domain/budget.dart`;
  both are unit tested on the same cases. Spending by category moved to
  `shared/components/spending-card.component.ts` so Home and Budget use one card.
- Each card reads on its own (`rxResource` per card), so one failure shows *"Couldn't load this"*
  in that card only and **Try again** reloads that card.
- **Leave it** is kept per device under `budget-owl.budget.fix-left` (the last 50 envelope ids). An
  id is one month's copy, so next month's overspend asks again.
- After **Undo** the note comes back: the envelope is over again, so the note is true again.
- **Repeat all** stops at the first refusal and says *"Stopped at Fuel. Repeated so far:
  Groceries."* (or *"Couldn't repeat Groceries."* when the first one fails); what was repeated
  stays repeated.
