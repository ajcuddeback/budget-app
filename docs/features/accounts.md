# Feature: Accounts

- **Status:** Shipped — API, web UI (validated in both viewports and in dark mode), and the
  user guide: [Add an account](../../userguide/features/add-an-account.md) and
  [Archive or delete an account](../../userguide/features/archive-or-delete-an-account.md),
  captured by `tools/ui/specs/docs/accounts.spec.ts`. Mobile app: built in slice 15, phase 2 (`mobile-app.md`, "Phase 2 — Accounts, categories, envelopes").
- **Owner:** Repository owner
- **Last updated:** 2026-12-29
- **Related:** [ADR-0006](../adr/0006-money-representation.md) (money),
  [ADR-0017](../adr/0017-households-own-financial-data.md) (ownership),
  [ADR-0022](../adr/0022-multi-currency-display.md) (currency),
  [ADR-0028](../adr/0028-account-last-four-digits.md) (the last-four field),
  [authentication-and-households](authentication-and-households.md)

## Purpose

An account is a place money sits — a current account, a savings pot, a credit card, cash in a
tin, an investment. Nightjar Budget needs them before it needs anything else, because every
transaction happens _in_ one and every total is a sum _across_ them.

For the person using it the job is small and boring, which is correct: tell the app where your
money lives, once, and then mostly never think about it again. The screen earns its place by
staying out of the way.

## User stories

- As an **owner or member**, I want to add the accounts I actually have, so that transactions
  can be recorded against the right one.
- As an **owner or member**, I want to set what an account held when I started tracking, so my
  balances are right from day one rather than off by a constant forever.
- As an **owner or member**, I want to hide an account I have closed without losing its history,
  so that old transactions still make sense.
- As a **viewer**, I want to see the household's accounts and balances without being able to
  change them.
- As someone with **two currencies**, I want each account in its own currency, so that nothing
  is silently converted behind my back.

## Prerequisites

Slice 2 (authentication and households). Every account belongs to the single household on the
instance (ADR-0026), and the member's role decides whether they may write.

## Rules and behaviour

### Identity and naming

- An account has a **name**, required, 1–80 characters after trimming. Names are _not_ unique:
  two accounts may both be called "Savings", because real households have exactly that.
- An account has an optional **last four digits** (`lastFour`): either absent, or **exactly four
  ASCII digits**. Anything else is rejected at the edge. It is display sugar for telling two
  similar accounts apart — see [ADR-0028](../adr/0028-account-last-four-digits.md) for why a
  partial account number is stored at all and what that costs.
- Display form is `name` then, when `lastFour` is present, `name •1234`. **The server does not
  assemble that string**; it returns the two fields and the client composes them, because a
  pre-joined label cannot be re-ordered for a right-to-left locale (ADR-0023).

### Type and currency

- **Type** is one of `CHECKING`, `SAVINGS`, `CREDIT_CARD`, `CASH`, `INVESTMENT`. Required, and a
  closed set — an unknown value is a `400`, never silently coerced.
- **Currency** is a required ISO-4217 alphabetic code, validated against the codes the server
  knows. It defaults, in the UI only, to the household's base currency.
- **Currency is immutable once the account has any transaction.** Changing it would silently
  reinterpret every amount already stored — the figures do not move, so £100 becomes €100 and
  nothing in the UI admits it happened. Attempting it is a `409`, not a silent no-op. Before the
  first transaction it may be changed freely.
- Type is always mutable. Nothing about stored money depends on it.

### Opening balance

- **`openingBalance`** is what the account held at the moment the household started tracking it.
  Required, `NUMERIC(19,4)`, **signed**, and in the account's own currency.
- Negative is normal and must not be warned about: a credit card you owe £400 on opens at
  `-400.00`. The API takes and sends the signed figure; nothing guesses a sign from the type.
- **The screens never need a minus key (#147, 0.7.0).** See *Entering a balance* below.
- It is mutable. Correcting a mistyped opening balance is routine bookkeeping, not a rewrite of
  history: it changes the derived balance and nothing else.

### Entering a balance (#147, 0.7.0)

Keyboards do not reliably offer a minus: the iPhone number pad has none, Samsung's hides it in a
combined `.-` key, and a phone browser's `inputmode="decimal"` is the same. So every field that
takes a signed balance (the opening balance, *Correct balance*'s figure from the bank, and a new
account's opening balance on the bank's *Link accounts*) asks for the **figure, unsigned**, with a
two-way choice beside it, on web and phone alike:

| Account type | Field label | Choice | Stored |
| --- | --- | --- | --- |
| `CREDIT_CARD` | *Owed when you started* / *Owed at the bank* | **I owe this** (default) / Card owes me | owed 523.10 → `-523.10`; in credit 12.50 → `12.50` |
| anything else | *Opening balance* / *Balance at the bank* | **Money in it** (default) / Below zero (overdrawn) | overdrawn 80 → `-80` |

- A card is asked what is **owed, as the bank shows it**, because that is the figure on the
  statement and in the bank's app. *Card owes me* is for the rare overpaid card.
- The choices are plain words, not accounting idioms: 0.8.0 replaced *In the black* / *Overdrawn*
  and *Owed* / *In credit*, which the owner misread ("in the blank"). *Card owes me (in credit)*
  was cut to *Card owes me*: in the phone's bank-link card it broke as "(in / credit)". The
  phone's segments are padded and centred so a label that wraps at large text stays clear of the
  border.
- The conversion is the client's alone (`signed-balance.ts` on the web, `signed_balance.dart` on
  the phone). The API is unchanged: it still takes the signed string, so a phone a release behind,
  the bank-balance prompt and any script keep working.
- A minus typed at the front, where a keyboard has one, moves to the choice and leaves the box. It
  is read as the app's own signed value, whatever the label says: it always picks the below-zero
  side, **Below zero (overdrawn)** on an account and **I owe this** on a card (the app shows a card owing 400 as
  `-400`). A plus picks the other side. The choice shows which, in words, before anything is saved.
- Until somebody picks a side, or the form opens on a figure that has one, the side follows the
  type: typing 400 and then choosing *Credit card* records 400 owed. Zero never carries a sign.
- Each choice is a radio group (web) or segmented button (phone) with its own accessible name
  (*Money in it or below zero*, *Who owes whom*), so it is not read as the amount's label.
- In *Correct balance* on a card, the preview reads as owed too: *Nightjar Budget has £500.00 owed*,
  *Correction: £23.10 more owed*. The figures are still the server's; only the sign is put in words.

### Balance

- **Balance is derived, never stored** (`../domain/model.md`): `openingBalance` plus the sum of
  the account's transactions.
