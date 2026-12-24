# Feature: Transactions

- **Slice:** 5
- **Status:** Shipped
- **Depends on:** accounts (slice 3), categories (slice 4)
- **Depended on by:** envelopes (6), bills (7), transfers (8), import (12), reporting (13)

## Purpose

A transaction is a single movement of money. **This is the slice that makes Budget Owl usable:**
before it, a household could say it had a current account and then do nothing further. Balances are
derived from it, envelopes draw down against it, bills match to it, and reporting sums it.

## User stories

- As a member, I want to record what I just spent in a few seconds, without being made to tidy
  anything up first.
- As a member, I want my account balances to be right because of what I recorded, not because I
  typed a balance in.
- As a member, I want to find a transaction again — by account, by category, by date, or by
  something I half-remember about it.
- As a member, I want to see what still needs a category, and work through it.
- As a member, I want to correct a mistake without losing the rest of what I typed.

## Rules and behavior

1. **The amount is signed; the sign carries the direction.** Negative is money leaving. There is no
   stored income/expense flag, because the sign already says it, and two sources for one fact
   eventually disagree. A positive amount against an expense category is a **refund**, which is
   ordinary and must not be rejected.
2. **The amount is in the account's currency, and nowhere states a currency of its own.** A
   `currency` column on the transaction would be a second copy of a fact the account owns. This is
   also what makes `account-currency-immutable` meaningful: re-denominating an account would
   silently change the meaning of every row under it.
3. **Amounts cross the wire as strings** (ADR-0006). A JSON number is refused with `400` rather
   than converted: by the time it arrives as a number, the sender's double has already rounded it.
   Zero is refused — it moves no money — and so is an amount with more than four decimal places,
   rather than being silently rounded.
4. **A category is optional.** `categoryId: null` means **"Needs a category"** — a real state the
   UI shows and a filter you can stand in, not missing data. Recording what happened is never
   gated on tidying up first; that is the single biggest difference between a budget somebody keeps
   using and one they abandon.
5. **A payee is created on the way past.** The person types a name; it matches one the household
   already has (case-insensitively) or becomes a new one. Nobody is asked to manage a payee list
   before recording a purchase.
6. **An archived account takes no new transactions** (`409 account-archived`). Un-archiving is one
   click and is a deliberate act; an archived account quietly accepting money and then not
   appearing in the list it was recorded against is the bug that would cause.
7. **The account cannot be changed by an edit.** It changes two balances and, when currencies
   differ, the meaning of the amount. `TransactionChanges` cannot express it.
8. **Deleting is a real delete**, not a tombstone. A household that typed the wrong figure needs it
   gone, and every later sum would otherwise have to remember to exclude it. "Append-mostly" in
   `docs/domain/model.md` is about corrections keeping a trail, which `updated_at` and `version`
   provide.
9. **`RECONCILED` is not a status a caller may set.** It asserts that a statement period was
   closed against the row, which is reconciliation's to say. Reconciliation has no slice yet
   (`reporting.md`, decision 12). The request contract refuses it, the same way it refuses an
   account change — rather than accepting it and apologising later.
10. **Everything a person types starts `CLEARED`.** They watched it happen and are the authority on
   whether it did. `PENDING` is for something expected to settle; `RECONCILED` is set by
   reconciliation, which has no slice yet, never by a user toggling it.
11. **A pending row is cleared in one step.** **Mark cleared** is a `PATCH` of `status: CLEARED`
   with the `version` read, so it needs write access (`VIEWER` gets `403`) and a stale version is
   `409 stale-version`. It is offered only on `PENDING` rows. A `RECONCILED` row's status cannot be
   changed through `PATCH` (`409`), and `RECONCILED` cannot be set (`400`). A pending row already
   counts towards the balance, so clearing moves no figure.

## Data model

`payees` and `transactions` (`V12__payees_and_transactions.sql`).

**Payee is a table from the start**, though slice 5 ships only get-or-create. A plain
`payee_name text` would behave identically today and would make normalisation — the whole point,
so "STARBUCKS #1234" and "Starbucks" can reconcile — a migration that extracts names out of every
transaction and rewrites them.

**Scoping is declarative, not a trigger.** The account, category and payee foreign keys are
composite on `(id, household_id)`, so a transaction physically cannot reference another household's
row, whatever a future query forgets to filter (ADR-0017). Two consequences fall out for free:

- `fk_transactions_account` is `ON DELETE RESTRICT`, so deleting an account that still has
  transactions fails **in the database**. The rule accounts.md states is now structural.
