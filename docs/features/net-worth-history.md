# Feature: Net worth history

- **Issue:** #69 (0.6.0). Shares its engine and chart with #73 (debt plan actual progress).
- **Status:** Shipped (0.6.0): API, web, phone and user guide
- **Owner:** Repository owner
- **Last updated:** 2026-12-02
- **Depends on:** assets and net worth (`assets.md`), accounts, transactions, debt plan
- **Decisions:** ADR-0055 (history is rebuilt from the data, stored only as a cache)

## Purpose

Net worth today is one number. The household wants to see it move: a line of net worth over time on
the Assets page and the Home card, on the web and the phone. Until now only assets had history
(`assets.md`, *Out of scope: a net-worth trend*).

## Owner's decisions (issue #69, 2026-12-02)

1. **Past edits recompute.** The line shows the true balance on each day **as the data now stands**.
   A late import or a backdated transaction corrects the line. Stored points are a cache.
2. **Backfill as far as the data allows,** and only where every part can be rebuilt. Nothing guessed.
3. **Breakdown by type only:** asset kind, account type, debt type, beside the four totals.

## Rules

### What a point is

A point is **one day** in the instance time zone (ADR-0053): `netWorth`, `assets`, `accounts`,
`debts`, and the breakdown by type. It is computed by **exactly the rules `/api/net-worth` uses
today** (`NetWorthService`): a card counted once, a debt linked to an open account counted through
the account, a secured pair once each, base currency only, anything else left out.

**The property every point must satisfy:** the point for day *D* equals what `/api/net-worth`
would return if the clock were set to the end of *D*, given today's data. Tests pin this for a
sample of days against the demo fixture (see *Testing notes*).

Per part, "as of *D*":

- **Account:** opening balance + every transaction dated on or before *D*. An account archived
  later still counts on the days before (its history did not vanish); it counts from its start
  (below).
- **Debt:** the balance the debt's page would have shown on *D*: its anchors and payments on or
  before *D*, the same estimation rules (roll forward from the anchor, never past *D*, interest by
  the same formula). A debt paid off by *D* is 0. A debt read from a card's ledger is the account.