- **Until slice 5 there are no transactions, so balance equals `openingBalance`.** The API
  returns a `balance` field from day one, computed by the same code path that will later add the
  transaction sum. A client must never compute a balance itself, and must never assume the two
  fields are equal — that assumption would break silently the moment transactions land.
- Balances are **never summed across currencies** (ADR-0022). A household total is out of scope
  here; the accounts screen groups by currency and subtotals within each group.

### Archiving and deletion

- **Archiving is the normal way to retire an account.** An archived account keeps its history,
  disappears from pickers and from the default list, and cannot receive new transactions. It can
  be un-archived.
- **Deletion is permitted only while the account has no transactions.** With transactions it is a
  `409` naming archiving as the alternative — deleting would orphan or silently destroy
  financial history, and a budgeting app that loses your records is not one anybody keeps using.
- Deleting an empty account is a hard delete. There is nothing to preserve and a graveyard of
  tombstoned empties is worse than the row being gone.

### Listing

- Default list is **unarchived only**, ordered by name, case-insensitive, with a stable tiebreak
  on id so paging cannot repeat or skip a row.
- `?includeArchived=true` returns both, with `archived` on each row so the client can group them.
- The list is paginated like every other collection in this API (`../guides/api-style.md`).

## Data model

Adds one table. See `../domain/model.md` for where `Account` sits in the domain.

Migration: `V9__accounts.sql`

| Column                      | Type            | Notes                                                                                                                                           |
| --------------------------- | --------------- | ----------------------------------------------------------------------------------------------------------------------------------------------- |
| `id`                        | `uuid`          | primary key                                                                                                                                     |
| `household_id`              | `uuid`          | FK → `households`, `NOT NULL`, indexed. The ownership root (ADR-0017)                                                                           |
| `name`                      | `text`          | `NOT NULL`, `CHECK (length(btrim(name)) BETWEEN 1 AND 80 AND length(name) <= 80)`                                                               |
| `last_four`                 | `text`          | nullable, `CHECK (last_four ~ '^[0-9]{4}$')`                                                                                                    |
| `type`                      | `text`          | `NOT NULL`, `CHECK (type IN (...))` — a check constraint, not a Postgres enum, so adding a type later is a migration rather than a type rewrite |
| `currency`                  | `text`          | `NOT NULL`, `CHECK (currency ~ '^[A-Z]{3}$')`                                                                                                   |
| `opening_balance`           | `NUMERIC(19,4)` | `NOT NULL`. Signed (ADR-0006)                                                                                                                   |
| `archived`                  | `boolean`       | `NOT NULL DEFAULT false`                                                                                                                        |
| `created_at` / `updated_at` | `timestamptz`   | `NOT NULL DEFAULT now()`                                                                                                                        |
| `version`                   | `bigint`        | `NOT NULL DEFAULT 0` — optimistic locking                                                                                                       |

Index on `(household_id, archived, lower(name), id)` to serve the default listing without a sort.
The trailing `id` is the listing's own tiebreak: without it in the index PostgreSQL answers the
filter from the index and still adds a `Sort` node for `ORDER BY lower(name), id`.

The `name` check bounds the **raw** value as well as the trimmed one. `length(btrim(name)) <= 80`
on its own is satisfied by any amount of surrounding whitespace, and `text` in PostgreSQL has no
ceiling of its own — the same gap V8 section 4 closed on every other user-supplied text column.
The application stores the trimmed value, so the two halves agree on every row it writes.

**The database enforces the shape, not just the application.** Bean Validation produces the good
error message; the `CHECK` constraints are what remain true when a future import path, CLI or
migration writes rows without going through the API.

## API

