# Feature: Assets and net worth

- **Status:** Shipped — API, web, phone and user guide (#36). Value history (#80, 0.6.0): the
  server is specified and built below; the web and the phone are built too. Investments (#99, 0.7.0):
  built below. Home value from the house price index (#150, #63, 0.7.0): built below. Vehicle value
  (#151, #63, 0.7.0): built below. Money in and out of an investment (#161, 0.8.0): built below
- **Owner:** Repository owner
- **Last updated:** 2026-12-29
- **Related:** ADR-0072 (a home follows the house price index), ADR-0073 (vehicle value: the depreciation curve and the VIN lookup), ADR-0071 (investments, the bank's valuation, the price feed), ADR-0050 (live metal
  prices, the core's first outbound call), `bank-connections.md` (rule 32a), ADR-0016 (nothing in
  the core needs a service we operate), ADR-0006 (money), ADR-0017 (households), ADR-0022 (no
  cross-currency sums), ADR-0053 (today is read in the instance's time zone), `debt-plan.md` (debt
  types), `accounts.md`, `money-flow.md` (cards in the debt plan), `admin-console.md`,
  `dashboard.md`, `net-worth-history.md` (#69, the other history)

## Purpose

A household owns things that are not cash: a home, a car, gold and silver. This lets it record
them, see what each is worth, see the **equity** in a home or car against the loan that secures
it, and see **net worth**: what it owns minus what it owes, with each thing counted once. Metal
holdings can follow the spot price, if the instance's administrator turns live prices on; nothing
else in the app depends on that. An investment holds positions by ticker and quantity, and is valued
from them, from the bank, or by hand (#99).

## User stories

- As a member, I want to record my home and car at a value I type, with the date I last checked
  it, so my net worth includes them.
- As a member, I want to link my home to its mortgage, so the debt's page tells me my equity.
- As a member, I want to record my gold and silver by weight and purity, so I can see what it is
  worth at today's spot price without typing one.
- As the administrator, I want live prices off until I choose, and to be told exactly what my
  server would send, and to whom, before I turn them on.
- As a member, I want to record what my brokerage holds, by ticker and quantity, so its value follows
  the prices and my net worth history shows what I held each day.
- As an owner, I want a brokerage I linked through SimpleFIN to update its own value on every sync,
  without the ledger saying money moved.
- As a `VIEWER`, I want to see every asset, the equity and net worth, and change nothing.

## Rules and behavior

### An asset

- **Kind:** `PROPERTY` (home or property), `VEHICLE`, `PRECIOUS_METAL`, `INVESTMENT` (#99, below),
  `OTHER`. Fixed at creation.
- **Name** 1–60 characters, an optional **note** up to 500.
- **Currency:** a manual asset's own, defaulting to the household's base currency. A live-priced
  holding is in **USD**, the provider's currency, and that is not settable. Like the kind, the
  currency is fixed at creation, so a manual holding can switch to the live price only if it was
  created in USD.
- **Value**, one of two **valuations**:
  - `MANUAL` — a value the household types (≥ 0) and the date it was true (`valueAsOf`, not in the
    future, not before 1900). Any kind. Every value typed is kept as a row of history.
  - `LIVE_PRICE` — `PRECIOUS_METAL` only. Value = troy ounces × purity × spot, where troy ounces
    are the quantity, or grams ÷ 31.1034768 (exact). Computed on read from the latest stored spot
    price and rounded half-even to cents once, at the end. With no stored price yet, the holding
    has **no value** and says so; it is not counted as zero.
- **A metal holding** has a **metal** (`GOLD` XAU, `SILVER` XAG, `PLATINUM` XPT, `PALLADIUM` XPD),
  a **quantity** (> 0 when typed, up to 6 decimals; 0 once everything has been sold, see *Value
  history*), a **unit** (`TROY_OUNCE` or `GRAM`), and a **purity**
  (0 < purity ≤ 1, up to 4 decimals: 0.9999, 0.925). A manual metal holding records them too, so
  it can switch to a live price later.
- **Switching to `LIVE_PRICE` needs live prices switched on** (`422 metal-prices-off`). A holding
  already live when they are switched off keeps its last stored price, shown with its date.
- **Secured debt:** an asset may name **one debt it secures** (`debtId`), and a debt is secured by
  at most one asset (`409 asset-debt-taken`). The link is set by the household, never guessed by
  name or type. Deleting the debt clears the link; deleting the asset leaves the debt alone.

### Equity

`equity = value − the linked debt's current balance` (the balance the debt's own page shows,
from `DebtBalanceService`). Present only when the asset has a value, a linked debt, and both are
in one currency; otherwise null with `equityReason` `no-debt`, `no-value` or `currency-differs`.
Negative equity is shown as negative (underwater), never clamped. It shows on the asset and on the
debt's page: *"Home equity $142,000.00 · value $410,000.00, owed $268,000.00, updated Nov 2026"*.

### Net worth

`netWorth = Σ assets + Σ accounts − Σ debts`, **in the household's base currency only**:

- **Assets**: every asset with a value in the base currency. A live-priced holding is USD, so in a
  non-USD household it is listed under *Not in this total* with its USD value (ADR-0022).
- **Accounts**: every open (unarchived) account's balance, as Accounts shows it. A credit card's
  negative balance counts against you here.
- **Debts**: every unarchived, unsettled debt's current balance, **except a debt linked to an open
  account** (`accountId`) — that account's balance already carries it, so counting it again would
  count the card twice. A debt linked to an archived account is counted as a debt.
- A secured pair is counted once each: the home's value is an asset, the mortgage's balance a debt.
  Equity is not a fourth term.
- Anything in another currency is listed, with its own amount and currency, and not added.

The page also breaks assets down by kind, and shows **a trend of what the assets were worth** at
each month end, for at most the last 12 months, from the stored history: the latest manual value
on or before that day, or the quantity at the latest stored spot price on or before it. Account and
debt balances have no stored history, so the trend is of assets, and says so.

### Live metal prices (ADR-0050)

- **Off by default.** The administrator turns on **Live metal prices** in Admin → This instance.
  The switch says what is sent and where: *"Your server will ask api.gold-api.com for the spot
  price of gold, silver, platinum and palladium: one request per metal, carrying only its symbol
  (XAU, XAG, XPT, XPD), at most every 4 hours. Nothing about your holdings, accounts or household
  is sent. The provider sees your server's IP address."* The host shown is the configured one.
- **The server calls, never the browser or the phone.** All four symbols are asked for whether or
  not anything is held, so the requests say nothing about the holdings.
- A background check runs every 5 minutes; it calls nothing while the switch is off, and fetches a
  symbol only when it has not been asked for in 4 hours. Every try counts, so a failed fetch, a
  refused price or an unforeseen error also waits 4 hours, and "at most every 4 hours" holds while
  the provider is down. Each stored price keeps the provider's timestamp (`takenAt`), held to
  [received − 7 days, received + 5 minutes]; a holding shows *"Spot $2,341.10/oz, 2 h ago"*.
- **The base URL is an environment variable only** (`BUDGETOWL_METAL_PRICES_BASE_URL`, default
  `https://api.gold-api.com`), checked at start-up: `https`, a host, no user info, query or
  fragment. Nothing in a request can change where the server connects.
- **A response is refused** unless it arrives whole within the 10 s deadline (headers and body;
  the exchange is cancelled on expiry), is `200`, at most 16 KB, a JSON object whose `price` is a
  number written as plain decimal text (`^\d{1,7}(\.\d{1,8})?$`, checked before any arithmetic, so
  an exponent cannot be expanded), parsed from its text to a `BigDecimal` (never a `double`),
  greater than zero and below
  1,000,000, at most 8 decimals; whose `symbol`, if present, is the one asked for; and whose
  `currency`, if present, is `USD`. A price more than double or less than half the last stored one
  from the past 7 days is refused as absurd. A refused or failed fetch keeps the last good price.
- Prices are stored one row per metal per day (the day's latest), which is the history the trend
  reads. They are public market data, not household data.
- **Any member may read the stored prices** and whether live prices are on (`GET /api/metal-prices`),
  so the add form can say what a live price would be.

### Roles and limits

- Any member reads. `OWNER` and `MEMBER` write; a `VIEWER` gets `403` on every write, checked
  before the asset is looked up. The live-prices switch is the administrator's alone (ADR-0029).
- At most **100 assets** per household (`409 asset-limit-reached`) and **1,000 value rows** per
  asset (`409 asset-limit-reached`).

## Value history (#80, 0.6.0)

**Status:** the server, the web and the phone are built (this section); the user guide is the
next slice of #80. The owner's decisions are on issue #80 (3 Dec 2026) and are final.

### What it is

A line chart's worth of data: **what the household's precious metals were worth, over time**, one
line per metal held (gold, silver, platinum, palladium), with a new point at each live price update,
detailed for short spans and aggregated for longer ones. **Each point is the value of what the
household actually held at that moment:** Σ quantity × purity × spot, with the quantity as of that
date. A holding bought last month is not in last year's line, and a coin sold in March stops counting
from March.

### Bought and Sold entries

A metal holding has dated **Bought** and **Sold** entries, each a **date** and a **quantity** (in the
holding's unit, with the holding's own precision: up to 6 decimals, above zero). **No price is
recorded** in 0.6.0; since #103 an entry may carry what was paid or received and the transaction it
recorded (*Sell and Add more*, below), and an entry from before has neither.

- **The holding's quantity on a date is the sum of its entries up to and including that date**:
  Bought adds, Sold subtracts. Entries on one date are taken together, so a Sold and a Bought on the
  same day net out whatever order they were entered in.
- **It never goes below zero on any date.** An entry that would make it so, on its own date or any
  later one, is refused with `400` and code `metal-quantity-negative`, with params `field`
  (`quantity`) and `date` (the first date it would go negative). The same check refuses deleting a
  Bought that a later Sold relies on. Nothing is changed when it refuses.
- **Selling everything is allowed.** The holding stays, with a quantity of 0, and keeps its history.
  `ck_assets_quantity` is relaxed from `> 0` to `>= 0` for this (V53). Nobody can *type* a zero as a
  quantity: the older edit path still refuses it.
- **`assets.quantity` stays, as the current total of all entries, kept in step** in the same
  transaction by every path that changes either, so an older client and every existing reader (the
  asset list, net worth, equity, the assets trend) keep working unchanged. An entry changes the
  asset's `quantity`, `updatedAt` and `version`: a client holding an older `version` gets
  `409 stale-version` on its next edit, as it should.
- **A new metal holding** (`POST /api/assets`) starts with one Bought entry of its quantity, **dated
  today** in the instance's time zone (ADR-0053).
- **The older edit path, documented.** `PATCH /api/assets/{id}` with a `quantity` that differs from
  the entries' sum (an older client, which knows nothing of entries) **records the difference as a
  Bought (if larger) or a Sold (if smaller), dated today**, so the quantity is the sum again. If that
  Sold would take the holding below zero on some date (possible only with an entry dated after
  today), the whole edit is refused with `metal-quantity-negative` and nothing is saved. An edit that
  leaves the quantity alone records nothing. Changing the **unit**, **purity** or **metal** on that
  path relabels the whole history, exactly as it relabels the quantity: entries are in the holding's
  current unit, and purity and metal are facts of the holding, not of an entry.
- **Dates:** not before 1900 and not after tomorrow on the server's clock, the same rule as a typed
  value (a day of slack for a household east of the server). An entry dated tomorrow counts in the
  current total.
- **Limits:** at most **1,000 entries** per holding (`409 asset-limit-reached`, as for values).
- An entry is never edited: a wrong one is deleted and entered again, which keeps the
  never-below-zero rule checked in one place. Deleting the asset deletes its entries.

### Prices: every reading kept, then compressed

- **Every accepted spot price is kept as a reading** (`metal_price_readings`: metal, `takenAt`,
  price) alongside the one-row-a-day `metal_prices`, which the rest of the app still reads and which
  still holds the day's latest. Requests to the provider are unchanged: the same symbols, the same
  4-hour limit, nothing new sent. A price the judgement refuses leaves no reading; the same moment
  fetched twice is one reading. Prices are public market data, not household data.
- **Detail is kept for 1 year, then compressed to the day's last reading, which is kept for good.**
  The compressed store **is the existing `metal_prices` row**, so nothing new is needed for the long
  past: compressing a day makes its row the day's last reading (writing the row if missing, replacing
  it if an earlier reading's) and deletes that day's readings.
- **The compression is a scheduled job** (`MetalPriceCompression`, every 6 hours from 10 minutes
  after start-up, registered with the price check so it is off in tests by the same property). It
  settles one whole day at a time, each in its own short transaction, only days wholly before the
  start of today's date one year ago in the instance's zone, and at most 400 days a run. **It is
  idempotent**: it finds the oldest remaining day, settles it, and a second run finds nothing. It
  makes no outbound call and takes nothing from a request. It runs whether or not live prices are on.
- **No intraday detail before this release.** Until now only the day's latest price was stored, so
  the existing `metal_prices` rows are the history before the upgrade and `metal_price_readings`
  starts empty. Where a row and a reading are the same moment they are one point; a row with no
  reading at its moment (from before, or compressed) is a point of its own.

### The history, and its resolution

`GET /api/assets/metals/history?range=1w|1m|3m|1y|all` (default `1m`; any other value is `400
validation-failed` naming `range`). Any member, `VIEWER` included. The household comes from the
session, never from the request. It is computed on read and stores nothing, so correcting an entry
corrects the whole line.

| Range | Resolution | Points |
|---|---|---|
| `1w` | `readings` | every reading |
| `1m` | `readings`, or `four-hourly` | every reading; **four-hourly** (the last reading in each UTC-aligned 4-hour bucket) if one metal has more than 180 readings in the month, which is denser than the provider is asked |
| `3m`, `1y` | `daily` | the last reading of each day (instance zone) |
| `all` | `weekly`, or `monthly` | the last reading of each ISO week; **monthly** when the earliest stored price of a metal held is more than two years old |

The resolution is **one value for the whole answer**, so `all` is weekly throughout or monthly
throughout. A range reaches back from now by calendar (`1m` is one calendar month); `all` reaches back
to the first stored price.

- **Series.** One per metal that has a holding with entries, in the order gold, silver, platinum,
  palladium; a metal not held has none, and one held with no stored price has an empty series. A
  metal counts from the **date of its first entry** (before that the household held nothing, so those
  days are absent, not zero); a sold-out holding counts as zero.
- **Value at a point.** For each holding of the metal: its quantity at the end of the reading's day
  (instance zone) × purity × spot, grams ÷ 31.1034768, **rounded half-even to cents once per
  holding** (the way the Assets page rounds), then added. **Every metal holding counts, whatever its
  valuation**: a manual holding is valued at the spot price too, because the question is what the
  metal was worth. Values are **USD**, the spot price's currency, and the response says so in
  `currency`; they are a market value and are not added into any household-currency figure
  (ADR-0022).
- **Live prices off** (the administrator's switch, ADR-0050): the history uses **only the stored
  daily prices**, never the finer readings, and says so with `livePrices: false`. `1w`, `1m`, `3m`
  and `1y` are then `daily`; `all` is weekly or monthly as above. The core needs no internet: a read
  computes from what is stored and calls nothing.
- **Response**, amounts as strings (ADR-0006), `at` the reading's own time (a bucket's last reading),
  oldest first:

  ```json
  {
    "resolution": "daily",
    "livePrices": true,
    "currency": "USD",
    "series": [
      { "metal": "GOLD", "points": [ { "at": "2026-12-03T20:00:00Z", "value": "5511.58" } ] }
    ]
  }
  ```

### Entries and history API

| Method | Path | Notes | Who |
|---|---|---|---|
| `GET` | `/api/assets/{id}/metal-entries?page=&size=` | Page of entries, newest first: `id`, `kind` (`BOUGHT`/`SOLD`), `date`, `quantity`, `createdAt`. `404` unless the asset is this household's metal holding | any member |
| `POST` | `/api/assets/{id}/metal-entries` | `201` + `Location`. Body `kind`, `date`, `quantity` (a string). Returns the entry and `holdingQuantity`, the quantity after it (also the asset's `quantity`) | `OWNER`/`MEMBER` |
| `DELETE` | `/api/assets/{id}/metal-entries/{entryId}` | `204`; `400 metal-quantity-negative` if a later sale relied on it | `OWNER`/`MEMBER` |
| `GET` | `/api/assets/metals/history?range=` | as above | any member |

The asset response gains nothing in this change (the API only grows; entries are read from their own
route). Roles are checked before anything is looked up: a `VIEWER` gets `403` even for an id that
does not exist; an id that is not this household's is `404`, on either transport. Error codes:
`metal-quantity-negative` (400), `validation-failed` (400), `asset-limit-reached` (409).

### Data model (V53)

All additive, with one relaxed check:

- `metal_price_readings`: `metal`, `taken_at`, `price` `NUMERIC(19,4)`, `currency` (`USD`),
  `fetched_at`; primary key `(metal, taken_at)`; index on `taken_at`. Instance data: no `household_id`.
- `metal_entries`: `id`, `household_id`, `asset_id`, `kind`, `entry_date`, `quantity`
  `NUMERIC(19,6)` (the precision of `assets.quantity`) `> 0`, `created_at`, `updated_at`. Composite
  foreign key `(asset_id, household_id)` to `assets` `ON DELETE CASCADE`; index `(household_id,
  asset_id, entry_date)`.
- `ck_assets_quantity`: `> 0` becomes `>= 0`. A relaxation: every existing row still satisfies it, and
  the previous release, which never writes a zero, is unaffected.

### Upgrade

Each existing metal holding gets **one Bought entry of its current quantity, dated the day the
holding was created** (read in the instance's time zone; unset or unknown reads as UTC). After
upgrading, with nothing to do, an existing install sees:

- every metal holding unchanged (same `quantity`, `version`, value and equity), with a single entry;
- a value history that starts the day each holding was created and uses the stored daily prices:
  daily for the shorter ranges, weekly or monthly for `all`. **There is no intraday detail before
  the upgrade**; detail accrues from the first price fetched afterwards, if live prices are on;
- the chance to add earlier Bought and Sold entries to correct the past. (Because the one entry is
  dated at creation, the quantity before that date reads as zero until they do.)

The previous release's clients ignore all of it: a phone a release behind keeps editing the quantity
on the old path, and the difference is recorded as above. The server upgrades first; a new phone build
may rely on these routes only once the server has them. `deploy/upgrade.sh` backs up first, as ever.

### Security considerations

- **Household data.** How much metal is held, and when it was bought and sold, is among the most
  disclosing data the app has. Entries carry `household_id` directly with a composite foreign key,
  every repository method takes the household from the caller's verified membership, and the history
  loads holdings and entries for that household alone. Prices carry no household.
- **Attacks considered.** A `VIEWER` posts or deletes an entry: stopped by
  `MembershipService.requireWriteAccess` before anything is looked up. A member names another
  household's asset or entry in a path: `404`, indistinguishable from a missing one (the asset is
  found by `(id, householdId)`, the entry by `(id, householdId, assetId)`, so another household's
  entry id under one's own asset is `404` too). A forged cross-site `POST`/`DELETE`: CSRF is on, as
  for every cookie write. A client names the household or the asset in the body: unknown properties
  are refused and there is no such field. Two entries racing: the holding is locked
  (`SELECT … FOR UPDATE`) while the rule is checked and the quantity updated. A heavy read: 100
  holdings × 1,000 entries bound it, and a point costs a binary search.
- **Nothing here logs a quantity, a date or a price.** Audit lines carry ids.

### Testing notes

- `MetalMovementsTest`, `MetalHistoryCalculatorTest`, `MetalPriceMergeTest`: the never-below-zero
  rule (same-day netting, order), the resolution rules at their boundaries, bucketing, the valuation
  arithmetic (per-holding rounding, grams, the quantity of the day), the merge of rows and readings.
- `MetalEntryIT`: `401`, `403` for a `VIEWER` on every write with real and unknown ids, CSRF `403`,
  `404` for another household's asset and entry, bearer and cookie alike, every refusal and the
  limit, the opening entry, the older edit path's difference entry in both directions.
- `MetalHistoryIT`: each range's resolution and point count, values by the quantity of the day, a
  holding that does not reach back, live prices off, another household's metals absent.
- `MetalPriceCompressionIT`: a day becomes its last reading, the year's boundary, metals apart, and a
  second run changes nothing. `MetalPriceRefreshIT`: every fetch leaves a reading.
- `MetalValueHistoryUpgradeIT`: migrates a demo-shaped database from V52 to V53 and checks the
  backfill (one entry per metal holding, dated in the instance's zone, none for a car), the unchanged
  quantity and version, the history from the stored daily prices, and the older edit path.

### Out of scope for #80's server slice

- Cost basis, price paid, gain/loss (entries carry no price).
- Editing an entry (delete and enter again) and a combined total line (the owner chose one line per
  metal; a client can add the series).
- The net worth history and the assets trend still value a metal at its **current** quantity, as
  before; teaching them the entries is its own piece of work.
- The user guide.

### As built (web, #80)

- **Metals over time** card at the foot of `/assets`, shown only when a metal is held (`app-metal-history`,
  `MetalHistoryService`). Small multiples: one `app-line-chart` per metal held, each on its own fitted scale (one shared scale
  flattened the cheaper metals), headed by the metal's name, value now and change over the range; stacked on a phone. Range switch 1 week to All (default 1 month). Beneath: the resolution and currency in one
  muted line, a one-line note when `livePrices` is false, and a table of each metal's value now and change over
  the range, with a total. The change is last point less first, and the total is the sum of the changes
  (display arithmetic on the server's strings). A metal with no stored price reads *No price yet*; no series at
  all reads *No price history yet*; a failed read shows the error with Try again; a 404 hides the card.
- **`/assets/:id/entries`**, linked as *Bought and sold* from each metal row (readable by a `VIEWER`, who
  sees no form and no Delete). Shows the holding now, the entries newest first, and an add form (Bought/Sold,
  date up to tomorrow, weight above zero). After an add the page states the holding from the response's
  `holdingQuantity`; after a delete it re-reads. `400 metal-quantity-negative` is worded with its `date`
  (`error.metal-quantity-negative`), `409 asset-limit-reached` has its own line.
- `ChartPoint` gained an optional `at` (instant): with it, readings are placed at their time of day, so a
  week of readings is a line and not a column per day. Existing charts are unchanged.
- The older edit dialog is untouched. Entries are never edited, only deleted and re-entered.

### As built (web, #100)

- **Metals over time comes first.** On `/assets` the card now sits directly above the Precious metals
  card, not at the foot of the page. Still shown only when a metal is held, and still hidden on a 404.
- **Each metal folds.** The per-metal subheading is a disclosure button (`aria-expanded`, a real
  `<button>`, so Enter and Space work): swatch, metal name, holding count and the metal's total (the same
  total as before). Folded by default. Rows inside, Add an asset, Edit, Delete and Bought and sold are
  unchanged, and a `VIEWER` still sees no write control.
- **Remembered per metal** in `localStorage` (`budget-owl.assets.metal-open.<METAL>`, `1` or `0`). Every
  read and write is in try/catch: with storage blocked the page works and everything starts folded.
- **Metal colours.** `METAL_COLOR` (`asset-text.ts`) maps each metal to `var(--color-metal-*)`. The chart
  line, the chart header swatch and the row swatch all use it. `ChartSeries` gained an optional `color`
  (a CSS value); absent, every other chart is unchanged. Colour is never the only cue: the name is on
  every row, chart header and legend, and the dash and weight roles stay.
- New strings: `assets.metals.holdings` ("{count} holdings") and `assets.metals.holdingOne` ("1 holding").

### As built (phone, #80)

- **Metals over time** card on the Assets screen (`MetalHistoryCard`, `metalHistoryProvider`), after the
  kind cards and only when a metal is held. Same content as the web: one `MonthsLineChart` per metal on
  its own fitted scale, headed by the metal, its value now and its change over the range (an explicit plus
  on a rise), a range switch (1 week to All, default 1 month, `ChoiceChip`s so five fit and wrap at large
  text), the resolution and currency in one muted line, the *live prices are off* note, and the table with
  a total row when more than one metal is held. Change and total are display arithmetic in `Decimal` over
  the server's strings (`metalFigures`). Empty (no series, or fewer than two points), a failed read (inline
  error, *Try again*, the rest of the screen untouched) and a `404` (a server a release behind: no card, no
  error) are all handled. Reads come from the cache like every other screen, labelled when stale.
- **`MonthsLineChart` gained an optional `ChartPoint.at`** (an instant with a zone): when every point has
  one, readings are placed by the minute, so a week of readings is a line and not a column per day. Charts
  that pass none are unchanged. The chart also gained `showKey`, so a single line under a heading that
  names it draws no legend.
- **Bought and sold** is `/more/assets/:id/entries` (`MetalEntriesScreen`), linked from each metal row for
  every role. It shows the holding now (from the asset list), the entries newest first (one page of 200),
  and, for `OWNER`/`MEMBER` only, the add form (Bought/Sold, a date picker that stops at tomorrow, a weight
  kept as the typed string and checked against above zero with up to 6 decimals) and a Delete per row with
  a confirm. After an add the screen states the holding from the response's `holdingQuantity`; after a
  delete it re-reads the asset and states that. `400 metal-quantity-negative` is worded with its `date`
  (`errorText` gained a `date` argument), and `409 asset-limit-reached` has its own line
  (`assets.entries.limit`). Writes are never queued: the quantity is the server's sum, so offline the Add
  and Delete controls are off with the usual note. An id that is not a metal holding reads *That metal
  holding isn't here*.
- Strings are the web's keys, carried over by `tools/mobile-l10n.sh`; the phone's own are
  `assets.entries.quantityProblem`, `assets.entries.linkFor` and `assets.entries.deleteFor` (the accessible
  names of the link and of each Delete).
- Tests: `metal_history_test.dart` and `metal_entries_test.dart` run the screens against the recorded asset
  fixture plus the hand-written `metalHistory` and `metalEntries` routes of `FixtureServer` (shapes in
  `test/support/metal_history_shape.dart`); `metal_history_golden_test.dart` has the goldens.

### As built (phone, #100)

- **Metals over time comes first.** On the Assets screen the card now sits directly above the Precious
  metals card, ahead of the holdings (it is still shown only when a metal is held, and still absent on a
  server that has no history route). The kinds before it (Property, Vehicles, ...) keep their order.
- **Each metal folds.** The per-metal subheading is a disclosure row: a swatch in the metal's colour, the
  metal's name, *N holdings* and the metal's total (the sum in the household currency, as before). The whole
  row is the tap target (at least 48 dp, growing with the text size), is a button for a screen reader that
  reads *Show Gold, 3 holdings, $X* or *Hide Gold, ...* and carries the expanded or collapsed state. Folded
  by default. The rows inside are unchanged, and a viewer still sees no write control in them.
- **Remembered per metal, on this phone.** `metalFoldProvider` (`features/assets/data/metal_fold.dart`) keeps
  the set of opened metals in a one-line file in Application Support (`budget_owl.metals_open`, for example
  `GOLD,SILVER`), the way the theme choice is kept. The app's guards keep `SharedPreferences` out, so the
  existing local-file mechanism is used and no dependency is added. An unreadable or unwritable file leaves
  every metal folded (or, for a write, the choice holding until the next launch) and shows no error; unknown
  words in the file are dropped. It is never sent to the server.
- **A colour per metal.** `metalColor` and `MetalSwatch` (`metal_swatch.dart`) map GOLD, SILVER, PLATINUM and
  PALLADIUM to the `metalGold`, `metalSilver`, `metalPlatinum` and `metalPalladium` tokens. Each chart line
  uses it through the new optional `ChartSeries.color` (null keeps the chart's usual colours, so every other
  chart is unchanged), and so does the line's key; each metal's header in the card carries the same swatch.
  The line weight and dash per metal stay, and the name is always written, so colour is never the only cue.
- **Strings.** Shared with the web: `assets.metals.holdings` (*{count} holdings*) and
  `assets.metals.holdingOne` (*1 holding*, used when the count is 1; the web has no ICU plurals). Phone-only,
  in `mobile/l10n/mobile.en.json`, for the row's accessible name: `assets.metals.show` (*Show {metal}*) and
  `assets.metals.hide` (*Hide {metal}*).
- Tests: `metal_fold_test.dart` (chart before the holdings, folded by default, fold and unfold with its
  semantics, 48 dp, remembered across a restart, failing safe, viewer, colour per metal) over the recorded
  fixture plus `test/support/many_metals.dart`, a household with 20 holdings across every metal. The existing
  tests that reach a holding open its metal first (`test/support/metal_fold_steps.dart`). Goldens:
  `assets-many-metals`, `assets-many-metals-open`, `assets-many-metals-viewer`, and the changed
  `asset-edit-live`.

### As built (phone, #101)

- **Tabs on the Assets screen.** One tab for each kind the household holds, in the order **Metals, Property,
  Vehicles, Other** (`heldKinds`, `assetTabKinds`); a kind that is not held has none, and with one kind there
  is no tab bar at all and the same content shows. The bar is the debt page's pattern (#59): a scrollable
  Material `TabBar` with no `TabBarView`, the panel being the page's own scroll, so a long label or large
  text scrolls the bar rather than squeezing a tab. Each `Tab` is 48 dp tall, carries its label, its selected
  state and its place ("2 of 4") in its own semantics, and the bar is named _Kinds of asset_. The _Add an
  asset_ button sits above the bar, so it is reachable on every tab.
- **A tab's content, top to bottom:** the kind's **Total** (`_KindTotal`: the sum of the values in the
  household's currency, in `Decimal`, as before; an asset in another currency is noted on its own row and
  never converted, ADR-0022; its accessible name says the kind), then the chart, then the assets. Metals: the
  _Metals over time_ card, then the folded metals, unchanged from #100. Property, Vehicles and Other: the
  **Value over time** card (below), then the kind's card with its rows.
- **Which tab.** The address first (`/more/assets?tab=metals|property|vehicles|other`, so a link can open a
  tab), then the tab last chosen, kept in memory for the app's lifetime (`assetsTabProvider`, never written
  anywhere, as the debt tabs do), else the first kind held. A word that is not a tab, or a kind no longer
  held, falls back the same way. Choosing a tab goes to the address with its `tab`, as the debt page does.
- **Value over time** (`ValueHistoryCard`, `kindValueHistoryProvider`): `GET /api/assets/values/history?kind=
&range=`, default 1 month, the same five range chips as metals (`ValueRangeChips`, shared with the value
  screen). Like the web: a Total chart (the server's `total`, when more than one asset is in the household's currency) and then each asset's own chart on its own fitted scale, under a heading with its name and value now. **Points are a
  step**: `stepPoints` adds, before each later point, one at its day holding the value before it, so the line
  runs flat and rises on the day the value changed. Every figure on it is one of the server's strings;
  nothing is computed. One scale means one currency: an asset in another currency than the household's has no
  line and is named under the chart (_{name} is in {currency}, so it has no line here._), consistent with the
  server leaving it out of `total`. A line of one point says _One value so far..._, no values in the range says _No values in this range yet._, and a note says a value holds until the next, so lines move in steps; a failed read is
  the usual inline error with _Try again_, the rest of the tab untouched; stale data is labelled. Reads come
  from the cache like every other screen.
- **A 404 is an older server.** The card is absent with no error, and so is each asset's _Value history_ link
  (it is shown unless the kind's history read has answered 404). The phone may be newer than the server.
- Strings: the web's keys `assets.tabs.label|metals|property|vehicles|other|total` and
  `assets.values.heading|chartLabel|said|total|steps|onePoint|empty`; phone-only `assets.tabs.totalSaid` and
  `assets.values.notDrawn`.
- Tests: `assets_tabs_test.dart` (the step model, tabs shown, hidden for one kind, remembered across a trip to
  Value history and to Net worth, opened by the address, semantics and 48 dp, add reachable, the per-kind chart
  with its step points and range requests, another currency, empty, a failed read, the 404 fallback, a
  `VIEWER`). The new routes are `ValuesFake` (`test/support/asset_values_shape.dart`), served through
  `FixtureServer.intercept`. The Assets goldens changed because the screen now has tabs and a total; new
  goldens are `assets-tabs` (light, dark, rtl, text-2x), `assets-tab-property` (light, dark),
  `assets-tab-property-assets`, `assets-tab-property-text-2x`, `assets-tab-property-viewer` and
  `assets-tabs-one-kind`.

## Value history (#102, 0.6.1)

**Status:** the server, the web and the phone are built (this section and *As built (web, #101/#102)* and
*As built (phone, #101/#102)*); the user guide is the next slice of #102.

### What it is

A home, a vehicle or any other non-metal asset keeps **every value it has had as a dated entry**, so
its value is a line over time rather than one number with an *Updated* date. The line feeds three
things: a **Value history** page per asset (list, add a past value, delete), **Value over time**
charts for the Property, Vehicles and Other tabs (#101), and **net worth history** (#69), which now
reads a past day's value from the entry in effect then. A later price source for homes and vehicles
(#63) will only add entries.

Metals keep their own model (Bought and Sold entries, above) and are refused here.

### The entry model

An entry is a row of the existing `asset_values` table (V41, *Data model*): **household** (direct
column, with a composite foreign key through the asset), **asset**, **date** (`value_as_of`),
**amount** (`value`, `NUMERIC(19,4)`, not negative, in the asset's currency), **source** and
**created at**. The decision recorded here: the entries *are* `asset_values`, not a second table.
That table already kept every value typed since assets shipped (the older edit path adds a row, and
the assets trend and the net worth history read them), so a copy would duplicate it and a backfill of
"the current value" alone would throw the earlier values away.

- **Source** is `MANUAL` (typed by a member of the household) and nothing else yet. The column is
  `text` with a check naming `MANUAL`; the price source (#63) widens the check in its own migration.
- **The current value is the latest entry by date; on a tie, the latest created wins.** Every reader
  (the asset list, net worth, the trend, the history) orders the same way.
- **One manual entry per asset per day.** A member's second value for a day replaces the first (the
  rule the edit form always had), whether it arrives by the older edit path or by `POST`. Entries
  from different sources can share a day, which is what the tie rule is for.

### Rules

- **Add a past value** with a date **no later than today** and not before 1900. There is no household
  time zone (see `HouseholdDay`), so "today" is the latest date anywhere on Earth now (UTC+14): a
  member east of the server may enter their own today, and nobody may enter a day nobody has reached.
  A later date is `400 validation-failed`, field `date`. Money is a string, at most 4 decimals, and no
  finer than the currency's minor unit (as every asset amount); not negative.
- **The older edit path is unchanged.** `PATCH /api/assets/{id}` with `value` and `valueAsOf` adds an
  entry dated `valueAsOf` (the date the client sends, which the clients set to today) or replaces that
  day's own entry, exactly as before. A phone a release behind therefore behaves as it did, and what it
  writes shows up as an entry. Adding or deleting an entry **bumps the asset's `version`**, as the
  edit path does, so an older client holding a stale copy gets its `409 stale-version`.
- **Delete an entry, but never the last one** of an asset: `409 asset-value-last`. An asset always has
  a value; delete the asset to remove its history.
- **Cap:** at most **1,000 entries** per asset (`409 asset-limit-reached`, the existing cap on values).
  Replacing a day's entry adds none.
- **Metals are refused** on every route here with `400 asset-value-entries-not-for-metals`. A live
  holding has no typed values, and a manual metal's history is its quantity and the spot price.
- **Scoping and roles.** The household comes from the caller's verified membership, never from the
  request. Any member reads; `OWNER` and `MEMBER` write; a `VIEWER` gets `403 read-only-role` before
  anything is looked up, so it learns nothing about which ids exist. An asset or entry of another
  household is `404`, and an entry id under one's own asset that belongs elsewhere is `404` too.
  Cookie and bearer authorise identically.

### API

| Method | Path | Notes | Who |
|---|---|---|---|
| `GET` | `/api/assets/{id}/value-entries?page=&size=` | Page of entries, newest date first (ties newest created first): `id`, `value`, `currency`, `date`, `source`, `createdAt` | any member |
| `POST` | `/api/assets/{id}/value-entries` | `201` + `Location`. Body `date` (ISO date), `value` (string). Returns the entry. Replaces the member's own entry for that day | `OWNER`/`MEMBER` |
| `DELETE` | `/api/assets/{id}/value-entries/{entryId}` | `204`; `409 asset-value-last` for the only entry | `OWNER`/`MEMBER` |
| `GET` | `/api/assets/{id}/value-history?range=` | One asset's line | any member |
| `GET` | `/api/assets/values/history?kind=&range=` | A kind's lines | any member |

`range` is `1w`, `1m` (the default), `3m`, `1y` or `all`, the same set as metals history; anything else
is `400 validation-failed`, field `range`. `kind` is `PROPERTY`, `VEHICLE` or `OTHER`; missing or
unknown is `400 validation-failed`, field `kind`; `PRECIOUS_METAL` is the metals code above.

```json
GET /api/assets/{id}/value-history?range=1y
{ "assetId": "…", "name": "Home", "kind": "PROPERTY", "currency": "GBP",
  "points": [ { "day": "2025-12-05", "value": "395000.0000" },
              { "day": "2026-03-01", "value": "410000.0000" },
              { "day": "2026-12-05", "value": "410000.0000" } ] }

GET /api/assets/values/history?kind=PROPERTY&range=all
{ "kind": "PROPERTY", "currency": "GBP",
  "total":  [ { "day": "2026-03-01", "value": "500000.0000" } ],
  "series": [ { "assetId": "…", "name": "Home", "kind": "PROPERTY", "currency": "GBP",
                "points": [ { "day": "2026-03-01", "value": "410000.0000" } ] } ] }
```

- **A value is a step.** It holds from its date until the next entry, so a series has a point **only
  where it changes**, at the **start of the range** (the value then in effect, when there is one) and
  at **today**; the client draws the steps. Days before an asset's first entry are absent, not zero.
  `all` has no start point. Oldest first; `day` is an ISO date.
- **Per kind:** one series per asset of the kind (its own currency, so an asset in another currency
  still has its line), and **`total`**, the sum of the assets **in the household's base currency**
  (`currency`); an asset in another currency is left out of the total and never converted (ADR-0022).
  An asset not yet valued on a day adds nothing to that day.
- It is computed on read and stores nothing, so deleting or adding an entry corrects the whole line.
- Error codes: `asset-value-last` (409), `asset-value-entries-not-for-metals` (400),
  `asset-limit-reached` (409), `validation-failed` (400), `not-found` (404), `read-only-role` (403).

### Net worth history

It already reads `asset_values` through `AssetValuer.valueOn` ("the latest value on or before the
day"), so **a past day uses the entry in effect then, not today's value carried back**. What this
slice adds is that the order is now date, then created. Every add, replace or delete of an entry is
written through the same entity listener (`NetWorthHistoryWatch`) as an edit, in the writing
transaction, and marks the household dirty **from the entry's date** (rounded down to the month): the
job rebuilds from there "within minutes", and days before are not touched. Deleting an entry marks
from its date, so the line goes back.

### Data model (V57)

Additive, on `asset_values`:

- `source text NOT NULL DEFAULT 'MANUAL'` with `ck_asset_values_source CHECK (source IN ('MANUAL'))`.
- `uq_asset_values_asset_day` becomes the partial unique index `ux_asset_values_manual_day` on
  `(asset_id, value_as_of) WHERE source = 'MANUAL'`: the same rule for every row that exists, and
  room for another source to share a day.

### Upgrade

**The backfill is the table itself.** Every value any asset has ever had is already a row, with its
date, and becomes an entry as it is; no row is copied, moved or rewritten, and an asset with no value
(a live-priced metal) has none. After upgrading, with nothing to do, an existing install sees:

- every asset's value, *Updated* date, equity, net worth and trend **unchanged**;
- the history it already had as its first entries (a home revalued three times has three), listed
  newest first, ready to add earlier values to or delete from;
- the cached net worth history untouched (the migration moves no value).

The previous release's clients ignore all of it: a phone a release behind keeps editing the value on
the old path, and what it writes appears as an entry. The server upgrades first; a new phone build may
rely on these routes only once the server has them. `deploy/upgrade.sh` backs up first, as ever. The
migration is tested against a demo-shaped database (`AssetValueEntriesUpgradeIT`).

### Security considerations

- **Household data.** What a home or car was worth, and when, is among the most disclosing data the
  app has. Entries carry `household_id` directly with the composite foreign key of V41; every
  repository method takes the household from the caller's verified membership, and the history loads
  assets and entries for that household alone.
- **Attacks considered.** A `VIEWER` posts or deletes: stopped by `MembershipService.requireWriteAccess`
  before anything is looked up. A member names another household's asset or entry in a path: `404`,
  indistinguishable from a missing one (the asset is found by `(id, householdId)`, the entry by
  `(id, householdId, assetId)`). A forged cross-site write: CSRF is on. A client names the household in
  the body: unknown properties are refused and there is no such field. Two writes racing: the asset row
  is locked (`SELECT … FOR UPDATE`) while the cap and the keep-one rule are checked, by the entry
  routes and by the older edit path alike (`AssetValueEntryRaceIT`). A heavy read: the history asks
  the database only for the requested kind's assets and the range's entries (plus the value in effect
  at its start), as a four-column projection, so a read costs what the kind holds in the range.
- **Nothing here logs an amount or a date.** Audit lines carry ids.

### Testing notes

- `AssetValueHistoryCalculatorTest`: steps, the range's start, today, days before the first entry,
  sums across assets, and the tie rule.
- `AssetValueEntryIT`: `401`, viewer `403` on every write on both transports (real and unknown ids),
  CSRF `403`, another household's asset and entry `404`, every refusal, the cap, never the last entry,
  metals refused, the older edit path adding and replacing an entry, the history routes.
- `AssetValueEntriesUpgradeIT`: migrates a demo-shaped database from V56 to V57 and checks that every
  value is kept as a manual entry with its date, nothing displayed changes, and the same-day rule holds.
- `NetWorthHistoryIT`: a value added for a past day moves only the days it was in effect, earlier days
  keep the old value, and deleting it puts the line back.

### Out of scope

- Fetching prices (#63); editing an entry (delete and enter again); the user guide (the next slice of
  #102).

### As built (web, #101)

`/assets` has **tabs**, the debt page's pattern (`role="tablist"`, roving `tabindex`, arrows wrap,
Home/End, moving focus activates; the open tab is `?tab=metals|property|vehicles|other`, replaced in
history, and the last choice is kept in memory by `AssetsTabService` for when the URL has none).

- **One tab per kind held**, in the order Metals, Property, Vehicles, Other. **No tablist at all**
  when one kind is held; the page then shows that kind as before. A `tab` naming a kind not held, or
  nonsense, opens the first tab.
- **Each tab: the kind's total, its chart, its assets.** The total is the sum of the kind's values
  in the household's currency (display arithmetic on the server's strings; another currency is left
  out, as the row already says). Metals: Metals over time, then the folded metals (#100, unchanged;
  the metals history is asked only while the Metals tab is open). Property, Vehicles, Other: **Value
  over time** (`ValueHistoryComponent`) from `GET /api/assets/values/history?kind=&range=`, with the
  same range switch as metals (default 1 month).
- **Value over time** is one small chart per asset on its own scale (a car is not flattened by a
  house), each with its value now and its change over the range, plus a **Total** chart when more
  than one asset is in the household's currency. Lines are **steps**: `stepPoints()` inserts a point
  at each change day holding the previous value. An asset with one point has no line yet and says so.
- A `404` from the history route (an older server) hides the chart with no error; any other failure
  is shown with *Try again*, and the assets stay.
- **Add an asset** stays in the page header on every tab; Net worth and Home still link to `/assets`.
- Non-metal rows gain a **Value history** link to `/assets/:id/values` (viewers too).

### As built (web, #102)

`/assets/:id/values` (`ValueEntriesPage`, a sibling of Bought and sold): the **value now** (the
server's asset value, read back after every change), the asset's **Value over time** step chart with
the range switch, an **Add a value** form (writers only), and the **values newest first**, each with
its date and source (*Entered by you*; any other source is *From a price source*).

- The date defaults to today and may not be later (checked in the browser and by the server); the
  value is an unsigned decimal string, never parsed. A server `400` marks its field.
- **Delete** asks first. With one entry left it is **disabled** and a hint says an asset keeps at
  least one value; if the server still answers `asset-value-last` (another member got there first)
  the page words it and reads the list again.
- A `VIEWER` sees the value, chart and list, no form and no Delete. A metal holding, or an unknown
  asset, shows *"That asset isn't here, or it has no value history."*
- Errors are worded by code through `en.json` (`error.asset-value-last`,
  `error.asset-value-entries-not-for-metals`, the existing `error.asset-limit-reached`).
- Tests: unit specs for the tabs, charts, step points, the page and the 404 fallback;
  `tools/ui/specs/app/assets-tabs.spec.ts` in both viewports and both themes.

### As built (phone, #102)

- **Value history** is `/more/assets/:id/values` (`AssetValuesScreen`), linked as _Value history_ from each
  non-metal asset row for every role (a metal keeps _Bought and sold_). It shows, top to bottom: **Value now**
  (the asset list's own value, the server's latest entry); the **Value over time** chart for this asset (`GET
/api/assets/{id}/value-history?range=`, the same range chips and step drawing); for `OWNER`/`MEMBER` only, the
  **Add a value** form; and the **Values** list, newest first (one page of 200 from `GET .../value-entries`),
  each row a value, its date and its source (_Entered by you_ for `MANUAL`).
- **Add.** A date picker that stops at **today** (the server's own rule is the latest day anywhere on Earth, so
  the phone is stricter), defaulting to today, and a value kept as the typed string (`amountProblem`: digits and
  a dot, no sign) and sent as the string (`{"date":"YYYY-MM-DD","value":"123.45"}`). After the write the screen
  asks the asset list again and says _Value added._; the value now is the server's. A second value for a day
  replaces the first on the server, as the edit form always did.
- **Delete** asks first, then removes only that entry. **The last entry has its Delete switched off, with the
  reason written under the list** (_An asset keeps at least one value. Delete the asset to remove them all._),
  and the server's `409 asset-value-last` is worded too (_An asset keeps at least one value, so this one can't be deleted._), for a second
  device that got there first. `409 asset-limit-reached` and `403 read-only-role` use the usual error lines. A
  `VIEWER` sees the value, the chart and the list, and no form and no Delete (the server enforces it anyway).
- **Offline.** Reads come from the cache and are labelled when stale (_Last updated ... you're offline_). **Writes
  are never queued**: the value now is the latest entry, which is the server's to choose, so offline the Add and
  Delete controls are off with the usual note.
- **Not here.** An id that is not in the household, a metal (`asset-value-entries-not-for-metals` is never
  asked: the screen checks the kind first), or a server a release behind (404 on the entries) reads _That asset
  isn't here, or it has no value history., with no error and no controls. The page is reachable only from a link
  the Assets screen hides on an older server.
- **Server first.** The phone relies on `/value-entries`, `/value-history` and `/values/history`, which exist from
  the server of #102; on an older server it simply does not show them.
- Strings: the web's keys `assets.values.link|title|back|notFound|now|add|date|dateFuture|value|save|list|emptyList|added|removed|lastHint|source.MANUAL|source.other|delete.*`, `error.asset-value-last` and
  `error.asset-value-entries-not-for-metals`; phone-only `assets.values.linkFor` and `assets.values.deleteFor` (the
  accessible names of the link and of each Delete).
- Tests: `asset_values_test.dart` (the entry models and body, the screen: entries newest first with the step
  chart, ranges, add as a string, the date picker's last day, validation, delete with confirm, the last-entry rule
  and `asset-value-last`, the limit, `VIEWER`, offline, stale label, not-here and the 404 fallback). Goldens:
  `asset-values` (light, dark, rtl, text-2x), `asset-values-list`, `asset-values-last` (light, dark) and
  `asset-values-viewer`.
## Sell and Add more (#103, 0.6.1)

**Status:** the server (`V59`), the web and the phone (*As built (phone, #103)*) are built. The user guide is
the next slice of #103. The owner's decisions are on issue #103 (5 Dec 2026) and are final.

### What it is

_Bought and sold_ as a page is replaced by three things: **Sell**, **Add more** and a **History**
list. Selling an asset says what you got for it and, if you name an account, puts that money in the
account. Adding a holding, or adding more to one, can say what you paid and, if you name an account,
takes it out of the account. **Money that moves, moves an account** (CLAUDE.md rule 13, ADR-0045);
naming no account records the sale or purchase alone, and the screen says no money moved.

### Rules

- **Sell a metal holding.** A **quantity** (part or all; absent means all that is held), a **date** no
  later than today, the **amount received** and an optional **Into** account.
  - The sale is a **Sold entry** of the existing model (#80), carrying the amount. The holding's
    quantity follows the entries as before, and never goes below zero on any date: an oversell is
    `400 metal-quantity-negative`, whoever is first.
  - What is left stays the holding. The sale that takes it to **zero** also sets the asset's `soldOn`
    to the sale's date: the holding is **sold**, listed under Sold, and counts for nothing **from that
    day**. Its entries and its place in net worth history stay. Adding more (or undoing the sale)
    brings it back.
  - A holding sold down to nothing under 0.6.0 (no `soldOn`) is **shown as sold** (`sold: true`) but is
    **valued as it always was**: nothing changes on upgrade.
- **Sell a home, vehicle or other asset.** Whole only (`quantity` is refused), same fields. The asset
  gets `soldOn`, `soldAmount` and, with an account, `soldTransactionId`. It leaves the active list,
  keeps every value entry (#102), and its value line **reads nothing from the day it was sold**. A
  second sale is `409 asset-already-sold`. A debt it secured is untouched: the equity of a sold asset
  with a loan left is negative, which is true.
- **Add more, and buying.** `POST …/metal-entries` and `POST /api/assets` accept an optional **amount
  paid** and an optional **From** account. With an account, the money-out transaction is recorded in
  the same save and **owned by the purchase entry**. An amount with no account records the price
  alone. An account needs an amount above zero. A holding created _with_ a price is a purchase; one
  created without is **"Owned before {date}"**.
- **The transaction.** Written in the account's own currency, which must be the asset's (else `400
validation-failed`, reason `currency-mismatch`; ADR-0022: never converted). The account must be this
  household's (`404`) and open (`409 account-archived`). Dated the sale's or purchase's date, `CLEARED`,
  **no category** (as #87's deposits: a sale is not income, and the household files it), and the
  **asset's name as payee** (so the ledger row reads "Coins" or "Home"). The same `PlannedDeposit` /
  `PlannedSpending` and locked-account path as #88 and #89.
- **Gain or loss.** Information only, never a tax figure, and never stored: computed on read from the
  entries by **average cost** (`MetalCostBasis`). A Bought with a price adds its amount to the pool of
  cost and its quantity to the pool of units; a Sold removes its share, `quantity / units × cost`, and
  the gain is `amount − that cost`, rounded once half-even to four decimals. **Known or nothing:** one
  Bought without a price (the opening entry, any entry from before) makes every later sale unknown
  until a sale empties the pool; then `costBasis` and `gain` are null. A loss is negative. A whole sale
  of a non-metal asset has no cost, so none.
- **Undo.** _A metal sale or purchase:_ `DELETE /api/assets/{id}/metal-entries/{entryId}` (as before).
  It restores the quantity (and, for a sale, the active state) and **deletes only the transaction the
  entry recorded**. If the bank has had its say in it (`RECONCILED`, or matched to a statement line with
  an `external_id`), the undo is refused (`409 asset-sale-settled` or `asset-purchase-settled`) and
  **nothing changes**: the person deletes the transaction from the ledger, which says what they mean.
  A transaction that has since become half of a transfer is not the entry's alone: the entry goes, the
  transaction stays. _A whole sale:_ `DELETE /api/assets/{id}/sale`, the same rules, `409 asset-not-sold`
  when there is none. Deleting the transaction from the ledger first leaves the sale on record with
  `transactionId: null` (the foreign key is `ON DELETE SET NULL`), and a later undo deletes nothing.
- **Opening entry.** Every entry carries `opening`: true for the entry a holding was created with and
  no other. Clients show it as **"Owned before {date}"**, not as a purchase. (Supersedes #90.)
- **Dates.** A sale is dated **no later than today** (the latest date anywhere on Earth now, as #102)
  and not before 1900. A purchase with no account keeps the entry rule (not after tomorrow); one with a **From** account writes a transaction, so it is dated no later than today, as a sale is.
- **Roles.** `OWNER` and `MEMBER` write; a `VIEWER` reads and gets `403` before anything is looked up.
  Cookie and bearer authorise identically.
- **Limits.** The asset limit counts sold assets (delete one to free its place); a holding is limited
  to 1,000 entries, a sale included.

### API

| Method   | Path                                       | Notes                                                                                                                                       | Who              |
| -------- | ------------------------------------------ | ------------------------------------------------------------------------------------------------------------------------------------------- | ---------------- |
| `POST`   | `/api/assets/{id}/sale`                    | Sell. Body `date`, `amount` (string), optional `quantity` (string, metal only; absent = all), optional `intoAccountId`. `200` with the sale | `OWNER`/`MEMBER` |
| `DELETE` | `/api/assets/{id}/sale`                    | Undo a whole sale of a non-metal asset. `204`                                                                                               | `OWNER`/`MEMBER` |
| `DELETE` | `/api/assets/{id}/metal-entries/{entryId}` | Unchanged route; now also removes what the entry recorded                                                                                   | `OWNER`/`MEMBER` |
| `POST`   | `/api/assets/{id}/metal-entries`           | Gains optional `amount` and `fromAccountId` (Bought only; a Sold with either is `400`, sell with `/sale`)                                   | `OWNER`/`MEMBER` |
| `POST`   | `/api/assets`                              | Gains optional `paid` and `paidFromAccountId` (metal only)                                                                                  | `OWNER`/`MEMBER` |
| `PATCH`  | `/api/assets/{id}/metal-entries/{entryId}` | Says what was paid for the **opening entry**, after the fact: body `amount` only (no account, no transaction; the money left long ago). Any other entry is `400 validation-failed`, field `entryId`, reason `not-opening`. Returns the entry; sales then read a gain or loss | `OWNER`/`MEMBER` |
| `GET`    | `/api/assets?status=`                      | `ALL` (the default: what it always returned), `ACTIVE` or `SOLD` (newest sale first)                                                        | any member       |
| `GET`    | `/api/assets/{id}/metal-entries`           | Each entry gains the fields below                                                                                                           | any member       |

```json
POST /api/assets/{id}/sale   { "date": "2026-12-05", "quantity": "4", "amount": "500.00",
                               "intoAccountId": "…" }
200 { "assetId": "…", "kind": "PRECIOUS_METAL", "date": "2026-12-05", "received": "500.0000",
      "currency": "GBP", "entryId": "…", "quantity": "4.000000", "holdingQuantity": "6.000000",
      "soldOut": false, "transactionId": "…", "accountId": "…",
      "costBasis": "400.0000", "gain": "100.0000", "version": 7 }
```

- **Sale response:** a whole sale of a non-metal asset has `entryId`, `quantity`, `holdingQuantity`,
  `costBasis` and `gain` null and `soldOut: true`. `transactionId` and `accountId` are null when no
  account was named: **no money moved**, and the client says so. `version` is the asset's, after.
- **Entry** (`MetalEntryResponse`, and the response of `POST …/metal-entries`, which also has
  `holdingQuantity`): the old `id`, `kind`, `date`, `quantity`, `createdAt`, plus `amount` (what was
  paid or received, null with no price), `transactionId` and `accountId` (null when no money moved),
  `opening`, and on a sale `costBasis` and `gain` (null unless known).
- **Asset** (`AssetResponse`): plus `sold`, `soldOn` (null for a holding at nothing with no sale on
  record), `soldAmount`, `soldTransactionId`, `soldAccountId`. A sold asset's `value` is zero and its
  `valueAsOf` the day of the sale.
- All amounts are strings (ADR-0006), `NUMERIC(19,4)`; quantities have six decimals.
- **New error codes** (all `409`; the clients render them, ADR-0023): `asset-already-sold`,
  `asset-not-sold`, `asset-sale-settled`, `asset-purchase-settled`. Existing codes reused:
  `validation-failed` (with `field`, and `reason` `currency-mismatch` or `not-positive`),
  `metal-quantity-negative`, `account-archived`, `asset-limit-reached`, `not-found`, `read-only-role`,
  `record-busy` (a lock that was not granted, or a deadlock: nothing was written, send it again).

### Net worth, and net worth history

A sold asset is **out of today's net worth** and its place in the _Not in this total_ list. History is
computed on read, so it **keeps the days before the sale and drops the asset from the day of it**:
`AssetValuer.valueOn` and its `Cursor` return zero from `soldOn`. A live-priced holding is now valued
on a past day at **what it held that day** (from its entries), not at today's quantity, so a sale (or
any entry) no longer rewrites the days before it. A change to `soldOn` or the quantity marks the
household's history to rebuild, as any asset change does. The kind's value-over-time lines read zero
from the day of a sale.

### Data model (V59)

Additive:

- `metal_entries`: `amount NUMERIC(19,4)` (null: no price), `transaction_id` (composite foreign key to
  `transactions`, `ON DELETE SET NULL`, unique where set), `opening boolean NOT NULL DEFAULT false`.
  Checks: an amount is not negative; a transaction needs an amount; the opening entry is a Bought with
  no transaction (a price may be said for it afterwards).
- `assets`: `sold_on`, `sold_amount NUMERIC(19,4)`, `sold_transaction_id` (same foreign key and
  uniqueness). Checks: a price or a transaction belongs to a sale.
- **No new table.** The sale of a metal is its entry; the sale of anything else is a state of the
  asset, so the household's own history of the asset is never split across two places.
- **The one backfill** is `opening`: the earliest-created entry of each metal holding, if it is a
  Bought. For a holding that existed at V53 that is the Bought the migration wrote; for a later one, the
  entry its creation wrote. It only labels. (A holding whose first entry was deleted by hand would label
  its next-earliest: a wrong caption, nothing more.)

### Upgrade

An existing install sees, after upgrading with nothing to do:

- every asset, value, quantity, version, equity and net worth **unchanged**;
- every Bought and Sold entry as it was, with **no price and no account**, listed in History;
- the entry each holding was created with captioned _Owned before_;
- **no transaction created** for any past entry;
- a metal holding sold down to nothing under 0.6.0 listed under Sold, and still valued as before.

The previous release's clients ignore all of it: a phone a release behind keeps editing the quantity
on the old path, which records its difference as before, and its list (no `status`) is the same list.
The one thing it cannot do is undo a sale it did not make, which it cannot see. **The server upgrades
first**; a new phone build may rely on these routes only once the server has them. `deploy/upgrade.sh`
backs up first. Tested against a demo-shaped database (`AssetSaleUpgradeIT`).

### Security considerations (threat model)

**Assets.** What was paid for and received from a household's metals, homes and cars, and when, is
among the most disclosing data the app has; the transactions that follow move real balances; the
settled state of a transaction is the bank's word, which the app must not overwrite.

**Actors.** An unauthenticated stranger; a member of **another household** naming our ids; a `VIEWER`
trying to write; a member attacking their own data (a negative or zero amount, an oversell, a replayed
or raced request, an account they do not own or in another currency); a hostile page (CSRF); someone
with a stolen cookie or token (no more than the member could do).

**Entry points.** `POST`/`DELETE /api/assets/{id}/sale`; `POST …/metal-entries` and `DELETE
…/metal-entries/{entryId}` (new fields, and a delete that now reaches the ledger); `POST /api/assets`
(`paid`, `paidFromAccountId`); `GET /api/assets?status=`; the entry and asset reads (new fields). No
background job.

**The money-moving writes.** (1) Sale into an account: a money-in transaction. (2) Purchase from an
account: a money-out transaction. Each is written in the same database transaction as its entry or
asset state, so they commit or roll back together. **Undo** deletes the transaction the entry recorded,
and the entry; the one delete that touches the ledger is guarded by `SettledTransactionGuard`.

**Attacks considered.**

| Attack                                                         | Verdict   | Control, and where                                                                                                                                                                                                                                 |
| -------------------------------------------------------------- | --------- | -------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| A `VIEWER` sells, buys or undoes                               | Real      | `MembershipService.requireWriteAccess` first in every write, before any lookup, so even an unknown id is `403` (`AssetSaleIT.a_viewer_cannot…`, both transports)                                                                                   |
| A member names another household's asset in a path             | Real      | Looked up by `(id, householdId)` from the caller's membership: `404`, indistinguishable from missing                                                                                                                                               |
| A member names another household's **account** as Into or From | Real      | The account is read through the caller's household (`findByIdAndHouseholdIdForUpdate`): `404`; nothing written (`another_households_asset_or_account…`). The body has no household field, and unknown properties are refused                       |
| Money out of or into an account in another currency            | Real      | The ledger path checks the account's currency against the asset's: `400 currency-mismatch`. Never converted (ADR-0022)                                                                                                                             |
| A zero or negative amount, or one finer than the currency      | Real      | `@Pattern` on the DTO, `AmountText` `NOT_NEGATIVE` and the currency's decimals in the service, `CHECK` constraints; an account needs an amount above zero                                                                                          |
| A float or a JSON number for money                             | Real      | Strings only; `CoreConfig` refuses a number                                                                                                                                                                                                        |
| An oversell, or two sales racing past the quantity             | Real      | The asset row is locked (`FOR UPDATE`) before the rule is checked; the second sees the first's quantity and gets `400 metal-quantity-negative`. `assets.quantity >= 0` check backs it (`two_sales_that_would_oversell…`)                           |
| Two whole sales of one home race                               | Real      | The same lock; the second finds `soldOn` and gets `409 asset-already-sold`, one transaction is written                                                                                                                                             |
| A deadlock between a sale, an undo and a transaction edit      | Real      | Lock order is fixed: **asset, then account, then transaction** (`SettledTransactionGuard` is called after the account lock). A lock not granted or a deadlock is `409 record-busy` through `ApiExceptionHandler`, nothing written                  |
| Undoing a sale that deletes a bank-matched row                 | Real      | `deleteRecordedUnlessSettled` locks the row and re-reads it, refusing `RECONCILED` or `external_id`: `asset-sale-settled` / `asset-purchase-settled`, whole undo rolled back (`undoing_a_sale_the_bank_has_settled…`)                              |
| Undo deletes a transaction that is not the entry's             | Real      | Only the id the entry itself recorded is ever deleted; a link made any other way does not exist (no route links an existing transaction); one that became half of a transfer is left alone (`a_sale_paired_into_a_transfer…`)                      |
| One transaction owned by two entries                           | Real      | `ux_metal_entries_transaction`, `ux_assets_sold_transaction`                                                                                                                                                                                       |
| A viewer or other household reads who paid whom                | Real      | Reads are household-scoped; the payee is the asset's own name                                                                                                                                                                                      |
| Replaying a request writes a second sale                       | Accepted  | A partial sale posted twice is two sales (the second may be refused as an oversell). There is no `Idempotency-Key` on any money route yet (#87, #88, #89 are the same); a whole sale is protected by `asset-already-sold`. Revisit with the others |
| CSRF on the new writes                                         | Real      | CSRF stays on for cookies; bearer carries no ambient credential (ADR-0018)                                                                                                                                                                         |
| Information leak in an error or log                            | Real      | Errors carry codes and the field; audit lines carry ids only, **never an amount, quantity or date**; every `toString` is redacted                                                                                                                  |
| A heavy read (gain on a long history)                          | Real      | At most 1,000 entries a holding, and cost is computed over one holding's entries per list request                                                                                                                                                  |
| Sold-asset valuation used to hide a debt                       | Ruled out | A sale leaves the secured debt alone; net worth counts the debt as ever                                                                                                                                                                            |

**Accepted risks.** The replay above. A gain figure from average cost is information, not advice or a
tax return, and is labelled so. The list of everything (`status=ALL`) is the default so an older
client keeps working, which means an older phone still lists a sold item; the server upgrading first
and the phone after is the mitigation, and the older phone's net worth is the server's.

### Testing notes

- `MetalCostBasisTest`: the pool, a blended average that a sale does not change, no rounding left over
  on selling all, a loss, an unpriced purchase making later sales unknown, an emptied pool starting a
  known one, a sale with no price, half-even rounding at four decimals.
- `AssetValuerSaleTest`: a live holding valued at the day's quantity, the cursor reading the same, a
  sold home worth nothing from its day and its old value before.
- `AssetSaleIT`: **every case asserts the account balance.** Sell part and sell all; sell with no
  account (no transaction, balance unchanged); undo a sale (balance and quantity restored); undo refused
  when reconciled and when matched (`external_id`) for sales, purchases and whole sales, with the balance
  unchanged; buy with From at create and by Add more, and undo; gain and loss by average cost and
  unknown for an opening entry; a home sold whole, undone, refused twice, refused in part; the transaction
  deleted from the ledger first; paired into a transfer; `VIEWER` `403` on both transports for real and
  unknown ids; another household's asset and account `404`; every refusal writes nothing; two sales that
  would oversell, and two whole sales, race; the older entry shape and quantity edit still work.
- `AssetSaleLedgerRaceIT`: undoing a sale races a user deleting the same transaction, eight rounds each for a metal and a whole sale: never a `5xx` (the loser is `404`, or a `409` `record-busy` or `stale-version`), no orphan transaction, the balance restored, the entry gone or standing unlinked. A concurrent delete of one transaction now answers `409 stale-version` instead of `500` (`ApiExceptionHandler` maps the JPA `OptimisticLockException` too).
- `AssetSaleNetWorthHistoryIT`: the days before a sale keep the asset, the days from it do not and hold
  the money, and undo puts the line back.
- `AssetSaleUpgradeIT`: migrates a demo-shaped database from V57 to V59 and checks nothing displayed
  changes, no transaction is created, the opening label, the two lists, and the new checks.

### As built (web, #103)

- **`/assets/:id/entries` is now the holding page** (`MetalEntriesPage`; the route is unchanged, the
  link reads *Buy and sell* since #105, *Holding* before). It shows the holding now, **Sell** and **Add more** (writers; Sell is hidden
  once sold out), and **History**: purchases and sales newest first. Each line has the amount (*Paid*
  or *Received*, or *No price recorded*), the account (*Into* / *From*, or *No account changed*) and,
  on a sale, the server's gain or loss in words (*Gain $25.00.* / *Loss $25.00.* / *No gain or loss.*;
  nothing when `gain` is null). The old Bought form is gone. The opening entry reads *Owned before
  {date}* with **Set what you paid** (PATCH, no account field, says it moves no money).
- **One dialog for the three acts** (`HoldingDialogComponent`, mode `sell` / `buy` / `paid`). The
  account list is open accounts in the asset's currency. **While no account is chosen a note says no
  money will move; once one is, it says the amount is added to or taken out of its balance.** A date
  after today is refused in the browser (a purchase with no account may be dated tomorrow); an account
  needs an amount above zero. A weight and amount are strings throughout.
- **After a sale** the page says what happened (*Sold 2 g for $X into Checking.* or *... No money
  moved.*) from the response's `accountId`, plus the gain or loss. After Add more, *Added 5 g. $X paid
  from Checking.* or *No money moved.*
- **Undo and Delete confirm first** and say what the account will see: *comes out of* for a sale,
  *goes back into* for a purchase, *No account changes* when the entry recorded none. Sales read *Undo
  sale*, purchases *Delete*. `asset-sale-settled`, `asset-purchase-settled`, `metal-quantity-negative`,
  `record-busy` and `stale-version` are worded by code; `asset-already-sold`, `asset-not-sold` and
  `stale-version` also re-read the page.
- **Lists.** `/assets` reads `?status=ACTIVE` and `?status=SOLD` (filtered again by `sold`, for a
  server that ignores `status`). Tabs, totals and charts are of active assets; each tab has a **Sold**
  card (date and amount; a metal sold to zero shows there with a link to its holding page; a
  non-metal has **Undo sale**). A kind that holds only sold assets keeps its tab.
- **Whole sale** of a non-metal: **Sell** on its row and on its Value history page; the latter shows
  *Sold {date} for {amount}* with **Undo sale** once sold.
- **Add an asset** (metal) has *What you paid* and *From*, with the same note.
- A `VIEWER` sees history and the Sold list and no Sell, Add more, Set what you paid, Undo or Delete.
- Strings live under `assets.sell.`, `assets.buy.` and `assets.history2.`; the old `assets.entries.*`
  keys are kept (the phone still reads them). `error.asset-value-entries-not-for-metals` no longer
  names a page.
- Tests: unit specs for the page, the lists, the services; `tools/ui/specs/app/assets-sell.spec.ts`
  in both viewports and both themes, over the mock in `tools/ui/fixtures/asset-sales.ts` and
  `metal-history.ts` (which keeps no balances: the ITs assert them).

### Out of scope

- The user guide (the next slice of #103); selling part of a non-metal asset;
  editing a sale (undo and enter again); tax reporting; `Idempotency-Key`; recording a purchase of a
  non-metal asset.

### As built (phone, #103)

- **The phone relies on a server newer than 0.6.0.** Sell, Add more with money, _Set what you paid_ and
  the new fields are offered only when `GET /api/release-notes` (readable by every member) lists a
  release after `0.6.0` (`serverHasSale`, the same signal One time uses, #104). Unread, unreachable or
  older counts as **no**: the phone then keeps the old behaviour and sends no field an older server
  refuses. **The server upgrades first.**
- **The `status` filter is not sent.** The default list (`ALL`) already carries every asset with its
  `sold` flag, so the phone splits it itself and sends no query the older server would ignore. (One
  request, one cache, and the debt page's equity line and Net worth read the same list as before.)
- **The holding** replaces _Bought and sold_ at `/more/assets/:id/entries` (`HoldingRoute` chooses the
  new `HoldingScreen` or the old `MetalEntriesScreen` once the notes have answered; it waits, never
  flashing the wrong page). It shows **You hold**, **Sell** and **Add more** (owners and members; **Sell**
  is absent at nothing held), and **History**, newest first in the server's order. A `VIEWER` reads the
  history and sees no action.
- **History rows.** _Bought 40 g_ / _Sold 10 g_, the date, _Paid_ / _Received_ with the amount, _From_ /
  _Into_ with the account's name, and on a sale _Gain_ or _Loss_ (the size of it, never a minus sign) when
  the server sent one. An entry from before has no price and no account and shows neither. The opening
  entry reads **Owned before {date}** with the weight, and has **Set what you paid**. Every entry has
  **Delete** (a purchase) or **Undo** (a sale).
- **Confirms say which way money goes** (CLAUDE.md rule 13): _40 g on May 12 is removed, and $2,400.00
  goes back into Everyday Checking_; _The sale of 10 g on Jul 1 is undone, and $700.00 leaves Emergency
  Fund_; an entry that moved nothing says _No money moves_. The server then deletes only what the entry
  recorded; `asset-sale-settled`, `asset-purchase-settled`, `metal-quantity-negative`, `record-busy` and
  the rest are worded from their codes and change nothing on screen.
- **The Sell sheet** (`SellSheet`): _How much to sell_ (a metal only, blank = all, sent as the typed string
  and left out when blank), _Date sold_ (a picker that stops at **today**), _What you got_ (an amount,
  kept as a string) and **Into**, an optional account among the **open accounts in the asset's own
  currency** (never converted, ADR-0022). With no account the sheet says **No money moves** under the
  picker; with one it says where the money goes. An account needs an amount above zero (checked before
  sending). A home, vehicle or other asset is sold **whole** (no quantity field) from its row. On success
  a **snackbar** says what happened: _Sold for $700.00. The money is in Everyday Checking. Gain $100.00._
  or _… No money moved._ Gain or loss is the server's figure, shown only when it sent one, a loss as _Loss
  $25.50._ The phone adds up nothing.
- **Add more** (`AddMoreSheet`): weight, date, an optional price and an optional **From** account, same
  account rules and the same note. A price with no account is recorded alone; an account with no price is
  refused before it is sent. The old _Bought_ form is gone on a server that has this.
- **Set what you paid** (`OpeningPriceSheet`): says on screen that it records the price only and **no
  money moves**; `PATCH …/metal-entries/{id}` with `{amount}` and nothing else.
- **Add an asset** (a metal, on a server that has it) gains **What you paid (optional)** and **From**;
  `paid` and `paidFromAccountId` are sent only when typed, the account only with a price. Its picker follows
  the currency (USD for a live price, else the one typed or the household's).
- **Tabs and Sold.** Each kind's tab lists its active assets (total, chart, rows) and, below, a **Sold**
  card: the name, _Sold {date} for {amount}_ (no amount for a metal, whose amount is on its entry),
  _Into {account}_ or _No money moved._, and **Undo** (asks first; `DELETE /api/assets/{id}/sale`). Newest
  sale first. A kind with only sold assets still has its tab. A **metal holding sold to nothing** is there
  too (its sales, and their Undo, are entries on its *Buy and sell* page); one sold
  down before sales existed reads _Sold out_ with no day. A non-metal row offers **Sell**; a metal row's
  link reads _Buy and sell_ on a new server and _Bought and sold_ on an old one. Since #105 the sold
  row's **name** is the link to the asset's history (see *As built (#105)*).
- **Writes need a connection and are never queued** (what is left, the gain and the account's balance are the
  server's). After any write every read asks again, accounts included, so a balance on the Accounts tab
  moves with the sale.
- Strings: the web's `assets.sell.*`, `assets.buy.*` and `assets.history2.*` (the web's set is the shared one);
  phone-only `assets.phone.holdingFor|undoSaleFor|undoEntryFor|setPriceFor` (accessible names) and
  `assets.phone.noMatching|needsAmount|wholeNote`. The four new 409 codes and `metal-quantity-negative`,
  `currency-mismatch`, `record-busy` and `stale-version` come from the web's `error.*` keys. The old
  `assets.entries.*` keys stay: the old Bought and sold page still uses them on a server a release behind.
- Tests: `sale_test.dart` (the models and the release gate; sell part and all, with and without an account,
  the no-money note, gain and loss, validation, the date picker's last day, each refusal; non-metal sell;
  offline; Add more with and without From; the opening price; undo and delete with confirms and each error;
  `VIEWER`; the Sold section, a sold-out metal; a server a release behind and one with no notes; Add an
  asset with What you paid). The routes are `SaleFake` (`test/support/sale_shape.dart`, hand-written, served
  through `FixtureServer.intercept`; the server's own ITs assert balances and gains). Goldens:
  `holding`, `holding-history`, `sell-sheet`, `assets-sold` (light, dark, text-2x), and
  `holding-history-opening`, `holding-viewer`, `sell-sheet-into`, `add-more-sheet`, `opening-price-sheet`,
  `undo-sale-confirm`, `assets-sold-metal`, `assets-sell-row`.

### As built (#105)

The owner's fixes after 0.6.1, on the web and the phone together. No server route, field or migration
changed (the one server check, below, found nothing to fix).

- **Renamed.** *Holding* is **Buy and sell**: the metal row's link, the page title and, on the phone, the
  link and its accessible name (*Buy and sell, {name}*; `assets.history2.link`, `assets.history2.title`
  in `en.json`, `assets.phone.holdingFor` in `mobile.en.json`). The older *Bought and sold* page on a
  server a release behind keeps its own strings.
- **Preselected account.** Sell's **Into** starts on the account when exactly one *open* account is in the
  asset's currency, as the check-in's surplus does (#88); its amount is required, so there is no conflict.
  **Add more's From follows the price** while the person has not touched From: with a price typed and
  exactly one matching account it selects that account, with the price blank (or cleared again) it is
  **No account**, so leaving the optional price blank is never refused. Once the person picks From
  themselves (including *No account*) it never changes. With none or several matching accounts nothing is
  chosen. **No account** stays in the list, and the accounts arriving late do not overwrite a choice. The
  money note follows the selection (*No money will move* / *taken out of this account's balance*), so it
  reads correctly in both states. Web: `HoldingDialogComponent`; phone: `SellSheet` and `AddMoreSheet`
  (`_into` / `_from`, chosen-or-derived). Adding an asset (the Add an asset window's *What you paid* /
  *From*) is unchanged: nothing is preselected there. (First built in #105 with From chosen at once;
  changed the same day because that refused a blank optional price.)
- **One bracket.** The web labels are `assets.sell.amountIn` (*What you got ({currency})*),
  `assets.buy.paidIn` (*What you paid, optional ({currency})*) and `assets.history2.paidIn`
  (*What you paid ({currency})*): the currency is inside the label's one bracket. The phone shows the
  currency as the box's prefix (`USD `), so its labels were never doubled.
- **One refusal, one message.** `metal-quantity-negative` names the field `quantity` for the clients that
  highlight a box, and has a sentence of its own. The web dialog marks a field only for a refusal
  with no code or `validation-failed`; any other code is said once, in the alert (it used to also put
  *This value was not accepted* under the weight). The phone had no field marks and still has one message.
- **A sold asset on the chart.** Checked against the real server (a real Postgres, over HTTP):
  `AssetSaleValueHistoryIT` sells a home today and reads the kind's chart and the asset's own line. It
  reads its full value to the day before and **zero from the day of the sale** (the line ends on the
  latest day on Earth, which can be tomorrow in UTC), the kind total drops by it, a sale before the
  range's start reads zero from the start, and undo puts the line back. The server was already right;
  the UI harness's mock (`fixtures/asset-values.ts`) was not, and now closes a sold asset's line the
  same way.
- **The sold row has one action.** The asset's **name** is the link to its history (a metal's *Buy and
  sell* page, anything else's *Value history*), so the row's one button is **Undo sale**. On the web it is
  a real link (`<a class="link">`) whose accessible name adds where it goes (*Old flat Value history*,
  *Gold coins Buy and sell*). On the phone it is a button with the accessible name *Value history, {name}*
  or *Buy and sell, {name}*; a non-metal's name is plain text on a server with no value routes.
- **Demo fixture.** The check-in capture no longer re-tags the regular Northwind Systems paycheck as one
  time. `DEMO_CHECK_IN_ONE_TIME_INCOME` (a Garage sale, once, on 19 August) in
  `tools/ui/fixtures/demo-data.ts` is a real `ONE_TIME` income source and an income line of the week;
  the harness (`oneTime: 'check-in'`) lists it and the tag is on it alone.
- Tests: web `assets.page.spec.ts`, `metal-entries.page.spec.ts` and `value-entries.page.spec.ts`
  (preselect, two accounts or an archived or foreign one, the label, the oversell once, the sold row's
  link); phone `sale_test.dart` (the preselect group, the name link, one refusal) with
  `SaleFake(oneUsdAccount:, valueRoutes:)`; the UI harness `assets-sell.spec.ts`; the server's
  `AssetSaleValueHistoryIT`.

## Investments (#99, 0.7.0)

**Status:** the server, the web, the phone and the user guide are built in one change. The owner's
decision is on issue #99 (*SimpleFIN plus price feed*); the reasoning is ADR-0071.

### What it is

A brokerage or retirement account kept as an asset of the new kind **`INVESTMENT`**. It holds
**positions**: a ticker (or fund code) and a quantity, with dated **Bought** and **Sold** entries
as metals have, plus one **cash** line. Its value is quantity × price. Prices come from a price the
member types, from the bank (SimpleFIN), or from an opt-in price feed. The investment shows each
holding's value and change over the range, and an **allocation by type** (stock, bond, fund, cash,
other). Net worth and its history read what was held each day.

An `INVESTMENT` **account** is untouched: it stays a ledger account. A household that tracked a
brokerage that way can keep doing so, or add an investment asset and archive the account (counting
both would count the brokerage twice).

### Valuation

- An investment is valued `MANUAL` or `HOLDINGS` (`valuation`). `LIVE_PRICE` stays metal-only.
- **`MANUAL`**: its latest value entry, as a home is (#102). An entry is typed (`source` `MANUAL`) or
  recorded by a bank sync (`source` `BANK`, new). This is how a bank-linked investment is valued.
- **`HOLDINGS`**: on a day *D*, if it has any Bought or Sold entry dated on or before *D*, it is worth
  Σ over its positions of `quantity(D) × price(D)`, each **rounded half-even to the currency's minor
  unit once, per position**, then added; cash counts at a price of 1. A position held on *D* with no
  price on or before *D* is **unpriced**: it adds nothing and the investment says how many are
  unpriced. If nothing held on *D* has a price, the investment has **no value** that day (not zero).
  On a day before its first entry it is worth its value entry in effect then, if any: **it keeps its
  manual value until positions are added.**
- **Adding the first Bought entry** to a `MANUAL` investment that is not linked to a bank switches it to
  `HOLDINGS`, in the same transaction. A member may switch back and forth with `PATCH valuation`; to
  `HOLDINGS` while it is bank-linked is `409 investment-bank-valued`. Switching relabels the whole
  history, as a metal's valuation does.
- **A new investment** is created `MANUAL` with a value and its date (as any asset), or `HOLDINGS`
  with neither (it has no value until something is added). Currency: any the server knows, default
  the household's base currency, fixed at creation.
- **The price of a position on *D*** is the latest-dated price on or before *D* among its own typed
  prices, its bank prices and, for an investment in **USD** only, the feed's prices for its ticker
  (ADR-0022: the feed is in USD and is never converted). On one date a typed price wins over the
  bank's, and the bank's over the feed's.

### Positions

- A position has a **ticker** (`symbol`), an optional **name** (up to 100 characters), a **type**
  (`STOCK`, `BOND`, `FUND`, `CASH`, `OTHER`), a **source** (`MANUAL`, or `BANK` once a bank sync has set
  its quantity), and a **quantity**, the current total of its entries, kept in step as
  `assets.quantity` is for a metal.
- **Ticker:** stripped and upper-cased, then `^[A-Z0-9][A-Z0-9.\-]{0,14}$` (1–15 characters: letters,
  digits, `.` and `-`), so `VTI`, `BRK.B`, `VFIAX`, `0P0000XYZ1` fit and nothing that could change a
  URL does. **One position per ticker per investment** (`409 investment-position-exists`).
- **Cash** is the position of type `CASH`, at most one per investment, with no ticker. Its quantity is
  an amount in the investment's currency (no finer than its minor unit), its price is always 1, and its
  entries read *Added* (Bought) and *Taken out* (Sold) on screen.
- **Quantity:** above zero when typed, at most **8 decimals** (fractional shares), below 1,000,000,000.
  `NUMERIC(19,8)`.
- **Entries** are metals' rules, unchanged: Bought adds, Sold subtracts, entries on one date are taken
  together, the quantity **never goes below zero on any date** (`400 investment-quantity-negative`,
  params `field` `quantity`, `date` and, since #90, `short`), the same check refuses deleting a Bought that a later Sold
  relies on, selling everything is allowed (the position stays at zero), dates from 1900 to tomorrow,
  an entry is never edited (delete and enter again). **No price and no money**: an entry records
  shares, not a purchase; moving money into or out of the brokerage is recorded with *Add or take out
  money* or by filing the account's row (#161, below); an entry moves none, which the form says.
- **A new position** is created with its first Bought entry (quantity and date, default today) and,
  optionally, a typed price.
- **Opening entry (#90).** Every entry carries `opening`: true for the entry a position was created
  with (a typed position's first Bought, or the bank's first figure for a position a sync adds) and no
  other. Clients show it as **"Owned before {date}"** with what was held, as for a metal, never as a
  purchase. Deleting it is allowed as for any entry; nothing becomes the opening entry after it.
- **Typed prices:** a date (1900 to tomorrow) and a price above zero, below 1,000,000, at most 4
  decimals (`NUMERIC(19,4)`). A second typed price for the same day replaces the first. Not for cash.
- A position's name and type may be changed (`PATCH`); its ticker may not (delete and add it again).
  Deleting a position deletes its entries and prices.
- **Limits:** at most **200 positions** per investment, **1,000 entries** and **1,000 typed prices** per
  position (`409 asset-limit-reached`). A bank sync adds at most one entry and one price per position
  per day and is not counted against these, so a link never stops updating.

### What a household sees for each holding

- **Value now**, its price (with where it came from and its date: *typed*, *from your bank*, *feed*),
  its quantity, its type, and its **change over the range**: value now less its value at the range's
  start (`1w`, `1m` default, `3m`, `1y`, `all`), null when it had no value then.
- **Allocation by type**: the priced value now of each type, its share of the priced total (a string
  with 4 decimals, `0.6234`), types with nothing omitted. Unpriced positions are not in it, and the
  count of them is.

### The bank (SimpleFIN)

- **Link accounts gains a fourth choice, *Track as an investment*** (`INVEST`), for a bank account in a
  currency Nightjar Budget holds: link it to an investment asset of that currency that is not sold and not
  linked, or create one (named, prefilled with the bank's account name). Owner only, under the
  connection lock, all or nothing with the other choices, as every link (bank-connections.md rules
  6 to 9). A bank account is linked once, to an account **or** to an investment: choosing one removes
  the other.
- **Each sync records the bank's balance as the investment's value** for the balance's day (instance
  zone): a `BANK` value entry, one per day (a later sync that day replaces it), never a transaction.
  A balance below zero is not recorded (`ck_asset_values_value`), and the link says so. The first value
  is recorded at once from the list the owner just saw, so a new investment shows its value
  immediately.
- **This is a valuation, not a correction.** Rule 32 (*nothing is ever corrected automatically*) is about
  the ledger, and is unchanged: an investment link writes no ledger row at all, and the bank's balance
  for a brokerage is its market value. It is shown as *Your bank's latest figure is from {date}*
  and, on a line of its own, when Nightjar Budget last reached the bank (`bankCheck`, #174;
  bank-connections.md rules 32a and 33b).
- **Linking an investment valued from its holdings** switches it to `MANUAL`: its value comes from the
  bank from then on. Positions already there stay and say what it holds. Unlinking keeps every value
  and position; the investment stays `MANUAL`, worth the bank's last value until someone types another.
- **Holdings from the bank (unverified).** SimpleFIN Bridge is reported to add a `holdings` list to an
  account (`symbol`, `shares`, `market_value`, `description`, `currency`, and cost basis fields this
  ignores). It is read defensively and **never fails a sync**:
  - at most 200 holdings an account are read; an account whose `holdings` is not a list is treated as
    having none;
  - a holding is used only with a ticker that passes the rule above, `shares` and `market_value` as
    plain decimal text (or a JSON number written plainly) of at most 15 whole digits and 8 decimals,
    not negative, and a `currency`, if present, equal to the account's; anything else is skipped and
    counted (`holdingsSkipped`, shown as *2 holdings from your bank couldn't be read*);
  - the same ticker twice is added together;
  - text is cleaned and cut as every bank text (100 characters for a name).
- For each readable holding: the position with that ticker is found or created (type `OTHER` until a
  member sets it; a name from `description` if it has none), marked `BANK`, and given **a Bought or Sold
  entry of the difference** dated the balance's day so its quantity that day is the bank's (none if it
  already is), and **a bank price**, `market_value ÷ shares` rounded half-even to 4 decimals, for that
  day. A position the bank set before and no longer lists, in a list read whole, is Sold to zero on
  that day. A difference the never-below-zero rule refuses (a typed entry dated after it) is skipped
  for that position. When every holding was read, **cash** is set to the balance less their market
  values, if that is not negative.
- No `holdings` key: positions are left as they are. Hand-entered positions work on a linked investment
  as on any other.
- The investment link is in the connection's view (`investments`), with the bank's value, its date, how
  many holdings came and how many were skipped. Disconnecting deletes it; deleting the investment
  deletes its link.

### Price feed (opt-in, ADR-0071)

- **Off by default.** The administrator turns on **Investment prices** in Admin → This instance, which is
  possible only when the server has a key (`BUDGETOWL_SECURITY_PRICES_API_KEY`, the self-hoster's own
  Tiingo key; `422 security-prices-no-key` otherwise, and the switch says how to add one). The switch
  says, with the configured host, one short sentence each (`admin.securityPrices.sent.*`): the server
  asks the host for each held ticker's latest closing price; only tickers in USD investments valued from
  their holdings, one request each; at most every 12 hours a ticker, carrying the ticker and the API key;
  **the key ties every ticker to this instance**, so the provider learns which tickers it holds; it can
  also see **roughly when a ticker starts and stops being held**; it sees the server's IP address, and
  shares, values and names are never sent.
- **The server calls, never the browser or the phone.** `GET {base}/tiingo/daily/{ticker}/prices`, the
  ticker lower-cased with `.` as `-` (Tiingo's form for a share class), header `Authorization: Token
  {key}`, `Accept: application/json`, `User-Agent: Budget-Owl`. No query, no cookie, no body.
- **A background check every 15 minutes** calls nothing while the switch is off or there is no key.
  Otherwise it asks for each ticker held (quantity above zero today, any household) in a `USD`
  investment valued `HOLDINGS`, not tried in the past 12 hours, **at most 100 tickers a run and 500 a
  day**. Every try counts, success or not. Each wake is a System health job, `INVESTMENT_PRICES`
  (ADR-0070): **Off** while the switch is off or there is no key, failed or partly failed only for
  tickers the provider failed or that threw; a refused price is not a failure.
- **The base URL is an environment variable only** (`BUDGETOWL_SECURITY_PRICES_BASE_URL`, default
  `https://api.tiingo.com`), checked at start-up as the metal one is: `https`, a host, no user info,
  query or fragment. No redirects are followed.
- **An answer is refused** unless it arrives whole within 10 s (cancelled on expiry), is `200`, at most
  64 KB, a JSON array whose last object has `close` as a number written as plain decimal text
  (`^\d{1,7}(\.\d{1,8})?$`, checked before any arithmetic), above zero and below 1,000,000, and a `date`
  that parses and lies within [received − 10 days, received + 1 day]; any other is refused. **A price must lie within ×10 of the lowest
  and of the highest closing price stored for that ticker with a day in the past 7 days** (by
  `price_day`, not arrival), so a run of steps each under ×10 cannot walk past ×10 within the week.
  After a gap (prices stored, none in the week) the latest stored one is the reference, however old. A ticker with no
  closing price ever stored is judged instead against the latest typed or bank price for it in a USD
  investment dated in the past 30 days, if there is one. **That anchor, and the latest stored price after a
  gap, may refuse a price, but not for ever** (a wrong typed price, a reverse split during an outage,
  or one bad price kept would otherwise freeze the ticker): each refused one is kept (`security_price_candidates`, public market data), and once the
  feed has said much the same on 3 different days of the past 14 (the highest at most ×1.5 the lowest)
  the newest is accepted, the candidates are dropped and the override is logged without the ticker. A
  split larger than ×10 waits a week, or a typed price. Tested by `SecurityPriceRefreshIT` (stepwise
  ×9.9, the gap, the anchor's block and its override). A refused or failed fetch keeps the last good price. Nothing logs a price.
- Prices are stored one row per ticker per day (`security_prices`, rounded half-even to 4 decimals),
  instance data with no household; the day's latest replaces an earlier one. A stored price is used
  whether or not the switch is still on.
- `GET /api/security-prices` tells any member whether the feed is on and its host, so the add form can
  say a price will follow.

### API

| Method | Path | Notes | Who |
|---|---|---|---|
| `GET` | `/api/assets/{id}/positions?range=` | The investment's holdings: each position (`id`, `symbol`, `name`, `type`, `source`, `quantity`, `price` `{price, currency, date, source}` or null, `value`, `change`, `priced`), `cash` (the same shape, or null), `allocation` `[{type, value, share}]`, `total`, `unpriced`, `currency`, `range`. `404` unless this household's investment | any member |
| `POST` | `/api/assets/{id}/positions` | `201`. `symbol` (not for cash), `name?`, `type`, `quantity` (string), `date?` (today), `price?` (string, not for cash). Returns the position | `OWNER`/`MEMBER` |
| `PATCH` | `/api/assets/{id}/positions/{positionId}` | `name` (three-way) and `type`; not `CASH` either way | `OWNER`/`MEMBER` |
| `DELETE` | `/api/assets/{id}/positions/{positionId}` | `204`, with its entries and prices | `OWNER`/`MEMBER` |
| `GET` | `/api/assets/{id}/positions/{positionId}/entries?page=&size=` | Newest first: `id`, `kind`, `date`, `quantity`, `source`, `opening` (#90), `createdAt` | any member |
| `POST` | `/api/assets/{id}/positions/{positionId}/entries` | `201`. `kind`, `date`, `quantity`. Returns the entry and `positionQuantity` | `OWNER`/`MEMBER` |
| `DELETE` | `/api/assets/{id}/positions/{positionId}/entries/{entryId}` | `204`; `400 investment-quantity-negative` | `OWNER`/`MEMBER` |
| `POST` | `/api/assets/{id}/positions/{positionId}/prices` | `201`. `date`, `price`. Replaces that day's typed price | `OWNER`/`MEMBER` |
| `GET` | `/api/security-prices` | `enabled`, `configured` (a key is set), `source` (host) | any member |
| `GET`/`PATCH` | `/api/admin/settings` | Gain `securityPricesEnabled` (optional on `PATCH`), `securityPricesConfigured`, `securityPricesSource` | administrator |

The asset response gains, all optional (the API only grows): `positionCount` and `unpricedPositions`
(investments only), and `valueSource` (`MANUAL` or `BANK`, the source of the value entry a `MANUAL`
asset is worth now). `kind` gains `INVESTMENT` and `valuation` gains `HOLDINGS`; `POST`/`PATCH
/api/assets` accept them. A `PATCH` with a `value` on a `HOLDINGS` investment records a value entry, which
counts only for days before its positions (an older client's edit is not refused).
`GET /api/assets/values/history?kind=INVESTMENT` and `/api/assets/{id}/value-history` work for
investments: a `HOLDINGS` investment's line has a point on each day its value changed (an entry or a
price), from the day its entries start, after its value entries before that. Value entries
(`/value-entries`) work for investments as for any non-metal asset, and list the bank's with `source`
`BANK`; a bank entry can be deleted like any (the next sync records the day again).

Error codes: `investment-quantity-negative` (400), `investment-position-exists` (409),
`investment-bank-valued` (409), `security-prices-no-key` (422), `asset-limit-reached` (409),
`validation-failed` (400), `read-only-role` (403), `not-found` (404).

### Net worth, its trend and its history

`AssetValuer` (today's value, the assets trend) and the net worth history (`NetWorthHistoryEngine`) value a
`HOLDINGS` investment by the rule above, from its entries and prices loaded once per household; a
`MANUAL` one from its value entries as before. An investment counts in net worth when it has a value in the
base currency, as every asset. Every add or delete of an entry or typed price, a bank sync's entries,
prices and values, and a valuation switch marks the household's history from the day it touches
(`NetWorthHistoryWatch`); a stored feed price marks every household holding that ticker in a `USD`
`HOLDINGS` investment from its day.

### Data model (V74, V75)

All additive.

- **V74** `assets`: `ck_assets_kind` gains `INVESTMENT`; `ck_assets_valuation` gains `HOLDINGS`; a new
  check keeps `HOLDINGS` to investments. `ck_asset_values_source` gains `BANK`, with
  `ux_asset_values_bank_day` (one bank entry per asset per day). `instance_settings` gains
  `security_prices_enabled boolean NOT NULL DEFAULT false`. New tables:
  - `investment_positions`: `id`, `household_id`, `asset_id`, `symbol` (null only for cash), `name`,
    `security_type`, `source`, `quantity` `NUMERIC(19,8)` ≥ 0, `created_at`, `updated_at`, `version`;
    composite foreign key to `assets` `ON DELETE CASCADE`; unique `(asset_id, symbol)` and one `CASH` per
    asset; checks on every field.
  - `investment_entries`: `id`, `household_id`, `asset_id`, `position_id`, `kind`, `entry_date`,
    `quantity` `NUMERIC(19,8)` > 0, `source`, `created_at`; composite foreign key to the position
    `ON DELETE CASCADE`; index `(household_id, asset_id, entry_date)`.
  - `investment_prices`: `id`, `household_id`, `asset_id`, `position_id`, `price_date`, `price`
    `NUMERIC(19,4)` > 0, `source`, `created_at`; unique `(position_id, price_date, source)`.
  - `security_prices`: `symbol`, `price_day`, `price` `NUMERIC(19,4)`, `currency` (`USD`), `taken_at`,
    `fetched_at`; primary key `(symbol, price_day)`. Instance data: no `household_id`.
- **V75** `bank_investment_links`: `id`, `household_id`, `connection_id`, `asset_id` (unique),
  `provider_account_hash`, `bank_name`, `account_name`, `bank_value` `NUMERIC(19,4)`, `value_at`,
  `holdings_read`, `holdings_skipped`, `flag`, `created_asset`, `created_at`, `updated_at`; composite foreign
  keys to `bank_connections` and `assets`, both `ON DELETE CASCADE`; unique `(household_id,
  provider_account_hash)`. A bank account linked here is not also in `bank_account_links`; the link
  service checks both under the connection lock.

### Upgrade

Nothing is backfilled and nothing an existing row means changes: every existing asset keeps its kind,
valuation, value and history; every `INVESTMENT` account stays a ledger account; every existing value entry
is `MANUAL`; investment prices are off. After upgrading, with nothing to do, an existing install sees the
same Assets, Net worth and net worth history, an **Investments** choice in Add an asset, and in Admin →
This instance an **Investment prices** switch that is off (and, without a key, says how to add one). A
phone a release behind shows an investment as *Other* with its value, and can edit its name, note and (for
a `MANUAL` one) value; it never sees positions. The server upgrades first; a new phone build relies on the
position routes only once the server has them, and hides them on a `404`. Tested by
`InvestmentUpgradeIT` against demo-shaped data.

A phone a release behind knows no `HOLDINGS`: its edit of an investment sends `valuation: MANUAL` with
the rename and no value. **Leaving `HOLDINGS` for a typed value takes that value in the same request**;
without one the valuation is left as it is and the rest of the edit applies, so renaming on an older
phone never silently stops an investment following its holdings. Both new clients always send the value
when they switch.

### Security considerations

- **Household data.** What a household holds, how much and when, is as disclosing as metals. Positions,
  entries and prices carry `household_id` with composite foreign keys; every repository method takes the
  household from the caller's verified membership; a position is found by `(id, householdId, assetId)`,
  an entry by `(id, householdId, positionId)`, so another household's id under one's own asset is `404`.
- **Roles.** Any member reads; `OWNER` and `MEMBER` write; a `VIEWER` gets `403 read-only-role` before
  anything is looked up. Linking a bank account as an investment is `OWNER` only, as every link.
- **Input.** Unknown body fields are refused; tickers, quantities, prices and dates are checked at the edge
  and by `CHECK`s. Quantities and prices are strings on the wire and `BigDecimal` throughout.
- **Races.** The investment's asset row is locked (`SELECT … FOR UPDATE`) while the never-below-zero rule
  is checked and a quantity is kept in step, by members and by a sync alike.
- **The feed** sends only a ticker and the self-hoster's key, to one configured host, never on a request
  thread, never inside a transaction. The key is read from the environment, held in memory, sent only as a
  header, and appears in no response, log, error or `toString`. A hostile answer is bounded (size, time,
  JSON limits, plain decimal text) and judged before it is kept.
- **The bank's holdings** are untrusted input under the same rules as every bank row: bounded counts and
  lengths, ids and tickers used as they are or not at all, text cleaned, amounts read from their text.
- **Nothing here logs a ticker, a quantity, a price or a value.** Audit lines carry ids.
- **One investment cannot fail or hang a sync.** A sync records each tracked investment in a
  transaction of its own (`InvestmentBankService.recordFromSync`, `REQUIRES_NEW`): a failure rolls back
  that investment's value and holdings only, counts its (distinct) holdings as skipped, flags the link
  `NOT_RECORDED` and marks the run partial, and every other account's rows still commit. It runs
  **before the sync locks any account**, and its lock waits are bounded (`SET LOCAL lock_timeout = '2s'`):
  a member's sale or undo holds the investment while it waits for the account it pays into, so were the
  sync to hold that account while its second connection waited for the investment, neither could
  finish and Postgres would see no cycle. Tested by `BankInvestmentIT` (a sale and an undo during a
  sync, ordered by a held account lock). A savepoint was not used: the persistence context would keep the
  rolled-back rows and flush them at commit. The bank's holdings are also fitted before any write (a
  name cut to 100 characters counted as the database counts them, by code point, so 51–100 emoji are
  not refused as over 100 UTF-16 units).
- **No overflow.** One investment is worth at most a trillion in its currency
  (`InvestmentBook.MAXIMUM_VALUE`). A position, entry, deleted entry or price that would **raise the
  investment's highest value past it** is refused `400 investment-value-too-large` and the whole write
  rolls back (a sale that lowers it is allowed even if some past day is already over); a value past it (from
  the bank, say) is held to it when valued. With at most 100 assets a household, no net worth or history
  figure can pass `NUMERIC(19,4)`.

### Testing notes

- `InvestmentBookTest`: valuation by the day (quantity of the day, per-position rounding, cash, unpriced,
  the manual value before the first entry, price precedence typed > bank > feed and by date, feed only in
  USD), the never-below-zero rule.
- `InvestmentIT`: create both valuations, positions, entries, prices, the switch to `HOLDINGS`, limits,
  every refusal, `401`, `403` for a `VIEWER` on every write with real and unknown ids, CSRF, `404` across
  households for asset, position and entry, bearer and cookie alike; net worth and its history.
- `SimpleFinHoldingsTest`: the parser's holdings: missing, not a list, bad tickers, bad numbers, other
  currency, duplicates, too many; none of them fail the account.
- `BankInvestmentIT`: link (new and existing), a sync records a `BANK` value and fills positions, a second
  sync the same day changes nothing, a dropped holding is sold, a bad list fails nothing, unlink keeps
  values, no ledger row is ever written, account links still behave.
- `SecurityPriceRefreshIT` with a recording provider: off or no key means no request; only tickers held in
  a USD investment valued from its holdings are asked, once per interval; a ×10 move is refused and the last
  good price stays. `TiingoPriceSourceTest` against a stub server: the request carries only the ticker and
  the key header; every refusal; redirects not followed. `SecurityPricePropertiesTest`: the URL and key
  rules.
- `InvestmentUpgradeIT`: migrates a demo-shaped database to V75 and checks nothing changed.

### As built (web and phone)

- **Web.** Assets gains an **Investments** tab; each investment row has **Holdings**
  (`/assets/:id/holdings`, `investment-holdings.page.ts`): the value and where it came from, the
  bank and feed notes, **By type**, **What it holds** with a range switch (1 week … All) and a
  **Details** disclosure per holding (its Bought and Sold, an entry form, Set price, Save type, Delete
  holding), and **Add a holding** (type, ticker, optional name, shares, held since, optional price).
  Typed reactive forms; every figure is the server's. Add an asset offers **Investments** with **From
  what it holds** / **A value I type** and a currency; Admin → This instance gains **Investment prices**
  (`security-prices-switch.component.ts`); Link accounts gains **Track as an investment** with an
  investment picker or a new name; the connection card lists **Tracked as investments** with **Stop
  tracking**. UI specs: `tools/ui/specs/app/investments.spec.ts` (both viewports, dark theme, viewer).
- **Phone.** The same, as `InvestmentHoldingsScreen` (`/more/assets/:id/holdings`) with a sheet per
  holding and an Add a holding sheet; the asset sheet, admin card, Link accounts and bank card carry the
  same choices. An unknown security type from a newer server reads as Other. Widget tests:
  `investment_holdings_test.dart`, `link_accounts_test.dart`, `bank_screen_test.dart`, `admin_test.dart`;
  goldens `investments_golden_test.dart` and `bank-link-invest`, `bank-settings-investment`.

### Shortfall and opening entry (#90, V88)

- **The refusal says how much.** `metal-quantity-negative` and `investment-quantity-negative` gain
  the param `short`: how much the holding would be below zero at the end of `date`, a plain decimal
  string in the holding's unit (`"420.12"`; shares, or the currency for cash). One place builds it
  (`HoldingShortfall`, from `MetalMovements.firstShortfall`). Web and phone say _"You'd be 420.12 g
  short on Dec 24, 2026. Check the dates and weights."_ (`error.<code>.short`), with the amount in the
  screen's words; a server without `short`, or a screen that gives no unit, gets the earlier
  sentence, so a bare number without its unit is never shown. The field under the weight
  stays quiet, as since #105.
- **V88** adds `investment_entries.opening boolean NOT NULL DEFAULT false`, a check that only a Bought
  is one, and a unique partial index (one per position). It backfills a position's first entry by
  `created_at` only when that is a Bought **saved with the position itself** (within a minute of the
  position's `created_at`): the typed Bought it was added with, or for a position a sync added, the
  bank's first figure, as a sync after the upgrade marks a new one. A position whose original entry
  was deleted by hand before the upgrade gets no opening entry, as the application does after a
  delete (unlike V59 for metals). The one entry it leaves unlabelled that the application would mark
  is a bank position's first figure that arrived on a later sync than the position; it keeps reading
  as the bank's Bought. A later sync's differences are never opening entries and are refused by
  nothing new: a sync still skips, not refuses, a figure that would go below zero.
- **Bank-kept opening entry.** Its second line keeps the bank's word: _"40 shares · from your bank"_
  (`assets.invest.entry.heldFromBank`), on web and phone, as every other bank entry's
  _"{date} · from your bank"_.
- **Upgrade.** Nothing else changes: quantities, dates and values are what they were. After upgrading,
  each holding's first entry reads _Owned before {date}_ with its shares. Tested by
  `InvestmentOpeningUpgradeIT` against the demo brokerage migrated to V83 (0.7.0), with a bank-kept
  position and a sync after the upgrade. The API only grows: an older phone ignores
  `opening` and `short`; a new phone against an older server reads every entry as before and shows the
  earlier sentence.
- **Choices.** The issue offered a label or an editable date for the opening entry; #103 chose the
  label, and investments follow it (no new edit route). No threat model: no money moves and no
  boundary changes; reads and writes keep their household and role checks.

### Out of scope

Cost basis, tax lots, gain and loss, dividends as income, performance after fees, corporate actions
(splits, mergers), prices in other currencies, a brokerage CSV import (the issue's open question; positions
are typed or come from the bank), and turning an existing `OTHER` asset or `INVESTMENT` account into an
investment.

## Money in and out of an investment (#161, 0.8.0)

**Status:** the server (V89), the web, the phone and the user guide are built in one change. The
decision is ADR-0079.

### What it is

Money a household moves from an account into an investment (a **contribution**), or out of one into
an account (a **withdrawal**), is recorded once, in the account that moved, and is **neither spending
nor income**. A brokerage, IRA or robo account tracked as an investment is an asset, not a ledger
account (ADR-0071), so a transfer cannot be its other side; instead the account's row is **filed** to
the investment. A filed row needs no category, leaves *Needs a category*, and every total that sums
the ledger leaves it out.

### Two ways in

- **From a row.** On a row of money out, *Moved to an investment*; on money in, *Came from an
  investment*: choose the investment (same currency, not sold). On the web the choice is in the
  edit form's **Category** field, under its own group; on the phone it is in the row's actions. The
  row stays as it is (its category, if it had one, is kept but no longer counts). *Not an investment
  move* (phone) or choosing a category (web) takes it back out. Refused: half of a transfer
  (`409 transfer-leg-not-separate`), a balance correction (`409 balance-correction-fixed`), a row a
  bill, paycheck, envelope, goal, debt payment, holding sale or purchase, card payment or cash back
  owns (`409 transaction-already-planned`), another currency (`400 validation-failed`, reason
  `currency-mismatch`). Filing again to the same investment answers as before; to another, `409
  transaction-already-planned`.
- **From the investment.** **Add or take out money** opens one sheet: *Add money* or *Take money
  out* (the app's two-way choice, as an account balance's *Money in it* / *Below zero*, from tokens
  in both themes), the account (open, the investment's currency), the amount and the day (not after today). Saving
  **writes the account's row** (money out for Add money, money in for Take money out; no category;
  the investment's name as payee) and the move together (CLAUDE.md rule 13, ADR-0045). The bank's own
  row is offered first (rule 30): using it files that row and records nothing new. If a rule already
  filed the bank's row of this money here (same account and amount, within 3 days), saving again is
  `409 investment-move-already-filed` (param `date`).

### What the value does (ADR-0079)

Exactly one of these applies to an investment, decided by how it is valued now. The sheet says which
before saving.

| The investment is | A move | On screen |
|---|---|---|
| linked to a bank (*Track as an investment*) | changes no value: the bank's next balance already has the money | *Value comes from your bank. This only files the money.* |
| typed by hand (`MANUAL`, no link) | adds a value entry, source `CONTRIBUTION` or `WITHDRAWAL`, dated the row's day: the entry before it plus or minus the money, never below zero | *Value updated by this.* |
| valued from its holdings (`HOLDINGS`, no link) | an *Added* or *Taken out* entry on the cash line, made if there is none; never below zero on any date (`400 investment-quantity-negative`) | *Its cash goes up or down by this.* |

- A move's value entry is worked out from the entries before it, and worked out again whenever one
  is added or removed: undoing an earlier move takes its money out of later move entries, and a value
  typed for a day between two moves is the starting point for the moves after it. Typing, replacing
  or deleting a value (value history, or the edit form) works the move entries after it out again,
  so a value typed for an earlier day is not hidden by them: typed 1000 on the 1st, 100 added on the
  10th, then 1500 typed for the 5th, is worth 1600.
- When "Same one?" gives a recorded move's row the bank's date, its value or cash entry moves to
  that day too.
- The move owns its value or cash entry. Undoing the move removes it. Deleting that entry by hand
  (value history, or the cash line's entries) releases it: the move then only files the row.
- Editing a filed row's amount or date moves its value or cash entry with it; changing its direction
  is refused (`400 validation-failed`, reason `investment-move-direction`). Deleting the row from the
  ledger deletes the move and its entry.

### Undo

From the investment's list of moves, or the row. A move that **wrote** its row deletes it, unless the
row is reconciled or matched to a statement line (`409 investment-move-settled`: delete it from the
ledger, which takes the move). A move that **filed** a row (typed, synced, or by a rule) leaves the
row, which needs a category again.

### Rules (#97)

A rule may file matching rows as money moved with an investment instead of filing them under a
category (`investmentId`, never with `categoryId`: `400 validation-failed`, field `investmentId`): a
contribution when money left, a withdrawal when it arrived. New imported and synced rows are filed as
they arrive; *Apply to past rows* files past ones that still need a category, and its undo takes back
exactly the moves it made. A rule never forces a row: one it cannot file (another currency, a sold
investment, a withdrawal the cash line cannot cover, or, on sync or import, an investment a member is
writing to that instant) stays in *Needs a category*.

### On the investment

One sentence under the value, over the holdings' range: *Since {date} you put in $X, took out $Y, and
it grew $Z (worked out).* It opens the list of moves (newest 50) with Undo. Growth = value at the end
− value at the start − (put in − taken out); money moved on the first day is inside the starting
value; for an investment worth a value entry (bank or typed) the end is that entry's day, so money
moved after the bank's last figure is not counted until it is in it. A fall reads *it fell $Z*. With no
value at one end the sentence leaves growth out. Nothing shows before the first move.

### In the month (What's left)

A filed row is not unplanned spending. The month's money moved into investments, less what came back
out, never below zero, is its own term, **Moved to investments** (`movedToInvestments`), part of
`committed` and taken off `left`, as a goal's set-aside is: the money left the accounts and is not free
to spend. A withdrawal never raises what is left (it is not income).

### API

| Method | Path | Notes | Who |
|---|---|---|---|
| `PUT` | `/api/transactions/{id}/investment-move` | `{"assetId"}`. Files the row. `200` with the move | `OWNER`/`MEMBER` |
| `DELETE` | `/api/transactions/{id}/investment-move` | `204`. Takes the row out (a row the move wrote goes with it) | `OWNER`/`MEMBER` |
| `GET` | `/api/assets/{id}/moves?range=` | `from`, `to`, `putIn`, `takenOut`, `valueAtStart`, `valueAtEnd`, `growth` (null when unknown), `valueRule` (`FROM_BANK`, `VALUE_ENTRY`, `CASH_LINE`), `moves` (newest 50), `count` | any member |
| `POST` | `/api/assets/{id}/moves` | `kind` (`CONTRIBUTION`/`WITHDRAWAL`), `accountId`, `amount` (string), `date`, `note?`, `bankMatchToken?`, `bankRowsDeclined?`. `201` + `Location`. `Idempotency-Key` (ADR-0063) | `OWNER`/`MEMBER` |
| `DELETE` | `/api/assets/{id}/moves/{moveId}` | `204` | `OWNER`/`MEMBER` |

A move: `id`, `assetId`, `transactionId`, `kind`, `date`, `amount` (positive), `currency`, `accountId`,
`accountName`, `recordedTransaction`, `filedBy` (`PERSON`/`RULE`), `fromBank`, `valueRule`,
`valueChanged`. The ledger row gains `investment` `{assetId, name, moveId, kind,
recordedTransaction}`; a rule gains `investmentId` and `investmentName`; the period summary gains
`movedToInvestments`. All optional: the API only grows. New errors: `investment-move-settled` (409),
`investment-move-already-filed` (409).

### Data model (V89)

`investment_moves` (household, investment, row unique, kind, `recorded_transaction`, `filed_by`,
`rule_run_id`, `value_entry_id` / `cash_entry_id` with `ON DELETE SET NULL`, composite foreign keys;
row and investment `ON DELETE CASCADE`); triggers keep a filed row's direction, account and kind of row.
`asset_values.source` gains `CONTRIBUTION`, `WITHDRAWAL`; `payee_rules.investment_asset_id` (never with a
category). Additive; nothing is backfilled.

### Upgrade

No row is filed and no figure moves on upgrade: every balance, value, report, check-in and month is
what it was, and every rule does what it did (`movedToInvestments` is zero). The household then files
its own rows or makes a rule. A phone a release behind shows a filed row as needing a category (it
has none) and cannot file one; the server still leaves it out of every total. The server upgrades
first. Tested by `InvestmentMovesUpgradeIT` on demo-shaped data.

### Security

Household-scoped from verified membership: the investment, the account, the row and the move are each
looked up with the household, so another household's id is `404`. A `VIEWER` is `403 read-only-role`
before anything is looked up, cookie and bearer alike; writes need CSRF on the cookie transport. Amounts
are strings and `BigDecimal`; nothing logs an amount, a name or a date. Lock order: investment, account,
row (ADR-0079). Tests: `InvestmentMoveIT`, `BankInvestmentMoveIT`, `InvestmentMovesUpgradeIT`,
`ValueChainTest`, `MoneyMovedTest`, `MoveKindTest`, `ValueRuleTest`.

### Out of scope

Split rows (#96): a whole row is filed; filing one split line is a follow-up. Moving money between two
investments, and cost basis or tax lots (#99's out of scope).

## Home value from the house price index (#150, #63, 0.7.0)

**Status:** built for 0.7.0, on the server, the web, the phone and in the user guide. #150 is the
owner's decision (*FHFA, opt-in, a typed value always wins*), and this meets #63's rules for homes.
The reasoning is ADR-0072.

### What it is

A home (a `PROPERTY` asset) can **follow the FHFA House Price Index** for its state or metro area.
It starts from a value the household knows and the day it was true: the price paid, an appraisal,
or the last value typed. From then on its value moves with the index. *"Estimated from the FHFA
house price index for Ohio, through 2026 Q3."* The index is a free public file. The server
downloads the whole file once a month and **sends nothing about the household**. It is off until the
administrator switches it on.

### The estimate

- **The anchor is the home's newest typed value** (`source` `MANUAL`), by date and then by when it
  was typed. A typed value always wins, so the newest one is where the estimate starts.
- **The area** is a state (`indexArea` `STATE`, `indexPlaceId` the postal code, `OH`) or a metro
  area (`METRO`, the five-digit CBSA code, `18140`). Any area the stored index covers can be chosen.
- **The series.** Quarterly and not seasonally adjusted. **Purchase-only** is used when it reaches
  back to the anchor's quarter, and **all-transactions** otherwise. Purchase-only is built from
  sales alone and covers every state and DC, and the 100 largest metro areas, from 1991.
  All-transactions covers every metro area, from as early as 1975. FHFA's monthly purchase-only
  index covers only the nation and its nine census divisions, so quarterly is the one frequency for
  both kinds of area. The series is chosen when the home starts following and recorded on it
  (`indexSeries`).
- **The value.** For each quarter *Q* the stored series has after the anchor's quarter *A*:
  `anchor × index(Q) ÷ index(A)`, rounded half-even to the currency's minor unit, once. It is
  recorded as a **value entry** with `source` `INDEX`, dated the last day of *Q*. While the index
  has no quarter after *A* (an anchor from this quarter), the home is worth its anchor.
- **These entries belong to the estimate.** Each refresh rewrites a home's `INDEX` entries after
  its anchor to match the index as FHFA now publishes it, because FHFA revises past quarters. It
  touches no other entry. `INDEX` entries dated on or before the anchor are older history and stay.
- **History is kept as a manual change keeps it** (#63). Value history, *What your assets were
  worth*, the trend, equity, net worth and its history all read entries, so they all show the
  estimate by the quarter with no change of their own.
- **The currency** is the home's own. The index is a ratio, so it applies in any currency, though
  it describes US house prices.

### Rules

1. **Off by default (ADR-0016).** The administrator turns on **House price index** in Admin → This
   instance. The switch says: *"Your server will download FHFA's House Price Index, a free public
   file, from www.fhfa.gov once a month. Nothing about your household or your homes is sent. FHFA
   sees your server's IP address."* The host shown is the configured one.
2. **Each home opts in on its own** (#63). In a home's edit form, **Follow house prices in your
   area** with an area and a place (`PATCH /api/assets/{id}` with `estimate` `HOUSE_PRICE_INDEX`,
   `indexArea` and `indexPlaceId`). It is offered only for a home, only while the index is on,
   and only once the index has been downloaded. The form says *"Uses your state or city's prices.
   Your address isn't needed or sent."* (#173): it asks for an area, never an address.
2a. **A way in on the list** (#173). While the index is on and downloaded, each unsold home that
   does not follow it says **Follow house prices in your area** on its row on Assets, to an
   `OWNER` or `MEMBER` only. It opens the home's edit form with the box ticked.
3. **Starting needs the index on** (`422 house-price-index-off`), an unsold home with a typed
   value, and a stored series for the area that reaches back to the anchor's quarter
   (`422 house-price-index-no-data`, field `indexPlaceId` for an area with no data, `valueAsOf` for
   one that does not reach back so far). A value typed in the same request becomes the anchor, so
   *"start from what we paid in 2015"* is one save. It may not be older than a value already typed
   (`422 house-price-index-not-newest`, with `date`, the newest typed value's day): the household
   deletes the newer one first, or starts from it.
4. **A typed value always wins** (#63). A value typed as the home's newest typed value, whether in
   the edit form or as an entry in the value history, removes the estimates dated on or after its
   day and **turns the estimate off** for that home. The home stays off until the household turns
   it back on, which starts from that typed value. A value typed for an earlier day is history and
   changes nothing.
5. **An echo is not a typed value.** A `PATCH` whose `value` and `valueAsOf` are exactly the home's
   current value and its day, where that value is an `INDEX` estimate, changes nothing, whether
   the home still follows the index or not. A client a release behind sends both back with a
   rename, and that must neither stop the estimate nor turn it into a typed value.
6. **Stopping.** `estimate: null` turns it off. The estimates already recorded stay as history, and
   the area is kept so that turning it on again offers it. Leaving `estimate` out changes nothing,
   which is what every older client does.
7. **Deleting.** An `INDEX` entry cannot be deleted while the home follows the index
   (`409 asset-value-estimated`): the next refresh would write it back. Deleting the anchor turns
   the estimate off and takes with it the estimates made from it (`409 asset-value-last` if nothing
   would be left).
8. **A failed or missing download changes nothing.** The home keeps its last estimate and its date,
   and is never set to zero. An area that a later file no longer carries keeps its stored series.
9. **A sanity bound** (#63). A refresh that would move a home's newest estimate by more than ×1.25,
   either way, from the one already recorded, or from the starting value when none is recorded
   yet, is **held back**. A refresh never removes an estimate: one whose index no longer reaches
   the starting quarter changes nothing, and one that would drop a recorded quarter is held
   back. The recorded estimates stay, and
   the home says so: *"The latest figures moved this estimate more than expected, so the last one is
   kept."* (`homeIndex.heldBack`). The next refresh that passes clears it, and so does starting
   again. Starting is not bounded, since the household asked for it.
10. **A sold home** stops being estimated from its sale day. The refresh skips it, and no estimate
    is dated on or after the sale.
11. **Roles.** Any member reads. `OWNER` and `MEMBER` start and stop the estimate; a `VIEWER` gets
    `403`. The switch is the administrator's alone (ADR-0029).

### The download

- **One `GET`** of `BUDGETOWL_HOUSE_PRICE_INDEX_URL` (default
  `https://www.fhfa.gov/hpi/download/monthly/hpi_master.csv`). It has no query, no cookie, no key
  and a generic `User-Agent`. The URL is checked at start-up as every outbound URL is: `https`, a
  host, no user info, query or fragment. Redirects are not followed.
- **When.** A background check runs every 10 minutes and calls nothing while the switch is off.
  With it on, the file is downloaded 30 days after the last stored download, a day after a failed
  or refused one, and at the next check after the administrator switches it on. Every try counts.
  It runs outside any transaction and never inside a user's request.
- **Bounded.** A 10 s connect timeout and one 120 s deadline over the whole exchange, body
  included, with the exchange cancelled on expiry. The body is read as it arrives and is never held
  whole. It is refused past 64 MB, past 2,000,000 lines, or on any line over 512 bytes.
- **Parsed defensively** (`HousePriceIndexFile`). The header must name `hpi_type`, `hpi_flavor`,
  `frequency`, `level`, `place_name`, `place_id`, `yr`, `period` and `index_nsa`, found by name.
  Only `traditional`, `quarterly`, `purchase-only` or `all-transactions`, `State` or `MSA` rows are
  kept. **Anything unexpected refuses the whole file**: a line with the wrong number of fields or a
  broken quote, bytes that are not UTF-8, or a kept row whose id, name (1–100 characters, no control
  characters), year (1970–2200), quarter or index is not the shape it must be, or a quarter twice
  in one series, more than 60 states or 1,000 metro areas, or a series longer than 400 quarters.
  The index is read from its text, plain decimal (`^\d{1,5}(\.\d{1,6})?$`), before any
  `BigDecimal` exists, and must be above zero and below 100,000 once rounded to four places. A blank `index_nsa` (an early quarter FHFA has no
  figure for) is skipped.
- **Judged before it is kept** (`HousePriceIndexService.keep`). A file with fewer than 50 state or
  100 metro series is refused whole. Each series is then judged alone. No quarter may move more than
  ×1.5 from the quarter before, or ×1.5ⁿ across a gap of n quarters. No quarter already stored may
  be revised by more than ×1.25, or be missing. A series that fails keeps the stored one for that
  place, and its place keeps its name. A download that stores no series is not recorded as stored. Only the series a home can follow are
  stored: about 110,000 rows.
- **Then every following home is re-estimated**, each in its own transaction under its row lock,
  so one home that cannot be done does not stop the rest. Each estimate written marks net worth
  history stale through the usual flush watch.
- **Registered with System health** as `HOUSE_PRICE_INDEX` (ADR-0070). It reads *Off* while the
  switch is off. It runs on a thread of its own, so a slow download holds up no other job.

### API

- `GET /api/house-price-index` (any member): `enabled`, `source` (the host), `loadedAt`, `latest`
  (`2026-Q3`), and `states` and `metros`, each `[{placeId, name}]` by name. Public statistics, no
  household data.
- `PATCH /api/assets/{id}` gains three optional fields. `estimate` is three-way like `debtId`:
  absent leaves it, `null` stops it, `HOUSE_PRICE_INDEX` starts it. `indexArea` (`STATE` or
  `METRO`) and `indexPlaceId` go with a start. Unknown fields are refused, as everywhere.
- An asset response gains `estimate` (`HOUSE_PRICE_INDEX` or null) and `homeIndex`, which is null
  for a home that never followed. `homeIndex` is `{area, placeId, placeName, series, period,
  heldBack}`. `period` is the quarter the current value was estimated from (`2026-Q3`), or null when
  the current value is not an estimate. `valueSource` may now be `INDEX`, and so may an entry's
  `source` in `GET /api/assets/{id}/value-entries`.
- `PATCH /api/admin/settings` takes `housePriceIndexEnabled`. The settings response gains
  `housePriceIndexEnabled`, `housePriceIndexSource` and `housePriceIndexLoadedAt`.
- **The API only grows.** `valuation` stays `MANUAL` for a home that follows the index, so a client
  that knows nothing of estimates shows and edits it as a typed home. Its rename sends no value,
  and an echoed value changes nothing (rule 5).

### Data model (V77)

- `assets.estimate` (`HOUSE_PRICE_INDEX` or null). The area
  is `index_area`, `index_place_id` and `index_series`, set together and only on a `PROPERTY`. They
  are kept when the estimate stops. `index_held_back` is a boolean. `ck_assets_house_price_index`
  keeps the estimate to a `MANUAL` home with an area.
- `asset_values.source` widens to `INDEX`. `ux_asset_values_index_day` allows one estimate per home
  per day.
- `instance_settings.house_price_index_enabled`, default false.
- `house_price_index_places (area, place_id, name)`, `house_price_index_values (area, place_id,
  series, year, quarter, index_value NUMERIC(12,4))` and the one-row
  `house_price_index_refresh (tried_at, loaded_at, due_at)`. These are public statistics with no
  `household_id`, like `metal_prices`.

### Upgrade

An existing install sees no change. The switch is off, every asset keeps its valuation, value and
history, every entry keeps its source, and the new tables are empty. Nothing is downloaded until
the administrator turns the index on. Nothing is backfilled and every check only widens.
`HomeIndexUpgradeIT` migrates a demo-shaped database to V77 and checks that the assets, entries and
net worth are unchanged, and that a home from before the upgrade can then follow the index. A phone or browser a release behind shows a following home as a typed
home with its latest estimate. Renaming it keeps it following. Typing a new value stops it, which
is rule 4 working as meant.

### Security considerations (threat model)

- **Assets.** A household's homes, their values and their areas. The area is coarse (a state or a
  metro of a million people) but is still household data. The instance's network position is also
  at stake: the download must not become a request to somewhere else.
- **Actors.** A member or `VIEWER` of another household. A `VIEWER` of this one. Whoever controls
  the response, whether FHFA, a network path or a compromised mirror. Whoever sets the
  environment.
- **Nothing about a household leaves the server.** The request takes no argument
  (`HousePriceIndexSource.download()`). It is the same `GET` of the same public file from every
  instance, so it says nothing about which areas are followed, how many homes there are, or that
  any home follows at all. The provider sees the server's IP address and that the index is on, as
  the switch says.
- **SSRF.** The URL comes from the environment only and is checked at start-up. No request, form
  or admin field reaches it, and redirects are not followed.
- **A hostile file** is bounded in time, bytes, lines and line length, streamed, parsed by name
  with every kept field shape-checked, and refused whole on anything unexpected. Each series is
  then judged against itself and against what is stored. What gets in is a number per area per
  quarter that only scales a household's own value. The worst it can do is move an estimate, and
  the per-home ×1.25 bound and the per-series checks limit that. Every estimate is labelled as one.
- **Scoping.** Every household read and write goes through the caller's verified membership, and
  another household's asset is `404`. The refresh is the one cross-household reader
  (`IndexFollowers`, not a repository): it lists `(household_id, asset_id)` pairs and then takes
  each home by both, under its row lock, as the bank sync does. It never moves data between households, because an estimate is computed from
  that home's own anchor and public numbers.
- **Roles.** A `VIEWER` gets `403` before the asset is looked up, as on every asset write. The
  switch is the administrator's.
- **Races.** Starting, stopping, typing, deleting and the refresh all take the home's row lock, so
  the anchor cannot change under a refresh.
- **Logging.** Lines carry ids, a fixed reason word and counts. No value, area or place name is
  logged, and no file text either: a refusal is a fixed word.
- **Money.** `BigDecimal` throughout, one rounding, strings on the wire, `NUMERIC(19,4)` entries.
  The index is `NUMERIC(12,4)`, under 100,000.
- **Accepted.** The estimate is only as good as the index. FHFA describes areas, not houses, and
  the screen says it is an estimate. A legitimate move past ×1.25 between two monthly downloads is
  held back until the household starts again. In the index's history no area has moved that much
  in a quarter.

### Testing notes

- `HousePriceIndexFileTest` reads the checked-in sample (`house-price-index/hpi_master_sample.csv`):
  what is kept and what is ignored, quoted names, CRLF, a byte-order mark, blank indexes, and the
  file fed in pieces. It also covers every refusal: missing column, wrong field count, broken
  quote, not UTF-8, long line, bad id, name, period or index, an exponent, and a duplicate quarter.
- `FhfaIndexSourceTest` runs against a local HTTP server: the request carries nothing, and a
  non-200, a redirect, an oversized body, a stalled body and a refused file are each refused.
- `HousePriceIndexServiceTest` covers when a download is due, the per-series judgement and the
  whole-file minimums.
- `HomeIndexServiceTest` covers the estimate rule: one rounding, quarters after the anchor only, a
  sale stops it, an anchor in the newest quarter, and the ×1.25 bound.
- `HomeIndexIT` exercises the endpoints and the refresh on a real database with a fake source.
  Starting stores estimates, and net worth, equity and value history read them. It checks that a
  typed value wins, that a 0.6.x-shaped `PATCH` (a rename, and a rename echoing the value) keeps
  the estimate, that stopping keeps history, and that delete rules hold. A failed or refused
  download keeps everything, a revision rewrites estimates, and the bound holds one back. It also
  checks every refusal, `401`, a `VIEWER` `403`, CSRF, and `404` across households.
  It also checks that switching the index on in Admin asks for a download at the next check and
  that the settings response names the host, and that System health records the job as skipped
  while the switch is off and as failed after a failed download.
- `ArchitectureTest` keeps every repository method household-scoped, which is why the refresh's
  one cross-household read is `IndexFollowers`, a JDBC component returning `(householdId, assetId)`
  pairs.
- `ApplicationRoleRestrictionsIT` writes the three index tables as the runtime role.
- Web: `asset-text.spec.ts` checks the PATCH body (a rename never sends `estimate`; ticking,
  unticking, a typed value with the box cleared or ticked) and the sentences. `admin.page.spec.ts`
  checks the switch. `tools/ui/specs/app/home-index.spec.ts` drives the form, the card, a
  `VIEWER`, the dark theme and the switch in both viewports.
- Phone: `assets_requests_test.dart` checks the same bodies and the reading of `estimate`,
  `homeIndex` and an unknown source. `admin_test.dart` checks the switch's disclosure. Goldens
  `assets-home-index` and `asset-edit-home-index` cover the card and the sheet.
- `HomeIndexUpgradeIT` covers the upgrade above.

### Out of scope

- **A property-specific estimate (an AVM such as RentCast)**, keyed by the self-hoster. It would
  send the home's address to a third party, so it needs its own decision and its own disclosure. It
  is noted as a follow-up on #150.
- Seasonally adjusted series, the expanded-data index, ZIP-code or county indexes (FHFA publishes
  them as separate files), and indexes outside the US.
- Choosing the series by hand.
## Vehicle value (#151, #63, 0.7.0)

**Status:** the server, the web, the phone and the user guide are built in one change. The owner asked
for it on #63 (*an optional daily value refresh for homes and vehicles*) and #151; the reasoning and
the sources for the curve are ADR-0073. The home half of #63 is *Home value from the house price
index (#150)*, above.

### What it is

A **vehicle** can keep an **estimated value**: the server works it out from what was paid, when, and a
documented depreciation curve, and writes it as the car's value entries, so its value, its history,
net worth and its history, and the equity against a linked car loan all follow it. **Nothing is sent
anywhere to do this.** Separately, and optionally, a member can **look up a VIN** through NHTSA's free
vPIC service to fill in the year, make, model and trim. The two are independent: the estimate never
needs the VIN, and the lookup never touches the value.

### A vehicle's details

- **Model year** (1900–2100), **make**, **model** and **trim** (each 1–60 characters, blank is none),
  a **VIN**, what was **paid** (an amount in the asset's currency, not negative, no finer than its minor
  unit), the **day it was bought** (1900 to today somewhere on Earth), and whether it was **bought new**
  (yes, no, or not said).
- **The VIN** is household data. It is stored only when a member saves it, is never logged, and leaves
  the server only as its **last 6 characters** (`vinEnding`); the screens show it as *Ends in 123456*.
  It is 17 characters, digits and capitals without I, O or Q (spaces round it are dropped and letters
  upper-cased first). To change it a member types a new one; to forget it, clears it.
- Only a `VEHICLE` has any of these (`ck_assets_vehicle_facts`).

### The estimate (`estimate` = `DEPRECIATION`)

- **The curve** (ADR-0073): a declining balance of **15 % a year** by default. A car **bought new**,
  with the curve starting at its purchase, loses **20 %** in its first year instead (or the yearly rate,
  if that is more). Between year ends the value falls in **twelve equal monthly steps**. It never falls
  below **10 % of where it started**. Every figure is exact decimal arithmetic, **rounded half-even to
  the currency's minor unit once**.
- **Bought new, not said:** worked out from the model year: new when the model year is the purchase
  year or later; otherwise used (`newCarFirstYear` says which).
- **The yearly rate** is the household's to change: **5 % to 40 %**, at most one decimal
  (`400 validation-failed`, field `yearlyRate`). It is kept when the estimate is off, so turning it back
  on remembers it.
- **Where it starts** (`startFrom`): the **purchase** (`PURCHASE`, the default: the price paid on the
  day bought), or the **latest typed value** (`VALUE`: a typed value as the new starting point; no
  first-year drop then). `VALUE` with no typed value above zero is `400`, field `startFrom`.
- **Turning it on needs what was paid and when** (`400`, field `purchasePrice` or `purchaseDate`), a
  manually valued vehicle (`ck_assets_depreciation`), and one not sold (`400`, field `estimate`, as a sold
  home follows no index). A car sold while estimated keeps its curve up to the sale, and its details can
  still be saved. The details replace what is stored, so a save that
  clears the purchase while the estimate is on is refused the same way.
- **The points.** The curve's value on the start (for `PURCHASE`) and on each monthly anniversary of it
  up to today, in the instance's zone, each a value entry of source **`ESTIMATE`**, one per asset per day
  (`ux_asset_values_estimate_day`). A point is written only where the rounded value changes, so the
  curve stops once it reaches the floor, a tenth of the start and never less than one minor unit (at 5 % a
  year, about 540 points; the cap of 1,000 values an
  asset still applies, `409 asset-limit-reached`, and nothing is written then). **A day that holds a
  typed value gets no point**: a typed value always wins its day. A sold car gets no point after the day
  it was sold.
- **Reconciled, not rewritten.** Turning it on, changing a setting while it is on, or the job compares
  the points the curve should have from its start with those it has, and deletes or writes only the
  difference. Saving the same settings twice changes no entry. Points before the curve's start (from an
  earlier curve) are history and stay.
- **The job** (`VehicleEstimates.refreshAll`, every 6 hours from 15 minutes after start-up, off in the
  test suite by `budgetowl.vehicle-values.scheduler-enabled`, on a thread of its own as the house price
  refresh is) brings every estimated vehicle up to date, each in a short transaction of its own with the
  asset's row locked, so a new monthly point appears on its day. It makes no outbound call and is
  idempotent. It is the System health job
  `VEHICLE_ESTIMATES` (ADR-0070): never off, *Car value estimates* on both clients; a run where every
  car failed is `FAILED`, some `PARTLY_FAILED`. **A car whose next point would pass the cap of 1,000
  values stops being estimated**, as a typed value stops it, and keeps its points so far: the run is not
  a failure, and the card then says *Not estimated*. Turning it back on is refused with
  `409 asset-limit-reached` until values are deleted.
- **What a household sees:** *Estimated: bought for $32,000 in Mar 2023, about 15% a year* (or *Estimated
  from $18,500 in Jun 2026, about 15% a year* from a typed value), in place of *Updated …*. The history
  lists each point as *Estimated*.
- **Until the estimate takes over.** Turned on beside a value typed after the curve's last point (a car
  entered today and estimated from its purchase, or the first month after starting from a typed value),
  the value shown is still the typed one for up to a month. The card says so: *Showing the value you
  entered until the estimate takes over on 15 Sep 2026.* The server sends the day as
  `vehicle.estimateShowsFrom` (the curve's next point after today) while the estimate is on and the value
  shown is not an `ESTIMATE` point, and null otherwise; a server a release behind sends none, and the
  line is not shown.

### What turns it off (#63)

- **A typed value that differs from the current one** — by the edit form (`PATCH value`) or as a past
  value (`POST value-entries`). The estimate turns off, the points dated **after** the typed value's day
  are deleted (so the typed value holds from its day on), and the points on or before it stay as
  history. This matches the home value index.
- **An explicit `"estimate": null`**, on `PATCH /api/assets/{id}` or `PUT …/vehicle`. Every point stays.
- **Not** an older client's edit: a rename sends no value, and an edit that sends the value back unchanged
  (the same amount the asset is worth now) records nothing and leaves the estimate on.
- A typed value equal to the current one, sent as a past value, is recorded for its day and the curve
  leaves that day alone; the estimate stays on.
- Deleting a typed value while the estimate is on lets the curve's point for that day come back. A
  curve point deleted while the estimate is on comes straight back (the curve is reconciled in the same
  save), so the history offers no Delete for one then; with the estimate off it is deleted like any.

### VIN lookup (opt-in, ADR-0073)

- **Off by default.** The administrator turns on **VIN lookup** in Admin → This instance. The switch says
  what is sent and to whom, with the configured host: *When a member taps Look up, your server sends only
  the VIN to vpic.nhtsa.dot.gov, the US government's free vehicle decoder. Nothing else about the car, its
  value or your household is sent. NHTSA sees your server's IP address.*
- **Only on a tap.** `POST /api/vin-lookup` with `vin`. Never sent on its own: not when a VIN is typed,
  not when it is saved, not by a job. A writer only (`OWNER`/`MEMBER`); a `VIEWER` is `403`. The VIN is
  checked before anything is sent (`400`, field `vin`); the switch off is `422 vin-lookup-off`.
- **The server calls, never the browser or the phone.** `GET {base}/api/vehicles/DecodeVinValues/{VIN}
  ?format=json`, headers `Accept` and `User-Agent: Budget-Owl`; no cookie, no auth header, no body. The
  base URL is an environment variable only (`BUDGETOWL_VIN_LOOKUP_BASE_URL`, default
  `https://vpic.nhtsa.dot.gov`), checked at start-up as the metal one is: `https`, a host, no user info,
  query or fragment. No redirects are followed.
- **An answer is distrusted:** whole within 10 s (cancelled on expiry), `200`, at most 64 KB, a JSON object
  read as a stream with small limits, its `Results` a list; only the first result's `ModelYear`, `Make`,
  `Model` and `Trim` are read, each only as a string. Text is cleaned (control, format and unassigned
  characters dropped, runs of space made one, cut to 60 characters; blank and *Not Applicable* are none);
  a year is four plain digits from 1900 to 2100 or none. Nothing known is `422 vin-not-decoded`; any
  failure is `502 vin-lookup-unavailable`, carrying nothing from the answer.
- **Nothing is stored by a lookup.** The form fills in what came back; the member may change it, and saves
  it with the details, or not.
- **At most 20 lookups a member an hour** (`429 rate-limited` with `Retry-After`), in memory, as the other
  limiters are, so a loop cannot turn the server into a scraper of a public service.
- `GET /api/vin-lookup` tells any member whether it is on and its host, so the form can offer Look up.

### API

| Method | Path | Notes | Who |
|---|---|---|---|
| `PUT` | `/api/assets/{id}/vehicle` | `modelYear`, `make`, `model`, `trim`, `purchasePrice` (string), `purchaseDate`, `boughtNew` replace what is stored (absent clears); `vin`, `yearlyRate` (string, percent), `startFrom` (`PURCHASE`/`VALUE`) and `estimate` (`DEPRECIATION`/null) are kept when absent; `version` required. Returns the asset. `400` field `kind` for anything but a vehicle | `OWNER`/`MEMBER` |
| `PATCH` | `/api/assets/{id}` | Gains optional, three-way `estimate`: absent leaves it, `null` off, `DEPRECIATION` on with the stored settings | `OWNER`/`MEMBER` |
| `GET` | `/api/vin-lookup` | `enabled`, `source` (host) | any member |
| `POST` | `/api/vin-lookup` | `vin` → `modelYear`, `make`, `model`, `trim` (any may be null). Nothing saved | `OWNER`/`MEMBER` |
| `GET`/`PATCH` | `/api/admin/settings` | Gain `vinLookupEnabled` (optional on `PATCH`) and `vinLookupSource` | administrator |

The asset response gains, all optional (the API only grows): **`estimate`** (`DEPRECIATION`, or the
home's `HOUSE_PRICE_INDEX`, or null), and for a vehicle **`vehicle`**: `modelYear`, `make`, `model`,
`trim`, `vinEnding`, `purchasePrice`, `purchaseDate`, `boughtNew`, `newCarFirstYear`, `estimateRate`
(percent, `"15.0"`), `estimateFrom`, `estimateStartValue`, `estimateStartDate`, `estimateShowsFrom`;
null for anything else.
`valueSource` gains `ESTIMATE`. Error codes: `vin-lookup-off` (422), `vin-not-decoded` (422),
`vin-lookup-unavailable` (502), `rate-limited` (429), `validation-failed` (400), `stale-version` (409),
`asset-limit-reached` (409), `read-only-role` (403), `not-found` (404).

### Data model (V78)

All additive; V77 (the home value index) adds `assets.estimate` and `INDEX`, which V78 builds on.

- `assets`: `model_year`, `vehicle_make`, `vehicle_model`, `vehicle_trim`, `vehicle_vin`,
  `purchase_price` `NUMERIC(19,4)`, `purchase_date`, `bought_new`, `estimate_rate` `NUMERIC(4,1)`,
  `estimate_from`, `estimate_start_value` `NUMERIC(19,4)`, `estimate_start_date`, all nullable, with checks
  on each, `ck_assets_vehicle_facts` (only a vehicle has them) and `ck_assets_depreciation`
  (`DEPRECIATION` only on a `MANUAL` vehicle with its purchase and its whole curve). `ck_assets_estimate`
  becomes `('HOUSE_PRICE_INDEX', 'DEPRECIATION')`. A partial index on the estimated vehicles for the job.
- `asset_values`: `ck_asset_values_source` becomes `('MANUAL', 'BANK', 'INDEX', 'ESTIMATE')`;
  `ux_asset_values_estimate_day`.
- `instance_settings.vin_lookup_enabled boolean NOT NULL DEFAULT false`.

### Upgrade

Nothing is backfilled and nothing an existing row means changes. After upgrading, with nothing to do, an
existing install sees every asset, value, history, equity and net worth unchanged; each car with empty
details and **Estimate its value** off; and in Admin → This instance a **VIN lookup** switch that is off.
The job finds nothing to do. A phone a release behind shows an estimated car as an ordinary manual one,
with its current (estimated) value and date; renaming it there leaves the estimate on, and typing a new
value there turns it off, as #63 asks. The server upgrades first; a new phone build shows the details and
the estimate only when the server sends `vehicle`. Tested by `VehicleEstimateUpgradeIT` against
demo-shaped data with a home already following the house price index (V77 → V78).

### Security considerations (threat model)

- **Assets.** What a car is worth and what was paid, its VIN (which identifies one car, and through
  registration records its owner), the instance's outbound requests and IP address, the lookup switch.
- **Actors.** A `VIEWER`; a member naming another household's asset; a hostile page in the browser (CSRF);
  a member trying to make the server request something else (SSRF) or to use it as a scraper; a hostile or
  compromised decoder or a network attacker; an operator reading logs.
- **Entry points.** `PUT /api/assets/{id}/vehicle`, `PATCH /api/assets/{id}`'s `estimate`,
  `GET`/`POST /api/vin-lookup`, `PATCH /api/admin/settings`'s `vinLookupEnabled`, the curve job, the
  decoder's answer, `BUDGETOWL_VIN_LOOKUP_BASE_URL`.
- **Attacks considered.**
  1. *A `VIEWER` saves details, turns the estimate on or looks up a VIN.* `MembershipService
     .requireWriteAccess` before anything is looked up or sent: `403`.
  2. *A member sends another household's asset id.* Found by `(id, householdId-from-membership)`: `404`,
     the same as a missing one, on both transports.
  3. *A forged cross-site `PUT` or `POST`.* CSRF is on for every cookie write.
  4. *A member names a household, a source or a VIN length that breaks a URL.* Unknown properties are
     refused; the VIN must match `^[A-HJ-NPR-Z0-9]{17}$` before it is sent and again inside the decoder,
     so nothing but 17 safe characters reaches the path.
  5. *A member makes the server request an internal address.* The base URL is from the environment only,
     checked at start-up; nothing in a request changes the host; redirects are not followed.
  6. *A loop of lookups uses the server against NHTSA.* 20 per member an hour; the switch is off by
     default; a lookup is only ever a member's tap.
  7. *A hostile decoder answers with a huge body, deep JSON, control characters or a fake year.* The body is
     cut off past 64 KB, the parser's limits refuse depth and long strings, only four string fields are
     read, text is cleaned and bounded, a year must be four plain digits in range; a failure carries no
     response text. It runs on the request thread with no transaction open, under a 10 s deadline.
  8. *The VIN leaks.* It is sent only to the configured host and only on a tap, never logged (log lines
     carry ids and a fixed reason word), never in a `toString`, and returned only as its last 6
     characters; the decoder's exception carries no cause that could quote the URL.
  9. *A heavy write.* A curve has at most about 540 points and the cap of 1,000 values holds; the job reads
     ids across households (`EstimatedVehicles`) and loads each asset by `(id, householdId)`.
  10. *The estimate overwrites what a member typed.* No point is written on a day with a typed value; a
      differing typed value turns the estimate off; an older client's unchanged echo of the current
      `ESTIMATE` point (same amount, same day) does not, as a home's `INDEX` echo does not.
  11. *The job and a member race.* Both take the asset's row lock (`SELECT … FOR UPDATE`).
- **Money.** `BigDecimal` throughout; amounts and the rate are strings on the wire; rounded half-even
  once. An estimate moves no money and records no transaction (CLAUDE.md #13): it is a valuation, and the
  screen says *Estimated*.
- **Accepted risks.** NHTSA learns the server's IP address and the VIN asked about (stated beside the
  switch). The curve is an average and may be far from a particular car's market value; the screen says
  *Estimated* and *about 15% a year*, and a typed value always wins.

### Testing notes

- `VehicleDepreciationTest`: whole years, a new car's first year, monthly steps, half-even rounding once,
  yen, the floor, the points and where they stop, month ends, rate bounds, the bought-new rule.
- `NhtsaVinDecoderTest`, against a loopback server and recorded-shape samples
  (`src/test/resources/vin/`): the request carries only the VIN, every refusal, the size cap, a redirect
  not followed, the deadline, cleaning and bounds.
- `VehicleIT`: the mandatory set (`401`, viewer `403` on both transports with real and unknown ids, CSRF,
  `404` across households, stale version), every validation, the curve as value entries, equity, value
  history and net worth, reconciliation, a changed rate, a start from a typed value, the cap, what turns
  it off and what does not (an older client's rename and echo), the job, and the lookup's switch,
  refusals, limit and admin switch.
- `VehicleEstimateUpgradeIT`: V77 → V78 against demo-shaped data and a home following the index with
  an `INDEX` entry (both kept), and every value the recreated checks allow.
- `ApplicationRoleRestrictionsIT`: the runtime role writes, revalues and removes an `ESTIMATE` entry.

### As built (web and phone)

- **Web.** The car's **Value history** page (`/assets/:id/values`) gains **About this car**
  (`vehicle-card.component.ts`) under **Value now**: the car's name from its year, make, model and
  trim, *VIN ends in …*, *Bought for … on …* with new or used, and the estimate line (or *Not
  estimated. Its value is what you enter.*). **Edit details** opens the form in place: VIN (empty,
  saying how the saved one ends, with *Forget the saved VIN*), **Look up** only while VIN lookup is
  on, with the sentence naming the host; model year, make, model, trim; price paid, date bought,
  new or used; **Estimate its value for me**, and while ticked **Yearly drop (%)** and **Start
  from** (*What I paid* / *My latest value*). One `PUT …/vehicle` saves it all
  (`vehicle-form.ts` builds it). A curve point in the list reads *Estimated* and has no Delete while
  the estimate is on. The Assets list says the estimate line in place of *Updated …*. Admin → This
  instance gains **VIN lookup** (`vin-lookup-switch.component.ts`); System health names the job
  *Car value estimates*. Specs: `vehicle-form.spec.ts`, `vehicle-card.component.spec.ts`, the value
  page and admin specs; UI spec `tools/ui/specs/app/vehicle.spec.ts` (both viewports, dark, viewer).
- **Phone.** The same card on the car's value screen (`vehicle_card.dart`), with a details sheet
  (`VehicleSheet`) holding the same fields and Look up; Admin gains the switch; System health names
  the job. A server a release behind sends no `vehicle`, and the card is simply not there. An unknown
  value source or start from a newer server is read as none, never refused. Tests:
  `vehicle_test.dart`, `admin_test.dart`; goldens `vehicle-card` (light, dark, text 2×) and
  `vehicle-sheet`, `vehicle-sheet-estimate` (light, dark).
- **Ways in from Assets (#173).** Each unsold car with no estimate says **Estimate its value from
  what you paid** on its row, to an `OWNER` or `MEMBER` only. On the web it opens the car's page
  with the details form open and the box ticked (`/assets/:id/values?details=estimate`); on the
  phone it opens `VehicleSheet` with the box ticked. **Edit** on a car's row offers **Edit car
  details: VIN, price paid, estimate** inside the asset form (web: `?details=edit`; phone: closes
  the form and opens the sheet). No estimate needs an administrator's switch: VIN lookup is the only
  one, and it only fills in the details.
- **User guide:** `userguide/features/estimate-your-cars-value.md`.

### Out of scope

A **market value from a keyed provider** (MarketCheck, VinAudit and similar): they need a paid key and send
the VIN and mileage to a commercial service; a follow-up can add one behind the same `estimate` column.
Mileage, condition and trim-specific curves; decoding outside the US market (vPIC knows vehicles sold in
the US); looking up a VIN on the add form before the car exists (the details are on the car once it is
added).

## Data model

Migrations (all additive; V53 under *Value history (#80)*, V57 under *(#102)*, V59 under *Sell and Add more*):

- `V40__metal_prices_setting.sql` — `instance_settings.metal_prices_enabled boolean NOT NULL
  DEFAULT false`. An existing instance reads as off.
- `V41__assets.sql` — `assets` and `asset_values`.
- `V42__metal_prices.sql` — `metal_prices`.

`assets`
: `id`, `household_id`, `name`, `kind`, `currency`, `valuation`, `metal`, `quantity`
`NUMERIC(19,6)`, `unit`, `purity` `NUMERIC(5,4)`, `debt_id` (nullable, unique where not null),
`note`, `created_at`, `updated_at`, `version`. The current manual value is the latest
`asset_values` row; it is not a column, so it cannot disagree with the history. `CHECK`s: the kind
and enums; metal, quantity, unit and purity all set exactly for `PRECIOUS_METAL`; `LIVE_PRICE`
only for a metal, and only in `USD`. `fk_assets_debt (debt_id, household_id) → debts (id,
household_id) ON DELETE SET NULL (debt_id)`, so an asset physically cannot reference another
household's debt.

`asset_values`
: `id`, `household_id`, `asset_id`, `value` `NUMERIC(19,4)` ≥ 0, `value_as_of` `date`, `source`
(V57), `created_at`. Unique `(asset_id, value_as_of)` among `MANUAL` rows: a second value for the same
day replaces the first. These are the value entries of *Value history (#102)*.
Composite foreign key to `assets` with `ON DELETE CASCADE`.

`metal_prices`
: `metal`, `price_day`, `price` `NUMERIC(19,4)` > 0, `currency` (`USD`), `taken_at`, `fetched_at`;
primary key `(metal, price_day)`. Instance data: no `household_id`, like `instance_settings`.

## API

| Method | Path | Notes | Who |
|---|---|---|---|
| `GET` | `/api/assets?debtId=&page=&size=` | Page of assets with value, price and equity. `debtId` narrows to the asset securing that debt | any member |
| `POST` | `/api/assets` | `201`. `name`, `kind`, `valuation`; `value` + `valueAsOf` for `MANUAL`; `metal`, `quantity`, `unit`, `purity` for a metal; optional `currency`, `debtId`, `note` | `OWNER`/`MEMBER` |
| `GET` | `/api/assets/{id}` | One asset | any member |
| `PATCH` | `/api/assets/{id}` | Partial; `version` required. `value` and `valueAsOf` travel together and add a history row. `debtId` and `note` are three-way (absent / null clears / value) | `OWNER`/`MEMBER` |
| `DELETE` | `/api/assets/{id}` | `204`, with its history | `OWNER`/`MEMBER` |
| `GET` | `/api/assets/{id}/values` | The manual value history, newest first, paginated (kept for older clients; `value-entries` below is the same rows with ids) | any member |
| | *value entries and history (#102)* | `/api/assets/{id}/value-entries`, `/value-history`, `/api/assets/values/history`: see *Value history (#102)* | |
| `GET` | `/api/net-worth` | `currency`, `netWorth`, `assets`, `accounts`, `debts`, `assetsByKind`, `notInTotal`, `trend`, `assetCount` | any member |
| `GET` | `/api/metal-prices` | `enabled`, `source` (host), and each metal's latest `price`, `currency`, `takenAt` | any member |
| `GET`/`PATCH` | `/api/admin/settings` | Gain `metalPricesEnabled` (optional on `PATCH`) and `metalPricesSource` | administrator |

An asset response: `id`, `name`, `kind`, `currency`, `valuation`, `value` (null when a live
holding has no price), `valueAsOf` (manual), `metal`, `quantity`, `unit`, `purity`, `price`
(`{price, currency, takenAt}` per troy ounce, live only), `debtId`, `debtName`, `debtBalance`,
`equity`, `equityReason`, `note`, `createdAt`, `updatedAt`, `version`. Amounts are strings.

Error codes: `asset-limit-reached` (409), `asset-debt-taken` (409), `metal-prices-off` (422),
`stale-version` (409), `validation-failed` (400).

## UI

The redesign (#180, *Redesign (A)* below) replaced the kind tabs (#101), the per-metal folds (#100)
and the per-kind *Value over time* charts. What both clients show now:

### Things you own (`/assets`; phone: More → Assets)

- **Header**: *"Things you own"*, *"Worth $26,211.58 today. It counts toward your net worth."*
  (`assets` from `GET /api/net-worth`; left out, with no error, if that read fails) and, for a
  writer, **Add something**.
- **Type chips** (0.9.1), when two or more groups are held: one per group (its icon and name), in a
  `nav` *"Go to a group"*. A chip unfolds its group and scrolls to it, focus on its heading.
- **Charts first** (0.9.1, owner request: the metals pushed the charts off the screen):
  - **Value over time**: the server's `trend` from `GET /api/net-worth` (each month end, at most 12
    months) as one line in `--chart-1`, fitted scale, *"What everything here was worth at each month
    end."* No new request. Fewer than two points: no chart.
  - **By type**, beside it from tablet width (under it on a phone): each group's icon, name, count
    (*"2 things"*) and the server's `assetsByKind` total. Nothing is added up on either client.
  - **Metals over time** (#100) under them, when a metal is held.
- **Groups**, only those with something in them, one per kind, in this order: *Homes*, *Vehicles*,
  *Precious metals*, *Investments*, *Everything else*; the server's order within each. One kind a
  group, so each subtotal is the server's `assetsByKind` figure. Each heading is a fold (a button
  with `aria-expanded`): chevron, name, *"N things"*, subtotal. **A group of more than four
  (`FOLD_OVER`) starts folded**; the person's choice holds until the page is left. Web: two columns
  of cards from tablet width (an odd last card takes the whole row), one below it. Phone: one.
- **A card** for each active asset: the kind's icon on a tinted square (`house`, `car`, `coins`,
  `chart`, `gem`), the **name**, which is the link to its own page (a metal's *Buy and sell*, an
  investment's *Holdings*, anything else's *Value history*), one meta line (*"Vehicle · tied to the
  Car loan"*, *"79.88 g of gold"*, *"Home"*), the **source line in words** (*"Your value · Aug 15"*,
  *"Estimate · Aug 15"* with the **Estimate** chip for a vehicle's curve or the house index,
  *"Live price · 9:12 AM"* within a day, else the day, *"From your bank · Aug 19"*), any note the
  source line cannot carry (a bank that cannot be reached; a home waiting for newer index figures or
  held back), the server's `value`, *"In EUR: shown here, not added to your net worth."* for another
  currency, and, for an asset securing a debt, *"Car loan still owed −$10,650.00"* and *"Yours
  outright $5,850.00"* (`equity`) or `equityReason`'s words.
- **Actions**, writers only: **Update the value** (the edit form), **Estimate the value** (a vehicle
  with details: its details with the estimate ticked), **Follow house prices** (a home not following
  while the index is on and downloaded: the form with the box ticked), **I sold it** (a metal: its
  *Buy and sell* page; anything else: the Sell form, on a server that has Sell), and **Delete**.
- **Sold**: one list at the foot, newest sale first, each name the way to its history, **Undo sale**
  for a non-metal.
- **Empty**: the calm nightjar, *"Nothing here yet"*, *"A home, a car, gold or anything you'd sell."*,
  **Add something** for a writer.
- **Disclosures**, word for word on both clients: the house price index, *"Downloads a public price
  index. Sends nothing about your home."*; the VIN decoder, only while the Admin switch is on, *"Sends
  only the VIN, to the US government's free decoder."* beside **Fill in from the VIN**.
- A `VIEWER` reads every card and has no action. An old `?tab=` link opens the whole list.

### Elsewhere

- **`/net-worth`**: see `net-worth-history.md`, *UI*.
- **Debt detail** gains one line when an asset secures the debt: *"Home equity $142,000.00 · value
  $410,000.00, owed $268,000.00, updated Nov 2026"*.
- **Admin → This instance** has the **Live metal prices** and **VIN lookup** switches.
- **Home** has the **Net worth** card, shown only once the household has an asset.

Both viewports, light and dark, design tokens only. The shared components are the redesign's own
(`app-icon`/`BoIcon`, `app-chip`/`StatusChip`, `app-mascot-note`/`MascotNote`).

## Security considerations

### Assets

The household's property and its value — a home's worth, how much gold is in the house — is
among the most disclosing data the app holds: it tells a burglar what is worth taking. The
instance's outbound requests and its IP address. The live-prices switch.

### Actors

A `VIEWER` trying to write; a member sending another household's or a nonexistent id; a member
trying to point the server somewhere (SSRF); a hostile or compromised price provider; a network
attacker between the server and the provider; an operator reading logs.

### Entry points

The seven household endpoints above; `PATCH /api/admin/settings`'s new field; the background
price check; the provider's response; `BUDGETOWL_METAL_PRICES_BASE_URL`.

### Attacks considered

1. *A `VIEWER` sends `POST /api/assets` and creates one.* Stopped by
   `MembershipService.requireWriteAccess` before anything is read.
2. *A member sends `PATCH /api/assets/{id}` with an id from another household and edits it.* The
   asset is found by `(id, householdId-from-membership)`; another household's id is `404`.
3. *A member links an asset to another household's debt.* The debt is resolved through the
   member's household (`404`), and `fk_assets_debt` is composite on `(debt_id, household_id)`.
4. *A member makes the server request an internal address.* No request field reaches the HTTP
   client: the URL is built from the start-up-checked base URL and a symbol from a fixed enum.
   Redirects are not followed, so a provider cannot bounce the call either.
5. *A hostile provider answers with a huge body, deep JSON, a `1e400` price, a negative price, a
   price as a string, or the wrong symbol.* The body is cut off past 16 KB; parsing is streaming
   with Jackson's limits; the price must be a JSON number read from its text into `BigDecimal` and
   pass the range, scale and ratio checks; every refusal keeps the last good price.
6. *A provider that is slow ties up the server.* 5 s connect and 10 s request timeouts, one
   symbol at a time, on the scheduler's own thread, never inside a request or a transaction.
7. *The request leaks the household's holdings.* It carries only the symbol, in the path; no
   query, cookie, auth header or body. All four symbols are fetched regardless of holdings.
8. *A network attacker rewrites the price.* HTTPS only, with the JVM's default certificate
   validation; `http://` is refused at start-up.
9. *A member switches live prices on.* The switch is on `/api/admin/settings`, administrator only.
10. *A log reveals a value.* Nothing here logs an amount, a name, a quantity or a note; audit lines
    carry ids. A refused price is logged by metal and reason, never by value. Request DTOs and
    views have redacted `toString`s.
11. *Unbounded growth.* 100 assets, 1,000 values each; `metal_prices` grows by at most four rows
    a day.

**Ruled out:** cross-household reads through `/api/metal-prices` — it holds no household data.
A provider key in logs — the default provider is keyless, and no key setting exists yet.

### Controls, and where each is enforced

| Control | Where |
|---|---|
| Household from membership, `404` for others | `AssetService`, `AssetRepository` (ArchUnit rule) |
| `VIEWER` refused before lookup | `AssetService` via `MembershipService.requireWriteAccess` |
| Debt in the same household | `AssetService.requireDebt`, `fk_assets_debt` |
| Switch is administrator-only | `AdminService` via `AdministratorAccess` |
| Fixed, checked base URL; no redirects; HTTPS | `MetalPriceProperties`, `GoldApiPriceSource` |
| Size cap, timeouts, JSON and range checks | `GoldApiPriceSource`, `MetalQuote`, `MetalPriceService` |
| No call while off | `MetalPriceService.refreshIfDue` |

### Accepted risks

- The provider learns the server's IP address and that it runs something asking for metal prices
  every few hours. Stated beside the switch.
- A wrong price inside the 2× band is accepted. The holding shows when its price was taken, and a
  manual value is always available.

## Edge cases

- A live holding before the first fetch: no value, *"No price yet"*, not in the total.
- Live prices switched off: the last stored price keeps being used, shown with its age.
- A non-USD household with a live holding: the holding is in USD, listed under *Not in this
  total*; its equity against a debt in another currency is null (`currency-differs`).
- A linked debt that is paid off or archived: equity still uses its balance (zero once paid).
- Deleting the linked debt: the asset stays, unlinked. Deleting the asset: the debt stays.
- Two values on one day: the later replaces the earlier.
- A household with no assets: Home shows no net-worth card; `/net-worth` still answers.

## Out of scope

- **Crypto, stocks and funds.** The owner put metals and manual assets first.
- **Purchase cost and gain/loss.** Not in the agreed shape; easy to add as optional fields later.
- **A net-worth trend.** Account and debt balances have no stored history; reconstructing them
  per month is its own piece of work. The trend is of assets.
- **Prices in other currencies, or conversion.** Needs exchange rates (ADR-0022, ADR-0039).
- **A provider API key, or a second provider.** The interface exists for one; nothing else is built.
- **More than one debt per asset** (a home with a mortgage and a HELOC).
- **Archiving an asset.** Delete it; a sold car is no longer owned.
- **A property-specific home value (an AVM such as RentCast).** A home can follow the FHFA index for
  its area (#150, above); an estimate for the house itself would send its address to a third party.
- **A car's market value from a keyed provider** (MarketCheck, VinAudit). A car's value is estimated
  locally (*Vehicle value*, above); a market value would send the VIN to a commercial service. A follow-up.

## Open questions

None.

## Testing notes

- `AssetIT`: the mandatory set for every endpoint — `401`, `404` for an unknown id, `400` naming the
  field, `VIEWER` `403` on every write, CSRF `403`, bearer and cookie alike.
- Net worth counts a card once, a secured pair once each, and leaves other currencies out.
- `MetalPriceServiceTest` / `GoldApiPriceSourceTest` against a stub HTTP server: off means no
  request; one request per symbol carrying only the symbol; oversized, non-JSON, negative, absurd,
  string-typed and wrong-symbol answers are refused and the last price kept; redirects not
  followed. Nothing reaches the internet.
- `MetalPricePropertiesTest`: `http://`, user info, query and a missing host refused at start-up.
- Migration against the demo data: an existing install has live prices off and no assets.

## Redesign (A), 0.9.0

Issue #180, ADR-0085. Phase 6 of `../plans/redesign-a.md` (0.9.x), the second tab of the **Accounts**
place, labelled *Things you own*. Mockups: `../plans/redesign-a/assets-*.png`. Tokens from
`design/tokens/warm.css`. **No rule above changes**, and two parts of the mockup are corrected to
match ADR-0072 and ADR-0073 (below).

**Header.** `h1` *"Things you own"*, *"Worth $26,783.41 today. It counts toward your net worth."*
(`assets` from `GET /api/net-worth`), **Add something**.

**Groups**, from `GET /api/assets?status=` by `kind`, each a card titled by the group:
*Home and vehicles*, *Precious metals*, *Investments*, *Everything else*. Desktop: two columns of
asset cards inside each group; phone: one.

**An asset card**: the kind's icon (`house`, `car`, `coins`, `chart`, `gem`), `name` (`h3`), one meta
line (*"Vehicle · tied to the Car loan"* from `debtName`; *"79.88 g of gold"* from `quantity`, `unit`,
`metal`), a source line, the `value`, and its actions.

- **Source line**, always in words: *"Your value · Aug 15"* (typed; `valueAsOf`), *"Estimate ·
  Aug 15"* with the **Estimate** chip (a vehicle's curve, a house index), *"Live price · 9:00 AM"*
  (`price.takenAt`), *"From your bank · Aug 20"* (a bank-valued investment).
- **A home or vehicle with a debt**: two more lines, *"Car loan still owed −$10,650.00"*
  (`debtBalance`) and *"Yours outright $5,850.00"* (`equity`), or `equityReason`'s words.
- **Actions**: **Update the value**; a vehicle, **Estimate the value**; a home, **Follow house
  prices**; anything, **I sold it**. None for a `VIEWER`.
- The mockup's metal line *"Up $164.20 this month"* needs a change figure no field carries for
  metals (an API gap); until then it is not shown.

**Corrections to the mockup.**

- **A home** follows the public house price index for a chosen state or metro area (ADR-0072). The
  card *Add your home* asks for a value and offers **Follow house prices for your area**, with the
  disclosure *"Downloads a public price index. Sends nothing about your home."* The mockup's *Estimate
  with RentCast* and *"Sends only: your home's address"* are cut: a property-value service is an
  out-of-scope follow-up (ADR-0072, Alternatives).
- **A vehicle** is estimated on the server from a published curve; nothing is sent (ADR-0073). The
  sheet *"Estimate the Subaru's value"* asks for what the curve needs (price paid, date bought, bought
  new). **Fill in from the VIN** appears only when the Admin switch is on, with *"Sends only the VIN,
  to the US government's free decoder."* The mockup's *"Sends the VIN, mileage and ZIP"* is wrong
  and cut; mileage and ZIP are not asked for.

**States, phone, tests.** Empty: `mascot-calm.svg`, *"Nothing here yet"*, *"A home, a car, gold or
anything you'd sell."*, **Add something**. Loading and error per group. `assets_screen.dart` matches. Tests: every source line has words; Estimate chips; the two disclosures' exact words;
`VIEWER`. User guide: *track-what-you-own*, *estimate-your-cars-value*,
*follow-house-prices-for-your-home*, *see-your-metals-over-time*.

**0.9.1** replaced *Home and vehicles* with one group per kind, moved the charts above the list, and
added the type chips and folds (see *UI* above).

**As built** (see *UI* above). Not built yet: the *Add your home* card (the create call cannot
start following the index in one step, so a home is added with **Add something** and then
**Follow house prices**); the metal change line (no field). Errors are per page, not per group.
