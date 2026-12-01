# Feature: Assets and net worth

- **Status:** Shipped — API, web, phone and user guide (#36)
- **Owner:** Repository owner
- **Last updated:** 2026-11-30
- **Related:** ADR-0050 (live metal prices, the core's first outbound call), ADR-0016 (nothing in
  the core needs a service we operate), ADR-0006 (money), ADR-0017 (households), ADR-0022 (no
  cross-currency sums), `debt-plan.md` (debt types), `accounts.md`, `money-flow.md` (cards in the
  debt plan), `admin-console.md`, `dashboard.md`

## Purpose

A household owns things that are not cash: a home, a car, gold and silver. This lets it record
them, see what each is worth, see the **equity** in a home or car against the loan that secures
it, and see **net worth**: what it owns minus what it owes, with each thing counted once. Metal
holdings can follow the spot price, if the instance's administrator turns live prices on; nothing
else in the app depends on that.

## User stories

- As a member, I want to record my home and car at a value I type, with the date I last checked
  it, so my net worth includes them.
- As a member, I want to link my home to its mortgage, so the debt's page tells me my equity.
- As a member, I want to record my gold and silver by weight and purity, so I can see what it is
  worth at today's spot price without typing one.
- As the administrator, I want live prices off until I choose, and to be told exactly what my
  server would send, and to whom, before I turn them on.
- As a `VIEWER`, I want to see every asset, the equity and net worth, and change nothing.

## Rules and behavior

### An asset

- **Kind:** `PROPERTY` (home or property), `VEHICLE`, `PRECIOUS_METAL`, `OTHER`. Fixed at creation.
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
  a **quantity** (> 0, up to 6 decimals), a **unit** (`TROY_OUNCE` or `GRAM`), and a **purity**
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

## Data model

Migrations (all additive):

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
: `id`, `household_id`, `asset_id`, `value` `NUMERIC(19,4)` ≥ 0, `value_as_of` `date`,
`created_at`. Unique `(asset_id, value_as_of)`: a second value for the same day replaces the first.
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
| `GET` | `/api/assets/{id}/values` | The manual value history, newest first, paginated | any member |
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

### Web

- **`/assets`** in the main nav after Goals. A list grouped by kind; Precious metals
  has one subheading per metal held, each with that metal's total in the household's currency.
  Each row: name, value (or *"No value yet"*), *"Updated November 2026"* for a manual value or *"Spot $2,341.10/oz, 3 hours
  ago"*, the metal's quantity and purity, and for a secured asset *"Equity $142,000.00 · owes
  $268,000.00 on Mortgage"*. **Add an asset** and per-row **Edit** / **Delete** for writers. The add/edit dialog
  shows the metal fields for a metal and the debt picker for any kind.
- **`/net-worth`**, linked from Assets and Home: the headline, the three parts, assets by kind,
  *Not in this total*, and the assets trend as a line chart with a table beneath it.
- **Debt detail** gains one line when an asset secures the debt: *"Home equity $142,000.00 · value
  $410,000.00, owed $268,000.00, updated Nov 2026"*.
- **Admin → This instance** gains the **Live metal prices** switch with the sentence above.
- **Home** gains a small **Net worth** card, last, shown only once the household has an asset.

### Phone

More → **Assets** (the list, grouped the same way, and the add/edit/delete sheets) and **Net
worth** (headline, parts, by kind, not in total, the trend as a table of months). Debt detail shows the equity line. Home gains the
same card under the same rule. Admin gains the switch.

Both viewports, light and dark, design tokens only.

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
- **Looking up a home or car value.** Only ever typed in.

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
