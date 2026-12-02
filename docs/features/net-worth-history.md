# Feature: Net worth history

- **Issue:** #69 (0.6.0). Shares its engine and chart with #73 (debt plan actual progress).
- **Status:** Building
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
- **Asset:** the latest value on or before *D*; metals at that day's stored price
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
  publishes `NetWorthHistoryChanged(householdId, fromDay)` after commit: a transaction
  created, edited, deleted or imported; an account's opening balance or currency; a debt payment, an
  anchor, a debt created, edited, archived or deleted; an asset value, an asset added, edited or
  removed; a new metal price (all households holding that metal). `fromDay` is the earliest day the
  change touches (for an edit, the earlier of the old and new dates). A listener records it in
  `net_worth_dirty` (one row per household, keeping the earliest `from_day`).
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