All routes are authenticated. The household is resolved from the authenticated member's
membership and is **never** read from the request (ADR-0017 — non-negotiable #2).

| Method   | Path                           | Purpose                                               | Auth                |
| -------- | ------------------------------ | ----------------------------------------------------- | ------------------- |
| `GET`    | `/api/accounts`                | List, paginated. `?includeArchived=true`              | any member          |
| `POST`   | `/api/accounts`                | Create                                                | `OWNER` or `MEMBER` |
| `GET`    | `/api/accounts/{id}`           | One account                                           | any member          |
| `PATCH`  | `/api/accounts/{id}`           | Update name, lastFour, type, openingBalance, currency | `OWNER` or `MEMBER` |
| `POST`   | `/api/accounts/{id}/archive`   | Archive                                               | `OWNER` or `MEMBER` |
| `POST`   | `/api/accounts/{id}/unarchive` | Un-archive                                            | `OWNER` or `MEMBER` |
| `DELETE` | `/api/accounts/{id}`           | Delete, only while empty                              | `OWNER` or `MEMBER` |

Every account response carries **`empty`**: whether the account has no transactions at all. It is
deliberately **not** "the balance is zero" — an account with a +50 and a -50 nets to nothing and
still has history — which is why it is its own field rather than something a client derives from
the amounts, and why the two fields that look like they would answer it (`balance`,
`openingBalance`) are the two this doc forbids comparing. Deriving emptiness from the amounts would
delete an account with records in it.

It exists because the UI needs it _before_ the user acts: Delete is offered only where it is
allowed, and the currency select is shown locked with the reason, rather than both being discovered
by being refused. Today every account reports `true`, because there are no transactions yet — a
fact about the data, not the code, exactly as with `balance`.

Archive and un-archive are **explicit sub-resources rather than a field on `PATCH`**, because
retiring an account is a different act from correcting its name and reads differently in an audit
log.

Amounts cross the wire as **strings** (`"1234.56"`), never JSON numbers — a double cannot hold
every `NUMERIC(19,4)` and the one that gets rounded will be somebody's money (ADR-0006). A JSON
number where an amount belongs is **refused**, not converted: by the time it arrives its digits are
already whatever the sender's double rounded to. `MoneyJsonModule` writes every `BigDecimal` as a
string and refuses to read one from a number; `CoreConfig` additionally refuses coercion of any JSON
number into any textual field, which is what closes the same hole for the `String`-typed amounts on
the request DTOs (see `../memory/gotchas.md`).

### Bodies

`AccountResponse`, on every route that returns an account:

```json
{
  "id": "…",
  "name": "Northbank",
  "lastFour": "4412",
  "type": "CREDIT_CARD",
  "currency": "GBP",
  "openingBalance": "-400.0000",
  "balance": "-425.5000",
  "archived": false,
  "createdAt": "…",
  "updatedAt": "…",
  "version": 3
}
```

`balance` is computed by the service as `openingBalance` plus the account's transaction total, and
is **not** the same field as `openingBalance`. They are equal only because there are no
transactions yet.

**`lastActivityOn`** (0.9.x, redesign API gap 3) is the date of the account's newest transaction
dated today or earlier (the instance's time zone), a balance correction included, or `null` while it
has none. A post-dated row is left out until its day, so it never reads as activity that has not
happened. One grouped read for the whole list, filtered by household like the totals
(`TransactionRepository.lastActivityByAccount`). Additive: a client a release behind ignores it. It
is the date on the Accounts tab's *"By hand · Aug 9"*. Tested in `AccountLastActivityIT`, and with a
second household's later row in `AccountCrossHouseholdIT`.

`POST` takes `name`, `lastFour` (optional), `type`, `currency`, `openingBalance`. No `householdId`
and no user: both come from the authenticated caller's verified membership, and a field for either
would be a field an attacker could set.

`PATCH` is a **partial** update and takes the same five fields plus a required `version`:

- **An absent field is unchanged.** A client may patch one field and nothing else.
- **`version` is required**, because optimistic locking only works if the caller says which version
  it read. Without it the second of two concurrent editors silently overwrites the first instead of
  getting `409 stale-version`. The version in every response is the version in the row — a write
  flushes before it answers, or it would hand back the version the caller already had.
- **`"lastFour": null` clears the digits; omitting `lastFour` leaves them alone.** The two have to
  be distinguishable or a client that patches only the name silently erases the digits that tell two
  cards at one bank apart. JSON cannot carry that distinction in a record component — an absent
  property and an explicit `null` both arrive as `null`, and as `Optional.empty()` with Jackson's
  `Optional` support — so `UpdateAccountRequest` is the one request body in the codebase that is a
  mutable class rather than a record: a setter is called only for a property that is present.
- **Changing the currency to the one the account already has is not a change** and is never refused,
  so a client may patch the whole form back without being told the account is immutable.

Error codes follow `../guides/api-style.md`:

| Code                         | Status | When                                                               |
| ---------------------------- | ------ | ------------------------------------------------------------------ |
| `validation-failed`          | 400    | Bad name, `lastFour`, type, currency or amount                     |
| `malformed-request`          | 400    | Unparseable body, unknown property, or a JSON number for an amount |
| `read-only-role`             | 403    | A `VIEWER` attempting any write                                    |
| `not-a-member`               | 403    | Authenticated, but not a member of the household                   |
| `csrf-token-required`        | 403    | Session transport, missing or wrong CSRF token                     |
| `not-found`                  | 404    | Unknown id, or one belonging to another household                  |
| `account-currency-immutable` | 409    | Currency change on an account with transactions                    |
| `account-not-empty`          | 409    | Delete on an account with transactions                             |
| `stale-version`              | 409    | Optimistic-lock conflict                                           |

Two corrections to an earlier draft of this table, both deliberate:

- The `403` is `read-only-role`, not a generic `forbidden`. The codes already in `ErrorCode` are
  finer-grained than `forbidden`, a code is part of the API contract, and the client renders the
  sentence from it (ADR-0023) — "this role may not write" and "you are not a member of this
  household" are different sentences.
- `malformed-request` is reachable and was missing. A body Jackson cannot bind cannot be answered
  with a field-level `validation-failed`, because there is no bound object to validate.

The **role is checked before the account is looked up**, so a `VIEWER` sending an id that does not
exist gets `403` rather than `404`. That ordering is deliberate: the alternative lets a `VIEWER`
distinguish ids that exist from ids that do not by the code they get back.

## UI

Route `/accounts`, reachable from the main navigation.

**The designs do not contain an accounts screen.** The canvas shows accounts only as a filter row
("All accounts", "Northbank •4412") and as labels on transaction rows in the _Money_ screen. This
screen is therefore built from the design system's existing patterns — the household settings and
members screens are the closest analogues and should be matched, not improvised against. When the
canvas gains real accounts artboards, this section is what gets reconciled.

- **List.** *Replaced by the redesign's three groups from 0.9.x; see* Redesign (A), *What was
  built.* Grouped by currency when more than one is present, subtotalled per group, never
  totalled across. Within a currency, grouped under a heading per type held, in the order
  Current accounts, Savings, Credit cards, Cash, Investments (a type the client does not know
  comes last), each group in name order. A type heading shows that type's total — owed for
  cards, as the rows show it — only when the type holds more than one account and the currency
  holds more than one type; otherwise the total would repeat a row or the currency's subtotal.
  Each row: name, `•1234` when set, type, balance. Archived accounts are behind a toggle,
  visually muted and not grouped by type. Web and phone group the same way; the phone has no
  per-currency subtotal.
- **Empty state.** First-run is the common case, not an error: a short line explaining what an
  account is for and a single primary action. No illustration of a sad wallet.
- **Add / edit** in a modal dialog, matching the invitation dialog's structure: focus trapped,
  focus restored to the trigger on close, `Escape` closes, the heading labelled by
  `aria-labelledby`.
- **Archive** asks for confirmation and says what it does ("keeps its history, hides it from
  lists"). **Delete** appears only when the account is empty, and its confirmation says the word
  "permanently".
- Currency is a `<select>`; when it is locked, the control is disabled with the reason beside it
  rather than vanishing, so the user learns why rather than wondering where it went.
- Both viewports, light and dark, from tokens only. Every string from `en.json`; every amount and
  date through the i18n formatters (ADR-0023).

### What was built, and the four places it reads the above differently

`frontend/src/app/features/accounts/` — `pages/accounts.page.ts` is the only smart component;
`components/account-list` and `components/account-dialog` take inputs and emit outputs. The
dialog's structure is the invitation dialog's: a native `<dialog>` opened modally, so focus is
trapped and restored and `Escape` closes it, with the heading as `aria-labelledby`.

1. **Emptiness is a server fact, never inferred from the amounts.** The client reads `empty` off
   the response and `isKnownToHaveHistory` is true only when the server has *said* so. It must
   never be derived from `balance === openingBalance`: those two are deliberately different fields,
   an account whose transactions net to zero has history, and that comparison would start lying at
   exactly the moment it mattered — by deleting an account with records in it.

   This was raised building the screen, when `AccountResponse` carried no such field: Delete was
   offered on every account and the currency lock was unreachable code. The field was added in
   response. The client needed no change, because it already read an optional `empty`.

2. **With one currency there is no currency subtotal**, not even a single-group one. A lone subtotal _is_ a
   household total, and whether this screen shows one is still an Open Question below; rendering
   one here would answer it by accident. Grouping headings and subtotals appear from the second
   currency onwards.
3. **Archived accounts are a separate section with no subtotal**, rather than extra rows inside
   the currency groups. Otherwise revealing them would change a subtotal, which would read as a
   closed account's money coming back. Each archived row still shows its own balance, because
   archiving hides an account rather than zeroing it.
4. **A `409 stale-version` stops and asks.** The page re-reads the account, shows the list the new
   truth, and names each field that changed with its new value. The submit button is disabled
   while the conflict stands, and the two ways out are explicit: "use theirs" reloads the form from
   the server's copy, "keep mine and save" re-sends the same edit against the version the person
   has just been shown. There is no path that adopts a new version silently.

The subtotals and type totals are computed in the client, which is the one piece of money
arithmetic it does. `core/money.ts` adds decimal strings as `bigint` minor units at the server's scale — exact
for every `NUMERIC(19,4)` — and the result is display-only: nothing here is ever sent back as
truth. `I18nService.formatMoney` hands the API's string straight to `Intl.NumberFormat`, whose
string overload formats the digits without a `number` existing; **no amount is parsed anywhere in
the client** (ADR-0006).

Pagination: the screen asks for one page of 200 with `includeArchived=true` and says plainly how
many rows the server is holding back if there are more. A household with 200 accounts is not a
case worth building paging controls for before anyone has one.

## Security considerations

Touches `../architecture/security-model.md` on data ownership and role enforcement. It does
**not** touch authentication, sessions, CSRF or tokens — slice 2 owns those and nothing here
changes them.

- **Who may see this.** Any authenticated member of the household, and nobody else. The operator
  can read the database directly, which ADR-0026 already states plainly and the join screen
  discloses before anyone accepts an invitation.
- **Ownership check, and where.** Every query filters by the `household_id` resolved from the
  authenticated member's own membership. An id from the path is **only ever** a lookup key, never
  evidence of ownership. Another household's account id returns `404`, not `403` — a `403` would
  confirm the row exists.
- **Role enforcement is server-side.** A `VIEWER` gets `403` on every write. The UI also hides
  the buttons, which is a courtesy and not a control.
- **Untrusted input.** `name`, `lastFour`, `type`, `currency`, `openingBalance` are all attacker
  controlled. Bean Validation on the request DTO at the edge; `CHECK` constraints in the database
  as the thing that stays true when something bypasses the edge. `openingBalance` arrives as a
  string and is parsed to `BigDecimal` — a malformed amount is a `400`, never a silent `0`.
- **`lastFour` is a partial financial identifier and is treated as one.** It is never written to
  a log, never placed in an error message or a problem-detail `detail` field, and never used in a
  URL or query string where a proxy or access log would capture it — including the `Location`
  header on `POST`, which carries the id alone. See ADR-0028.
- **Two framework loggers had to be pinned to make that true**, and this is part of the feature
  rather than an aside. `AccountDisclosureIT` runs the whole journey with the root logger at
  `DEBUG` and found `lastFour`, the account name and the opening balance in two places nothing in
  our own code could reach: `org.hibernate.orm.core`, which prints every column of every flushed
  entity through Hibernate's `EntityPrinter` (and ignores the entity's own redacted `toString`),
  and `ExceptionHandlerExceptionResolver`, which logs a Bean Validation failure's `rejected
value [98765]`. Both are pinned to `INFO` in `application.yml`. A root logger set to `TRACE`
  still binds JDBC parameters into the log; that is a deliberate act rather than a default.
- **Every request body's `toString` is redacted.** Spring MVC logs the deserialized body at
  `DEBUG`, and a record's generated `toString` prints every component — which here means the
  digits, the name and the amount. Same shape as the bug slice 2's credential-disclosure test
  caught.
- **Nothing here is logged with a value attached.** Audit lines name the account by id and the
  actor by user id. An account's name can contain anything the user typed and belongs in the
  database, not in the log stream.

## Edge cases

- **No accounts yet.** The empty state, not a zero-row table.
- **Two accounts, same name.** Allowed, and the reason `lastFour` exists. Nothing may assume
  name uniqueness — not a lookup, not a test fixture, not an import.
- **Opening balance of exactly zero.** Valid and common for a new account. Must not be treated as
  "unset" anywhere.
- **Negative opening balance.** Normal for a credit card. No warning, no sign coercion.
- **Currency change before any transaction.** Allowed. **After.** `409`.
- **Archiving an account that a picker currently has selected** elsewhere in the UI: the picker
  keeps showing it for the open form so the user is not silently rebound to a different account,
  and refuses to accept a new one.
- **Concurrent edits.** Optimistic locking on `version`; the loser gets `409 stale-version` and
  the UI re-reads and says what changed rather than overwriting.
- **Deleting an account with transactions.** `409 account-not-empty`. Only reachable before slice
  5 lands, but the rule exists now so the behaviour is not invented later under pressure.
- **An archived account's balance** is still correct and still shown when archived rows are
  revealed. Archiving hides, it does not zero.

## Out of scope

- **Reconciliation and statement matching.** Needs transactions (slice 5). It has no roadmap slice
  yet: see `reporting.md`, decision 12.
- **Transfers between accounts.** Slice 8. A transfer is a linked pair of transactions
  (`../domain/model.md`), so it cannot exist before transactions do.
- **A cached or materialised balance.** Derived only. If a real performance problem appears, that
  is a projection with a rebuild path and it needs an ADR — `../domain/model.md` already says so.
- **Cross-currency household totals.** ADR-0022's read-time conversion, rates, and the
  "rate missing" state are a piece of work in their own right. Here: subtotal per currency, never
  a combined figure.
- **Bank connections and automatic balances.** Slice 16, gated on the admin console's first-run
  acknowledgement (ADR-0020).
- **Account-level permissions.** Roles are household-wide. Per-account visibility is a different
  product, and ADR-0026 already says the operator sees everything regardless.
- **Institution names, logos, colours, icons.** A name and four digits identify an account well
  enough; fetching a logo means talking to somebody else's server (non-negotiable #9).

## Open questions

- **Should the accounts screen show a household total when every account shares one currency?**
  It is unambiguous in that case and genuinely useful. Deferred until the Money screen lands,
  because that is where a total would actually be read, and inventing one here first risks two
  different totals computed two different ways.
- **Does `INVESTMENT` need a separate "current value" distinct from a transaction sum?** A
  holding changes value without a transaction. Treated as an ordinary account for now; revisit
  when somebody actually tracks investments in it rather than guessing at the shape.

## Testing notes

Beyond the mandatory list in `../guides/testing-style.md` (401 unauthenticated, 404 for another
household, 400 on bad input, 403 for a `VIEWER` write, identical under session and bearer):

- **Balance is computed, not echoed.** Assert through the API that `balance` equals
  `openingBalance` _by computation_ — a test that passes because both fields happen to be read
  from the same column proves nothing, and will keep passing after transactions make it wrong.
  **Done, in `AccountBalanceIT`**, which replaces the `AccountTransactions` bean with one that
  reports real totals and real history and then asserts `balance == openingBalance + total`
  through HTTP, on the single-account route and on every row of the list. That is also where the
  two transaction-dependent `409`s are proven reachable rather than merely written.
- **Currency immutability** proven with a real transaction present once slice 5 exists; until
  then, prove the check is reached and that the pre-transaction path still allows the change.
  **Done**, both halves, plus the two cases that are easy to get wrong in the other direction:
  patching the account's existing currency back is still allowed once it has transactions, and
  type and opening balance stay mutable.
- **`lastFour` rejects** empty string, three digits, five digits, letters, Unicode digits
  (`١٢٣٤`), a leading `+`, and whitespace padding. Accepts `0000`.
- **`openingBalance` round-trips exactly.** A value like `-1234.5678` comes back identical —
  string in, string out, no float anywhere. A property test over generated amounts is cheap here.
- **The ownership test is the valuable one.** ADR-0026 removed the cross-household case from
  slice 2 by making the instance single-household; here it returns. Seed a second household, and
  assert `404` on every route.
  **Seeding one takes more than an `INSERT`.** `uq_households_singleton` (`V3__households.sql`) is
  a unique index on a constant expression, so it permits exactly one household row whoever is
  inserting — API, migration, CLI or `psql`. The second household has to be created with the index
  dropped and the index restored afterwards, extra household deleted first. `AccountHouseholdScopingIT`
  does exactly that and explains itself at length; copy its shape rather than rediscovering why a
  plain insert fails.
- **`lastFour` never reaches a log.** Assert against captured log output on create, update and
  error paths — the same shape as slice 2's credential-disclosure test, which is what caught a
  password reaching the log. **Done, in `AccountDisclosureIT`**, at `INFO` and again at `DEBUG`,
  covering create, read, list, update, a rejected `lastFour`, a `VIEWER`'s refused write, a `404`,
  a `409 stale-version`, an unparseable body and a `CHECK` violation written straight to the table.
  It found two real leaks; see the Security section.
- **The seam, not a stub.** `AccountTransactions` has two methods because "the total is zero" and
  "there are no transactions" are different facts — a credit of 50 against a debit of 50 is an
  account with history whose currency must not be reinterpreted and whose rows must not be
  deleted. There is a test for exactly that case.

## Implementation notes

- `AccountService` owns the derived balance, both `409`s and all authorization.
  `AccountTransactions` is the slice-5 seam: a batched `totalsByAccount` and an
  `existForAccount`, both taking the `householdId` resolved from the caller's membership.
  `NoTransactionsRecorded` is its truthful implementation for a schema whose only money table is
  `accounts` — slice 5 replaces that bean and **adds a term**; it does not rewrite a call site.
- `AccountRepository.saveAndFlush` was added for one reason: `@Version` is incremented at flush, so
  a response built straight after mutating the entity reports the version the caller already had
  and their next `PATCH` is refused as a conflict that never happened.
- The listing pages **in the query**, not in memory. `PageResponse.of` materialises a list and
  slices it, which is fine for a household's members and is not fine for a financial collection.

## Linked bank accounts

An account linked to a bank ([bank-connections.md](bank-connections.md), rules 31 and 32) carries
an optional `bank` object; an older server sends none and nothing shows. Under the row both
clients show when it last synced. When the two agree that is all (0.8.0): the bank's balance and its
date are said only when the server sends no figure of ours to compare. When the bank and Nightjar Budget
differ, one line says both figures, *"Bank says $1,240.10 · Nightjar Budget
says $1,198.62"* (#166, bank-connections.md rule 32b). Tapping it lists what was entered that the
bank has not matched yet, each opening in Transactions, and says whether they explain the whole
difference. Under that, inside the opened list, it offers **Use the bank's balance**: the *Correct
balance* sheet below, filled in with the bank's figure and date. It is not a button on the row. While the account has unanswered "Same one?" questions it says to
answer those first, and offers no correction. A `VIEWER` sees the figures and the reasons only.
Nothing is corrected on its own.

A linked account cannot be deleted: the server answers `409 account-bank-linked` and the screen
says to unlink it first, with a link to Bank connections.

The phone has its own half in bank-connections.md phase D.

## Correct balance (#133, 0.6.9)

A household that enters everything by hand drifts from the bank. *Correct balance* makes an
account match what the bank says, in one step, and leaves a trail.

**What it does.** The person types the bank's balance and the date it was true (today by
default). On a card they type what the bank says is **owed** (see *Entering a balance*). The
server works out the difference from its own balance at the end of that day and
records **one balance correction**: a ledger row for the difference, dated that day. Deleting the
row undoes it and nothing else (ADR-0045). Editing the opening balance still exists, and is for a
mistyped starting figure; it leaves no trail and has no date.

**A correction is not income or spending.** It has no payee and no category, and never needs one.
It counts in the account's balance and in net worth history, and nowhere else: not in Insights,
not in "Needs a category", not in the check-in, not in What's left, not as a card item, and it
cannot be linked to a bill, paycheck, envelope, goal, debt or transfer.

**Decisions (recorded on #133).**

- The marker is a new column, `transactions.balance_correction boolean NOT NULL DEFAULT false`
  (V65), with a check that such a row has no category, payee, transfer, card charge, card payment
  group, import batch or external id. Not a new status: a status says whether a row settled, and
  an old client may read status as a closed list.
- The row is `CLEARED`. Its amount is the difference, in the account's currency.
- Only its **note** can be edited. A change to its amount, date, payee, category or status is
  `409 balance-correction-fixed`. Delete it and correct again.
- A difference of zero writes nothing: `422 balance-already-matches`.
- A difference too large to store is `422 balance-out-of-range`, never a `500`.
- `asOf` may not be after tomorrow by the instance's clock (the one day of slack goals and assets
  allow for a person east of the server). The clients offer today at the latest.
- Rows dated after `asOf` still count. When there are any, today's balance is the stated balance
  plus those rows, and the screen says so.
- On a card account a negative correction is **not** a card item: it is not a purchase, and Pay a
  card does not offer it.
- A phone a release behind shows the row as an ordinary transaction with no payee. It can delete
  it. Accepted for one release.

**API** (only grows).

| Method | Path | Does | Who |
| ------ | ---- | ---- | --- |
| `POST` | `/api/accounts/{id}/balance-corrections/preview` | Works out the figures. Writes nothing | any member |
| `POST` | `/api/accounts/{id}/balance-corrections` | Records the correction. `@Idempotent` | `OWNER` or `MEMBER` |

Both take `{ "statedBalance": "1234.5600", "asOf": "2026-12-18", "note": "…" }`. `statedBalance`
is a signed decimal string (up to 15 integer digits and 4 decimals; negative and zero are valid);
`asOf` is optional and defaults to today; `note` is optional, up to 500 characters, and ignored by
the preview. The preview is a `POST` so a balance never sits in a URL or an access log.

Both answer `{ "currency", "asOf", "balanceAsOf", "statedBalance", "difference", "balance",
"laterEntries" }`: what Nightjar Budget had at the end of `asOf`, the bank's figure, the correction,
today's balance once it is recorded, and whether rows dated after `asOf` exist. The write adds
`"transaction"` (a `TransactionResponse`, with the new optional `balanceCorrection: true`) and
answers `201` with `Location: /api/transactions/{id}`. The preview answers `200`, with
`difference` of zero when the balance already matches.

Errors: `400 validation-failed` naming the field; `403` for a `VIEWER` on the write; `404` for an
account outside the household; `409 account-archived`; the two `422`s above.

**Locking.** The write locks the account row (`findByIdAndHouseholdIdForUpdate`) and nothing
else, so it sits at the top of the documented lock order. Two corrections to the same figure at
once record one row; the second is `balance-already-matches`.

A plain transaction entered on or before `asOf` between the correction's sum and its commit leaves
the account off by that row; the person sees it in the new balance and can correct again.

**Not a card item.** Pay a card refuses a correction among the ticked items (`400`
`not-a-card-item`) and writes nothing, and the correction still deletes. Migration `V66` makes the
`card_item_payments_enforce` trigger refuse an allocation against a correction too, so no other
path can write one.

**Where the marker matters.** Every query that means real income, spending or an unowned row
excludes a correction: Insights (`ReportRepository`), the ledger's "Needs a category" filter, the
duplicate warning, the check-in's categorise queue and income lines (`CheckInLedgerRepository`),
What's left (`PeriodLedgerRepository`, all three queries), plan-link candidates and
`PlanLinkGate`, the import's "looks already recorded" and pairing candidates
(`ImportLedgerRepository`), and card items (`CardItemPaymentRepository`). Attaching one to an
envelope, a transfer pair, a debt payment or a goal is refused. Balance, day totals and "has
history" include it.

**Screens (web and phone).** *Correct balance* is one of an active account's actions, for an
`OWNER` or `MEMBER`: on the web in the row's one **More actions** menu (Import, Edit, Correct
balance, Archive, then Delete set apart in the accent colour, only where the account is empty); on
the phone in the sheet a row tap opens. An archived row keeps **Bring back** and, if empty, Delete
as buttons. A `VIEWER` sees no menu. The form asks for the bank's balance, the date and an optional note, and
shows what Nightjar Budget has, the correction, and (when later rows exist) what today's balance will
be. Every figure comes from the preview; the client does no arithmetic. In the ledger the row
reads **Balance correction** where a payee would be, with no "Needs a category", and offers only
its note and Delete.

**What is built (server).** `BalanceCorrectionService` (`transaction/service`) and
`BalanceCorrectionController` (`transaction/web`); V65; ADR-0065. Both endpoints reject an
`archived` account (`409 account-archived`), the preview included, so it never promises what the
write refuses. The `asOf` year must be 1900 to 9999 like every transaction date (`400`, field
`asOf`). `statedBalance` is validated at the edge (`^[+-]?\d{1,15}(\.\d{1,4})?$`) and again in the
service; a JSON number is `400`. The response amounts are the usual 4-decimal strings. The
correction does not publish `TransactionsCreated`, so no charge rule claims it. Linking one to an
envelope is `409 balance-correction-fixed` (the shared guard in `RecordedTransactionGuard`, which
the debt-payment, goal, bill and paycheck links also pass through); a transfer pairing is the same
`409`; the plan-link routes answer `422 plan-link-not-applicable` with `reason`
`BALANCE_CORRECTION`, a new value of the plan-candidates `reason` (an additive enum value a client
should tolerate). A negative correction on a card raises what is owed without being an item, so the
card's *owed* can exceed its *unpaid items*.

**Security.** Nothing here is a new power: a member can already add a row or edit an opening
balance. The risk is a correction used to hide a hole, and the answer is that the row is visible,
labelled and logged (`balance correction recorded`, ids only). Amounts and notes never reach a
log; request and response records redact `toString`.

## Redesign (A), 0.9.0

Issue #180, ADR-0085. Phase 5 of `../plans/redesign-a.md` (0.9.x). Mockups:
`../plans/redesign-a/accounts-*.png`. Tokens from `design/tokens/warm.css`. Accounts becomes the
first tab of the **Accounts** place (*Accounts · Things you own · Net worth*, phase 1). **No rule
above changes**: balances are never summed across currencies, archived accounts stay out of the list
until asked for, and the balance gap reads the existing endpoint.

### Layout

- **Desktop:** header and tabs; then two columns, about 2 : 1. Left: three group cards, **Linked to
  your bank**, **Kept by hand**, **What you owe**, then *Show 1 archived account*. Right: the
  **currency card** and one nightjar note.
- **Phone:** one column: the currency card first, then the three groups. The nightjar note is left out.

Header: `h1` *"Accounts"*, *"Where your money sits, and how each one stays up to date."*, **Add an
account** (primary; not for a `VIEWER`).

### Linked to your bank

Accounts from `GET /api/accounts` that carry `bank`. Card header: the `link` icon on `--bank-soft`,
*"Linked to your bank"* (`h2`), *"Updated about every 6 hours. Last check today at 6:00 AM."*
(rule 13 of `bank-connections.md`; the newest `bank.lastSyncedAt`), and **Check now** (`POST
/api/bank-connections/{id}/sync` for each connection; held with its reason as on Banks).

A row: the type's icon (`bank` checking, `piggy` savings, `card` card, `wallet` cash, `chart`
investment), the name and `•lastFour`, *"Current account · SimpleFIN"* (the type's label and the
link's `bankName` from `GET /api/bank-connections`), the `balance` at the right and under it the
chip **6:00 AM** (`--bank-soft`, link icon, `bank.lastSyncedAt`). Then one line about the gap:

- `bank.difference` zero: *"Matches your bank"* with a check (`--positive`).
- otherwise a `--surface-sunk` box (the existing balance-note component, a disclosure): *"Your bank
  says $2,510.15, which is $30.00 more."* (`bank.balance`, `bank.difference`). Opened, it reads `GET
  /api/accounts/{id}/bank-gap` as today and lists its groups, one fact a line: *"2 charges you have
  aren't at the bank yet."* (`notAtBank.count`), each entry *"Lantern Cafe · Aug 19 · −$18.50"*, and
  *"That's the whole difference."* only when `unexplained` is empty. **Use the bank's balance** stays.

Under the rows, *"Next check around 12:00 PM."* once connections send `nextSyncAt` (API gap).

### Kept by hand

Accounts with no `bank`, except those a debt row below already stands for. Header: `pencil` on
`--by-hand-soft`, *"Kept by hand"*, *"These don't link to a bank. Add spending as you go, or import a
statement."* A row: icon, name and `•lastFour`, one meta fact — a card: *"Credit card · you owe
$318.44"* (`−balance`); another currency: *"Savings · in euros, kept apart from dollar totals"*; else
the type's label — the `balance` (a foreign one with its code), and the chip **By hand** with
*"Aug 9"* once accounts send `lastActivityOn` (API gap). Actions as small outlined pills: **Pay this
card** (cards, the existing Pay a card), **Import a statement** (checking and cards), **Update the
balance** (*Correct balance*; savings and cash). A `VIEWER` sees no actions.

### What you owe

`GET /api/debts`, open debts whose balance does not follow one of these accounts (a card debt that
tracks its account is shown once, with the account). Header: `trend-down`, *"What you owe"*,
*"Loans and cards you owe on, from your lender's statement."*, and **Debt plan** (link). A row: the
debt's type icon, `name`, *"Ally · 6.4% · $342.00 a month"* (`servicer`, `apr`, `payment` or
*"$185.00 minimum"* from `minimumPayment`), the `balance`, and a source chip: **Bank** when a
`GET /api/bank-connections` loan link names this debt (ADR-0078), else **By hand · Aug 20**
(`balanceAsOf`). An `ESTIMATED` balance adds the chip **Estimate** (`--warning-soft`), never dropped
(the safety-disclosure rule). Tap opens the debt's page.

### The currency card

*"In dollars"* (`h2`, the household's base currency name) and `accounts` from `GET /api/net-worth`
as the figure (`--font-display`, `--text-title`), then *"Across 3 accounts."* (the open base-currency
accounts counted) and, when any account is in another currency, *"Berlin Savings is in euros, so
it's kept apart."* (one name, or *"2 accounts in other currencies are kept apart."*). Then *"Net
worth, with what you own and owe"* and `netWorth`, opening Net worth. Hidden on error or an older
server. One currency card per currency would be a client sum, so other currencies are only named.

**The nightjar note** (desktop only): *"Linked or by hand?"*, *"Linked accounts fill in for you."* and
*"By hand works for anything, like a mortgage your bank can't share."*

### Sparklines (recommendation 5, owner can veto)

A 56 × 20 px line of the last 90 days' closing balance at the right of each linked and kept-by-hand
row, before the figure: `--chart-1` stroke, no fill, no axis, `aria-hidden`. It needs
`GET /api/accounts/balance-history?range=3m` (an API gap). Until then nothing is drawn.

### States

**Empty:** *"No accounts yet"*, *"Add one by hand, or link your bank to fill it in."*, **Add an account**
and **Link a bank** (where in use). **Loading:** three group shapes. **Error:** per card.
**VIEWER:** reads everything; no Add, Check now, or row actions.

### Phone and tests

`accounts_screen.dart` takes the same groups and copy. Tests: grouping (bank, by hand, owed; a card
debt not listed twice); the gap line's three cases; the currency card names other currencies and
never sums them; `ESTIMATED` keeps its chip; a `VIEWER` sees no actions. Goldens light and dark,
both widths. User guide: *add-an-account*, *sync-your-bank-and-check-balances*,
*correct-an-account-balance*, *track-a-loan-from-your-bank* are recaptured.

### What was built (phase 5a)

Web `features/accounts/` and phone `features/accounts/`, both from one grouping rule
(`data/accounts-overview.ts`, `domain/accounts_overview.dart`, the same test cases). Where it reads
the sections above differently, and why:

- **Every open account is in exactly one of *Linked* or *Kept by hand*.** A card debt whose balance
  is its account's ledger (`balanceFromAccount`) is the one left out, from *What you owe*, so it is
  shown once, with the account. Archived and paid-off debts are not listed.
- **The currency card's heading is *"Accounts in USD"***, not *"In dollars"*: the client has no
  plural, lower-case currency names in every language, and the code is exact. The other-currency
  line is *"Berlin Savings is in another currency, so it's kept apart."* for the same reason, and a
  foreign row reads *"Savings · in EUR, kept apart from USD totals"*.
- ***Next check* reads `nextCheckAt`**, which connections already send (#174), the soonest of them;
  API gap 1's `nextSyncAt` is not needed for this line. Left out when no connection sends one.
- ***Check now*** syncs each connection with a linked account that is not held, then re-reads the
  accounts and the connections. When every one is held it is disabled with the first reason, as
  Banks words it.
- **The rarer row actions stay in the row's *More actions* menu**: Edit, Correct balance, Archive,
  Delete, and Import for a type whose row has no *Import a statement* pill. Correct balance is left
  out of the menu where the row already shows *Update the balance* (a hand-kept savings or cash
  account), since both open the same form; web and phone alike. *Pay this card* opens the
  card's page with Pay from open (`?pay=` with the card's own id, so no source is preselected).
- **A card's usage bar and the household's cards-with-a-limit line (#64) stay**, under the card's
  row and under the groups. The per-type and per-currency subtotals are gone: the currency card is
  the one figure, and it is the server's.
- **The gap line** is *"Your bank says $2,510.15, which is $30.00 more."* (or *less*) and the list
  under it starts *"2 charges you have aren't at the bank yet."* On Accounts the note no longer
  repeats *"Checked with your bank today at…"*, since the row's chip shows the time; a failing
  check is still said.
- **The shared components carry the look**: each row's type is an `app-icon` on a
  `--surface-sunk` tile (`accountIcon` / `debtIcon` in `data/accounts-overview.ts`, the names above
  plus a debt's: `car`, `bulb` student loan, `house`, `coins`, `heart` medical, `receipt` other); the
  source chips are `app-chip` (`bank` for the time and **Bank**, `by-hand`, `warning` for
  **Estimate**), and *Matches your bank* is a `positive` chip. The nightjar note is `app-mascot-note` in the
  `brand` tone (a pointer, nothing to act on), its second line projected so each fact keeps its line.
- **Kept by hand stays fully usable by hand** (the owner's emphasis, 2026-12-27). Every
  kept-by-hand row has **Add spending** first among its pills: the web opens
  `/transactions?accountId={id}&do=add`, the phone `/transactions?do=add&accountId={id}`, and Record a
  transaction opens on that account (the phone honours the id only when it names one of the
  household's open accounts). A debt in *What you owe* that no bank sends has **Update the balance**,
  opening the debt's page, where its balance is kept from the lender's statement. Neither is offered
  to a `VIEWER`, and a bank-fed loan has no Update.
- ***By hand · Aug 9*** reads `lastActivityOn` (gap 3, built in this phase); with none, or from an
  older server, the chip says *By hand* alone. The date drops the year within this year, as a debt's
  does (`shortDay` / `_chipDay`).
- **Room for 0.8.2** (`../plans/redesign-a.md`, *0.8.2 additions*). A linked row's bank facts sit in
  one slot under the row (`.row-status` on the web, the `below` slot of `_AccountRow` on the phone):
  the *Matches your bank* chip or the gap note, with **Use the bank's balance** inside the note.
  0.8.2's `app-bank-status` / `BankStatusLine` takes that slot whole (the last sync, *"N new"*
  linking to Transactions, *"N charges pending at the bank"*, *"N rows before {date} left out by Sync
  from"*, the stale-bank notice), the muted *Pending at the bank* rows open under it, the
  double-count warning with *Correct anyway* goes beside **Use the bank's balance** in the note, and
  *Why they differ* gains its *Pending at the bank* group in the note's list. The *New* marker and
  *"Filed under {date}"* are Transactions' (phase 3) and the card page's; nothing on the Accounts
  row needs to move for them. A kept-by-hand row has no bank slot at all, so none of it can crowd
  out its pills.
- **Not yet:** sparklines (gap 7). The plan draws them only *"if the gap lands"*; it is a new
  server read of daily balances per account, left for its own change.

## Tabs by type (0.9.1)

Owner request 2 for 0.9.1: *"Accounts should be tabulated by type. Each page customized to account
type."* The list under the header is now a row of type tabs and one card per tab. It replaces the
three groups above (*Linked to your bank*, *Kept by hand*, *What you owe*) as the way the list is
cut; **no rule above changes**: nothing is summed across currencies, archived accounts stay behind
their toggle under the tabs, and every figure is the server's.

### The mapping

Every account type and every debt type is in exactly one tab, in this order
(`tabOfAccountType` / `tabOfDebtType` in `data/accounts-overview.ts`, the same in
`domain/accounts_overview.dart`):

| Tab | Account types (`GET /api/accounts`) | Debts (`GET /api/debts`) |
| --- | --- | --- |
| **Cash & savings** | `CHECKING`, `SAVINGS`, `CASH`, and a type this client does not know | — |
| **Credit cards** | `CREDIT_CARD` | `CREDIT_CARD`, `LINE_OF_CREDIT` (the revolving kind) with no open card account standing for it |
| **Loans** | — | `CAR_LOAN`, `STUDENT_LOAN`, `MORTGAGE`, `PERSONAL_LOAN`, `MEDICAL`, `OTHER` (the installment kind) |
| **Investments** | `INVESTMENT` | — |

A card debt whose balance is its account's ledger (`balanceFromAccount`) is still shown once, as
the account, exactly as *What you owe* did. Archived and paid-off debts are not listed.

### Rules

- **Only tabs that hold something are drawn.** *Loans* is also drawn while `GET /api/debts`
  fails (not a `404`), so its error and **Try again** have a place.
- **The first tab that holds something opens.** The choice is remembered for the session: web
  `sessionStorage` key `budget-owl.accounts.tab` (a tab's name, never a figure), the phone an
  in-memory `accountsTabProvider` (as the debt page's tabs). A remembered tab that is now empty
  falls back to the first.
- **Linked and kept by hand share a tab**, marked on each row as before: the bank chip with the
  time and the gap line, or *By hand · Aug 9* and the row's pills. A tab that holds a linked
  account says *Updated about every 6 hours. Last check today at 6:00 AM.* under its line, offers
  **Check now** and closes with *Next check around …*.
- Each tab's card: the tab's name (`h2`) and one line — *Current accounts, savings and cash.*,
  *What each card owes, against its limit.*, *What you owe your lenders, and when each is paid
  off.*, *Investment accounts, at the balance each one holds.*

### Per tab

- **Cash & savings, Investments:** the account rows as before.
- **Credit cards:** each card's row adds its terms from the list read, *"Due on day 28 · 22.9%
  APR"* (`dueDay`, else *"Statement on day 3"* from `statementDay`; `apr`), the usage bar (#64,
  `GET /api/card-usage`), and **Pay this card** on every open card, linked or not. The household's
  cards-with-a-limit line closes this tab only. A revolving debt with no card account is a debt
  row here.
- **Loans:** each debt's row as *What you owe* drew it (servicer · rate · payment, source chip,
  *Estimate*), plus the Debt plan's rung line *"41% paid · Gone March 2029"* (`progressPercent`,
  `payoffMonth`; *Does not clear…* for `never-clears`) and a progress bar of `paidOffSoFar` ÷
  `originalBalance` (`amountFraction`, `aria-hidden`). The header links to the **Debt plan**.

### What was built

- **No API change.** The card terms were already on `AccountResponse`; the phone's `Account` now
  reads `statementDay`, `dueDay` and `apr` too (optional; absent from an older server, then no
  terms line). Debts already carried progress and the payoff month.
- **Web:** `role="tablist"` buttons in the place-tabs track (`.type-tabs`, tokens only), arrow
  keys, Home and End move between them. Every panel is drawn and the others `hidden`, so switching
  never re-reads. `app-account-list` takes `mode="open"`, in which each row is linked or by hand by
  whether the bank sends it.
- **Phone:** the shared `PlaceTabs` track under the currency card, then the chosen tab's card.
- Tests: `accounts-overview.spec.ts` / `accounts_overview_test.dart` (the mapping, empty tabs, the
  failed debts read, the remembered tab), `accounts.page.spec.ts`, `accounts_screen_test.dart`, the
  goldens, and `tools/ui/specs/app/accounts.spec.ts` in both viewports. The UI test helper
  `openAccountMenu` opens the tab that holds the account first (`showAccountTab`).

## Follow this card (0.10.1)

On the **Credit cards** tab, a card that a hand-kept debt in the plan looks like (held at it, the
same name, or its last four in the debt's name) says *"{name} in your debt plan is kept by hand."*
with **Follow this card**, which opens the debt's page with *Follow the linked card* on this card.
Until it is followed the card and the debt are two rows, and net worth counts both when the debt is
not held at the card. See `debt-plan.md`, *Follow the linked card* (ADR-0092). Not offered to a
`VIEWER` or on an archived card.