- `fk_transactions_category` is `ON DELETE SET NULL (category_id)` — PostgreSQL 15+ column-list
  syntax, because a bare `SET NULL` would try to null `household_id` too and the delete would fail.

`transfer_group_id` is present but unwritten: a transfer is a linked **pair** of equal and opposite
rows sharing it (slice 8), never one row with two account columns.

`external_id` is unique per household where not null, so re-importing a file (slice 12) cannot
duplicate rows.

## API

| Method   | Path                                  | Notes                              |
| -------- | ------------------------------------- | ---------------------------------- |
| `GET`    | `/api/transactions`                   | The ledger, newest first, filtered |
| `POST`   | `/api/transactions`                   | `OWNER` / `MEMBER`; optional `envelopeId` or `planLink` (not both) |
| `GET`    | `/api/transactions/duplicates`        | "Already recorded?", any member; see below |
| `GET`    | `/api/transactions/{id}`              |                                    |
| `PATCH`  | `/api/transactions/{id}`              | Requires `version`; optional `planLink` |
| `DELETE` | `/api/transactions/{id}`              | `204`                              |
| `GET`    | `/api/transactions/payee-suggestions` | Names only, at most ten            |

Filters are explicit typed query parameters: `accountId`, `categoryId`, `uncategorised`, `from`,
`to`, `search`. **`uncategorised` is a separate flag** because an omitted `categoryId` already
means "any category", so "has none" would otherwise be unexpressible — and it is the one filter a
person actually acts on.

The ledger's envelope adds `pageTotal` and `pageTotalCurrency` to the usual four paging fields.
**It is `null` when the page mixes currencies**, never a converted figure: conversion is
display-only (ADR-0022) and a cross-currency total is a number nobody could check.

A row carries what it fulfils: `envelope` (`envelopeId`, `entryId`, `name`, `period`) and `bill`
(`billId`, `name`, `dueDate`), each null when there is none. `envelopeId` on `POST` files money
leaving in that envelope in the same save; either both are written or neither (`money-flow.md`).