- **Asset:** the latest value entry on or before *D* (ties: the latest created; a past value entered
  later, #102, moves only the days it was in effect); metals at that day's stored price
  (`metal_prices` is one row per metal per day), exactly as the assets trend already does.

### Where history starts

Each item has a **first known day**: an account, the earlier of its creation day and its first
transaction; a debt, its first anchor; an asset, its first value (a metal, its first price on or
after it was added). An item that is held today and has no value yet on some day makes that day
unrebuildable.

**History starts on the latest first known day among the items held today** (open accounts,
unpaid unarchived debts, assets). Before that, the chart shows nothing rather than a total missing a
part. Items no longer held (archived, paid off, sold) count from their own first known day and do not
move the start. The response names the item that sets the start, so both clients can say: *"History
starts March 2025, when Mortgage's balance was first recorded."*

### Storing and recomputing (ADR-0055)

- **`net_worth_points`** caches one row per household per day; **`net_worth_point_parts`** holds the
  breakdown (`part` ASSET / ACCOUNT / DEBT, `type`, `amount`). Money is `NUMERIC(19,4)`.
- **Today is never served from the cache.** The history endpoint appends today's live point, so it
  always agrees with Home.
- **A change marks the household dirty from a day.** Every write that can move a past balance
  marks it, in the writing transaction and so committing or rolling back with it (*as built*, below):
  a transaction
  created, edited, deleted or imported; an account's opening balance or currency; a debt payment, an
  anchor, a debt created, edited, archived or deleted; an asset value, an asset added, edited or
  removed; a new metal price (all households holding that metal). `fromDay` is the earliest day the
  change touches (for an edit, the earlier of the old and new dates). The mark is a row in
  `net_worth_dirty` (one per household, keeping the earliest `from_day`).
- **The job** runs every few minutes (instance time zone), takes each dirty household, and rebuilds
  its points from `from_day` to yesterday in one transaction (delete the range, insert the new
  rows), then clears the mark if no newer change arrived meanwhile. **A full rebuild of every household
  runs nightly** as the safety net for any write path that forgot to publish.
- **First start after the upgrade:** the migration marks every household dirty with no `from_day`
  (full rebuild), so the backfill is just the job's first run. No financial arithmetic in SQL.
- **The job is read-only on financial data.** It writes only its own two tables, only for the
  household it was given, and takes no input from any request.
- Scheduling follows the metal price job's pattern: on by default, switched off in tests by a
  property, with a short delay after start-up.

### The history API

`GET /api/net-worth/history?range=3m|1y|all` (default `1y`). Any member, `VIEWER` included;
household from the session, never from the request.

- `3m` and `1y`: every day in range. `all`: each month's last point, plus today.
- Response: `currency`, `startsOn` (or null), `startsWith` (`{ part, name }` of the item that sets
  the start, or null), `points[]` of `{ day, netWorth, assets, accounts, debts }` with amounts as
  strings, and `parts[]` only on the last point (the breakdown of today). Amounts are strings
  (ADR-0006).
- A day with no point (before the start) is absent, not zero.
- `/api/net-worth`'s `trend` stays as it is (the API only grows); the clients stop drawing it.

### How the backend does it (as built)

- **Engine.** `NetWorthSweep` is a pure sweep over series loaded once by `NetWorthHistoryEngine`: an
  account is its opening balance plus a running total of its transactions by day; a debt is read by
  `DebtBalanceService.balanceOn`, which is the debt page's own derivation with "today" set to the day
  and the payments after it left out; an asset by `AssetValuer.valueOn`, the function the assets
  trend already used. The household-level rules (counted once, linked debt through its open account,
  base currency only) are `NetWorthRules`, which `NetWorthService` runs too.
- **Marks.** `NetWorthHistoryWatch` listens to Hibernate's flush and upserts the dirty row for a
  transaction, debt payment, debt, account, asset, asset value or the household's base currency
  written by any path (ledger, transfers, cards, import, check-ins, bills), and for every household
  holding the metal of a stored price. A bulk statement bypasses the session, so import **undo**
  publishes `NetWorthHistoryChanged` for itself, which `NetWorthDirtyMarker` writes before commit.
  `fromDay` is rounded down to the first of the month (earlier is always safe) so a ten-thousand-row
  import marks a handful of times; an edit that can touch the whole history (opening balance,
  currency, an account archived, an asset's facts, the base currency) marks everything.
- **When the mark is taken.** Marks are collected while the writes flush and upserted in
  `beforeCommit`, after the session is flushed (so an entity Hibernate would only flush at commit has
  raised its event), one upsert per household, earliest day, "everything" winning, in household
  order, on the writing transaction's own connection. They roll back with the write and cannot be
  lost to a crash. Two earlier designs were wrong. After commit on a second connection: every request
  held one connection and asked the pool for another, and `DebtLockingIT` starved it. Upsert as each
  write flushes: the household's one dirty row is then locked mid-transaction, which deadlocks
  against a writer holding a debt row and makes every write wait for the longest import. The dirty
  row is now the last lock a transaction takes. `NetWorthHistoryIT` has a test for each.
- **Job.** `NetWorthHistoryJob.runDueWork` every `budgetowl.net-worth-history.check-interval` (3 m,
  first run a minute after start-up), switched off by `...scheduler-enabled=false`. The first run on
  each calendar day in the instance zone, and the first after a start-up, marks every household for a
  full rebuild. A rebuild removes days before the start, reaches back to the start when it has moved
  earlier than anything cached, then replaces `[from_day, yesterday]`.
- **Bounded.** A rebuild is linear in days plus rows: debts, assets and accounts are read with
  moving cursors, not a scan of every payment, value and price per day. It is written a year at a
  time and never held whole. History never starts before 1900-01-01, the same floor as every date
  this API accepts; a transaction dated earlier is refused (`400 validation-failed`, field `date`)
  wherever it is written, because the rule is in `Transaction` itself: the ledger, transfers, card
  charges, a bill paid from an account (`paidDate`) and an envelope's spending. Import already
  refuses it row by row.
- **A household that keeps failing is backed off.** The job catches `Exception` per household
  (never `Error`) and logs its id, the exception's type and the count. After a failure that household
  waits 3 minutes, then twice as long after each further one, up to an hour; a success starts it
  again, and so does the daily full rebuild. The job has a scheduler thread of its own, so it never
  holds up the metal price check.
- **Where history starts is stored.** The rebuild writes `net_worth_starts` (start day, the item's
  part and id) beside the points, so reading the history does not load the household's data. The
  item's name is looked up when asked for, in the household, so a rename shows at once; if the item
  is gone, `startsWith` is null until the next rebuild.
- **Marks, in detail.** A debt is marked from its earliest kept anchor when it is deleted (read
  before the delete, as its anchors cascade). A bill's schedule edit or deletion marks everything
  when a debt takes its schedule from it. A `REQUIRES_NEW` transaction keeps its own marks, because
  the marks are a synchronization of the transaction and Spring sets those aside on suspension. The
  marks are written in `beforeCommit` at the lowest precedence: the dirty row must be the last lock
  taken.
- **What is held.** A part that today's rules do not count (a metal with no price, so worth nothing
  today, an item in another currency) does not set the start. "Worth something today" is read at
  today's date.
- **Debt anchors are kept.** `debts` holds one anchor, and confirming a statement overwrites it.
  `debt_anchors` (V47) is never updated, and only a household removes a row (any but the current
  one, #74): a row for every anchor a debt has had, written wherever the
  anchor is set (`DebtAnchorLog` watches the flush of `Debt`, so `Debt.anchorAt` and any later writer
  are covered). A past day D reads **the anchor in force**: first every anchor superseded by a
  later-written confirmation dated on or before it is dropped, then the latest dated on or before D
  is taken, then the payments after it and estimation as today (#73 changed this from "the anchor
  written most recently", which an old statement would have broken). The debts table holds the last
  confirmation written, so a statement confirmed for an earlier date than a guess replaces the guess
  from its own date and yesterday's cached figure agrees with `/api/debts`. An **old statement**
  (`PAST_STATEMENT`, see `debt-plan.md`) supersedes nothing: it fills the days before a debt's first
  anchor and between anchors and never overrides a later confirmation. A debt's first known day is
  its earliest anchor in force. `debts` stays the
  source of truth for today, and `/api/debts` and `/api/net-worth` are unchanged. Confirming a
  statement therefore adds an anchor and never moves the start or an earlier day (tested).
- **Items that set the start** are only those a point counts: not archived, not settled, in the base
  currency, and not a debt an open account already carries.

### Known gaps

**Archived items count on every day.**

No archive date is stored, so an account or debt archived later counts on every day since it
started, and today's live point (which leaves it out, as `/api/net-worth` does) is where it drops.
A debt settled by its payments is not affected: it counts until the day it was settled.

**A mistyped anchor is removed by hand (#74).** A wrong anchor stays in force on the days before a
later-written one replaces it until the household removes it from *Kept balances*. Every kept balance
but the debt's current one is removable, so a debt created with 2002 for 2026 is fixed by confirming
the right balance and date, then removing the 2002 one. Nothing does this on its own: a confirmation
never discards an earlier anchor, because a correctly typed one is real history.

**The API gives no staleness signal.** A change reaches the line when the job next runs (minutes), or
at the daily rebuild; until then a past day can be out of date and the response does not say so.

## UI (web and phone, both viewports, light and dark)

- **Assets page:** the assets-only trend chart is replaced by **Net worth over time**: one line,
  range switch *3 months · 1 year · All*, the start sentence when history starts later than the
  range, and a table (web) / list (phone) of month ends beneath it as the accessible equivalent. The
  existing line chart components are reused (web `app-line-chart`; the phone chart used by the debt
  plan).
- **Home card:** the **Net worth** card gains a small line of the last year (no axes, no controls)
  and links to the Assets page. Shown when the card is shown today.
- With fewer than two points, the chart is replaced by *"Your net worth history starts today. Check
  back tomorrow."*
- Colours, sizes and spacing from tokens. Dark mode is a requirement.

### On the phone (as built)

- **Net worth screen** (`net_worth_history_card.dart`): the card replaces the old assets-only list.
  A `SegmentedButton` (*3 months · 1 year · All*, one year first), the start sentence under the
  web's rule (`startsAfterRange`: not for *All*, only when `startsOn` is later than the range
  reaches and the server named `startsWith`), the chart, then a month-end list (each month's last
  point). The strings are the web's keys.
- **Reads.** `NetWorthHistoryResource` (`GET /api/net-worth/history?range=`) is a cached read like
  every other, one per range, so it shows the cached copy first and carries the stale label. A 404
  hides the card with no error (a server a release behind); any other failure is the usual inline
  error with *Try again*. One year is also what Home reads, so the two share it.
- **Chart** (`MonthsLineChart`, no new dependency): opt-in `scale: ChartScale.fit` fits the vertical
  scale to the values (padded a tenth, rounded to 1, 2 or 5 times a power of ten), labels the
  highest and lowest value and, when the range crosses zero, draws a dashed zero line and labels it
  (unless a value label already sits within a tenth of the plot height, as on the web). A fitted
  scale has no floor line. When every point carries a `day` the chart is placed by day, and a
  `ChartMarker` may carry a `day` (#73's "Today"). Defaults are unchanged: from zero, by month.
  Amounts become a number only to place a point (`plotValue`), never to show or add.
- **Home** shows a compact sparkline (fitted scale, zero line, no labels, 3rem tall) only with two
  or more points; its semantic label is the sentence of its two ends. Any failure, a 404 included,
  drops it silently. It is read only while the card shows.
- **Tests.** The history's answers in the phone's tests are **hand-written shapes**
  (`test/support/net_worth_history_shape.dart`, served by `FixtureServer.history`; unset it is a
  404), not read back from the backend, because `DemoFixtureIT` has not been taught the endpoint.
  Teach it, regenerate `assets.generated.json`, and replace the shape.

## Security considerations

- Read-only endpoint, authenticated, household-scoped from the session; a `VIEWER` reads.
- The job is a system actor across households. Every query in it filters by the one household it
  is rebuilding; tests prove that rebuilding household A never writes or reads B's rows.
- The tables carry `household_id` with composite foreign keys (ADR-0017) and `ON DELETE CASCADE`
  from the household.
- Nothing leaves the server (ADR-0016). Logs name a household id and a count, never an amount or
  an item name.

## Edge cases

- Other currencies: left out, as today; `notInTotal` is not repeated per day.
- A transaction dated in the future: counts from its own date, so it never moves a past point.
- An account deleted (only possible while empty): it had no transactions, so no past day moves.
- A debt deleted: its rows go; the household is marked dirty from its first known day.
- Base currency changed: full rebuild.
- The server off for a week: nothing is missing, because points are rebuilt, not captured.
- A very old household: `all` returns month ends only, so the response stays small.

## Upgrade

Additive migration: three new tables and one dirty row per household. On first start the job
rebuilds every household's history from its data, so an existing install sees a line going back to
the start rule above, without doing anything. Nothing existing changes meaning; `/api/net-worth`
is unchanged. A phone a release behind keeps the old assets trend (the field stays). Upgrade the
server first: the new phone needs `/api/net-worth/history` and, without it, hides the chart.

**Dates on an existing install.** The 1900 rule applies to new writes only. A transaction already
stored before 1900 stays as it is, and the history simply starts at 1900-01-01.

**Anchors on an existing install.** The migration writes one `debt_anchors` row per debt from its
current anchor, because earlier anchors were never kept. History therefore starts at the latest
anchor of the debts held today, and reaches further back as statements are confirmed from now on.
Nothing is lost that was ever stored.

## Testing notes

- **The as-of property:** against the demo fixture, for a sample of days (first known day, month
  ends, a day after a backdated transaction, a payment day, a metal price day, today), the rebuilt
  point equals `NetWorthService` run with a fixed clock at that day.
- Recompute: insert a backdated transaction, run the job, and the points from that day move and
  earlier ones don't.
- Start rule: a debt anchored last month moves the start; a paid-off debt doesn't.
- Isolation: two households; rebuilding one never touches the other.
- Migration against the demo fixture data, then the first job run, then the history endpoint.
- Web and phone: range switch, the start sentence, the empty state, `VIEWER`, goldens and UI check.

## Out of scope

- Per-item history (the owner chose by type).
- A stacked chart of the breakdown (the data is there for later).
- #73's monthly debt actuals, which will reuse the dirty-mark and rebuild job.

## Redesign (A), 0.9.0

Issue #180, ADR-0085. Phase 6 of `../plans/redesign-a.md` (0.9.x), the third tab of the **Accounts**
place. Mockup: `../plans/redesign-a/net-worth-desktop-light.png`. Tokens from
`design/tokens/warm.css`. **No rule above changes**: the line is rebuilt by the server, one currency,
nothing converted.

- **Header**: `h1` *"Net worth"*, *"What you have, minus what you owe."*, and the range as a segmented
  control, **3 months** / **Year** / **All** (`range=3m|1y|all`).
- **The hero card**: *"Today, in dollars"* (the base currency's name), `netWorth` from
  `GET /api/net-worth` (`--font-display`, `--text-hero`), then *"On September 1 it was $6,444.82."*
  (`startsOn` and the first point's `netWorth` from `GET /api/net-worth/history`). The mockup's
  *"Up $2,140.30 since September"* is a subtraction; it needs `change` on the history response (an
  API gap) and shows only once that exists. Under it, the line: `points[].netWorth` in `--chart-1`,
  2 px, a soft `--brand-softer` area beneath, axis `--text-micro`, `aria-hidden` with **Show as a
  table**.
- **Three part cards** in a row (stacked on a phone), each opening its page: *In your accounts*
  `accounts` · *"3 accounts in dollars"*; *Things you own* `assets` · *"1 vehicle, 2 metals and 1
  other"* (from `assetsByKind`' kinds and counts); *What you owe* `−debts` · *"3 debts"*.
- **Not in this total**: for each `notInTotal` row, an `--info-soft` note, *"Berlin Savings isn't in
  this total."* and *"It's €1,200.00 in euros. Budget Owl never mixes currencies."*
- **States**: no history yet, *"The line starts tomorrow."*; error per card. `VIEWER` reads all of it.
- **Phone and tests**: `net_worth_screen.dart` matches. Tests: the start line reads the first point;
  `notInTotal` notes; nothing summed. User guide: *see-your-net-worth*.
