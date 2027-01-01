# Feature: Transactions

- **Slice:** 5
- **Status:** Shipped
- **Depends on:** accounts (slice 3), categories (slice 4)
- **Depended on by:** envelopes (6), bills (7), transfers (8), import (12), reporting (13)

## Purpose

A transaction is a single movement of money. **This is the slice that makes Nightjar Budget usable:**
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
7a. **What a row paid follows its edit (#176, ADR-0086).** An edit of the amount or date is
   published to whatever the row pays (`LedgerRowChange.Amended`), as an envelope entry and an
   investment move already followed it: the bill date it pays takes its amount (and its date, when
   the date was the row's), the debt payment it recorded or was logged with takes its amount and
   date, a paycheck's deposit is what was received, and a goal withdrawal's deposit is the
   withdrawal. So the account and the plan never disagree. Refused, saying where to change it
   instead: a row that would change direction (`400 validation-failed`, `reason:
   plan-row-direction`), a debt payment's row moved out of the month its planned extra is for (`409
   transaction-counts-toward-a-planned-extra`), and, as before, a row a debt payment only names
   (`409 transaction-pays-a-debt`), whose amount both clients show locked.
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

## Splits and tags (#96, 0.8.0)

One store run is groceries plus household plus a gift. A **split** files one transaction under
several categories; the account still moves once, by the total. A **tag** is a free-form label
(*vacation-2027*, *reimbursable*) that cuts across categories.

### Splits

12. **A split is 2 to 20 lines, each an amount and a category.** The lines add up **exactly** to the
    transaction's amount (`BigDecimal.compareTo`, never a float), each line is non-zero, has at
    most four decimal places and has the transaction's sign: a split divides one purchase, it does
    not net a refund against it. A line's category is optional, like the transaction's (rule 4).
    Lines carry no note of their own; the transaction's note covers the purchase.
13. **A split transaction has no category of its own.** `categoryId` is `null` and the lines say
    where the money went; there is never a second copy of the category to disagree with.
14. **Splitting moves no money.** The amount, date, account, status and identity are unchanged, so
    a reconciled, imported or bank-matched row can be split. The balance is the same before and
    after (`TransactionSplitIT` asserts it).
15. **What cannot be split:** a transfer leg (`409 transfer-leg-not-separate`), a balance
    correction (`409 balance-correction-fixed`), a row in an envelope or a card's cash back
    (`409 transaction-split`, `params.reason` `envelope` or `cash-back`). An envelope owns the whole
    of its row, so an envelope's share of a split cannot be said yet. The reverse is refused the
    same way: a split row is not put in an envelope, paired into a transfer, or claimed as cash
    back (`409 transaction-split`).
16. **On a split row**, a `PATCH` with a non-null `categoryId` and no `splits` is
    `409 transaction-split`, and so is a new `amount` without new `splits` (the lines would no
    longer add up). `categoryId: null` is what the row already says, so it changes nothing: an
    older phone can still edit the date, payee, note and status. A plan item that recorded the row
    and would change its amount is refused the same way.
17. **Unsplitting** is `splits: null` (or `[]`) on `PATCH`, with the `categoryId` to return to in
    the same body (or none, for "Needs a category").
18. **Everything that reads categories reads the lines.** Reporting, the spending-by-category
    chart and its CSV count each line under its own category (`transaction_category_lines`, a
    view: an unsplit row is one line, a split row is its lines). The ledger's `categoryId` filter
    finds a split row with a line in that category, and "Needs a category" finds a split row with
    a line that has none. What's left and the check-in's figures never read a category
    (ADR-0064), so a split changes neither. The check-in's *categorise* step asks about unsplit
    rows only: one answer cannot file several lines, and a rule's *Apply to past rows* (#97)
    leaves a split row alone for the same reason (`RuleIT`).
19. **Imports and bank rows** arrive unsplit and can be split afterwards. A re-import matches on
    `external_id` and never touches the lines; undoing an import deletes its rows and their lines.

### Tags

20. **A tag is a household's label, created on the way past** like a payee: a name typed on a
    transaction matches one the household has (case-insensitively) or becomes a new one. 1–40
    characters after trimming; at most 10 per transaction and 200 per household
    (`409 tag-limit-reached`).
21. **Rename, merge and delete** are on the Categories page. Renaming to a name another tag has is
    `409 tag-name-taken`, and the screen offers **Merge** instead, which moves every transaction to
    the other tag and removes this one. Deleting a tag takes it off every transaction and moves no
    money. A `VIEWER` reads tags and changes none. Merge and delete first lock every transaction
    carrying the tag, in `TransactionLocks` order, and move each one's version, so they cannot
    deadlock with a rule run or a pairing, and a stale edit of such a row is `409 stale-version`.
22. **Filter and total by tag.** The ledger takes `tagId` and, with it, adds `tagTotal` and
    `tagTotalCurrency`: every matching row summed across all pages, `null` when they mix
    currencies. Both reports take `tagId` and then count only the rows that carry it.
23. **Tags are independent of import rules (#97).** Nothing sets a tag but a person.

### API changes (all additive)

- A row gains `splits` (`[]` when not split): `{id, categoryId, categoryName, categoryParentName,
  amount}`, in the order they were entered, and `tags` (`[]` when none): `{id, name}`, by name.
- `POST /api/transactions` takes optional `splits: [{categoryId?, amount}]` and `tags: [name]`.
  `splits` with a `categoryId` is `400`. `PATCH` takes both, three-way: absent leaves them,
  `null` or `[]` clears, a list replaces.
- A split that does not add up is `422 split-sum-mismatch` with `params.remainder` (the
  transaction's amount minus the lines, signed). Fewer than 2 or more than 20 lines, a zero line, a
  line with the wrong sign or more than four places is `400 validation-failed` naming the line.
- `GET /api/transactions` takes `tagId`. A tag that is not the household's is `404`.
- `GET /api/tags` (any member; paged, by name; each with `transactionCount`),
  `PATCH /api/tags/{id}` `{name}`, `POST /api/tags/{id}/merge` `{intoTagId}` (merging into itself
  is `422 tag-merge-self`), `DELETE /api/tags/{id}` (`204`). Writes need `OWNER` or `MEMBER`.
- `GET /api/reports/income-and-spending` and `/spending-by-category` take `tagId`.

### UI (web and phone, the same)

- **Split** sits beside the category field on the entry form, for money in or out on a row that
  can be split. It opens two lines of amount + category; the first keeps the category already
  chosen. Amounts are typed unsigned, like the main amount, and take its direction. Under the
  lines, **Left to split** shows the amount minus the lines, live, and turns to *Adds up* at zero;
  **Save** waits for it. **Add a line** adds one (up to 20), each line has a remove button down to
  two, and **Don't split** returns to the single category field. Changing the main amount keeps
  the lines and the remainder moves.
- A split row shows **Split** where its category would be, then the line categories
  (*Groceries, Household +1*). A line with no category shows the row as "Needs a category", and
  its fix is **Edit**, not *Categorise*.
- **Tags** is a field on the form: type a name and press Enter or comma to add it as a chip,
  with the household's tags suggested. A row shows its tags as small chips after the payee.
- The ledger's filters gain **Tag**. With a tag chosen, the line under the list says the tag's
  total across every page (or that it mixes currencies).
- **Tags** is a section of the Categories page: each tag with how many transactions carry it, and
  **Rename**, **Merge into…** and **Delete** (the confirm says no money moves). A rename onto an
  existing name offers to merge.
- Insights (Reporting) gains a **Tag** choice beside the range; the charts and tables then count
  only that tag's rows.

**Web, as built.** *Left to split* is `core/money` arithmetic (exact `bigint` minor units, never a
`Number`), display only, and shows up to four places so a remainder of `0.0001` is never shown as
a zero it is not. A line is an unsigned amount of at most four places, above zero. A split row
offers no *Put in envelope* or *This is a transfer…* (both refused, rule 15). The Tag filter, and
Insights' Tag choice, appear only when the household has tags; Insights' sits above both cards,
since it applies to both, and the CSV downloads take the same `tagId`. A tag's count on the
Categories page opens the ledger on that tag (`/transactions?tagId=`). A name left typed in the
Tags box is added on Save rather than lost.

**A newer phone on an older server** offers neither **Split** nor **Tags** (nor the Tag filter or
choice) until `GET /api/tags` answers: that server would refuse both fields (`400`), so the phone
sends `splits` and `tags` only when the person used them, and `tags` on `PATCH` only when they
changed. A tag name still in the box when **Save** is pressed is added, as if Enter had been.
As on the web, a tag's count on **Categories** opens **Transactions** filtered to that tag alone
(search cleared), for a `VIEWER` too, since it only reads.

**An older phone** shows a split row at its total and as "Needs a category" (it has no idea of
lines; there is no category it could show). Its *Categorise* is refused with
`409 transaction-split`, so nothing it does can break the lines; an update shows the split.

### Data model (V85)

- `transaction_splits` (`id`, `household_id`, `transaction_id`, `position`, `category_id`,
  `amount`). Composite foreign keys on `(transaction_id, household_id)` (cascade) and
  `(category_id, household_id)` (`ON DELETE SET NULL (category_id)`: deleting a category leaves
  its lines in "Needs a category", the rule for whole rows).
- A deferred constraint trigger checks each touched transaction at commit: 2–20 lines, summing to
  the amount, each with its sign, and a split row has no category, is no transfer leg, no balance
  correction, not in an envelope and not cash back. Whatever path writes the row, the database
  refuses a split that no longer adds up.
- `tags` (`id`, `household_id`, `name`, unique on `(household_id, lower(name))`) and
  `transaction_tags` (`transaction_id`, `tag_id`, `household_id`), both foreign keys composite and
  cascading.
- `transaction_category_lines`, the view every category read uses.

Existing transactions have no lines and no tags, and mean exactly what they meant: each is one
line in the view. Nothing is backfilled.

### Security considerations (threat model)

**Assets.** How a purchase was divided (what a household buys, item by item), and tags, which can
name things a person would not want shown (*medical*, *divorce-lawyer*).

**Attacks considered.**

1. *A member sends a split line with another household's `categoryId`* and files their money under
   it, or reads its name back in the response. Stopped by the lookup scoped to the caller's
   household (`404`) and structurally by `fk_transaction_splits_category` on
   `(category_id, household_id)`.
2. *A member sends `tagId` of another household's tag to the ledger or a report* and learns
   whether it exists, or totals rows under it. Every tag read carries `household_id`; a foreign id
   is `404`, the same as a missing one. Tag names typed on a transaction are matched within the
   household only.
3. *A member renames, merges into, or deletes another household's tag.* `PATCH`, `merge` (both
   ids) and `DELETE` look up by `(id, household_id)`: `404`. The `Authorization*IT` sweeps cover each route.
4. *A `VIEWER` splits a row or edits tags.* `requireWriteAccess` before any lookup: `403`.
5. *A member makes the lines disagree with the amount* (lines that add to more, a later `PATCH` of
   the amount alone, a plan item rewriting the amount, two concurrent edits). The service checks
   the sum, `version` refuses the stale edit, and the deferred trigger refuses at commit whatever
   path wrote it. The balance is the transaction's amount and never the lines, so even a wrong
   split could not move it.
6. *A member files one amount twice*, once by the lines and once by an envelope or a transfer, so
   a report or What's left counts it twice. A split row is never in an envelope, a transfer or cash
   back (rule 15), enforced by the service and by the trigger.
7. *Unbounded input*: 20 lines, 10 tags per row, 200 tags per household, the tag list paged at 200.
8. *Disclosure in logs*: lines carry amounts and tags carry names. Logs carry ids and counts only,
   every new DTO has a redacted `toString`, and `TransactionSplitIT` asserts no line amount or tag
   name reaches the log at `DEBUG`.

*Ruled out:* a split cannot change who owns the transaction or its account, since neither is in
the contract; tag names are rendered as text by both clients (Angular interpolation, Flutter
`Text`), so a name like `<script>` is shown, never run.

**Accepted risk.** An older phone shows a split row as "Needs a category" until it is updated.
Nothing it can send changes the lines.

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
| `GET`    | `/api/transactions/payee-choices`     | Id and name, at most ten (0.9.0): the web's jump bar opens `?payeeId=` |

Filters are explicit typed query parameters: `accountId`, `categoryId`, `uncategorised`, `from`,
`to`, `search`. **`uncategorised` is a separate flag** because an omitted `categoryId` already
means "any category", so "has none" would otherwise be unexpressible — and it is the one filter a
person actually acts on.

The ledger's envelope adds `pageTotal` and `pageTotalCurrency` to the usual four paging fields.
**It is `null` when the page mixes currencies**, never a converted figure: conversion is
display-only (ADR-0022) and a cross-currency total is a number nobody could check.

### Source, payee and day totals (0.9.0, the redesign's API gaps 4 to 6)

All three are optional; a request without them is answered exactly as before, with `dayTotals`
added. The server has them before any client relies on them (CLAUDE.md #11), and a client on an
older server simply sees no `dayTotals` and draws no chips.

- **`source=BANK|HAND`.** `BANK` is every row a bank sync wrote or adopted ("Same one"), `HAND`
  every other row: typed, imported from a file, a transfer leg, a balance correction. It is the
  line the row's own `synced` field draws (its `external_id` carries the bank's `sfin1:` scheme),
  so the *From your bank* and *Typed by hand* chips can never disagree with the badges on the rows
  they leave. Any other value is `400` naming `source`.
- **`payeeId`.** Only that payee's rows: the payee table's own id, the one each row carries as
  `payeeId` (a payee is matched case-insensitively when a row is saved, rule 5). A payee that is
  not the household's is `404`, like a tag; a malformed id is `400` naming `payeeId`.
- **`dayTotals: [{date, total, currency}]`** in the envelope, one per day on the page, newest
  first. `total` is **every row the filters match on that day**, on this page or another, so a
  day split across two pages shows the same whole-day figure on both and the client never adds
  rows up; `pageTotal` still sums only the page. A string, signed, in the account's currency;
  `total` and `currency` are both `null` when that day's rows are in more than one currency (never
  a converted figure). Empty for an empty page. It is one grouped query over the page's own days
  (at most 200), so a page costs one more statement however many rows, days or payees it holds.

All three compose with every other filter, and with each other.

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

`/transactions`, and the app's landing page — it is the screen somebody opens Nightjar Budget to use.

**The amount is typed unsigned and the direction is a separate choice.** Nobody writing down a £42
shop types a minus sign, and asking them to is how a month of income ends up recorded as spending.
"Money out" is preselected because it is the common case. The choice is drawn as the app's two-way control
(*Money out* / *Money in*, the pills an account balance uses), from tokens in both themes; the phone
uses its segmented button.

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
  person** (0.8.0, owner's decision 1), the reason under the collapsed field (*Suggested: the name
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
- **A row can be money moved to or from an investment** (#161, ADR-0079). "Moved to an
  investment" (money out) or "Came from an investment" (money in) files a row to an `INVESTMENT`
  asset in the same currency. The row keeps any category it had, but is out of every spending and
  income total and never in "Needs a category"; it says **Moved to {name}** or **Came from {name}**
  where the category was. A filed row cannot be paired into a transfer, put in an envelope or linked
  to a bill, and an edit may not flip its direction (`400 validation-failed`, reason
  `investment-move-direction`). Deleting it takes the move with it. See [assets.md](assets.md).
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
- Splitting one transaction across several **envelopes** (only categories, below). An envelope
  owns the whole of a transaction today, and What's left's ownership rule is per transaction.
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
- `TransactionLedgerIT` — `source`, `payeeId` and `dayTotals` (0.9.0): each filter alone and with
  another, `BANK` rows always `synced` and `HAND` rows never, another household's payee `404` and
  its rows in no total, day totals to the cent, a day split across pages, a mixed-currency day,
  the envelope's fields unchanged without the new parameters, and the statement count of a page
  the same for 1 row as for 30 rows on 30 days with 30 payees. `DemoFixtureIT` checks the day
  totals against the demo household's own rows.
- `transactions-data.spec.ts` — `signedAmount` round-tripping, and the amount comparison that
  treats `-42.5` and `-42.5000` as equal without going through a `Number`.
- `transactions.page.spec.ts`, `tools/ui/specs/app/transactions.spec.ts` — the screen in both
  viewports, with axe, including the work-queue filter and the entry form.

## Redesign (A), 0.9.0

Issue #180, ADR-0085. Phase 3 of `../plans/redesign-a.md`. Mockups:
`../plans/redesign-a/transactions-*.png`. Tokens from `design/tokens/warm.css`. **No rule above
changes**: what a row is, how a split adds up, what `planLink` does, "Already recorded?" and every
endpoint stay as they are. What changes is the shape: a day-grouped timeline with **one chip per
row**, and **one detail panel** (desktop) or **sheet** (phone) that holds every action, so the eight
buttons on each row go.

### Layout

- **Desktop (from 64 rem):** header, filter bar, then the timeline (left, flexible) and the detail
  panel (right, `--panel-w`, sticky, `--radius-xl`, `--shadow-3`) when a row is chosen. With none
  chosen the timeline takes the width. `?transaction=<id>` opens the panel on that row (unchanged
  deep link).
- **Phone:** app bar, search field, a sideways-scrolling row of filter chips, the timeline. A tap
  opens the **sheet** (drag handle, up to 92 % of the height, `--radius-xl` top corners); its
  sub-views (*Match*, *Edit*) slide in inside the sheet with a back chevron. The **+** button opens
  *Add spending*.

### Header

`h1` *"Transactions"* (`--font-display`, `--text-display`) and *"Everything that moved in your
accounts, newest first."* (`--ink-2`). Actions as pills: **Move money** (the transfer dialog),
**Pay a card**, **Import a file**, and **Add spending** (primary). On the phone the first three sit
in a **⋯** menu in the app bar. A `VIEWER` sees none of them.

### Last sync line (0.9.1)

Under the lede, once any open account is linked to a bank, one quiet line (`--text-small`,
`--ink-3`) says when Nightjar Budget last reached the banks and which: *"Synced today at 4:01 AM · CITI,
Riverbank"* (*"Synced Dec 28 at 4:01 AM · …"* on another day, *"Not synced yet · …"* before the first
check). It reads only the accounts' `bank` objects (`GET /api/accounts`, already loaded): the newest
`lastSyncedAt`, and each `bankName` once in account order (*"Your bank"* for a link with none). No
new endpoint. A **stale** state takes its place, in `--warning` with a clock icon and **See Bank
connections** (`/bank-connections`), the first that applies:

1. any linked account's `checkFailing` (rule 33b's `BankCheck`): *"Couldn't reach Riverbank since Dec
   27, 2026."* (the oldest last good check of the failing ones), or *"Couldn't reach Riverbank yet."*;
2. any `quietSince` (rule 33f): *"CITI hasn't sent anything new since Dec 25, 2026."* (*"haven't"*
   for two or more, the oldest date).

A household with no linked account sees nothing; a `VIEWER` sees the line too. Web:
`bank/data/sync-summary.ts`; phone: `bank/domain/sync_summary.dart` and `_SyncLine` under the
Transactions header, the same sentences and order.

### Filters

A search field (*"Search payees and notes"*, `search`) and chips: **Needs a category · 3**
(`uncategorised=true`; the count is that query's `totalElements`), **From your bank** and **Typed by
hand** (`source=BANK|HAND`, one at a time, pressing the one on turns it off; `?source=BANK|HAND`
opens on it; **Clear filters** clears it; not drawn on a server that sends no `dayTotals`, which would
ignore `source`), **All accounts** (`accountId`), the month (`from`/`to`; default the current month), and **More** (category,
tag). An active chip is `--brand-soft` with `--brand` text and a check. No results: *"Nothing matches
these filters."* and **Clear filters**.

### The nightjar note

When `uncategorised` has rows: `mascot-calm.svg` (`--mascot-sm`) on `--brand-softer`, *"3 transactions need
a category"*, and *"Pick one. Nightjar Budget can remember the shop for next time."* Tapping it applies
the Needs a category filter. Hidden at zero.

### The timeline

`GET /api/transactions` with the filters, newest first, paged as today. Rows are grouped **by `date`**
under a day header (`--text-small`, `--weight-bold`): *"Today · Thursday, Aug 20"*, *"Yesterday ·
Wednesday, Aug 19"*, then *"Tuesday, Aug 18"*. Each day's rows sit on one `--surface` card
(`--radius-lg`, `--shadow-1`), divided by `--line`. The header's right end is the **day total** from the envelope's `dayTotals`,
matched by date and signed as a row is (*−$92.15*, *+$1,750.00*), read as *"Total for the day"*. A
mixed-currency day (`null`) or an older server (no `dayTotals`) draws none; the client never adds
rows up. At the end: *"That's everything since
August 1."* and **Show July** (adds the month before to what is shown: `from` moves back a month, `to` stays, and the end line keeps offering the month before that), or **Show more** while pages remain.

**A row** (at least `--touch-lg` tall, the whole row one button that opens the panel):

- **Avatar** (`--avatar-md`): the category's icon, else the payee monogram (`design/README.md`,
  *Monograms* and *Category icons*). Corner badge (`--avatar-badge`): a link on `--bank-soft` when
  `synced`, a pencil on `--by-hand-soft` when not. A transfer shows `repeat`; a balance correction
  `pencil` on `--surface-sunk`.
- **Title**: `payeeName` (its own `dir="auto"` element), `--text-body-lg`, `--weight-medium`.
- **One chip**, the first that applies:
  1. a question about this row, from the *Needs you* sources joined by id: *"Is it the Phone bill?"*
     (a `GET /api/bill-matches` ask with this `transactionId`), *"Already typed this?"* (a
     `GET /api/bank-matches` question for this row), *"Which account paid this?"* (a
     `GET /api/bank-pairs` question) — `--accent-soft`, `--accent-ink`, sparkle icon;
  2. *"Card payment · waiting for your bank account"* (a `bank-pairs` `waiting` row; *"Waiting for
     the payment from your bank"* before 0.9.1) — `--warning-soft`;
  3. *"Needs a category"* when `categoryId` is null, there are no `splits` and it is not a transfer
     — `--accent-soft`, tag icon;
  4. what it fulfils: *"Paid Cleaner bill"* (`bill`), *"Groceries envelope"* (`envelope`), *"Salary
     received"* (`income`), *"Paid Visa"* (`debt`), *"Set aside for Japan"* (`goal`), *"Split:
     Utilities, Transport"* (`splits`, at most two names then *"+1"*) — `--positive-soft` with a
     check for paid and received, `--brand-soft` for the rest;
  5. otherwise no chip: the category name is the first item of the meta line.
- **Meta line** (`--text-small`, `--ink-3`), dot-separated, one fact per item: `accountName` (when
  not filtered to one account), *"Pending"* when `status` is `PENDING`, *"Matched by Nightjar Budget"*
  while the row is in `bill-matches` `marked` or `bank-pairs` `paired`, the `note`, then each tag as
  an outlined chip.
- **Amount** (right, `--numeric`): money out *−$92.15* in `--ink`, money in *+$3,200.00* in
  `--weight-bold`. Currency code after it when not the household's.

**A transfer is one row** when both legs (`transfer: true`, same `transferGroupId`) are on the page:
title *"Moved to Emergency Fund"*, meta *"Everyday Checking → Emergency Fund · Between your
accounts"*, amount *$500.00* with *"moved"* under it, no sign. A cross-currency transfer shows both
amounts (`GET /api/transfers/{id}`, `sent`, `received`). Filtered to one account, or with the other
leg off the page, the leg shows alone with its sign and *"Moved to …"* / *"Moved from …"*.

### The detail panel (desktop) and sheet (phone)

The same content in both. Read from the row and `GET /api/transactions/{id}`.

1. **Header**: `--avatar-lg`, the payee (`--font-display`, `--text-heading`), the amount
   (`--font-display`, `--text-title`), and *"Today · Everyday Checking •4417"* (`date`,
   `accountName`, `lastFour` from `GET /api/accounts`).
2. **Where it came from**, one box:
   - `synced`: `--bank-soft`, link icon. *"Synced from CITI · checked today at 6:00 AM."* (0.9.1:
     the account's `bank.bankName`, else *"your bank"*; the check from `bank.lastSyncedAt`, *"checked
     Dec 28 at …"* on another day, left out before the first check); when pending, *"Still pending.
     The amount may change when it clears."*; and, for a card payment waiting for its bank side
     (`bank-pairs` `waiting`, state `WAITING`), *"Nightjar Budget pairs it on its own when the payment
     leaving your bank account syncs. If nothing matches within 5 days, it asks you on {askFrom}."*
     The 5 is `PairMatcher.WINDOW_DAYS`; the date is the server's `askFrom` (row date + 6).
   - not `synced`: `--by-hand-soft`, pencil icon, *"Typed by hand."*

   For a writer the box ends in **Edit** (the edit form, as row 6 opens it) and **Delete** (the
   same confirmation and `DELETE /api/transactions/{id}` as Edit's footer), as a transfer leg's box
   does. A `VIEWER` sees neither.
3. **What was it?** Up to two category chips the payee was filed under before, then **Other…** (the
   category picker). The chips come from `GET /api/transactions?payeeId=<row.payeeId>&size=20`, read when the panel
   opens on the row: the distinct categories of the payee's other rows, newest first, never the
   row's current one, named from the category list (an archived one is skipped). Picking one sends
   the edit form's own write, `PATCH {version, categoryId}`, so a synced row's amount, date and
   account are never sent. None for a row with no payee, a split row or one moved to an investment,
   and none for a `VIEWER`. **Always file {payee} here** is a switch; on save it creates a rule
   (`POST /api/rules`, ADR-0076: new rows only). *Deferred.*
4. **Put in an envelope** · *"Groceries has $116.70 left"* (that month's envelope for the row's
   category, from `GET /api/envelopes?period=`, `remaining`), else *"Choose an envelope"*. Opens the
   existing put-in-envelope list. Hidden for money in and other currencies (unchanged rule).
5. **Match to a bill or debt** · the server's `suggested` candidate from
   `GET /api/transactions/{id}/plan-candidates`, *"Looks like Electricity, due Aug 18"*, else
   *"Nothing due near this date"*. Opens **Match**. For money in (0.10.2) it is **Match to a
   paycheck** · *"Maybe Salary, Dec 30"* for the suggestion, else the nearest paycheck listed, else
   *"Maybe Bonus, Dec 3 (received)"* for one already received this deposit could replace, else *"No
   paychecks near this date"*; it never says nothing is near while the list holds one (`bills-and-income.md`, "Matching a bank deposit to income").
6. **Split, tags or a note** · *"Optional"*, or what is set (*"2 parts · 2 tags"*). Opens **Edit**.

Rows 3–6 are hidden when the row is a transfer leg or a balance correction; the box says what it is.
A `VIEWER` sees rows 1–2 and the facts of 3–6 as plain text, with no chips, switches or chevrons.

**Match** (*"What did this pay?"*): the row's payee, date, account and amount, then the candidates
the panel's read returned. *"Bills due within a week"*: each `billName`, *"Due Aug 14"*, the
expected amount or *"usually $98–$142"* (`expectedAmount` ± `tolerance` as the server sends it), a
*Suggested* tag on `suggested`, an *Overdue* chip on `overdue`. A bill tied to a debt says *"Pays the
Car loan"* (`debtName`). *Remember this for {payee}* (a switch, `rememberRule`). The note under the
answer says what it does, from the existing words: *"The bill is marked paid by this charge. No new
money is recorded."* Answers: **Mark {bill} paid** (primary; `POST /api/transactions/{id}/plan-link`)
and **It's not a bill** (closes Match; nothing is written). *"Or a debt payment"*, for a `synced`
money-out row only: open debts with no bill paying them (`GET /api/debts`), each *"Owes $6,180.00 ·
minimum $185.00"* (`balance`, `minimumPayment`); choosing one opens the existing *Log a payment*
sheet with this row offered as *Use the bank's row* (`bank-connections.md` rule 30), so the payment
uses the row instead of recording a second one. No endpoint changes. For a typed row the group is
hidden, as *Use the bank's row* only offers bank rows.

**Edit**: for a `synced` row, a `--bank-soft` note: *"The amount, date and account come from your
bank."* and those three show as text with a lock icon. Then the existing split editor (*Split
between categories*, *Undo split*, a row per part with category and amount, *Add a part*, its
running check *"Adds up: $128.30 of $128.30"* with a check chip when it does), **Tags** (chips and
*Add tag*), **Note**. A typed row edits amount, account and date too. Footer: a delete icon button
(confirms first), **Cancel**, **Save** (primary). A `409` keeps every field and shows the error at
the top. *The lock is a client rule*: the server accepts an amount or date change on a synced row
today (only an action's amend is refused, `409 bank-row-fixed`). Whether the server should refuse it
too is an owner decision in the plan.

### Add spending

A sheet from the right (desktop) or the bottom (phone), title *"Add spending"*.

- **Money out / Money in** (the existing two-way control).
- **How much?** — one large currency field (`--font-body`, `--text-title`, `--numeric`, `--touch-lg`).
- **Where?** (*"From?"* for money in) — the payee field (datalist from `payee-suggestions`, as today).
  Under it, up to three payees from the rows already loaded, as chips with their avatar.
- **Which envelope?** (money out) — a chip per open envelope, *"Groceries · $116.70 left"* (`name`,
  `remaining`), then **None**. Hidden when the month has none.
- **Paid with** (*"Into"* for money in) and **When** — the account (preselected as today, with
  *"Last one you used"*) and the date (*Today*).
- **Pays a bill** / **Paycheck** — when the server suggests one it is chosen for the person (the
  rule above) and shows as one line, *"Pays the Phone bill · Suggested · Change"*. Otherwise it sits
  inside the disclosure.
- **+ Category, note, tags or split** — a disclosure with the rest of the existing form.
- **Save** (full-width primary). "Already recorded?" runs first, as today.

### States

- **Loading:** three day groups of `--surface-sunk` rows. **Error:** *"Couldn't load your
  transactions."* and **Try again**, page level; the panel keeps its own error.
- **Empty** (no rows at all): *"Nothing here yet"* and *"Add what you spend as it happens, or let
  your bank fill it in."* with **Add spending**, **Link a bank** (where bank connections are in use)
  and **Import a file**. A `VIEWER` sees the sentence only.
- **VIEWER:** the timeline and a read-only panel; no header actions, no +, no Save.

### Accessibility

Each day is a `section` with its header as `h2`; rows are a list. A row's accessible name reads the
payee, the amount with its sign in words, the chip and the date (*"Greenfield Market, minus $92.15,
needs a category, today"*). The panel is a `complementary` region that takes focus when it opens;
Escape closes it and returns focus to the row. The sheet is a modal with a focus trap. Chips carry
an icon and words; the avatar and its badge are `aria-hidden`.

### Phone

`transactions_screen.dart`, `ledger_row.dart` and `transaction_sheet.dart` take the same shape: the
row widget draws the avatar, one chip and the meta line; tapping opens a `DraggableScrollableSheet`
with the panel's content; *Add spending* is the existing entry sheet reordered as above. Same copy
keys.

### Tests

Web specs and Flutter widget tests: the chip priority (one test per rung); a transfer collapses to
one row and splits apart under an account filter; the panel's rows read the right endpoints and hide
for a transfer; a `VIEWER` panel has no controls; the synced lock; *Add spending*'s suggested
plan-link line. Goldens: list, panel, match, edit, add, empty, light and dark, both widths.
`tools/ui/specs/app/transactions*.spec.ts`, `splits-and-tags.spec.ts` and `plan-link*.spec.ts` move
to the panel. User guide: *record-a-transaction*, *give-a-transaction-a-category*,
*split-a-transaction-across-categories*, *tag-your-transactions*, *link-a-transaction-to-a-bill-or-paycheck*
are recaptured.

### As built (phase 3)

What shipped, and where it differs from the plan above. Every write calls the endpoint it called
before the redesign; nothing on the server changed.

- **The default month is the whole month**, `from` the first and `to` the last day, on both
  clients. **Needs a category** is the whole queue: turning it on drops the dates, turning it off
  brings the month back. Its count is `GET /api/transactions?uncategorised=true&page=0` alone,
  whatever else is filtered, so the chip and the nightjar note agree. An `?accountId`, `?tagId` or
  `?filter=uncategorised` link opens on every date.
- **The page total and the pager are gone.** **Show more** reads the next page and keeps the rows
  above it; the tag total stays.
- **Where the old row buttons went:**

  | Old button on the row             | Now                                                                  |
  | --------------------------------- | -------------------------------------------------------------------- |
  | Add a category                    | panel row *What was it?* → **Other…** (the entry form)               |
  | Put in envelope                   | panel row *Put in an envelope*                                       |
  | Link to a bill / paycheck         | panel row *Match to a bill or debt* → Match                          |
  | Edit                              | **Edit** in the box under the header; *Split, tags or a note* too    |
  | Mark cleared                      | the *Typed by hand* box, while pending                               |
  | This is a transfer…               | the panel's foot                                                     |
  | Delete                            | **Delete** in that box; Edit's footer too (both confirm first)       |
  | Transfer leg: Edit, Split, Delete | the panel's transfer box; a correction's Edit and Delete in its box |

  Moved to an investment / *Not a move* stay as panel rows on the phone, as before.
- **API gaps 4 to 6 are built on the web and the phone** (0.9.0, "Source, payee and day totals"
  above): the day total on each day header, the *From your bank* / *Typed by hand* chips, and *What
  was it?*'s two category chips. On the phone a chip's pick goes through the edit form's own
  `TransactionsWriter.update`, so its patch is the form's; the phone has no `?source=` address to
  open on. Only **Always file {payee} here** is deferred: Edit keeps its *Create a rule from
  this row* link, which does the same through `POST /api/rules`.
- **Match's *Or a debt payment* group is not built yet.** Edit's existing *Match to a bill or debt*
  (MatchToBill) still records a debt payment against a row.
- **The synced lock** hides amount, date, account and direction behind *"The amount, date and account
  come from your bank."* and **Change it anyway**. Left locked, a save sends none of them.
- **Phone:** Match and Edit open as their own sheets from the detail sheet rather than sliding in
  inside it. *Add spending*'s suggested bill shows through the plan-link field's own prefill, not a
  one-line summary. Move money, Pay a card and Import a file sit in the **⋯** menu.
- **Focus:** closing the panel puts focus back on the row it opened from.