**`planLink` on `POST` and `PATCH` (#115, 0.6.4).** The form's "Pays a bill" / "Paycheck" field. The
body is that of `POST /api/transactions/{id}/plan-link` (`bills-and-income.md`, "Attaching an
existing transaction"): `{billId, dueDate, rememberRule?, recordDebtPayment?}` or
`{incomeSourceId, payDate}`. The transaction is saved and attached in **one database transaction**,
through the attach the hand attach uses, so the request does everything or nothing: an attach that
is refused (`404` for a bill or source that is not the household's, `409` for an occurrence already
settled, `422 plan-link-not-applicable` for money in the wrong direction or another currency) leaves
no transaction behind and no payee created. Without `planLink` a `POST` behaves exactly as before,
and charge-rule auto-attach still runs after it. With `planLink` the row is saved the way an
envelope's is (`createForOwner`), so no charge rule can claim it first; the request names its owner.
`planLink` and `envelopeId` together are `400` (one owner per transaction). The answer is the usual
row, with `bill` or `income` chip set, plus `planLink` (the attach's result: `kind`, the bill or
source and date, `amount`, `statusSource`, `ruleRemembered`, `debtPaymentRecorded`). On `PATCH` the
edit is applied first, then the attach, so the amount and date the person corrected are the ones
judged and recorded; a refused attach undoes the edit (`409 stale-version` and the usual edit
errors apply). A `VIEWER` is `403`; both credential transports behave the same, and the request is
`@Idempotent` on `POST` like any other.

**`GET /api/transactions/duplicates` (#115).** (Web: see "Link at save" in `bills-and-income.md`.) Before saving, a client asks "Already recorded?":
`accountId`, `amount` (signed, as the form would save it), `date`, optional `payeeName` (as typed)
and optional `excludeId` (the row being edited). It answers `{windowDays, duplicates[], truncated}`
with the rows in **the same account, of the same amount (sign included), with the same payee (or
none on both), dated within three days either side**, nearest first, at most ten (the whole window is read, ordered, then capped, so `truncated` and the
rows kept are right; `excludeId` is applied in the query). Each carries `id`,
`accountId`, `accountName`, `date`, `amount`, `currency`, `payeeName`, `status`, `transfer` and
`daysApart`. A payee name nobody has recorded matches nothing and is not created by asking. Reads
only, any member (a `VIEWER` too); an account that is not the household's is `404`. The client
decides what to do with a match (the web and phone ask "Already recorded?" and let the person save
anyway).

The file import already does this for statement lines: a line that resembles a recorded row (same
account, same amount, three days) is a *suspected duplicate* ("Same one?", `file-import.md`
rule 9, tier 2), including rows typed by hand, so a hand-entered transaction is flagged when its
statement arrives. It is deliberately looser than the check above: it compares **no payee**,
because a bank's text is not what a person typed, and requiring it would stop flagging most real
duplicates. The two share one constant for the window (`DuplicateCheckService.WINDOW_DAYS`, read by
`ImportClassifier`), and a test fails if they drift. **Owner's decision 5 says import "uses the
same check"; it does, as a superset**: every row this check flags is one the import suspects, which
`ImportIT.every_row_the_entry_forms_check_flags_the_import_suspects_too` proves day by day across
the window (a typed `ENT` payment against the statement's `ENT CREDIT UNION 0042`). Making the import
require the payee too would have let exactly that pair in twice.

A `PATCH` of `date` or `amount` on a transaction that is in an envelope carries its entry with it,
across months too, or is refused with `409 envelope-missing-in-month` (`money-flow.md`, "Linked
pairs"). The web and the phone say which envelope and month from the error's `envelope` and
`period`.

`payeeName`, `categoryId` and `note` are three-way on `PATCH`: absent leaves the value, `null`
clears it, a value sets it. Without that, a client patching an amount would silently clear all
three.

## UI

`/transactions`, and the app's landing page — it is the screen somebody opens Budget Owl to use.

**The amount is typed unsigned and the direction is a separate choice.** Nobody writing down a £42
shop types a minus sign, and asking them to is how a month of income ends up recorded as spending.
"Money out" is preselected because it is the common case.

Payee suggestions come from a native `<datalist>`: keyboard and screen-reader support for free,
and if suggestions never arrive the field is still an ordinary text input rather than a broken
combobox.

"Needs a category" appears three times on purpose — as the first option in the category picker, as
a marked state on a row, and as a filter button — because it is a work queue, and a queue nobody
can see is a queue nobody empties.

Row actions reserve a fixed width so the amounts line up in a column that can be scanned down,
regardless of how many buttons a row carries.

A row shows chips for what it fulfils — **Envelope: Groceries**, **Bill: Rent** — each opening the
month it is planned in. Spending in the household's currency that fulfils nothing offers **Put in
envelope**, listing that month's open envelopes. The record form offers **Envelope** for money
leaving, and opens on the account this person recorded against last. `?transaction=<id>`, from a
plan item's "Paid from …", opens the ledger on that transaction's account and day.

**On the phone** (#115), the entry form (`transaction_sheet.dart`):

- **Pays a bill** (money out) or **Paycheck** (money in) is an optional field, collapsed on *Not
  linked*. It asks `GET /api/plan-candidates` for the form as it stands (date, direction, account,
  payee; the amount only for the informational "amount differs" tag) a moment after any of them
  changes, and drops a choice the new list no longer offers. On a new transaction the server's
  `suggested` candidate (a charge rule, or the bill's name; never the amount) **is chosen for the
  person** (0.7.0, owner's decision 1), the reason under the collapsed field (*Suggested: the name
  matches*). While untouched it follows each re-read (cleared, or moved to the new suggestion); once
  the person picks anything, ticks Remember or the debt box, or uses Envelope, it is theirs. An edit
  is never pre-filled. (0.6.4 showed a *Looks like … / Link* line instead.) The web does the same. Opened, it lists the candidates with the same tags,
  *Remember this for {payee}* and the debt option as the row's *Link to a bill* card
  (`plan_candidate_options.dart` is the one list both use).
- It is sent as `planLink` on `POST` or `PATCH`, never with an envelope: choosing a bill hides
  *Envelope*, and choosing an envelope hides this. A `409` or `422` shows the error at the top of the
  form and keeps every field filled in. An edit of a row a bill or paycheck already counts is not
  offered it.
- The field is **hidden**, not an error, when the server has no route (`404` with code
  `request-rejected`; any other `404` is a real failure and is not remembered), for another
  currency (`NONE`, `FOREIGN_CURRENCY`), or when the candidates cannot be read. With **nothing near
  the date** it stays, disabled, saying *No bills due within a week of this date* (*No paychecks
  expected within a week of this date* for money in), so it does not vanish as the date moves. A
  line, *You can also link it later from the transaction.*, sits under it. An unknown `suggestedBy` (`NAME_MATCH` is known) reads as a plain *Suggested* tag.
- **Already recorded?** Before a new save only, `GET /api/transactions/duplicates` is asked; a match
  opens a small confirm listing each one (date, payee, amount) with **Save anyway** and **Cancel**.
  A check that fails, or a server without it, saves.
- The follow-up card after saving ("Is this a bill?") is gone. *Link to a bill* stays on a row's
  actions, for linking later.

## Security considerations

- Every query is scoped by the household from the caller's verified membership, and the composite
  foreign keys enforce the same thing structurally.
- A `VIEWER` reads the ledger and writes nothing.
- **Nothing is logged but ids.** An amount is somebody's money, a payee says where they shop, and a
  note is whatever they wrote. Request and response DTOs have redacted `toString`s because Spring
  MVC logs both at `DEBUG`.
- `search` and the payee prefix are bound parameters with `like` wildcards escaped — not a
  security hole, since nothing is concatenated, but an unescaped `%` would silently match
  everything.

## Edge cases

- **An account whose transactions net to zero still has history.** It can be neither deleted nor
  re-denominated. `withHistory` is deliberately not derived from the totals.
- **A transfer has no category and never will.** Transfers are excluded from the "Needs a category"
  queue and are not offered a category in the UI; the row says "Between your accounts". Found by
  the browser check, which renders a transfer from the fixtures.
- **A page mixing currencies** carries no total, and the screen says so.
- **A balance correction is a ledger row that is not a transaction you typed** (#133). *Correct
  balance* (`accounts.md`) writes one: `CLEARED`, no payee, no category, `balanceCorrection: true`
  on the response (an optional field; an older client ignores it). It shows in the ledger as
  **Balance correction** where a payee would be and is never in "Needs a category". `PATCH` may
  change only its `note`; any other field is `409 balance-correction-fixed`. `DELETE` works as for
  any row and undoes the correction. It is left out of the duplicate warning, and cannot be put in an
  envelope, paired into a transfer, or linked to a bill, paycheck, debt payment or goal. The column is
  `transactions.balance_correction` (V65).
- **Two members editing one transaction**: `409 stale-version`.

## Known gaps

These came out of the security review of this slice and are not done:

- **`ApplicationRoleRestrictionsIT` does not exercise the three new tables.** The grants are
  inherited correctly (`V10` sets `ALTER DEFAULT PRIVILEGES`), but the only test that connects as
  the genuinely restricted role still inserts into the slice-1 and slice-3 tables only. A grant
  table says what was said, not what the database means.
- **No disclosure test for amounts, payees and notes.** `AccountDisclosureIT` proves an account's
  name, digits and balance stay out of the log at `DEBUG`; its journey records no transaction, so
  nothing holds the "nothing is logged but ids" claim above. The control is level-based and
  therefore entity-agnostic, which is why this is a gap in the proof rather than a known leak — but
  that is exactly the argument slice 2 made before the credential-disclosure test found a real one.

## Out of scope

- Transfers as a first-class act (slice 8). The column and the rules are here; the UI is not.
- Splitting one transaction across several categories. A real need, and a schema change.
- Attachments, reconciliation, recurring entry, bulk edit, import (slice 12).
- Renaming or merging payees — it wants reporting to show why it matters.

## Open questions

- **Infinite scroll versus paging.** 50 per page with a pager is honest and cheap; a long ledger
  may want more.
- **Keyboard-first rapid entry.** The dialog is fine for one transaction and tedious for fifteen.
  An inline "add another" row is the obvious answer; not yet designed.
- **Should a refund be visually distinct** from income? Both are positive amounts in an expense
  context. Today only the category tells them apart.

## Testing notes

- `TransactionIT` — the cases that would cost money or data if wrong: an amount keeping every digit
  across the wire, a JSON number refused, a `PATCH` of one field not clearing the others, an
  explicit `null` clearing them, the balance moving, the zero-sum account still having history,
  and every filter exercised **separately**. That last one matters: an unfiltered ledger passed
  while every filtered one 500'd, so a single "the ledger returns rows" test would have shipped a
  broken screen (`docs/memory/gotchas.md`).
- `transactions-data.spec.ts` — `signedAmount` round-tripping, and the amount comparison that
  treats `-42.5` and `-42.5000` as equal without going through a `Number`.
- `transactions.page.spec.ts`, `tools/ui/specs/app/transactions.spec.ts` — the screen in both
  viewports, with axe, including the work-queue filter and the entry form.
