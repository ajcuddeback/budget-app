# Feature: Bills and income

> From 0.9.0 this page is the **Bills & income** tab of the **Budget** place (mobile-app.md,
> *Redesign (A)*). Its route `/bills` is unchanged; `/budget` now opens *This month*, the envelopes,
> the place's first tab. The page's title is *Bills & income* too (`bills.title`, `title.bills`).

- **Slice:** 7
- **Status:** Shipped. **Amended by slice 10** — `left` lost a fourth term — and **by slice 11**,
  which took a fifth, the goals; see [What is left to spend](#what-is-left-to-spend)
- **Depends on:** categories (4), transactions (5), envelopes (6)
- **Related:** ADR-0025 (bills are occurrences), ADR-0032 (occurrences are projected), ADR-0044
  (income projects paychecks, terms are effective-dated), ADR-0006,
  `debt-plan.md` (slice 10) and `goals.md` (slice 11), which each changed this page's headline
  figure
- **Designs:** `design/canvas/` — the Bills & Income page, bills and income blocks with envelopes
  beneath them

## Purpose

Bills and income are the **predictable** half of a household's money: what arrives on a schedule,
and what leaves on a date. Together with envelopes — the unpredictable half, slice 6 — they answer
the only question the page exists for:

> **What is left to spend this month?**

That figure is income, minus the month's bills, minus what is set aside in envelopes, minus the
debt minimums that are not already a bill row, minus what the month's goals set aside. It is one
subtraction and the page leads with it.

**Slice 10 added the fourth term**, which changed a figure that had already shipped — the owner's
decision, recorded in `debt-plan.md`. See [What is left to spend](#what-is-left-to-spend) for why
it is the *not-already-a-bill* minimums and not all of them.

**Slice 11 added the fifth**, the goals (`goals.md`, decision 2), and changed the figure again. Each
goal counts the greater of what its plan asks of the month and what was recorded against it, so
setting money aside never makes the figure go up.

**Bills count whether or not they are paid.** Rent that has already gone is not money still
available, so subtracting only the unpaid ones would make "what's left" _rise_ every time somebody
ticked a bill off — the figure would be most optimistic on the day the household had least left.
A paid occurrence contributes what was really paid; an unpaid one contributes what is budgeted; a
skipped one contributes nothing. The outstanding figure is reported alongside, so the page can say
"£340 of £1,200 still to pay" without that being the figure it leads with.

## User stories

- As a member, I want my rent and my phone bill listed before they are due, so nothing surprises
  me.
- As a member, I want to tick a bill off as I pay it, without connecting anything to a bank.
- As a member, I want to record that I paid **more** than I budgeted, and keep both numbers.
- As a member, I want to skip a bill in a month it does not apply, without deleting it.
- As a member, I want to see what is left after the predictable things are accounted for.

## Rules and behaviour

### What is left to spend

```
left = income − bills − envelopesAllocated − debtMinimumsNotInBills − goalsSetAside
              − overPlan − notInPlan − movedToInvestments
```

The last two terms arrived with ADR-0064 (#108): What's left counts what was spent past the plan. See
**Over plan and not in your plan** below.

### Committed this month

ADR-0049. The page states the same subtraction as one figure and its parts:

```
committed           = billsExcludingDebts + envelopesAllocated + debtPayments + goalsSetAside
                    + overPlan + notInPlan + movedToInvestments
left                = income − committed
debtPayments        = debtMinimumsNotInBills + Σ month amount of each moved bill
billsExcludingDebts = bills − Σ month amount of each moved bill
```

Since #161, `committed` also carries **`movedToInvestments`**: this month's base-currency money moved
to investments, net of money taken out, never below zero (ADR-0079). Those rows are left out of
`notInPlan`, so they count once. Both clients show it as **Moved to investments** only when it is
above zero, and an older client ignores the field.

- **A moved bill** is one this month's `bills` term carries (a non-skipped occurrence) and that an
  unarchived, unpaid debt in the base currency names as its `bill_id`. Those are exactly the debts
  `debtMinimumsNotInBills` leaves out. It moves at what `bills` counted for it, paid at what was
  paid, so `committed` and `left` are unchanged to the cent. A bill linked to any other debt stays
  under Bills.
- **Debt payments lists every unarchived, unpaid base-currency debt**: a moved bill's debt at the
  bill's amount, named with the bill, and every other at its minimum.
- **Each line has a breakdown** (`breakdown.bills`, `.envelopes`, `.debtPayments`, `.goals`): its
  `amount`, the `items` that make it up (each `id`, `name`, `amount`, and for a debt payment the
  `billId` and `billName`), and `notCounted`: items of that kind that add nothing, each with a
  `reason`. Items sum to the line.

| Line          | `NOTHING_THIS_MONTH`                                                    | `OTHER_CURRENCY`      | `ARCHIVED`         |
| ------------- | ----------------------------------------------------------------------- | --------------------- | ------------------ |
| Bills         | listed, and nothing due or every date skipped                           | —                     | a retired bill     |
| Envelopes     | an amount of zero; or none this month, listing the latest earlier month's and each repeat that starts later (`repeatsFrom`) | — | an archived one |
| Debt payments | a minimum of zero and no bill moved                                     | a debt in another one | an archived debt   |
| Goals         | the month's share is zero (no plan yet, a plan from a later month, reached) | a goal in another one | an archived goal |

- **A $0 line with `notCounted` says why**, each item with its reason and a link to where it is
  changed: a bill on this page, `/envelopes`, the debt's page, the goal's page. A $0 line with
  nothing behind it says nothing more. The Envelopes line links to `/envelopes?period=` its month
  and, at $0, says *"No envelopes for December. Groceries repeats from January"* (a repeat's
  `repeatsFrom`) or *"No envelopes for December — add one"*.
- **The fields are new and optional.** `bills`, `envelopesAllocated`, `debtMinimumsNotInBills`,
  `goalsSetAside` and `left` keep their meaning, so an older phone shows what it showed.

### Over plan and not in your plan (ADR-0064, #108)

`left` used to use only the plan, so spending past it changed nothing. Two terms now count it:

```
overPlan(P)  = Σ max(0, spent − allocated) over unarchived envelopes of P
             + Σ spent over archived envelopes of P
notInPlan(P) = max(0, unplanned(P) − goalWithdrawals(P))
```

- **Bills do not change.** A paid occurrence already counts what was paid, so a bill paid $200 over
  its amount already lowers `left`, and once it is paid, money under its amount is free.
- **Envelopes count `max(allocated, spent)`.** The Envelopes line stays `allocated`; `overPlan` is
  the rest. An envelope with $50 spent of $200 still counts $200: underspending never raises `left`
  before the month ends, the rule goals use. `spent` is the sum of the envelope's entries. All
  spending from an archived envelope counts, because its allocation counts nothing.
- **`unplanned` is the check-in's unbudgeted spending over the month, one definition**
  (`UnplannedSpending`, `weekly-check-in.md` decision 2). **A category is a label and carries no
  logic (#111): only ownership counts.** An outflow counts when it is in a base-currency account of
  any type, dated in the month, not a transfer, and owned by no envelope entry, bill occurrence,
  debt payment, goal contribution or paycheck. A card payment is a transfer and never counts, so an
  envelope spend on a card and then the payment count once, as the entry. A $150 fee filed under
  Other counts $150 whatever a bill in Other has done. **Inflows are not netted**: without
  categories a refund cannot be told from an unmarked paycheck, and netting the paycheck would
  overstate what is left. So a refund of an unplanned purchase does not reduce the figure.
- **Money out for an asset counts and money in does not.** Gold bought from checking is a row no
  plan record owns and reduces spendable cash, so it counts. The sale of an asset is money in and is
  ignored.
- **Interest and fees on a card that is a debt in the plan are not counted**: the debt's payments
  carry them. The card must be unarchived, in the base currency, not paid off, and read from its
  account. On any other card they count.
- **No category is left out.** `breakdown.notInPlan.notCounted` is always empty and `refunds` is
  always 0; both stay in the response, and `COVERED_BY_PLAN` stays a known reason, so older clients
  keep parsing. A bill's payment not yet marked paid (or attached) counts as unplanned until it is,
  next to the bill's own amount: marking it paid attaches it and it leaves.
- **Goal withdrawals offset it.** Money taken out of a goal pays for spending, so it is subtracted
  and the result never goes below zero.
- **Income is unchanged.** Money coming in does not raise `left` here.
- **Both terms are in `committed`**, so `income − committed = left` still holds to the cent.
  `left` and `committed` keep their names and now include the two terms, so a household that has
  spent past its plan sees a lower figure than before the upgrade. The two fields are new and
  optional, and every other field keeps its meaning.
- **`breakdown.overPlan`** has the `amount` and its `items`: each envelope's `id`, `name`,
  `allocated`, `spent`, `amount` and whether it is `archived`. **`breakdown.notInPlan`** has the
  `amount`, the 50 largest outflows (`transactionId`, `date`, `payeeName`, `accountName`, `amount`),
  `itemCount`, `truncated`, `refunds`, `goalWithdrawals` and `notCounted`.
- **Known gaps.** A typed envelope entry plus the same purchase imported unfiled double-counts until
  the imported row is linked as the entry.

**On the web** (#108): the Committed list gains *Spent past envelopes* (each envelope as name, "spent X of Y", the amount over, archived marked) and *Spent outside your plan* (date, payee, account, amount, each linked to `/transactions?transaction=`, "and N more" when truncated, and goal withdrawals as a netting line). Since #111 neither client renders `refunds` or the not-counted list under it, which the server now always sends as 0 and empty. Each shows only when present and above zero, so an older server renders as before. The planner comparison shows both as rows when either side is not zero.

**A short month says why** (#108): when What's left is below zero but income covers the plan without
the two new terms (`income − (committed − overPlan − notInPlan) ≥ 0`), the note reads *You've spent
past your plan this month.* instead of *Income doesn't cover your bills and set-asides this month.*
The one netting line reads *Less money taken from goals*. Both clients.

**On the phone** (#108): the same two lines, same copy, from the same keys, in
`mobile/lib/features/bills/presentation/committed_parts.dart` — the Budget tab's committed list
gains *Spent past envelopes* and *Spent outside your plan* under the four parts, each opening its
items. Home shows the one `income − committed` sentence as it always did, so the terms reach it
through that figure. A transaction row opens the ledger focused on it (`ledgerFocusProvider`, the
route *Paid from…* uses). Both lines appear only when the field is present and its amount is above
zero, and an unknown `notCounted` reason on the other parts shows the name alone. Amounts sit at the row's end. The
Planner card shows both as rows beside the other parts.

**The fifth term arrived with slice 11** (`goals.md`, decision 2):

```
goalsSetAside(P) = Σ max(planned(g, P), recorded(g, P))   over unarchived, base-currency goals
```

- **Planned £110 and recorded £50 still counts £110.** The month is not over and the other £60 is
  spoken for. This is the same reason bills count whether or not they are paid.
- **A £200 top-up above a £110 plan counts £200.** Money moved towards a goal is not free to spend.
- **A withdrawal never raises it.** `max(110, −500)` is 110. The spending a withdrawal pays for is
  not in this figure either, so raising `left` by it would report money as free that has gone.
- **A goal's starting amount is in no month**, because it was set aside before tracking began.
- **A goal that began the month already reached** counts only what was recorded, from the month
  after the one it was reached in.
- **Archived goals and goals in another currency count nothing**, the rules envelopes and `owed`
  already follow. Archiving a goal therefore makes `left` rise, and the goals page says so.
- **A household with no goals has a fifth term of zero**, so every figure from before slice 11 is
  unchanged for it. That is the property that made this a safe change to a shipped figure, as it was
  for slice 10.

**Slice 14 changed the fifth term again** (`weekly-check-in.md`, decision 6). A contribution a
completed weekly check-in records carries provenance `CHECK_IN` and counts **on top of** the plan:

```
goalsSetAside(P) = Σ ( max(planned(g, P), recordedOther(g, P)) + recordedCheckIn(g, P) )
```

With the slice 11 rule, a $63 surplus against a $110 plan with nothing yet recorded would still
count $110, so the surplus would not leave the figure until the rest of the plan was recorded.
**A household with no `CHECK_IN` contributions gets a fifth term unchanged to the cent**:
`GoalProjectionTest` proves it for every recorded figure, withdrawals included, and the whole
slice 11 suite passes unchanged. A `CHECK_IN` debt payment does not touch `left`; it comes off the
check-in's own `free(M)` instead.

**Bill rows show their mappings.** `GET /api/bills` gains `mappings` per bill (a charge rule's
`ruleId`, `payeeName`, `accountId`, `accountName`, `accountLastFour`), and the page shows each as
*"Mapped · COMCAST XFINITY · Northbank •4412 · exact match"* with **Unmap** for an `OWNER` or
`MEMBER`.

The two halves read one object. `PeriodSummaryService` asks `GoalService.setAsideFor` once, and the
`goalsSetAside` it reports is the same `Money` it subtracts. `GoalService` computes each goal's
share with `GoalLedger.monthContribution`, which is also what `/goals` reads for "this month". So
the term on this page, the term taken off `left`, and the line on the goal's own page cannot be
three readings of two definitions. That is the `docs/memory/gotchas.md` lesson slice 10 paid for.

**The debt plan's extra is committed and comes off `left`** (ADR-0052): `debtPlanExtra` is
`monthlyAmount − Σ minimums` for the plan's own debts in the base currency, or `null` with no plan or
one below its minimums. It is its own row, *Debt plan extra*, in the Debt payments line, and a month
that cannot pay it reads as a negative `left`. `debtPlanExtraExceedsLeft` is always `false`.

The fourth term arrived with slice 10 (`debt-plan.md`, decision 2) and is the part of the debt
minimums **not already carried by a bill row**. A card's or a car loan's minimum is frequently also
a bill — *"the car payment is its bill row"* — and subtracting all of them would count that one
twice. The designs' own figures are minimums of 185, 342 and 118: 645 in all, of which only
185 + 118 = **303** is new, because the 342 is already one of the bill rows.

The link is **explicit, never inferred**: `debts.bill_id` names the bill, set by the household.
Matching a debt to a bill by name, amount or category would be guessing — the same refusal this
page already makes about matching bills to envelopes.

The term asks whether **this month's `bills` figure already carries that bill**, not merely whether
the link exists. The set is read off the same `BillsForPeriod` the `bills` term is summed from, so
the two cannot disagree. Three ways they used to: a **retired** bill projects no occurrences; a
**yearly** bill projects none in eleven months out of twelve; a **skipped** occurrence is excluded
from the total by name. In each case the debt's link survives, so treating it as covered would
count that minimum in neither term and this page's headline would rise by it.

So retiring, skipping, or simply not being due this month all move the car payment's 342 out of
`bills` and into `debtMinimumsNotInBills`, and `left` does not move. Deleting the bill does the
same thing by a different route — the link is nulled. And in June, when the yearly bill *is* due,
the 342 moves back the other way, and `left` still does not move.

Three consequences, all of them visible rather than hidden:

- **The figure fell when slice 10 shipped**, for any household with a debt whose minimum is not a
  bill. That is the point: the money was already committed and the page was not saying so.
- **Deleting a bill that a debt is linked to makes `left` fall further.** The link is nulled
  (`ON DELETE SET NULL (bill_id)`), so that minimum starts counting here instead. Correct and
  surprising, which is why the page says why.
- **`owed` is not part of the subtraction.** It is the total debt balance — a balance, not a
  monthly commitment — and taking it off would tell a household owing £26,000 that it has nothing
  to spend this month. It is reported for the **Owed** card and nothing else.

`owed` and `debtMinimums` cover the household's base currency only; a combined figure across
currencies would need a rate the instance may not have (ADR-0022). `debtCount` spans every
currency, because a count needs none.

### A bill is a plan, not a transaction

ADR-0025, amended by ADR-0045. Marking a bill paid records a **plan** fact; only a real
transaction is ever income or expense. It writes a transaction only when the person names the
account it was **Paid from**: then the payment and a spending transaction (payee the bill's name,
category the bill's) are written in one save and linked, and undoing the payment deletes it
(`money-flow.md`, "Linked pairs"). The app never decides on its own that money moved.

### A bill says which account it is paid from

A bill has an optional **Paid from** account (`paidFromAccountId`, `V31`): any of the household's
accounts in its base currency, a card included. Setting it to another household's account is a
`404`, to one in another currency a `400 validation-failed` (`currency-mismatch`), and to an
archived one a `409 account-archived`.

- **Mark paid preselects it**, ahead of the account this person last paid a bill from, and the
  payment sheet can change it for that one payment. A paid occurrence keeps the account its
  transaction is really in (`OccurrenceResponse.paidFromAccountId`), whatever the bill says later.
- **An archived account keeps showing**, marked archived (`paidFromAccountArchived`). The next
  Mark paid opens the payment sheet with no account chosen and asks for another one.
- **The Bills page shows it per bill and filters by it.** `GET /api/bills` adds `byAccount`: per
  account, the bills paid from it and what they come to this month by the same rule as `total`
  (*"On CITI: Netflix, Spotify, Phone · $187.00 this month"*).
- **A bill paid on a card becomes a card item**, unpaid until the card is paid (`money-flow.md`,
  "Card items"), and the card's page lists the bills charged to it. What's left is unchanged: the
  bill counts once, as a bill, whatever account pays it.
- Deleting the account clears the bill's link (`ON DELETE SET NULL (paid_from_account_id)`).
  Upgrading gives every existing bill none, so nothing changes until a household sets one.

### A bill can pay off a debt, set up from the bill

The bill form has **This bill pays off a debt** (`paysOffDebt` on `POST` and `PATCH
/api/bills`), so the amount is entered once and the link stays explicit (`debt-plan.md`, "The
minimum is counted once"). Exactly one of:

- **Create the debt now** (`create`): the debt is made from the bill — its name (editable), a
  minimum equal to the bill's amount, the household's currency, and its payment day from the
  bill's schedule, because a linked debt pays on its bill's next occurrence. The household adds
  the **type**, the **balance** with the date it was true, and the **APR**; the debt's own rules
  apply as for `POST /api/debts`.
- **Link an existing debt** (`debtId`): one of the household's (`404` otherwise), not paid off
  (`409 debt-paid-off`), not a card that takes its balance from its ledger, and not already paid
  by another bill (`409 conflict`). A bill already paying a debt refuses a second (`409`).

The bill and the debt are written in **one transaction**: a refused debt leaves no bill behind.
A `VIEWER` can do neither (`403`). `GET /api/bills` reports the linked debt per bill (`debtId`,
`debtName`), and the form then names it rather than offering the choice again; unlinking stays on
the debt.

### Where to pay

A bill and a debt each take an optional **Where to pay** web address (`payUrl`, `V32`). It shows
as *"Pay at autofin.com ↗"* on the bill's row, the debt's page, Home's Coming up and the check-in's
bills step. A linked bill and debt share it when only one has it: responses carry the stored
`payUrl` and the one to show, `payAtUrl` with its `payAtHost`.

- **Only `https://`**, or `http://` to a local or private host: `localhost`, a single-label name, a
  name ending `.local`, `.lan`, `.internal` or `.home.arpa`, or a loopback, private or link-local
  IP literal. An IPv4 literal counts only in its plain form, four decimal numbers with no leading
  zero. A browser reads `010.8.8.8` as octal, and `167772161` or `0x0a.0.0.1` as numbers, so it
  can land on a public address. Over `http` those spellings are refused, and so is any host whose
  last label is a number. Never `javascript:`, `data:`, `file:` or anything else, and never with a
  user name or password in it. Checked at the edge by `@PayUrl` with `java.net.URI` (not a prefix regex),
  at most 2,048 characters; `400 validation-failed` names the field. No name is looked up.
- **The visible text is the host** (a leading `www.` dropped), never the address itself.
- **The server never fetches it**: no preview, no favicon, no check that it exists.
- The web opens it with `target="_blank" rel="noopener noreferrer"`, bound through Angular with no
  `innerHTML` or `bypassSecurityTrust`. The phone opens it in the external browser, never an
  in-app web view, and only for `https` or `http`.
- A `VIEWER` sees it and cannot change it. Upgrading leaves every bill and debt with none.

### Occurrences are projected, not generated

ADR-0032. Reading a period computes each active bill's occurrences from its schedule; nothing is
written. Recording a status writes a row, keyed on `(billId, dueDate)`. There is **no job and no
scheduler**, so an instance that was switched off for a month is not wrong when it comes back.

A period nobody has touched reads exactly like one where every occurrence is still `DUE`.

The key is the **due date**, not the month: a weekly bill falls four or five times in a month and
each payment is ticked off separately. ADR-0032 also sets out how a period that was settled before
the schedule changed is read back.

### A bill starts on a date

A bill has an optional **Starts on** date (`startDate`), for every cadence. It projects no
occurrence before it, so a bill starting next month adds nothing to this month: not to the bills
total, `left`, the check-in or Home's Coming up. An `IRREGULAR` bill refuses a new record dated
before it (`404`, as for any date the bill cannot fall on).

- **A fortnightly bill's counting-from date is its first payment**, and the forms label it
  **First payment**. Whenever a fortnightly schedule is created or changed, or its start date is
  sent, the start date becomes the later of the one sent and that first payment; a schedule change
  that sends no start date moves the start to the new first payment, earlier included (#210, so a
  first payment moved back is not hidden by the old one). So every other
  Thursday counted from 24 December 2026 has nothing in November or on 10 December. On web and
  phone the first payment also sets the weekday.
- **A recorded occurrence is never removed by a start date.** One dated before it (paid,
  skipped, or linked to a transaction) is still listed, counted as before, and marked
  `beforeStart` — *"From before this bill started on 24 Dec · still counted"*. A skipped one says
  it in one chip, *"Before this bill started · not counted"*, in place of its status, source and
  "not counted this month" (0.8.2: the AutoFin loan's 10 December read *Skipped*, *Recorded before
  it starts on Dec 24, 2026 · kept*, *You recorded this* and *not counted this month* at once).
  It never takes the place of an occurrence on or after the start date, and a link never lands on
  one: the candidates leave it out, and a settled date refuses an attach (`409`).
- **Upgrading** (`V30`) gives existing bills no start date, except a fortnightly bill whose
  anchor is still in the future, which takes the anchor: that is the only case whose occurrences
  change, and they are the ones the bill was never due on.

### A bill ends on a date (#85, 0.7.0)

*"The gym stops in June."* A bill has an optional **Ends on** date (`endDate`, `V71`), for every
cadence except one-time (a one-time item's date is its own end, so it takes none). It projects no
occurrence after it: not on the Budget page, not in the bills total, `left`, the check-in, Home's
Coming up, a card's reminders or the Planner. Set when adding or editing, moved, or removed (an
empty field) like the start date. An `IRREGULAR` bill refuses a new record dated after it (`404`, as
for any date the bill cannot fall on).

- **Not retiring.** Retire stops a bill at once and hides every occurrence nobody recorded, past ones
  included. An end date keeps the bill `active` and every occurrence on or before it, so the months
  before it read exactly as they did. Retire and Restore are unchanged and leave the end date alone.
- **"Ended" is derived, never stored.** Once the end date has gone by the household's today,
  responses carry `ended: true`. A stored flag would need a job to become true (ADR-0032), and an
  automatic retire would hide the bill's last months. The owner's history is kept either way.
- **An ended bill with nothing in the month shown** is listed apart, under **Ended bills**
  (*"Nothing is due after the end date; everything recorded is kept."*), with **Edit** (to move or
  remove the end) and **Delete**, and no Restore: it was never retired. In a month it still falls
  in, it stays in the month's list. A bill that ends later says *"Ends Jun 30, 2027"* under its
  name, and *"Ended Jun 30, 2026"* once it has.
- **A bill that pays a debt the plan clears** (#84, ADR-0081). In a month after the debt's payoff
  month, the month's summary counts the bill as if it ended on the last day of that month, and lists
  it under the bills as not counted, *"paid off by then in your debt plan"*. The bill itself is not
  changed, and the bills list still shows its occurrences: it is the household's to end or retire
  once the debt is paid for real.
- **A recorded occurrence is never removed by an end date.** One dated after it (paid, skipped or
  linked) is still listed, counted as before, and marked `afterEnd`: *"Recorded after it ends on 30
  Jun · kept"*. Like a row recorded before the start, it never takes the slot of an occurrence the
  bill is due on, so a weekly bill ended mid-month keeps its earlier Fridays unpaid.
- **Before the start is refused.** An end before the start date, or before a fortnightly bill's
  first payment, is `400 validation-failed` naming `endDate`, or `startDate` when an edit moved the
  start past an end it left alone. The clients say *"A bill can't end before it starts."* under the
  field first. Dates are 1900–9999, as the start date's are.
- **A linked debt's minimum.** "In bills" means this month's bills term carried it, so in a month
  after its bill ends the debt's minimum counts on its own (`debtMinimumsNotInBills`) and `left`
  does not quietly rise. The debt plan follows the same rule: from the first month the bill no
  longer falls in, the debt pays its own minimum as if no bill were linked (`debt-plan.md`, "When
  the bill ends").
- **API (grows only).** `POST /api/bills` takes an optional `endDate`. `PATCH` takes it three-way:
  absent leaves it, `null` removes it, a date sets it. **An older phone's edit sends no `endDate`,
  so it never drops one**; `BillEndDateIT` pins that with a whole-form edit from a phone a release
  behind. Responses add `endDate` and `ended` to a bill and `afterEnd` to an occurrence; a client
  that ignores them still sees no occurrence after the end, because the server projects none.
- **Upgrade.** `V71` adds the nullable column and a `CHECK` that it is not before the start. Every
  existing bill gets none, so nothing changes until a household sets one (`BillEndDateUpgradeIT`, on
  the demo household's bills from `V67`, holds August's and September's totals to the cent).
- **Moves no money.** An end date is a plan fact; nothing records a transaction (CLAUDE.md #13).
- **As built.** Server: `Bill.endOn` / `datesIn(recurrence, start, end, period)` (every projector
  goes through it, the check-in's later dates and the linked debt's next payment included),
  `BillRow.afterEnd`, `BillPlan.occurrencesOf` (rows outside the dates kept on their own date),
  `BillService.endOn` (the refusal and its field), and the history watch counts `endDate` as a field
  that moves an estimate. Web: `bill-dialog` (`endAfterStartValidator`, said at once when the start
  moves past it), `buildBillCreate` / `buildBillPatch` (sent only when changed), `bills.page`
  (`endedBills`), UI spec `tools/ui/specs/app/bill-end-date.spec.ts`. Phone: `BillSheet._endField`,
  `createBillBody` / `billPatch`, `BillsPage.listed` / `ended`, the Ended bills block in
  `bills_screen.dart`; tests in `bills_requests_test.dart` and `bills_screen_test.dart`.

### Planned and actual are both kept

A bill carries an `expectedAmount`. An occurrence marked paid carries an `actualAmount` as well,
defaulting to the expected one. The difference is the useful number, and a bill whose amount
varies is unrepresentable without it.

`amountVaries` with a `tolerance` lets a bill say "about £120, give or take £22", so that a £134
payment is not flagged as a surprise and a £300 one is.

### Overdue is derived, never stored

`status` is `DUE` | `PAID` | `SKIPPED`. "Overdue" is `dueDate` in the past and `status` still
`DUE`, computed per request. A stored overdue flag would need a job to stay true, and would
therefore eventually be false.

### Every status says how it was reached

`statusSource` is `MANUAL` or `AUTO_MATCHED`. `AUTO_MATCHED` is written by a pre-answered
check-in charge, a card payment that pays the bill's debt, and a charge rule matching a
transaction as it is created (#112). The field exists so that a figure somebody asserted never
becomes indistinguishable from one the app inferred, which is the whole reason for it.

### Attaching an existing transaction (#112)

A transaction counts as planned only when something owns it (ADR-0064), so a charge that was
entered or imported before anyone ticked the bill off is unplanned spending. Three things settle
that, all linking and none writing a second transaction or moving a balance (ADR-0045):

- **Candidates.** `GET /api/transactions/{id}/plan-candidates`. For money out, the household's
  **unpaid** (`DUE`, no transaction) occurrences of active bills in the transaction's month and the
  month either side (rent paid on the 30th is due on the 1st; a bill can be paid early), nearest due
  date first, at most 50 (`truncated` says when it was cut). An `IRREGULAR` bill offers one occurrence
  on the transaction's own date. For money in, the unreceived paychecks of active sources in the
  same three months. Any member may read. A transfer, a row in another currency or one something
  already owns gets `kind: NONE` and a `reason` (`TRANSFER`, `FOREIGN_CURRENCY`, `ALREADY_PLANNED`).
  At most one candidate is `suggested`, first in the list: a charge rule for the payee and account
  whose bill's nearest unpaid occurrence fits the amount (`RULE_MATCH`), else the only bill whose
  name is the payee's (`NAME_MATCH`, #115: whole words, so `SPOTIFY AB` is `Spotify` and `ENT` is not
  `Entergy`; two active bills named alike suggest nothing, even when only one has anything due near the date, which is the same question Mark paid's picker asks (0.8.0). "Active" here means neither retired nor ended: a bill whose end date is before today (the instance's date) does not count, so a payee "Gym" suggests the new "The Gym" once the old "Gym" has ended (bill names are unique in a household, so the new bill needs another name; owner's decision, 0.8.0); a monthly bill counts once, not once per
  month). **Never the amount alone** (`AMOUNT_MATCH` was dropped in 0.6.4: in the owner's case it
  picked VOLTA for a $65 payment to ENT). "Fits" is the check-in's test: exact for a fixed bill,
  within the tolerance for one that varies, judged on the terms in force on the due date; it stays
  on each candidate as the informational `amountMatches`. For income, the planned amount (up to
  `maxAmount` for ranged pay) contains the deposit, and a paycheck is suggested only by a source
  whose name is the payee's (`NAME_MATCH`). An occurrence that is `PAID` with no transaction
  (`paidWithoutTransaction`, #115) is a candidate too.
- **Which date, and which bill first (0.8.2, the AutoFin loan).** The $852.40 paid on 25
  December was linked to 7 January from a phone list that offered 24 December (overdue, one day
  before), 7 and 21 January as equals and chose none. Now both clients offer **each bill once, on
  its date nearest the payment** (the server's order: nearest first, the earlier of two as near,
  so an overdue date before the payment wins over one two weeks after it), with the bill's other
  dates behind **Another date**. A bill **paid from another account than the row's** is listed
  after every other (two Visible lines at one price on two cards). Never a date before the start
  date or after the end date, and never a settled one. A bill whose amount differs says plainly
  what is recorded: *"This records $852.40 paid, not the $418.20 budgeted. The bill stays as it
  is."* A first or set-up payment often differs, so nothing suggests changing the bill.
- **Attach by hand.** `POST /api/transactions/{id}/plan-link` with `{billId, dueDate}` or
  `{incomeSourceId, payDate}`, and optionally `rememberRule` (a bill only, and the transaction needs
  a payee), which writes the charge rule as the check-in does. A bill occurrence becomes `PAID`,
  `actualAmount` the transaction's size, `paidDate` its date, `statusSource MANUAL`, through
  `BillService.recordFromCheckIn`; a paycheck is received through the paycheck `PUT`'s
  `transactionId` path, with the deposit's own amount. `VIEWER` is `403`; a transaction, bill, source
  or date that is not this household's is `404`. Something already owns the transaction: `409
  transaction-already-planned`; the occurrence or paycheck is already settled: `409 conflict`; a
  transfer, another currency, or the wrong direction: `422 plan-link-not-applicable` with
  `params.reason`. The transaction row is locked first, so two attaches queue.
- **On the web** (`PlanLinkPanelComponent`, `UseTransactionComponent`). Nothing is asked after a
  save (#115 removed the card): the question is the form's "Pays a bill" field, below. Each ordinary
  row has "Link to a bill/paycheck" (or "Bill link" with **Unlink** when its `bill` chip is set),
  which opens an inline panel preselecting only the server's `suggested` candidate, with "Remember
  this for <payee>" for a bill whose transaction has a payee. On Bills, an unpaid occurrence's
  *Correct this* menu and the "Paid a different amount" sheet offer "Use a transaction already
  recorded": the ledger list
  filtered by the due date +/- 14 days (and an account), keeping money out that nothing owns. There
  is no server filter for "unowned", so that last cut is made on the page. The link does not record
  a debt payment as the check-in's debt prompt does; a debt bill says so. A `VIEWER` sees none of it.
- **Lock order.** Writers that take more than one of these take them in this order, so none waits
  on another that waits on it: **accounts** (in id order), then the **transaction row**, then
  **debts**, then **bills and income sources**. By path:
  - *Attach to a bill:* the transaction, then the debt (`recordDebtPayment`), then the bill.
    *Attach a deposit:* the transaction, then the source.
  - *Detach:* the transaction, then the debt whose payment it takes back, then the bill (or the
    transaction, then the source).
  - *Occurrence `PUT` (every status, so un-pay too) and `DELETE`:* the account it is paid from and
    the account of the transaction it already recorded, then that transaction, then the bill.
  - *Paycheck `PUT` and undo:* the deposit it is given and the one it already has, in id order,
    then the source.
  - *Delete a transaction:* its account (a card is held), then the transaction, then the bill of
    the occurrence it pays, then the occurrence. *Undo an import:* its cards, then each
    auto-matched row's transaction, then each bill, in id order, then the occurrences.
  - *Log or correct a debt payment that names a transaction:* any account it is paid from, then the
    transaction, then the debt.
  - *The weekly check-in:* its rows' transactions (`ledger.lock`, in id order) first, then the
    surplus's account, then every prompt debt, then its bills. **This is the one path that takes a
    transaction before an account**; the surplus's account is known only once the answers are
    checked, and taking it first would change which answer a stale draft refuses.
  - Not covered: deleting a debt payment that recorded a transaction, and correcting the amount or
    date of one (which amends that transaction), take the debt, then the transaction.
- **A debt's bill (`recordDebtPayment`).** A candidate whose bill pays a debt in the plan (not
  archived, not paid off, in the household's currency: the check-in's own test) carries `debtId`,
  `debtName` and `debtPrompt: true`, so the client knows to ask. Sending `recordDebtPayment: true`
  with the attach does what the check-in's debt prompt does, through the same `DebtPaymentService`:
  the debt is locked, then a payment is logged, linked to the occurrence, dated the charge's day
  (never later than today), for the charge's amount less escrow, insurance and fees (ADR-0047). No
  transaction is written (the charge is already in the ledger), so no account balance moves. On a bill
  that pays no debt it is `400 validation-failed` naming `recordDebtPayment`, and nothing is attached.
  **One rule (0.8.2, ADR-0086 decision 10): one real payment pays the loan down at most once,
  and a payment that really went to the loan always pays it down.** Before 0.8.2 an absent
  `recordDebtPayment` meant never, and both clients' Transactions link started the debt box
  unticked, so the AutoFin loan's bank row marked its bill and never reached the loan.
  `PlanLinkDebts.verdict` is now the single test, for every hand link (this attach, the form's
  `planLink`, Needs you's *Mark paid*, the occurrence `PUT`'s link, a check-in's linked charge)
  and for the extra offer, whatever the distance from the row to the date. It goes by **claims,
  never nearness** (round 3 on 6645e877), and a claim is **stored as the payment is written**
  (0.8.3, ADR-0086 decision 14): a payment typed on the loan claims the date the person chose, or
  the one bill date the loan still owes in the matcher's window, and nothing reads it again; a
  claim on a date the bill no longer has reads as none. One from
  before 0.8.3 claims nothing and may pay any date in its window: asked about, never guessed. A row stands for one real
  payment. A payment that answers **the chosen date** means nothing more is logged
  (`ALREADY_LOGGED`). One that **may** be this row's (`mayBe`: a possible claim on the chosen
  date; one that answers the date the row's own date claims, never one another row holds; one
  typed within three days of the row at its amount that claims nothing; or a *Paid from* tick on
  the date the row's own date would claim, within three days at the row's amount) holds the
  pay-down back, the answer says `debtPaymentSkipped: "ASKED"` (*"We'll ask you in Needs you"*),
  and Needs you asks the claim question naming that payment; a candidate's `existingPayment`
  says `mayBe: true` for it. Anything else near
  the row is another installment, and the loan is paid.
  - **Absent:** logged when the debt pays down by itself (`paidAutomatically`: an installment debt
    kept by hand, in the plan) and nothing answers or may; never on a date already paid with no
    transaction (a fill is the Bills sheet's path, where an older phone's unticked box sent
    nothing).
  - **`true`:** logged, unless a payment answers the chosen date (the answer says
    `debtPaymentRecorded: false`, `debtPaymentSkipped: "ALREADY_LOGGED"`, never a `409`, which an
    older client reads as a failed link) or may be this one (held, and Needs you asks: never a
    silent skip, even for an older phone's explicit yes). Only `true` with the optional
    **`secondDebtPayment: true`** logs one all the same.
  - **`false`:** the person's no.

  Candidates compute `existingPayment` with the same test for the row, so both clients start the
  box unticked with *"$852.40 is already logged for this debt on Dec 25, 2026."*; a person who
  ticks it anyway sends `secondDebtPayment: true`, and an attach that skipped says *"Linked. The bill
  is marked paid; the loan already has this payment."*

  **Absent stays never, on purpose, on the occurrence `PUT`** with a `transactionId` and with a
  `bankMatchToken` (the security review of e4fd48dc, M2): that is the Bills sheet, which a phone a
  release behind (0.8.1, 0.8.2) starts ticked and sends nothing for when the person unticks it. A
  person's no on an older phone never moves money; where the loan really did not move, the person
  logs the payment on the loan. The `PUT` takes `secondDebtPayment` as the attach does, and its
  answer carries `debtPaymentRecorded` (a payment on the loan answers this date now, this write's
  or one before) and `debtPaymentSkipped` (`ALREADY_LOGGED`), absent on a read. Every screen that
  reports a debt payment (the Bills sheet's *Use a transaction*, *Mark paid* and its *Already
  recorded?* offer, the Transactions card, the entry form) says what the server did, never the box
  as it was sent; an older server that says nothing is read as nothing recorded. The sheet's rows
  carry their own `existingPayment` by the same rule, so the box starts unticked beside the
  suggested row the loan already has, and a row's own note is shown under it.
  `debtPaymentRecorded` in the answer says whether a payment was written. Detaching takes that payment
  back (the debt locked first, re-settled as deleting a payment does), so the debt balance returns to
  what it was and the attach can be redone. Auto-attach never records
  one, as the check-in's rule pre-answer does not.
- **The bill's own picker.** `GET /api/bills/{billId}/occurrences/{dueDate}/transaction-candidates
  ?accountId=` lists money-out transactions in the household's currency that nothing owns (the
  What's left test, so transfers, refunds and anything already attached are out), within 14 days
  either side of the due date, nearest first, at most 50 (`truncated`). `accountId` narrows it. Any
  member may read; a bill or account that is not the household's is `404`; the occurrence need not
  exist yet. Pick one and attach it with `POST /api/transactions/{id}/plan-link`.
- **The ledger's chips.** A transaction's `bill` chip names the occurrence whichever way it was
  linked (a check-in, by hand, by a rule, or recorded by "Paid from"), and a new `income` chip
  (`{incomeSourceId, name, payDate}`) names the paycheck a deposit was received as.

- **Auto-attach.** When a transaction is created (`POST /api/transactions`, or a plain row of a file
  import), a charge rule for its payee and account attaches it, under the rule in ADR-0041's
  amendment: an outflow with a payee, in the household's currency, owned by nothing, not dated in the
  future; the rule's bill active; the bill's unpaid occurrence nearest its date **in its own month**
  `DUE` with no transaction; the amount within tolerance. That occurrence becomes `PAID` with
  `statusSource AUTO_MATCHED`. It runs after the save has committed, in a transaction of its own per
  row, so it can never fail or roll back the create or the import (the create's own response does
  not yet show the match; a read does). An occurrence that is `PAID` with no transaction (#115) is
  matched the same way, and **filled in**: it gains the transaction and the charge's amount, stays
  `PAID`, and keeps its `statusSource` (a person's "paid" is not re-labelled as inferred, and deleting
  the transaction later leaves it paid as it was). Anything else is left for a person, quietly. A row the same
  request files in an envelope is that envelope's, and is never matched. Rows an import paired, adopted or turned into a card payment are not
  matched; they have owners. Income is never auto-attached.
- **Detach.** `DELETE /api/transactions/{id}/plan-link` returns the occurrence to `DUE` (amount and
  date cleared, `statusSource MANUAL`) or the paycheck to expected, and leaves the transaction, which
  counts as unplanned again. It also removes the debt payment the
  occurrence logged (*Un-paying takes back what the occurrence logged*, below), with the debt locked
  first. Deleting the named charge leaves the payment and un-names it
  (`debt_payments.plan_link_transaction_id`, V62); the bill stays paid. `404` when no bill or paycheck is attached. A transaction a payment
  *recorded* ("Paid from", "Record the deposit") is that item's own, so detaching it is `409
  transaction-recorded-by-bill` / `transaction-recorded-by-income`: un-pay or undo the item instead.

### Matching a bank deposit to income (0.10.2)

The owner's report, from the phone: a synced deposit (*Northwind Pay*, +$2,150.00, Riverbank
Checking •4412, Dec 29) opened a detail sheet whose row read *Match to a bill or debt* and
*Nothing due near this date*. "I can't link this to income?" The paycheck had not been marked
received, and the deposit was more than it planned. What the code did:

- **The amount never kept a paycheck out.** `incomeCandidates` has no amount filter: `amountMatches`
  was informational, and a $2,150.00 deposit against a $2,000.00 paycheck was listed, nearest first.
  The suggestion is by name only (`NAME_MATCH`), so a payee the source is not named like (a bank's
  *NORTHWIND PAY PAYROLL* against a source called *Paycheck*) suggests nothing.
- **The real cause: the row's line showed only the suggestion.** Both clients' detail line
  (`_matchLine`, web `matchLine`) read the `suggested` candidate and otherwise said *Nothing due near
  this date*, even with paychecks in the list, and its label said *bill or debt* for money in. The
  owner stopped at the line. Tapping it would have listed the paycheck.
- **An `IRREGULAR` source could never be matched, or received at all.** It projects no dates, so it
  was never a candidate, and `receive` refused every date (`404`). The income form offers
  *Irregular*.
- **A paycheck marked received by hand is not offered again.** Its receipt recorded its own deposit
  (rule 13), so when the bank's row arrives as a second row (a different amount, or more than the
  *Same one?* window apart, answered *New one*), the money counts twice and the paycheck is no longer
  open. Nothing offered a way out but Undo, then linking.
- **Pay date outside the window: ruled out** for a repeating source (the transaction's month and the
  months either side always hold a weekly, fortnightly or monthly date). A one-time source months
  away, or a source whose start date is later, is outside it.

What changed, all additive:

- **`amountDifference`** on each income candidate (both candidate reads): the deposit less the plan
  figure (above the top of ranged pay, below its bottom), signed, `null` within the plan or with no
  amount. Clients tag it *"+$150.00"* / *"−$50.00"* in place of *Amount differs*, and say nothing
  more (the owner found the first build too wordy). Linking already received at the deposit's own
  amount; **the month's income is
  received amounts plus the plan of what is not received** (above), so the extra $150.00 is more
  income this month and What's left rises by it. The account does not move: the bank's row already
  moved it (`DepositToPaycheckIT` asserts all three). The paycheck's plan is not changed.
- **Nothing is pre-picked on the date alone.** The suggestion stays a name or a rule (owner's
  decision 1, #115): a $30 refund near payday must not be one tap from becoming the paycheck. The
  list is nearest first, so the only paycheck near the date is first.
- **The row's line** (both clients) for money in: label *Match to a paycheck*; one short form,
  *"Maybe {name}, {date}"* (the suggestion, else the nearest listed, date as *"Aug 1"*); else a
  received one this row could replace, *"Maybe {name}, {date} (received)"*; else *"No paychecks
  near this date"*. Money out is unchanged.
- **An irregular source** is offered on the deposit's own date while it is running then and nothing
  is received there, at its current amount, and **receiving it on any date within its start and end
  dates is accepted** (`IncomeSource.takesReceiptOn`), as recording an irregular bill is. The receipt
  shows in its month as a paycheck on that date (`Projection` keeps rows no date matches).
- **"Show all paychecks"**: `GET /api/transactions/{id}/plan-candidates?wider=true` reads every
  active source's open paychecks over six months either side, nearest first, capped at 50, and says
  `wider: true`. Money out ignores it. Any member may read it. Offered under the list and in the empty
  state for money in until the wider list is shown; an older server ignores the parameter and the
  client treats its answer as the wider one. With nothing even then: *"No open paychecks. Add the
  income on Budget."*
- **"Use this deposit instead"** (`received`, on `plan-candidates` only, never the form's read):
  paychecks within `RecordedDeposits.WINDOW_DAYS` (14) days of the row, in the wider read too,
  received with a deposit **their receipt
  recorded** (`recordedTransaction`), each with `receivedAmount`, `depositId`, `depositDate`,
  `depositAccountName`, `replaceable` and `notReplaceable`. Attached with
  `POST /api/transactions/{id}/plan-link {incomeSourceId, payDate, replaceRecordedDeposit: true}`:
  in **one database transaction** the receipt is re-pointed at the bank's row, at the row's amount,
  as a link it did not record, and the deposit it recorded is deleted, **only that one** (ADR-0045:
  the item owns what it recorded; undo removes only that). The account counts the money once.
  Unlinking the bank's row later returns the paycheck to expected and leaves the row, as any link.
  - **Refused, with nothing changed:** `409 deposit-not-replaceable` with `params.reason`
    `RECONCILED` (a statement's close), `FROM_BANK` (an `external_id`: it is itself a bank row),
    `TRANSFER` (paired since), `TOO_FAR` (the bank's row is more than 14 days from the pay date: the
    list leaves such a paycheck out, so only a write says it), or `EDITED`: the deposit is no longer
    exactly what the receipt wrote, so deleting it could lose a person's change. `EDITED` is any of:
    a category, a note, tags or a split on it; a date other than the pay date; a payee other than
    the one named like the source (a source renamed since reads as edited too, the safe side); an
    account other than the source's, when the source has one (a source moved to another account
    since reads the same); or anything besides the receipt holding it (a bill, a debt payment, a goal
    contribution, an envelope entry, a metal entry, a sold asset, a cash back, an investment move).
    The list says the same before anyone taps (`RecordedDeposits`, one rule and one window for
    both); the bank's row as the recorded deposit itself is `409 transaction-already-planned`. A paycheck with no deposit of its own
    is `409 conflict`; another household's source is `404`; a `VIEWER` is `403`; the bank's row must
    pass the hand attach's gate (unowned, money in, base currency, not a transfer).
  - **Lock order:** both rows in id order, then the source: the paycheck `PUT`'s order. Neither row
    is read before its lock, and each is refreshed under it, so a pairing that commits while the swap
    waits is seen (security review of 408b0b1a, M1: a row read first came back from the lock as it
    was). The receipt is read again under the source's lock (a deposit that changed in between is
    `409 conflict`), and the whole replaceable check and the window are asked again there, so a tag,
    split or link added meanwhile refuses rather than being deleted.
  - The entry form's `planLink` refuses `replaceRecordedDeposit` (`400`): a row being typed is not a
    bank deposit to put in a recorded one's place.
  - Considered and not built: reusing *Same one?* (it adopts the bank's line into the recorded row,
    but only for an equal or near amount within days, and a paycheck holds its amount there, rule
    22a), and Undo-then-link (two steps, and a moment where the paycheck reads unreceived).
- **Clients** (web `PlanLinkPanelComponent`, phone `PlanLinkCard`), one short line per item and no
  sentence explaining what the app does (the owner's call): titled *"Which paycheck is this?"*,
  no lede; each open paycheck *"Northwind Systems · Aug 1"* over *"$3,000.00 planned"* and its
  tags; then *Already received*, each *"Bonus · Aug 3 · $3,200.00"* over *"Use this deposit
  instead"*, or one short reason it stays (*"Has your changes, so it stays."*, *"Reconciled, so it
  stays."*, *"From your bank, so it stays."*, *"Part of a transfer, so it stays."*), a refused one
  not choosable; the button reads *Use this deposit instead* when one is chosen, and the notice
  *"Linked. The paycheck uses this deposit."* A `VIEWER` still has no Match. Offline, the phone's
  sheet is disabled as before.
- **Upgrade.** No migration; every field is new and optional. An older phone ignores `received`,
  `wider` and `amountDifference` and behaves as before. A new phone against an older server gets no
  `received` and never sends `replaceRecordedDeposit`; *Show all paychecks* re-reads the same list.

### What 0.8.2 already linked is left as it is

There is no migration and no automatic repair: a bank row 0.8.2 linked to a far date, with the
loan not paid, stays exactly as it is after the upgrade (`BankRowPaysItsLoanIT`), and the owner
corrects their own data by hand (unlink and link again, or log the payment on the loan). Only new
links follow the rules above.

- **Not built:** one charge covering several dates. The $852.40 was one first payment, so
  the default is always one payment on one date at the amount paid; a "This covered more than one
  payment" correction is a follow-up, and debt payments have no fee part to split off.

### Mark paid records the debt payment too (#127)

`PUT /api/bills/{id}/occurrences/{date}` takes an optional `recordDebtPayment: Boolean`. Absent or
false, everything is as before (an older phone keeps working). With `true`:

- **The bill must pay a debt in the plan** (not archived, not paid off, in the household's
  currency), resolved server-side from the bill. Otherwise `400 validation-failed`, `field:
  recordDebtPayment`, `reason: no-debt`, and nothing is written (the attach's own refusal; there is no
  422 code for it). `status` other than `PAID` is `400` (`reason: not-a-payment`).
- **The payment names a transaction**, so it needs `paidFromAccountId` (the mark records the
  spending), `transactionId` (links an existing one, through the hand attach: the same
  `recordDebtPayment` as the plan-link, nothing moves), or an occurrence this mark already
  recorded a transaction for (tick it later). A bare tick with the flag is `400`, `reason:
  needs-account`.
- **What is written.** One `USER_LOGGED` debt payment linked to the occurrence, the occurrence's paid
  amount less escrow, insurance and fees, dated the paid date (never later than today), written by
  `DebtPaymentService.logForPlanLink` with `plan_link_transaction_id` set to the mark's transaction
  and no transaction of its own. The account is debited once (by the spending the mark recorded); the
  debt balance and history move. A payment already answering the occurrence (a repeat, or a
  check-in's) stands and a second is not written: `200`.
- **Undo (ADR-0045, #113).** See *Un-paying takes back what the occurrence logged*, below.
  Re-stating a paid occurrence whose transaction the mark recorded rebuilds the payment that names
  that transaction (`plan_link_transaction_id`), so an amount, date or account edit is followed.
- **Deleting the ledger row.** `DELETE /api/transactions/{id}` of a transaction the mark *recorded*
  (the occurrence owns it) first deletes the debt payment the occurrence logged, under the debt's
  lock (accounts, transaction, debt, then bill), so the debt is not left credited for money that is
  gone. The occurrence stays `PAID` with no transaction, as deleting any recorded bill payment's row
  always has. A weekly check-in's *Mark paid* from an account names the transaction it recorded
  (`plan_link_transaction_id`), as the `PUT` does (#113); one written before that is still found by
  its occurrence, so nothing is backfilled. A transaction that was only linked keeps the payments
  logged against it, as today.
- **Concurrent writers.** The accounts and the transaction are locked before the bill, from the
  occurrence as it was read. After the bill is locked the occurrence is read again, and if its
  transaction is no longer the one that was locked (another request recorded, replaced or removed
  it in between) nothing is written and the answer is `409 stale-version`; the client re-reads and
  tries again. So a debt payment never outlives, or goes without, the money it names. When the
  bill's debt changed since an old payment was logged, the old payment's debt and the bill's
  current one are locked together in the global debt order before either is written.
- **Roles and transports.** `VIEWER` is `403`; another household's bill is `404`, with or without
  the flag; session cookie and bearer token behave alike (same controller path).
- **Lock order** is unchanged: accounts, the transaction row, then the debt (taken in
  `BeforeTheBill`, between the transaction and the bill), then the bill.
- **What a client reads.** `BillResponse.debtId` and `debtName` say the bill pays a debt;
  **`BillResponse.debtPrompt` says whether to offer *Also record this against {debtName}*** (#176,
  phase-1 security review L6). It is the server's one rule (`DebtBox`), the same one the candidate
  reads' `debtPrompt` and the check-in's `debtPrompt` follow: a debt in the plan (not paid off, not
  archived, in the base currency) that is paid by its own payments. It is **false for a debt the
  plan reads from a card and for a manually tracked debt held at a card**, which *Pay a card* pays
  (the server refuses the box there with `pay-the-card`), so neither client offers a box the server
  refuses; the check-in leaves its `debtPrompt` out for them. A server a release behind sends no
  `debtPrompt`; a client then reads `debtName` as before (`core/debt-box.ts`, `RecordDebtTile`).
  **Mark paid on a bill a card pays (#176, UX):** where `debtPrompt` is false and the bill's debt
  is held at a card (`Debt.accountId` names a `CREDIT_CARD` account) or read from one
  (`balanceFromAccount`), the sheet offers no *Paid from*, which the server would refuse with
  `pay-the-card`. It says *"This bill pays {card}. Use Pay a card, so its purchases are settled."*
  with **Pay a card** as its main button, which opens Pay a card on that card (it pays the card and
  marks the bill). *Use a transaction already recorded* stays, so the bill can still be marked paid
  without recording money. Read from the bill's `debtId`, the debts list and the accounts list
  (web `debtPaysCard`, phone `billPaysCard`); no new field. A debt or card the client cannot see
  falls back to *Paid from*, as before. The phone opens the sheet for every bill with a debt, as the
  web does, rather than recording in one tap.
  The amount to show is the occurrence's `actualAmount` (the sheet's amount). The payment itself is
  in `GET /api/debts/{id}/payments`.

### Un-paying takes back what the occurrence logged (#113)

An occurrence that goes back to `DUE` or `SKIPPED` (the `PUT`), is deleted (`DELETE`), or is
detached from its transaction (`DELETE /api/transactions/{id}/plan-link`) removes **every debt
payment it logged**: the one linked to it (`debt_payments.bill_occurrence_id`) that records no
transaction of its own, whether "Mark paid", an attach, a check-in's ATTACH answer or a check-in's
*Mark paid* wrote it. The debt is re-settled as deleting a payment does (a paid-off debt reopens), so
the balance returns, and the bill can be paid again. A payment a person adds on the debt's page
answers no occurrence and is never touched; no transaction is deleted by this (only the bill's own
recorded one is, as before). A payment sent to the API with a `billOccurrenceId` is the
occurrence's by that statement, and goes too (no client sends it).

The debt the bill pays (in any state) and the payments' debts are locked in the global order before
the bill, so a check-in or an attach writing a payment at the same moment is seen or waits. Nothing
needs refusing: an occurrence's payment never records money (`requireRecordable` refuses
`billOccurrenceId` with `recordTransaction`), so there is no `409` for this.

**Upgrading.** No migration, and nothing is removed at upgrade. A payment an earlier version left on
a bill that is already due again stays until that occurrence is marked due, skipped, forgotten or
detached again. Paying it meanwhile, by attach or check-in, keeps that payment and writes no second.

**A payment already logged on the debt (#113).** A bare tick cannot record the debt payment, so a
person may add it on the debt's page and link the bank charge later. Both candidate reads carry
`existingPayment: {amount, date}` with the debt question: the latest payment on that debt in the
occurrence's month that a person logged and that answers no bill (a check-in's surplus is extra
money, so it is not one). Since #176's phase-2 review it is the payment that **claims** that bill
date (`BillClaims`), not any in its calendar month. Clients then show "{amount} is already logged for this debt on {date}."
with the box unticked. Nothing is refused; ticking it records the payment. The bill's own picker
also carries `debtPrompt`, which decides whether the box shows; a server that omits it is asked only
for an unpaid occurrence.

The same guard is on **Mark paid** and **Paid a different amount** (`existingPayment` on each bill
in the listed month) and on the weekly check-in's prompt (`debtPrompt.existingPayment`). **The box
starts the same everywhere (#176):** ticked whenever the bill pays a debt, unless a payment is
already logged for that bill date. The check-in's box used to start unticked, so the same bill paid down
the loan from Bills and not from the check-in. One rule per client decides it
(`frontend/src/app/core/debt-box.ts`, `mobile/lib/shared/debt_box.dart`). **The window is the bill date the payment claims**
(`BillClaims`, #176 phase-2 review): the bill's date nearest the payment from five days before to
ten days after. It replaced the calendar month, which missed a payment on 31 December for the 1
January bill; a payment more than ten days early, or more than five days late, is not noticed.

**API payments with a `billOccurrenceId`.** Decided: they are the occurrence's and are removed on
un-pay like any it logged.

**Payments left by an older version.** A mark that records a transaction names it on the
occurrence's unnamed payment, so a later amount edit or delete follows it.

### Link at save, the form's picker, and marking paid always records or links (#115, 0.6.4)

The owner's decisions (issue #115). After 0.6.3's "Is this a bill?" card listed every unpaid bill in
a three-month window and suggested on amount alone, the form takes the question instead. The server
half, all additive:

- **Link at create.** `POST /api/transactions` (and `PATCH`) takes an optional `planLink`, the body
  of the hand attach. Saved and attached in one database transaction; see `transactions.md`. The
  attach is the same code path (`PlanLinkService.attach`), so every rule above holds, and the lock
  order is unchanged: the transaction row, then the debt, then the bill or source.
- **The form's picker.** `GET /api/plan-candidates?date=&direction=OUT|IN&amount=&accountId=&payeeId=
  &payeeName=&currency=`, for a transaction that does not exist yet. Only `date` and `direction` are
  required; `amount` is read for its sign-less size, only to fill the informational `amountMatches`.
  The answer has the shape of `plan-candidates` with `transactionId` null: unpaid occurrences of
  active bills (or unreceived paychecks) due **within 7 days either side of the date**, nearest
  first, at most 50, with the suggestion flagged but **not moved to the front**. A `suggested` only
  for a charge rule for the payee and account (whose bill fits the amount) or a payee whose name is
  the bill's; the payee is `payeeId` if sent, else `payeeName` looked up by name (never created by
  asking). An account in another currency, or a `currency` other than the household's, answers
  `kind: NONE`, `reason: FOREIGN_CURRENCY`. Any member may read (a `VIEWER` too); an `accountId` or
  `payeeId` that is not the household's is `404`. Same rule, same code, as `plan-candidates`.
- **Paid, with no transaction.** An occurrence that is `PAID` with no `transaction_id` (marked paid
  before "Mark paid" recorded or linked; the weekly check-in's *Mark paid*; a recorded transaction
  later deleted) says `paidWithoutTransaction: true` on every occurrence response, so a client can
  show "Paid, no transaction". It is **not** that when a card payment's auto match paid it (the
  transfer is its record). Such an occurrence is offered by both candidate endpoints
  (`paidWithoutTransaction` on the candidate; its `expectedAmount` is what it was paid at, and the
  debt prompt is offered when it has no debt payment) and by auto-attach, which records none. Attaching it, by any route, **fills** it: it gains the
  transaction and `actualAmount` becomes the transaction's size, and it stays `PAID` with its
  `statusSource` and `paidDate` as they were. No second occurrence is written, and because the
  transaction is now owned it stops counting as unplanned, so the bill is counted once (a test
  asserts `committed` moves by only the difference). `recordDebtPayment` on a fill
  records the debt payment as any attach does, unless the occurrence already has one, which stands
  (`debtPaymentRecorded: false`); so a bill whose recorded transaction was deleted can be linked to
  a replacement charge and credit the debt again (#113). A paid occurrence that
  already has a transaction stays off-limits (`409 conflict`). **Accepted as designed (security review of #115):** a charge rule
  fills a hand-paid occurrence on its own, with no question asked, because the match is the same
  narrow one that settles an unpaid bill and the fill changes neither the status nor who said it;
  it is visible as the transaction link and reversible by detaching. **Detaching** a filled occurrence
  returns it to `DUE`, as every unlink does; the earlier "paid" assertion is not kept separately
  (there is no column to remember it, and a migration was not warranted for it).
- **Mark paid always records or links, for clients that say so.** `PUT /api/bills/{id}/occurrences/
  {date}` for `PAID` has two honest forms: `paidFromAccountId` (records the payment, as before) or
  the new `transactionId` ("Use a transaction already recorded": links one nothing owns, through
  the hand attach, so a transfer, money in, another currency, a row something owns and another
  household's are refused as there, and the amount and date are the transaction's, so
  `transactionId` is sent alone, `400` otherwise). Putting the transaction the occurrence already holds is an idempotent `200` with its current
  state, not a `409`; a different transaction is still `409`. A client opts in to the rule with
  `requireTransaction: true`: a `PAID` that would leave the occurrence with no transaction is
  **`422 bill-paid-needs-transaction`** and nothing is written. Re-stating a payment that already has
  its transaction is fine. A paycheck's `PUT` has the same: `recordDeposit: true` or `transactionId`
  (already supported; it now goes through the same gate as the hand attach, so a transfer leg or a
  deposit in another currency is `422 plan-link-not-applicable`, and one owner is still checked), and `requireDeposit: true` makes a receipt with neither
  **`422 paycheck-needs-deposit`**.
- **Why opt-in, and the plan.** The 0.6.3 web and phone send a bare `PAID` (`{status: "PAID",
  today}`, with `paidFromAccountId` only when an account is remembered, and on the "Paid a different
  amount" sheet) and a bare paycheck receipt. The API only grows (CLAUDE.md rule 11) and a phone a
  release behind must keep working, so the server **still accepts a bare tick** from a client that
  does not send the flag. The 0.6.4 web and phone send `requireTransaction` / `requireDeposit` on
  every `PAID` / receipt and never a bare tick. *Deprecation:* the bare tick is deprecated now; a
  later release, once no supported client sends one, makes the refusal the default (the flag
  becomes unnecessary, and a client that truly wants a planning-only tick must say so).
- **A matching transaction already recorded (0.8.0, owner's decision 3: "The one-tap version
  pre-picks the bill's usual account, or a matching transaction").** Before 0.8.0 only a bank row
  was offered before Mark paid recorded a payment (rule 30), so a payment typed by hand or imported
  from a file was recorded a second time. Each row of `transaction-candidates` now carries an
  optional `suggestedBy`, on at most one row: the nearest a **charge rule** ties to this bill
  (`RULE_MATCH`, its payee and account, and the amount fits the occurrence as the check-in judges it)
  or, with none, the nearest whose **payee is named like this bill and like no other active bill** (retired and ended bills do not count)
  (`NAME_MATCH`, `NameMatch`'s whole words). Never the amount alone, the same rule as the form's
  suggestion; an occurrence that is not open (settled with a transaction) suggests nothing. The rows
  keep their order, nearest first. **`GET /api/income/{id}/paychecks/{payDate}/deposit-candidates`**
  is the same list for a paycheck: money in, in the household's currency, owned by nothing (the
  very predicate What's left uses), not a transfer leg or balance correction, within 14 days either
  side, at most 50, `accountId` optional; `suggestedBy` is only `NAME_MATCH` (money in has no charge
  rules), by the source's name against the other active sources' (retired ones do not count). It replaces the clients' own
  filtering of one ledger page, which offered a deposit a goal or a cash-back owned and missed rows
  past that page. Any member may read both; a bill, source or account that is not the household's is
  `404`; the date is in 1900–9999 or a `400`. They write nothing: a chosen row is linked through the
  occurrence's or paycheck's `PUT {transactionId}` (or the hand attach), with every check above.
- **The weekly check-in's *Mark paid*** follows the same rule (owner's decision, #115): the answer
  may say how it was paid, `paidFromAccountId` (Finish records the payment, the bill's own "Paid
  from") or `transactionId` (Finish links an existing charge through the hand attach), never both,
  and `requireTransaction: true` refuses a bare one at save with `422 bill-paid-needs-transaction`.
  An answer with neither, from a 0.6.3 client, is still the bare tick (no transaction, no account
  movement; a debt payment only with `recordDebtPayment`) and is a source of "Paid, no transaction"
  rows. See `weekly-check-in.md`.

**On the web (#115).** *The transaction form* (`TransactionDialogComponent`) has an optional
"Pays a bill" (money out) or "Paycheck" (money in) select, default "Not linked", shown only when
`GET /api/plan-candidates` lists something; the page re-asks after 300 ms when the date, direction,
account or payee change. **On a new transaction the server's `suggested` is chosen for the person**
(0.8.0, owner's decision 1: pre-filled only by a charge rule or the bill's name, never the amount),
with the reason as the field's hint (*Suggested: you linked this payee before* / *Suggested: the name
matches*). An untouched field follows a re-read: no suggestion now clears it, a new one replaces it.
Any choice the person makes in it, "Not linked" included, or an envelope chosen first, stops that for
good. An edit is never pre-filled. (0.6.4 showed a "Looks like X" line with a **Link** button instead.) A chosen bill offers "Remember this for <payee>" and, for a
debt's bill, "Also record this against <debt>". It is sent as `planLink`; a bill and an envelope hide
each other. A refusal keeps the form open and filled. A 404 `request-rejected` hides the field for
the rest of the page (an older server). *"Already recorded?"* (`DuplicateWarningComponent`) is asked
before a new transaction is saved; **Save anyway** or **Cancel**; any failure just saves.
*Mark paid* is one tap only when the bill names its own open account in the household currency; every
other bill opens `MarkPaidDialogComponent` ("How was it paid?") with the account last used already
chosen, never recording silently into an account the bill does not name (the phone does the same).
Before any of that, Mark paid reads `transaction-candidates` for the occurrence; a row marked
`suggestedBy` opens the dialog with **Already recorded?** at its top, *$40.00 to Cleaner on Dec 17,
2026, already recorded* chosen and *Record a new one* beside it (the bank row offer's look, and only
the bank's offer when it is that same row). Chosen, it hides Paid from and **Save** links it
through the picker's own path; it works with no account at all. No suggestion, a failed read or an
older server: exactly as before. Every way into the dialog, "Paid from another account…" included,
reads it, alongside the bank check rather than after it; an answer that lands after another dialog
opened is dropped, and further taps wait for it. The server's `debtPrompt` and `existingPayment`
decide the debt box on this path. While it is chosen the lede reads *Pick the money out that paid
{name}. No second payment is recorded.* A deposit list that answers after the Received dialog closed
or moved to another paycheck is dropped too (security review), and Received waits while it loads.
It offers **Paid from** an account (then remembered for next time) or **Use a transaction already recorded**; with no
account it says "Add an account to record this payment" and links to Accounts. A row's menu has
"Paid from another account…". Every paid request sends `requireTransaction: true`; a chosen
transaction goes by `PUT {transactionId}` (with a debt payment, or filling a *Paid, no transaction*
row, by the hand attach). A *Paid, no transaction* row shows that tag and **Link a transaction**.
A source with no account and no deposit to link disables **Mark received** and says "Record the deposit in
Transactions first, then come back and link it." with an **Open Transactions** link. Receiving a paycheck offers **Add to <account>** or **Use a deposit already recorded** and always
sends `requireDeposit: true`. The deposits come from `deposit-candidates`, read as the dialog opens
(the check-in's Received shares it); a row marked `suggestedBy` is pre-selected, with *Use a deposit
already recorded* chosen and the reason under the list, so one confirm links it. Against a server
without the route (`404 request-rejected`) the web falls back to filtering the ledger, with nothing
suggested. Plain messages
exist for `bill-paid-needs-transaction`, `paycheck-needs-deposit`, `plan-link-not-applicable` and
`transaction-already-planned`.

**As built (phone, #115)**

Built in `mobile/lib/features/bills/` and `mobile/lib/features/transactions/`. It needs the 0.6.4
server: the phone sends `requireTransaction` and `requireDeposit` on every *Mark paid* and *Received*,
and an older server refuses fields it does not know, so **upgrade the server first**.

- **Mark paid records or links; there is no bare tick.** With an account to record from (the bill's
  own *Paid from*, while it is open and in the bill's currency) it is one tap, and sends
  `{status, today, paidFromAccountId, requireTransaction: true}`. Otherwise (no own account, or it
  is archived) it opens **How was {bill} paid?** with the account this person used last
  **pre-selected**, never recording silently into an account the bill does not name (the web asks
  the same way):
  **Paid from** (an account, no "not from an account"; the choice is remembered for next time) and
  **Use a transaction already recorded** (the bill's picker, then `{status, transactionId,
  requireTransaction}` alone). *Correct this* also offers **Paid from another account…** while an
  occurrence is unpaid, so the account can be changed before it is recorded. The picker sends the
  hand attach instead when a debt payment is ticked (`recordDebtPayment` lives only there).
- **A payment already recorded (0.8.0).** The tap reads `transaction-candidates` alongside the bank
  check; a row marked `suggestedBy` (or a bank row) opens the sheet with what was read, so it is not
  asked twice. The sheet opened any other way reads it itself, with *Record it* off until it answers.
  The offer is drawn like the bank's: *$92.15 to Metro Power on Aug 19, 2026, already recorded*
  (the reason under it) chosen, *Record a new one* below. Chosen, Paid from is hidden and **Mark
  paid** links it (`linkRecordedPayment`, the picker's own path: the occurrence `PUT` with
  `transactionId`, or the hand attach), with the debt box when `debtPrompt` says so. The bank's
  offer of the same row hides ours, and ours waits while the bank's rows load. An older server's
  `404 request-rejected` here hides *Use a transaction already recorded* for the sign-in, as that
  404 already did.
- **No spending account** (cash only): the sheet says *Add an account to record this payment* and
  links to Accounts. Linking a transaction already recorded still works. The *Paid a different
  amount* sheet follows the same rule: it asks for an account, sends `requireTransaction`, and is
  disabled with that note when there is none.
- **Received, no deposit (#116).** A paycheck that is received with no deposit behind it (ticked by
  an app older than #115, the weekly check-in's tick, or a recorded deposit later deleted) says
  `receivedWithoutDeposit: true` on every paycheck response. Both candidate endpoints offer it
  (`receivedWithoutDeposit` on the income candidate; its `plannedAmount` is what it was received at,
  and `amountMatches` compares the deposit with exactly that). Attaching a deposit to it, by the
  hand attach or at save, **fills** it: the same receipt gains the deposit, `receivedAmount` becomes
  the deposit's, and no second receipt is written, so the paycheck is counted once (a test asserts
  `income` moves by only the difference and the account balance not at all: the deposit was already
  there). A paycheck that already has a deposit stays `409 conflict`. The fill remembers the amount
  the paycheck was received at (`income_receipts.received_before_fill`, V83), and **unlinking the
  deposit puts it back**: received, no deposit, at that amount (ADR-0045: undo removes only what it
  recorded). The deposit stays, and so do the account balance and the income total from before the
  fill. Deleting the deposit from the ledger does the same, in the database (V83 extends V54's
  trigger). A re-statement (`PUT` of the paycheck) clears the memory: what it says replaces what the
  fill did. Receipts from before V83 have none, so unlinking one still deletes it, as before. Money
  in has no charge rules, so there is no auto-attach for paychecks. Clients tag the row *"No
  deposit"* on Bills & Income and the candidate *"Received, no deposit"* in both pickers; a server
  without the field reads as `false`.
- **Paid, no transaction.** An occurrence with `paidWithoutTransaction: true` shows that tag and a
  **Link a transaction** action (on the row and under *Correct this*): the same picker, through the
  hand attach, which fills the occurrence in and keeps it paid. A server that does not send the field
  reads as `false`: no tag, no action.
- **A paycheck received** records the deposit in the source's account (the note says where) and
  sends `{receivedAmount, recordDeposit: true, requireDeposit: true}`; the tick box is gone, because
  the choice not to record it is gone. **Use a deposit already recorded** lists money in within 14
  days of the pay date (read from the ledger, as no route lists them: unowned, not a transfer, in
  the paycheck's currency, nearest first) and sends `{transactionId, requireDeposit: true}` alone. A
  source with no account can only link: **Mark received** stays, off, and when no deposit is there to
  link either, the picker says *Record the deposit in Transactions first, then come back and link
  it* with **Open Transactions** (#115 polish).
- **A deposit already recorded (0.8.0).** *Received* reads `deposit-candidates` (with the source's
  account) as the sheet opens, *Received* off until it answers; a `suggestedBy` row is offered the
  same way, *$1,850.00 from Salary on Aug 14, 2026, already recorded*, chosen, the amount field
  hidden, and one tap sends `{transactionId, requireDeposit: true}`; a source with no account can
  link it too. *Use a deposit already recorded* lists `deposit-candidates` (now narrowed to the
  source's account); the old ledger read is kept only for a server without the route (`404
  request-rejected`, remembered for the sign-in), which suggests nothing. The check-in's *Mark
  received* opens this sheet, so it offers the deposit too.
- **Errors** `bill-paid-needs-transaction` and `paycheck-needs-deposit` have their own sentences;
  `plan-link-not-applicable` and `transaction-already-planned` keep the ones the link flow has.

### Looks like a bill (#98, 0.7.0)

Steady charges nobody entered as a bill are offered as one. **Nothing is added unless the
person adds it**, and nothing leaves the instance: it is plain date and amount arithmetic over the
household's own ledger (ADR-0016, ADR-0076).

**What counts** (`RecurringDetection`, worked out on read, no job — ADR-0032):

- Outflows with a payee, in accounts of the household's own currency (a bill's), not transfer legs
  and not balance corrections, over the last 800 days, at most 20,000 rows, grouped by **payee
  and account**.
- Walk back from the latest charge while each gap fits one cadence: **weekly** (6–8 days), **every
  two weeks** (12–16), **monthly** (27–34) or **yearly** (358–372). Quarterly is not offered: a
  bill has no quarterly schedule.
- **At least 3 charges** in that run, each **within 10% of the latest** (the check-in's band).
- **Still going**: the next date after the latest is not more than a grace period overdue (4, 7,
  10 or 31 days by cadence). A subscription that stopped is not a bill.
- **Not already covered**: no charge rule for that payee and account, none of its charges since
  the window began attached to a bill occurrence, no active bill named like the payee (ignoring
  case), and the payee not answered *Not a bill*.

**What is offered**, soonest next date first, at most 20: *"NETFLIX.COM · $15.49 monthly, next
about Jan 3 · Seen 3 times in Checking"*, with the amount the latest charge's, *amount varies*
with a tolerance when the charges differed (the widest difference, rounded up to the cent), the
latest charge's category, and a schedule from the latest charge's date (its day of the month; its
month and day; its weekday; or its weekday counted from it).

**The answers:**

- **Add it** opens the ordinary bill form, filled in. Saving it creates the bill as any bill is
  created, then links the payee and account to it (a charge rule, so later charges attach as #112
  describes and it is not offered again). The link failing does not fail the save.
- **Already have it** picks one of the active bills and writes that charge rule.
- **Not a bill** is remembered per payee (`recurring_dismissals`, V82) and never asked again, with
  an *Undo* right after.

A `VIEWER` sees the suggestions and no buttons.

**Not built yet (#98 follow-ups):** flagging a change on an existing bill (*"Spotify went up from
$11.99 to $12.99"*) and a charge not seen yet (*"expected Jan 3"*); the check-in's Bills step keeps
its own recurring question (weekly-check-in.md, step 3).

### How it shows on your statement (#163, 0.8.0)

The owner's design (ADR-0083): *"This name on statement = this bill"*, and a bill whose amount is
over or under its range is asked about rather than marked. **Never matched on amount alone, and
never a guess between two bills.**

**Statement names.** A bill has up to 10: text (1–80 characters) that the payee name of a row must
**contain** (the default), **start with** or **be exactly**, ignoring case, optionally only in one
account. They are matched with the rules' own `RuleMatcher` against the payee name the row has in
the ledger (after any rule renamed it), so what the bill form's preview shows is what matches. A
household has at most 1,000.

**Marked paid on its own** (`BillStatementMatcher`) only when every one of these holds:

1. The row is money out with a payee, in the household's currency, not a transfer leg or balance
   correction, owned by nothing (rule 30's *unattached*: no bill, debt payment, goal, envelope,
   paycheck, card payment or cash back), and not dated after today.
2. Its statement names point at **exactly one active bill**, or one bill wins the ranking below.
   Otherwise asked (*Several bills*).
3. The bill names no *Paid from* account, or the row is in it. A row in another account is not this
   bill's, and nothing is said.
4. The bill has **exactly one unpaid date** with a due date from **10 days before the row's date to
   5 days after it**. Bank rows post a few days after the charge (rule 18), autopay often charges on
   or after the due date, and a person pays a few days early; a monthly bill's next date is at least
   28 days away, so the window never holds two of them. None: asked (*No unpaid date*). Two (a
   weekly bill behind on payments): asked (*Two unpaid dates*). An unpaid date is `DUE` with no
   transaction, or *Paid, no transaction* (#115), which the row then fills in rather than counting
   the bill twice.
5. The amount is **in the bill's range** on the terms in force on that due date: exactly the
   expected amount for a fixed bill, or within its *give or take* (`tolerance`) when the amount
   varies (no tolerance: exact). No new column: expected ± tolerance is the range. Outside it:
   asked (*Out of range*), with the range in the question.

**Several bills by name, ranked (0.8.2).** One payee can bill several things: Volt Motors
charges one card for a subscription and for a driving package, and two Visible lines at the same
price go on two cards on different days. `StatementMatch.decideAmong` ranks them, and never guesses:

1. **The account.** The bills tied to the row's account (paid from it, or named for it: a
   remembered mapping's name is kept to its account) are the only ones considered, when there
   are any. A charge on one card never pays the other card's line.
2. One left: decided as a single bill is (rules 4 and 5).
3. Still several: **the amount and the date.** The one bill with exactly one unpaid date near the
   row and the amount in its range is marked. A bill whose near date is already paid has none
   there, so its open twin wins.
4. None or more than one: asked, *Several bills*, nothing marked.

**A remembered mapping is a name, an account and an amount.** *Remember* writes a charge rule for
the payee and account and its *is exactly* name kept to that account (ADR-0083); the name decides
which bill and the amount still decides whether to mark: a fixed bill exactly, one that varies
within its give or take. There is no wider allowance for a fixed bill: a charge a cent off is
asked about once, and a bill that really varies says so with *Amount varies* (owner's request for
"about ±2% or $1" considered and not taken, so a fixed bill is never marked at an amount it is
not). So a $99.00 service visit from the same payee is asked about (*Out of range*) and never
marks the $12.45 subscription. A charge rule holds one bill per payee and account, so remembering
the payee for a **second** bill on the same card used to move the first bill's name silently;
since 0.8.2 the first bill keeps the same name as a plain one (`StatementNameService.copyChargeRule`),
and the amount tells them apart. Remembering it back gives each bill one name again: the copy
replaces the plain twin it finds. The check-in's and the charge rules' own auto-attach already
required the amount (`ChargeDetection.withinTolerance`). The clients say what it will do: *"Remember:
Volt Motors charges of about $12.45 to Rewards Card pay this bill"*, *"Another amount from Volt Motors is asked about in
Needs you, never marked paid."*

Then the row is **linked** as that date's payment through the hand attach (`attachToBill`): linked,
not recorded (ADR-0045), so no second row is written and no balance moves; the occurrence is `PAID`
at the row's amount and date with `statusSource AUTO_MATCHED`.

**The debt behind the bill moves too (#176, ADR-0086).** This reverses 0.8.0's "a debt payment is
never recorded by it". When the bill pays a debt Nightjar Budget can be sure about, the mark also logs
the payment on that debt, exactly as *Mark paid*'s ticked box does: linked to the occurrence and
naming the row, writing no transaction. Sure means all of: the debt is an installment debt in the
plan, in the base currency, kept by hand (not a card in the plan, and not held at a card); the mark
paid a date that was due (a *Paid, no transaction* date is only filled in, as before); no payment
answers that date yet; and no payment logged by hand claims that date (`BillClaims`, debt-plan.md:
the date nearest the payment from five days before to ten after, never a calendar month, #176
review F1; a planned extra claims none). Otherwise only the bill is marked, as before.
The same rule decides the charge rules' auto-attach and Needs you's *Mark paid*, through one place
(`AutomaticBillPayment`, `PlanLinkDebts.paidAutomatically`). Undo on Home, or detaching the row,
takes that payment back with the mark and nothing else (ADR-0045). So does deleting the row in
Transactions: the date returns to due and the payment goes with it. **Decided again under the debt's
lock** (#176 review): the rule is read, the debt is locked (rows, then debts, then bills), and the
rule is read again, so a payment a person logs on the debt at that moment is seen and the debt is
paid down once. From then on a payment typed on the debt's page in that month asks first
(`409 debt-already-paid-this-month`, debt-plan.md).

**When it runs.** After a bank sync writes rows (`BankRowsWritten`, a new event from
`BankRowWriter`; rule 27 is amended for this only), and after a row is typed or a file import
writes plain rows (`TransactionsCreated`). After the writer has committed, in a transaction of its
own per row, so it never fails a sync or a save. Each row is decided **once**: the decision is a
row in `bill_match_outcomes`, unique per transaction, written under the row's lock
(`TransactionLocks.lockInOrder`), so repeated or concurrent syncs and the charge rules' auto-attach
(which runs after it on typed and imported rows) mark it at most once. A bank sync has no member
behind it (a scheduled one never does), so its rows are checked as the household's first owner
(the earliest to join), through the same role checks a person passes, and recorded as Nightjar's
own decision (`decided_by` null); a typed or imported row is decided as, and recorded as, the member
who wrote it. Questions are counted and listed in the query only while nothing owns their row, and
one request reads each month's bills once however many questions share it.

**Asked: one item in *Needs you*.** The weekly check-in's *Needs you* list (step 1, and its own card
on a completed check-in) holds the bill questions beside the bank's *Same one?*, answered at once,
outside the draft. Home shows only the count, in the check-in card, which now also shows on a
completed week while something needs you. Each item, nearest date first:

- *Out of range:* **"VOLTA: $142.10 on Nov 3"** · *"Usually $60.00–$80.00. Is it this bill?"*
- *Two unpaid dates:* **"VOLTA: $65.00 on Nov 3"** · *"VOLTA has 2 unpaid dates near then."*
- *No unpaid date:* **"VOLTA: $65.00 on Nov 3"** · *"No unpaid VOLTA bill near then."*
- *Several bills:* **"$65.00 to VOLTA PIONEER on Nov 3"** · *"It matches VOLTA and VOLTA Gas."*

The answers, each one tap: **Mark paid** links this row to the date shown (the only one in range,
the earliest of two, or the nearest unpaid one within the month either side; with none, only *Not
this bill* is offered). For several bills, one **Mark {bill} paid** per bill, at most two.
**Not this bill** stops asking about that row and never marks it. A wrong range is fixed in the
bill's own form. A question goes away by itself once the row is attached some other way or
deleted. A `VIEWER` sees the items and no answers.

**Quiet when it works.** Home counts unreviewed marks in its one line with the bank's own matches
(#162): *"Nightjar Budget matched 3 things from your bank · Review"*. Review opens *Needs you*, where
*Matched from your bank* lists each, *"Marked VOLTA paid: $65.00 from Checking on Nov 3"*, with
**Undo**; **Hide** on Home clears the line (the marks are reviewed). *Undo* unlinks the row (the occurrence back to
due, or back to *Paid, no transaction* at the amount it had when the row filled it, read under the
bill's lock), and that row is never marked or asked about again. It acts only on the link the mark
made: the same bill and due date, and for a mark that did not fill, still `AUTO_MATCHED`. A row the
person has moved or re-linked by hand since answers `409 conflict`, and the mark leaves Home.

**Where statement names are set** (web and phone):

- **Rules** (#196, [rules.md](rules.md)): every bill's names, under *It pays a bill*, each with what
  it matched lately. Edit and Delete there change one name through its own route (below), never
  the whole list, so a name added meanwhile is kept. A card's bill says the card payment marks it.
- **The phone's bill form** will not send the list back while a name has a kind it cannot read (a
  server a release ahead): it says so rather than rewrite that name as *contains*.

- **The bill form**: *How it shows on your statement*, one text box (the bill's first name), with
  a live preview 300 ms after typing of the recent money-out rows it matches (*"Matches 3 recent
  rows, like VOLTA PIONEER GAS · $65.00 · Nov 3"*). The kind, the account and more names sit behind
  **More options**. A bill added from "Looks like a bill" starts with what its link will save
  (*is exactly* the payee, in its account); any other new bill starts empty, with the bill's name
  only as the placeholder, so nothing is matched that nobody typed. The names are sent with `PUT`
  after the bill is saved, and only when they changed; a refusal there keeps the bill and says
  *"The bill is saved, but not how it shows on your statement."*
- **A transaction**: *Match to a bill or debt* (web: beside *Create a rule* in the transaction
  dialog; phone: under it in the transaction sheet; renamed by #170). On a money-out row with a
  payee it lists the month's active bills; a bill choice saves *is exactly* that payee (in any
  account) and then decides that row at once, saying in one line what happened (*"Saved. VOLTA is
  marked paid with this row."*). The same picker lists the household's open debts; a debt choice
  records the debt's payment from the row and saves no name ([debt-plan.md](debt-plan.md), *Match
  a row to a debt*).

**Count the extra (#170).** An out-of-range question about a **debt's** bill paid above its range,
in a month with a planned extra for that debt that has something left, is asked as *"Count the
extra $X toward {Month}'s planned extra?"* with *Yes, count it* and *No, just mark paid*, and *Not
this bill* under *Other answers*. Both answers mark the date paid and record the debt payment at
the row's whole amount; Yes also counts X toward the planned extra. The wire keeps `reason:
OUT_OF_RANGE` and adds an optional `countExtra`; `mark-paid` takes an optional `countExtra`. The
rules are in [debt-plan.md](debt-plan.md), *Match a row to a debt, and Count the extra*.

**As built.** Web: `StatementNamesFieldComponent` in the bill dialog, `BillQuestionListComponent`
in the check-in's Needs you and on the *Needs you* page, on the shared `app-inbox-item` (two answers:
*Mark paid*, which opens the bills when a name fits several, and *Not this bill*), the count in `CheckInPromptComponent`,
`BillMarksListComponent` in Needs you's *Matched from your bank* (counted by
`app-home-bank-lines` on Home), `MatchToBillComponent` in the transaction dialog; data in
`features/bills/data/statement-names.ts` and `bill-matches.store.ts`. Phone: `StatementNamesField`
in the bill sheet, `BillQuestionsSection` beside `BankQuestionsSection` in the check-in,
`BillMarksSection` on the bank screen's *Needs you* (counted by `HomeBankLines`), the count in
Home's check-in card, `MatchToBill` in the transaction sheet;
data in `features/bills/data/statement_names.dart`. A server without the routes (`404
request-rejected`) shows none of it on either. New on screen: the bill form gains one field (and
*More options*); Home gains one line, only while there are marks to review; Needs you gains
items; the transaction form gains one button.

**Carried over (V91).** Every charge rule (the check-in's *Always*, *Link to a bill*'s *Remember*
and "Looks like a bill"'s *Add it* / *Already have it*) becomes an *is exactly* statement name for
its bill, the payee's current name, limited to its account. Charge rules stay, and the check-in and
the typed-row auto-attach still read them; each new one writes its statement name too. *Unmap* on a
bill removes the charge rule and its statement name; removing that name in the bill form removes the
charge rule too. Nothing in the ledger changes on upgrade, and no past row is marked: only rows
written after the upgrade are decided.

**API** (all household-scoped from the caller's membership; any id from a request is a lookup key,
another household's is `404`; writes are `OWNER`/`MEMBER`, `requireWriteAccess` first):

| Method | Path | Purpose |
|---|---|---|
| `GET` | `/api/bills/{id}/statement-names` | The bill's names |
| `PUT` | `/api/bills/{id}/statement-names` | `{names: [{matchText, matchKind?, accountId?}]}`, at most 10, replaces them |
| `PATCH` | `/api/bills/{billId}/statement-names/{nameId}` | `{matchText, matchKind?, accountId?}`: that one name, the others untouched; a copy becomes a plain name and its charge rule goes (#196) |
| `DELETE` | `/api/bills/{billId}/statement-names/{nameId}` | That one name, with its charge rule if a copy. `204` (#196) |
| `POST` | `/api/bills/{id}/statement-names` | One more, `{matchText, matchKind?, accountId?, transactionId?}`; with a row, decides it at once |
| `POST` | `/api/statement-names/preview` | `{matchText, matchKind?, accountId?}`: up to 5 money-out rows of the last 120 days it matches, and how many. Writes nothing; any member. A `POST` so the text being typed never lands in a URL |
| `GET` | `/api/bill-matches` | `{marked: [...], asks: [...], asksTotal}`: unreviewed marks, open questions (at most 50) |
| `POST` | `/api/bill-matches/{id}/undo` | Undo a mark |
| `POST` | `/api/bill-matches/{id}/mark-paid` | `{billId, dueDate, countExtra?}`, one of the item's choices; `countExtra` answers *Count the extra?* (#170) |
| `POST` | `/api/bill-matches/{id}/not-this-bill` | Stop asking |
| `POST` | `/api/bill-matches/reviewed` | `{ids}`, at most 100: the marks were seen |

A name: `{id, matchKind, matchText, accountId, accountName}`. Errors: `statement-name-limit-reached`
(`409`), `validation-failed`, `not-found`, `conflict` (the item is no longer open), and the hand
attach's own (`transaction-already-planned`, `plan-link-not-applicable`).

### Income is a plan too

ADR-0044. An `IncomeSource` is money arriving on a schedule: a name, its **pay terms**, a schedule,
an optional start date, and the account it lands in. It carries a `sourceOfTruth` of
`MANUAL_ESTIMATE` — `AUTO`, derived from history, needs reporting (slice 13) and is not built.

- **Pay terms are fixed or hourly.** `FIXED` is an amount per paycheck. `HOURLY` is a take-home
  rate per hour and usual hours per week as a range (`minHours`–`maxHours`, 0–168, the most above
  zero). An hourly paycheck is `rate × hours × weeks per paycheck`: 1 for weekly, 2 for
  fortnightly, 52⁄12 for monthly, 52 for yearly, rounded to the currency's minor unit.
- **The plan counts an hourly paycheck at the low end** (`minHours`) until it arrives.
- **Terms are effective-dated.** Changing them says from when (by default the next paycheck, i.e.
  today); each paycheck uses the terms in effect on its pay date. A change from a date replaces
  any terms that started on or after it. Name, schedule and account are not dated: changing the
  schedule re-projects past paychecks nobody recorded, as it does for a bill (ADR-0032).
- **Names are unique among recurring sources only** (#129, V64). `ux_income_sources_household_name`
  is a partial unique index on `(household_id, lower(name)) WHERE schedule <> 'ONE_TIME'`, so
  several one-time sources may be called "Bonus", whatever the case. Two recurring sources may not
  share a name (`409 income-name-taken`), nor may a one-time source be changed to recurring under
  a recurring source's name. A one-time and a recurring source may share a name (the one-time one
  is outside the index). Nothing looks a source up by name: deposit matching (`NAME_MATCH`) already
  suggests nothing when more than one source matches, so duplicates are never guessed between.
  Responses already carry a one-time source's date (`schedule.anchorDate`) for clients to show
  beside the name.
- **Income projects paychecks**, as a bill projects occurrences (ADR-0032): one per date the
  schedule implies, within the start date and, once retired, the end date. Nothing is written
  until a paycheck is marked **received** with what really arrived — pre-filled with the plan
  figure, and either linked to a deposit transaction that already exists or **recording the
  deposit** itself (below). **Undo** forgets it, and deletes a deposit it recorded.
- **A period's income is received amounts plus the plan figure of every paycheck not yet
  received.** So a past month shows what came in.
- **Retiring takes an end date** (today when none is sent); the source keeps its paychecks on or
  before it. Restoring clears it. A source retired with no end date counts in no period.
- **A received paycheck stays inside the source's dates.** An end date before one, or a start date
  after one, is a `409 income-receipt-outside-dates` naming its `payDate`: undo it first.

### Receiving a paycheck records its deposit (#87, 0.6.0)

ADR-0045: every real movement of money is a transaction in the account it touched, and the plan
item links to it. Bills did this first ("Paid from"); income now does the same.

- **Received records the deposit.** `PUT /api/income/{id}/paychecks/{date}` with `recordDeposit:
  true` writes a money-in transaction in the same save: into **the source's own account**, dated
  the pay date, for the received amount, payee the source's name, `CLEARED`, uncategorised (an
  income source has no category). It is linked through `transactionId` and flagged
  `recordedTransaction`. The account is never sent: it is read from the source under the source's
  lock, so a request cannot choose, and cannot reach another household's.
- **The option not to record it** is simply leaving `recordDeposit` out, or sending `false`, for
  people who import statements. The web and the phone default it on when the source has an account
  (the weekly check-in's *Mark received* is this same request, so it records too).
- **Refused:** a source with no account (`400 validation-failed`, `reason: no-account`), an
  archived account (`409 account-archived`), an account whose currency is not the household's
  (`400`, `reason: currency-mismatch`), a received amount of zero (`400`), and `transactionId` sent
  together with `recordDeposit: true` (`400`, `reason: one-or-the-other`). A paycheck already
  linked to a transaction it did not record, or whose deposit is now half of a transfer, is
  `409 income-deposit-linked`: undo it first.
- **Re-stating a received paycheck** keeps the deposit in step, as a bill payment does. With
  `recordDeposit: true`, a changed amount updates the recorded transaction (and re-records it if
  the source's account has changed). With the field absent (an older phone), the link stays and
  the recorded deposit follows the amount. With `false`, a deposit this receipt recorded is deleted.
- **Undo** deletes a deposit the receipt recorded, and never one it was merely linked to or one
  that is now half of a transfer. Consistently with re-stating the amount, a deposit the bank has
  had its say in (`RECONCILED`, or matched by an import's *Same one*, i.e. with an `external_id`) is
  not the receipt's to delete: undo is `409 income-deposit-linked` and nothing changes (delete the
  deposit from the ledger first). Un-paying a *bill* is unchanged.
- **Deleting the deposit from the ledger** leaves the paycheck received and unlinked (the database
  clears `recorded_transaction` with the link).
- **A later statement import** offers the recorded deposit as *Same one?* (#57), so nothing is
  counted twice.
- **Existing receipts are not backfilled**: a deposit may already have been imported. Undo and
  re-mark records one.

### Bill and debt terms change from a date (#61, 0.6.0)

ADR-0056. Income already kept its history (ADR-0044); this section applies the same model to bills
and debts. Past months keep what was true then.

**What is dated**

- **Bill, by day:** `expectedAmount`, `amountVaries`, `tolerance`.
- **Debt, by month:** `apr`, `minimumPayment`, `payment`, `monthsLeft` / `payoffMonth`,
  `originalTermMonths`, `escrowPerPayment`, `insurancePerPayment`, `feesPerPayment`,
  `extraPerMonth`.
- **Not dated:** name, schedule, start date, account, category, servicer, type, bill link and
  anchor. A schedule change still re-projects unrecorded occurrences (ADR-0032), as before.

**Which row a figure uses**

- An occurrence uses the bill row in force on its **due date**. A paid occurrence keeps its stored
  `expectedAmount`, as before.
- Debt month *m* uses the debt row in force in *m* in every place a month is computed:
  - Bills & income's past and present summaries (`debtMinimumsNotInBills`, `debtPayments`,
    `committed`, `planExtra`);
  - the linked-bill split (ADR-0047);
  - the interest the rebuilt histories estimate (ADR-0055: net worth and #73's Actual line);
  - **projections, month by month**: a change scheduled for January 2027 starts in January's
    projected month. "Today's terms" on the debt list, the detail and the ladder headline are the
    current month's row.
- A refinance is a terms change from a month: new APR, minimum and term.

**Changing terms**

- The form asks **From when?** only when a dated field changed.
  - A bill offers a date, defaulting to today, so the next occurrence and everything after it.
  - A debt offers a month, defaulting to this month.
  - Earlier dates and months are allowed.
- A change from *d* replaces every row starting on or after *d*. The first row (no date, has
  always applied) is replaced only by a change with no date, which only upgrades write.
- **Without `effectiveFrom` / `effectiveMonth`**, an older phone's edit applies from today (bill)
  or the current month (debt). Months before it are never touched.
- Rows for a debt solved for APR (`apr` null) keep the degrees-of-freedom rule per row.
- Any row except the first can be **removed**. The figures fall back to the row before it.
- A change or removal marks the rebuilt histories dirty from its first day.

**Seeing the history**

- **Debt:** the Terms tab (#59) gains **Changes over time**, newest first. Each row reads like
  *"From January 2027 · escrow $600.00 → $650.00"*: only the fields that changed, then **Remove**.
- **Bill:** the edit dialog gains **Amount history** in the same shape.
- A **VIEWER** sees the history but never the form or **Remove**.

**API (grows only)**

- `PATCH /api/bills/{id}` takes an optional `effectiveFrom` (`YYYY-MM-DD`, 1900 to 9999).
- `PATCH /api/debts/{id}` takes an optional `effectiveMonth` (`YYYY-MM`).
- `GET /api/bills/{id}/terms` and `GET /api/debts/{id}/terms` list the rows, oldest first, each
  with `id`, its date or month (null for the first) and every dated field.
- `DELETE /api/bills/{id}/terms/{termsId}` and `DELETE /api/debts/{id}/terms/{termsId}` remove a
  row. Removing the first row is `409`.
- All of these are household-scoped and refuse a VIEWER's write. An id from another bill, debt or
  household is `404`.
- Existing response fields report the row in force **today**. Each bill and debt response gains
  `nextTermsChange` (null, or the date or month of the next scheduled row), so a list can say
  *"Changes from January 2027"*.

**Storage and upgrade**

- `V49` adds `bill_terms` and `debt_terms`. Every foreign key is composite on
  `(id, household_id)`, and deletes cascade from the bill or debt.
- It backfills one undated row per existing bill and debt from today's columns, so every figure an
  existing install shows is unchanged.
- The `bills` and `debts` columns stay. They are written on every change as a mirror of the row in
  force that day, for a release that reads them. This release reads terms only through the terms
  services, and an architecture test enforces that.
- It also marks a full history rebuild, which is harmless and proves nothing moved.

**Tests the change must ship with**

- Escrow from next January on the owner-shaped mortgage. Every earlier month's Bills & income
  summary, plan ladder, net worth and debt plan history stays **identical to the cent**. January
  onward changes by exactly the escrow difference.
- A bill amount change from a date. Unpaid occurrences before it keep the old amount, those on
  or after it take the new one, and paid occurrences never move.
- An APR change from a month changes estimated interest from that month only.
- Replacement and removal rules. An older client's PATCH (no date) applies from today or this
  month.
- Isolation (another household's terms id is `404`), VIEWER, CSRF, and an upgrade IT on demo data:
  V48 data, then V49, then every summary identical.

**As built (backend)**

The server half of #61 is in; the web and phone halves land later in the same ticket. A client
that ignores everything below keeps working, because every addition is optional or a new field.

- **One place answers the question.** `BillTermsHistoryService` answers "the terms of bill B on day
  D" and `DebtTermsHistoryService` "the terms of debt X in month M", from a timeline loaded once per
  request or rebuild (`BillTermsTimeline`, `DebtTermsTimeline`). Nothing else reads the dated
  getters of `Bill` and `Debt`: `TermsArchitectureTest` fails the build if anything does. The
  entities are `BillTerms` (`bill_terms.effective_from`) and `DebtTermsRow`
  (`debt_terms.effective_month`, always the first of the month).
- **Readers moved onto them:** the bill list and occurrence projection (each occurrence reads the
  row on its due date; a recorded one keeps what it stored), the bill's `surprising` flag, Bills &
  income (`debtMinimums`, `debtMinimumsNotInBills`, `debtPlanExtra` and the debt payments line,
  each from the row in force in the *period asked about*), the linked-bill split and its bill
  amount (per date inside a month), recorded bill payments split by the month they are dated in,
  the interest a payment is split with, the balance estimate (each assumed month at its own rate
  and minimum), a single debt's projection, the minimum baseline, the payoff ladder (each month's
  interest and own payment from that month's row; the plan's total, its ranking and "today's
  terms" stay the current month's), the plan's freed minimums, the net worth and debt plan
  histories (they read the same estimate, one day at a time), and the weekly check-in's charge
  matching (the terms on the charge's date and on the occurrence's due date).
- **API as specified, plus:** `GET /api/bills/{id}/terms` and `GET /api/debts/{id}/terms` answer a
  plain JSON array, oldest first. A bill row is `id`, `effectiveFrom`, `expectedAmount`,
  `currency`, `amountVaries`, `tolerance`; a debt row is `id`, `effectiveMonth`, `apr`,
  `minimumPayment`, `payment`, `monthsLeft`, `payoffMonth`, `originalTermMonths`,
  `escrowPerPayment`, `insurancePerPayment`, `feesPerPayment`, `extraPerMonth`, `currency`.
  `nextTermsChange` is `"2027-01-01"` on a bill and `"2027-01"` on a debt, or null.
- **Replacement and refusals.** A change whose figures equal the row in force on its date writes
  nothing, so an older client that resends today's figures with every edit adds no row and drops no
  scheduled change. `effectiveFrom` or `effectiveMonth` with no dated field beside it is
  `400 validation-failed`. Removing the first row is `409 terms-first-row-required`. A bill may
  have 1,000 rows and a debt 600, then `409 conflict`.
- **Marks.** A change or removal publishes a history change from its first day (the month's first
  day for a debt). The history watch no longer marks for a write of the mirrored columns, so a
  change scheduled for next January does not rebuild last year.
- **A scheduled row's solved rate.** A row with no rate is solved against today's balance, with its
  entered horizon counted from the debt's next payment month, as today's row is. Solvability
  (`terms-unsolvable`) is checked only for a change that applies now, because a later month's
  balance is not known.
- **The plan's early exit** ("nothing is ever paid, so never clears") is skipped while any debt has
  a later change or a dated bill amount, because it reasons about one month's terms.
- **Demo data.** The demo phone bill's amount edit now says `effectiveFrom` (2026-07-01) in the
  fixture seeding. An edit with no date starts today, so without it July's and August's phone bill
  would stay at their old amount in the committed fixtures. Every response fixture gained
  `nextTermsChange: null`.

**As built (web)**

- **Bill edit dialog.** *From when?* (date, default today, 1900+) appears only while the amount,
  *amount varies* or the tolerance differs from the bill; it is sent as `effectiveFrom` only then
  (`buildBillPatch`). **Amount history** lists rows newest first, each with only what changed
  (*"From Jan 1, 2027 · $45.00 → $48.00"*), the first as *From the start*, Remove (confirmed) on
  the others; shown from two rows up. A VIEWER gets an **Amount history** button on each bill that
  opens a read-only dialog (no form, no Remove).
- **Debt dialog** (detail page and plan page share it). *From which month?* (month input, default
  this month) appears while any of rate, minimum, parts, extra or original term changed; sent as
  `effectiveMonth` only then. The Terms tab gains **Changes over time**, same shape, Remove
  confirmed; no Remove (and a note) on a paid-off debt. The unconfirmed-split answer on the Terms
  tab still sends no month, so it applies from the current month.
- **Lists** say *Changes from Jan 1, 2027* (bills), *Changes from January 2027* (debt plan rows and
  the detail header) when `nextTermsChange` is set; nothing when absent.
- **Older server:** a failed `GET .../terms` hides the history sections; absent `nextTermsChange`
  shows nothing. `terms-first-row-required` and `debt-paid-off` have their own sentences.
- Shared pieces: `shared/components/terms-history.component.ts`, `shared/terms-history.ts`,
  `bills/data/bill-terms.ts`, `debt/data/debt-terms-history.ts`. UI harness: mock `/terms` routes
  (stateful remove, dated PATCH), options `termsHistory` and `scheduledTerms`,
  `tools/ui/fixtures/terms-history.ts`, `tools/ui/specs/app/terms-history.spec.ts`.

**As built (phone)**

Same behaviour and wording as the web, from the same keys. A phone build that reads
`nextTermsChange` and the `/terms` routes needs the server upgraded first; against an older server
every new part is simply absent.

- **Bill sheet.** *From when?* (date picker, default today, 1900+) is asked only while the amount,
  *amount varies* or the tolerance differs from the bill, and `effectiveFrom` is sent only then
  (`billPatch`). **Amount history** (newest first, changed fields only, *From the start*) shows from
  two rows up; Remove asks first and, once done, closes the sheet with *Change removed.* rather than
  leaving a form open on an amount that has just changed. A VIEWER gets an **Amount history**
  button on each bill that opens a read-only sheet, which also opens offline from the cache.
- **Debt sheet.** *From which month?* (month and year pickers from 1900, default this month) is
  asked while rate, minimum, extra or original term changed; `effectiveMonth` is sent only then. The
  Terms tab gains **Changes over time**; Remove is confirmed, and absent (with the web's note) on a
  paid-off debt (`paidOffAt`).
- **Lists.** *Changes from …* under a bill, and under a debt on the plan and its detail header.
- **Errors.** A refused date or month is said under its field (the server's `effectiveFrom` /
  `effectiveMonth` field error); `terms-first-row-required` and `debt-paid-off` have their sentences.
  A 404 on `/terms` hides the sections. A sheet now scrolls to its banner when a save is refused.
- Code: `bills/domain/terms.dart`, `debt/domain/terms.dart`, `shared/terms_history.dart`,
  `shared/widgets/terms_history_list.dart`, `shared/widgets/month_picker.dart`. The terms lists are
  bare JSON arrays, so `CachedResource` gained a `decodeBody` hook. Tests: `terms_history_test.dart`,
  `terms_screens_test.dart`, `goldens/terms_golden_test.dart`; the terms routes are hand-written in
  `test/support/terms_shape.dart` until the fixture generator records them.

### One-time income and bills (#104)

A bonus, a tax refund, a gift, a car registration or a vet visit happens once. Income and bills
only took repeating schedules (and _Irregular_, which projects nothing), so these had nowhere to
go. A new schedule value, **`ONE_TIME`**, is for them.

**The schedule.** `schedule.kind` is `ONE_TIME` and the date is `schedule.anchorDate`. No other
schedule field is sent (`dayOfMonth`, `month` and `dayOfWeek` are refused, as for every kind). The
date is a plain calendar date in 1900-9999. It reuses `anchor_date` rather than adding a column, so
no row of an earlier release changes (`V58` only widens the two CHECK constraints by one case).

- **Income** takes the amount it takes today: a fixed amount per paycheck. **Hourly pay is refused**
  for a one-time source (`400 validation-failed`, field `payKind`): "weeks of hours" means nothing
  for one payment. An expected amount is just the fixed amount, as for any manual estimate.
- **A bill** takes its expected amount, category, _Paid from_, and _amount varies_ with tolerance,
  as any bill does.
- **A start date is not offered** and is ignored if sent: the date is the item's own start, so the
  entity stores none and a start date never hides it. A one-time item may still be retired like any
  other (an end date before its date drops it).

**Projection.** `Recurrence.datesIn(month)` returns the one date in its own month and an empty list
in every other. Everything downstream already reads that, so the item then behaves like a paycheck
or occurrence on a date:

- It counts in its month's income (or bills total) and in **What's left** for that month, and in no
  other month. Past and future months read as they would without it.
- The weekly check-in sees it in whichever week the date falls, like any paycheck or bill, and the
  step asks about it once, in that week.
- In the month's list (`GET /api/income?period=`, `GET /api/bills?period=`) it appears **only in its
  own month**. In every other month, and so after its month, it is left out of the list. Reading
  one by id (`GET /api/income/{id}?period=`) still works for any month.

**Mark received and Mark paid.** Unchanged from #87 and the bills _Paid from_ flow, because the date
is projected like any other: `PUT /api/income/{id}/paychecks/{date}` with `recordDeposit` and
`PUT /api/bills/{id}/occurrences/{date}` with the paid-from account. Rule 13 holds: the account
balance moves, the item owns the transaction it recorded, and Undo removes only that, refusing a
transaction that is reconciled, matched to a bank line or half of a transfer
(`SettledTransactionGuard`): income answers `409 income-deposit-linked`, a bill
`409 bill-payment-transaction-linked` (also when changing *Paid from* would replace such a
transaction). The balance is left as it was. A date other than the item's own is `404`.

**A settled one-time item cannot move.** Changing the schedule of a one-time item that already has a
receipt or an occurrence is `409 one-time-already-settled`: undo it first, or the old record would
be stranded and the new date could be marked again. The hourly-pay rule looks only at the terms in
force on the item's date, so a source that was hourly and is now fixed may become one-time.

**After its month.** It stays as history: its paycheck or occurrence (received, paid or still
unmarked) reads at its month, read-only in the sense that nothing outside that month lists it or
counts it. It is **not retired** and nothing nags: no other month lists it, so there is no overdue
carry-over into a later month's list or check-in. An unmarked one-time bill is still `overdue` when
its own month is read after its date, as any bill is.

**Planner (#54).** A scenario change `ADD` on a bill or an income source already carries a full
`schedule`, so a scenario can add a one-time bonus or bill to a month with no new change type.
The overlay projects it through the same `Recurrence`, and applying it writes a real `ONE_TIME`
item. A scenario that moves a real item to `ONE_TIME` via `EDIT` works the same way.

**Compatibility with the phone and web of the release before (checked, #104).** The 0.6.0 phone
parses the schedule with `ScheduleKind.parse` in `mobile/lib/features/bills/domain/bill.dart`: an
unrecognised value maps to `unknown` and never throws, the item is not dropped, the list parses,
and it renders with a neutral kind word and its date and amount from `occurrences` / `paychecks`.
The web (`isScheduleKind`, `scheduleKindKey`) does the same with `bills.kind.unknown`.

So **no filtering of the old client is needed**, and none is done. What an old phone cannot do is
edit a one-time item's schedule (the kind picker has no value for it, and `UNKNOWN` is refused by
the server with a `400`); it can still list it, Mark paid, Mark received and Undo, which touch no
schedule. A phone built from this change shows and edits it fully. Upgrade the server first.

**Upgrade.** `V58` drops and re-adds `ck_bills_schedule`, `ck_bills_schedule_parameters`,
`ck_income_sources_schedule` and `ck_income_sources_schedule_parameters`, each widened by the
`ONE_TIME` case; the five existing cases are copied unchanged, so every existing row satisfies them.
No row is updated and no column added. `IncomeOneTimeUpgradeIT` runs it against the demo household
(a monthly salary, a fortnightly job, yearly and irregular bills, a received paycheck). An existing
install sees nothing different until somebody adds a one-time item.
### As built (phone, #104)

**One time** is a schedule choice on the phone's bill and income sheets and in the Planner's Add a
bill and Add income. Built in `mobile/lib/features/bills/` and `planner/presentation/change_sheet.dart`.

- **Parsing.** `ScheduleKind.oneTime` is read from `ONE_TIME` and sent as `ONE_TIME`; `unknown`
  stays the fallback for any other value. Its only parameter is `anchorDate`, so `scheduleBody`
  sends `{kind, anchorDate}` and never a day, month or weekday.
- **The sheets.** Choosing One time shows a **Date** picker alone (hint: *The day it is due or arrives. It counts in that month only.*) and hides **Starts on**: no start date is sent for a one-time item. On the
  income sheet Hourly is hidden, pay is forced to *A fixed amount* (with a line saying why), and a
  source that was hourly is switched to fixed the moment One time is chosen. The Planner's sheet is
  the same `ScheduleFields`, and drops its start-date field the same way.
- **Words.** The Budget page marks a one-time bill or income source with a **One time** tag under
  its name and says *Once, on Aug 14, 2026* (`scheduleSaid`, one translated sentence). Goldens:
  `bills-one-time`, `bills-one-time-bill`, `bill-add-one-time`, `income-add-one-time`.
- **The weekly check-in tags it.** The check-in's lines carry no schedule, so the phone reads the
  month lists (`billsProvider`, `incomeProvider`, the Budget page's own cached reads) for each month
  a line falls in, and tags the income line, overdue item and step-3 row of a one-time id with
  **One time**. A list that has not loaded or failed adds no tag. At most two months, so at most
  four reads, none when the Budget page has already loaded them.
- **Refusals.** `bill-payment-transaction-linked`, `envelope-entry-transaction-linked` and
  `one-time-already-settled` resolve through `errorText` (`error.<code>`) wherever an `AppError` is
  shown, so each reads as its sentence on the bill's Undo, the envelope entry's removal and the
  sheet's Save.
- **An older server (compatibility).** There is no capability flag on `/api/meta` and the server's
  version is shown to administrators only. The signal every member can read is
  `GET /api/release-notes`: `oneTimeOfferedProvider` offers One time only when a release newer than
  `lastReleaseWithoutOneTime` (`0.6.0`) is in it (`serverHasOneTime`). Unread, unreachable with
  nothing cached, or a 404 all mean *not offered*. An item already one-time still shows the kind so
  it can be opened. Two consequences: a server running an unreleased build of `main` offers it only
  once the next release is cut, and the release notes must keep listing released versions.
  The server upgrades first.

### Every few months (#210, 0.12.0)

*"Once every 6 months. Once every 3."* A schedule value, **`EVERY_N_MONTHS`**, for a bill or an
income source that falls every 2 to 11 months: a quarterly water bill, a six-monthly insurance
premium, a dividend. One month is Every month and twelve is Every year, which stay as they are.

- **The schedule.** `schedule.kind` is `EVERY_N_MONTHS`, `schedule.everyMonths` is 2–11, and
  `schedule.anchorDate` is the **first due date** (reused, as `ONE_TIME` reuses it). `dayOfMonth`,
  `month` and `dayOfWeek` are refused, and `everyMonths` is refused on every other kind
  (`400 validation-failed`, naming the field). `everyMonths` outside 2–11 is a `400` too.
- **Projection.** `Recurrence.datesIn` gives the anchor's day in every N-th month counted from the
  anchor's month, clamped to the month's last day as `MONTHLY` is, and always from the anchor's
  own day: first due 31 January every 3 months falls on 30 April, then 31 July. Nothing before
  the first due date. Everything that projects reads that, so it counts in its months' bills total,
  `left`, the check-in, Home's Coming up, card reminders, the Planner and plan-link candidates, and
  in no other month. Mark paid and Mark received take only a projected date (`404` otherwise).
- **Start date.** The first due date is the start: the forms show no **Starts on** (income: the
  first payday), and when the schedule changes without a start date the server moves a bill's start
  to the new first date, earlier as well as later, as it now does for a fortnightly bill too. Moving
  10 March to 10 January projects January. An income source's start is cleared. An end date works as
  for any bill.
- **Monthly shares.** Where a paycheck is worked out from hours, one every N months covers
  `52 × N ÷ 12` weeks (`IncomeTerms.hourlyPaycheck`, `BigDecimal`). A debt paid by such a bill
  that covers N months of its minimum is paid on the bill's dates only: in a due month the bill
  carries the minimum, and in the months between the minimum counts nothing (`OwnPayments.skips`),
  so a $300 quarterly bill on a $100 a month loan takes $300 a quarter off what is left. A bill that
  falls short leaves the minimum counted every month, as before. A debt made from such a bill takes
  the bill ÷ N as its minimum. A yearly bill works the same way (debt-plan.md, "A bill that skips
  months").
- **Forms (web and phone).** **Every few months** follows Every year in the schedule picker,
  including the Planner's Add a bill and Add income. Choosing it shows one row, **Every [3]
  months** (a number field, 3 to start, 2–11, *"Enter 2 to 11 months."* otherwise), and the date
  field labelled **First due** (income: **First payday**). The row's summary reads *"Every 3 months
  · next Mar 4"*, the next date from today.
- **API (grows only).** Requests take an optional `schedule.everyMonths`; a client that never
  sends it behaves as before. Responses carry `everyMonths` only on an `EVERY_N_MONTHS` schedule
  and leave it out of every other, so every earlier response reads byte for byte as it did.
- **An older phone** parses the kind as `unknown` (`ScheduleKind.parse` never throws), lists the
  item with the neutral *"On a schedule"* and the dates and amounts the server projected, and can
  Mark paid, Mark received and Undo. **It can't edit the item at all**: its schedule picker has no
  value for the kind and the sheet requires one, and choosing another kind to get past it would
  overwrite the schedule. Edit it on the web or a newer phone. A phone built from this change
  offers the kind only when the server's release notes show a release after `0.11.0`
  (`everyFewMonthsOfferedProvider`), as One time is gated. The server upgrades first.
- **A kind a phone cannot read is kept from now on.** From 0.12.0 the phone's picker shows a kind
  it does not know as *"On a schedule"*, chosen, so the sheet saves; the edit sends no schedule
  (`sameSchedule` treats an unread kind left as it was as unchanged), and the server keeps it. A
  future kind is then editable (name, amount, account) on a phone a release behind.
- **Upgrade (`V102`).** Adds the nullable `every_months` column to `bills` and `income_sources`,
  re-adds the two schedule CHECKs on each with the six existing cases copied unchanged plus the new
  one, and adds `ck_*_every_months` tying the count to the kind and holding it to 2–11. No row is
  updated; an existing install sees nothing different until somebody chooses Every few months
  (`EveryFewMonthsUpgradeIT`, on the demo household).
- **Moves no money.** A schedule is a plan; Mark paid records the payment as for any bill (rule 13).

### An irregular bill is listed until it is paid (#210, 0.12.0)

An irregular bill projects no date, so it was listed only under *Not due this month*, and an owner
who made one could not find it. It is now listed with the month's bills under **Still to pay**, on
web and phone, in one line, *"No set date · Not counted until paid"*, with **Mark paid**, which asks
for the date and the account (recording on any date within the start and end dates, as before).

- **It counts nothing until paid**: not the bills total, `outstanding`, `left`, nor the "N bills"
  count beside the heading. Once paid that month it is a *Paid* row like any other and counts what
  was paid. A planning figure that moves no money says so on screen (rule 13).
- **Mark paid records the payment** from the chosen account (`requireTransaction`), so the account's
  balance moves and Undo takes back only that (ADR-0045). `EveryFewMonthsIT` and the money matrix
  (*"Mark paid on an irregular bill, Paid from checking"*) assert the balance.
- **The picker's Irregular option** says one line under the field: *"No set date. Mark it paid
  when it comes."* (income: *"… Mark it received when it comes."*).
- **Irregular income** was already listed: an active source with no paycheck this month is under
  *No paycheck this month*, on both clients, so the list had no gap and only the picker's line
  changed. Neither client offers a Received for a source with no paycheck yet; one is received by
  matching its bank deposit (0.10.2). Known gap, below.
- **As built.** Server: nothing changed; `GET /api/bills?period=` always listed an active irregular
  bill. Web: `noSetDateBills` / `notDueDatedBills` (`bills-month.ts`), the `no-date-bills` list in
  `bills.page.html`. Phone: the same two in `bills_month.dart`, `noDateRow` in `bills_screen.dart`.
  Goldens: `bills-irregular`, `bill-add-every-few-months`. UI spec:
  `tools/ui/specs/app/every-few-months.spec.ts`.

### Saving up for a bill (0.12.0, #212)

**Server built behind a flag (off); clients, check-in and Reports not built.** ADR-0093; the full
design and what is built are in [save-up-bills.md](save-up-bills.md).

- A bill paid every 2 months or more (*Every few months*, *Every year*, a dated *One time*) has a
  **Save up for it** switch and a savings account. Underneath is a fund on the goal engine that the
  bill owns; it is not in Goals.
- A schedule edit that leaves those kinds, or a debt link to the bill, is `409` while it saves up.
- **`bills` counts the share every month** of the cycle: `max(planned, set aside)`, the plan capped
  at what the cycle still needs, plus in the due month what the fund cannot cover. The occurrence's
  own amount is not counted, so $600 every 6 months reads $100 a month, June included.
- **Set aside** records a transfer into the savings account (or links a money-in row in it). The
  fund covers only money actually in it (`covered`, stored on the occurrence at payment); paying
  from another account moves exactly that back in the same save, and the payment's amount is then
  frozen until the move is undone.
- Funds are outside `goalsSetAside` and `goalWithdrawals`, and a link must be money in, so nothing
  counts twice and no link hides spending. Reports spread it by set-aside.

## Data model

`recurring_dismissals` (`V82`, #98): household, payee (`ON DELETE CASCADE`), who, when; unique per
payee.

`bills`, `bill_occurrences` and `income_sources` (`V14__bills_and_income.sql`).

- `bills`: `name`, `categoryId` (nullable), `expectedAmount`, `schedule` + its parameters,
  `amountVaries`, `tolerance`, `active`, `startDate` (nullable, `V30`), `paidFromAccountId`
  (nullable, `V31`), `endDate` (nullable, `V71`, #85; `ck_bills_end_after_start`), `everyMonths`
  (nullable, `V102`, #210; `ck_bills_every_months`). `income_sources` has `everyMonths` too.
- `bill_occurrences`: `(billId, dueDate)` unique, `period` as a month label, `expectedAmount`,
  `status`, `actualAmount`, `paidDate`, `transactionId`, `recordedTransaction`, `statusSource`.
- `income_sources`: `name`, `schedule` + parameters, `accountId` (nullable), `sourceOfTruth`,
  `active`, `startDate`, `endDate` (`V21__income_terms_and_receipts.sql`). `amount` mirrors the
  latest terms' plan paycheck, for an older client.
- `income_terms`: per source, `effectiveFrom` (null for the first, which has always applied) and
  `FIXED` `amount` or `HOURLY` `hourlyRate`, `minHours`, `maxHours`.
- `income_receipts`: `(incomeSourceId, payDate)` unique, `receivedAmount`, `transactionId`,
  `recordedTransaction` (`V54`, #87).
- `bill_terms` and `debt_terms` (`V49`, #61): per bill, `effectiveFrom` (null for the first) and
  `expectedAmount`, `amountVaries`, `tolerance`; per debt, `effectiveMonth` (the first of a month,
  null for the first) and `apr`, `minimumPayment`, `payment`, `monthsLeft`, `payoffMonth`,
  `originalTermMonths`, the three per-payment parts and `extraPerMonth`. The `bills` and `debts`
  columns mirror the row in force on the day of the last write.

Scoping is declarative throughout, as in slices 5 and 6: every foreign key is composite on
`(id, household_id)`.

A transaction attached to an occurrence or a receipt is unique across them — the same purchase cannot
settle two bills, for the reason ADR-0031 gives about envelope entries.

## API

| Method                              | Path                                 | Notes                                         |
| ----------------------------------- | ------------------------------------ | --------------------------------------------- |
| `GET`                               | `/api/bills?period=2026-08`          | Bills with this period's projected occurrence |
| `POST` · `PATCH` · `DELETE`         | `/api/bills[/{id}]`                  |                                               |
| `PUT`                               | `/api/bills/{id}/occurrences/{date}` | Record a status; `PAID` takes `paidFromAccountId` (records) or `transactionId` (links), and `requireTransaction` to refuse a bare tick (#115) |
| `DELETE`                            | `/api/bills/{id}/occurrences/{date}` | Back to projected — forget what was recorded  |
| `PATCH`                             | `/api/bills/{id}`                    | A changed amount takes `effectiveFrom` (#61); `endDate` is three-way (#85) |
| `GET`                               | `/api/bills/{id}/terms`              | The amount history, oldest first (#61)        |
| `DELETE`                            | `/api/bills/{id}/terms/{termsId}`    | Remove a row; the first stays (#61)           |
| `GET`                               | `/api/bill-suggestions?today=`       | "Looks like a bill" (#98): at most 20, one page; any member |
| `POST`                              | `/api/bill-suggestions/dismissals`   | `{payeeId}`: *Not a bill*. `204`; `OWNER`, `MEMBER` |
| `DELETE`                            | `/api/bill-suggestions/dismissals/{payeeId}` | Its undo. `204`; `OWNER`, `MEMBER` |
| `POST`                              | `/api/bill-suggestions/links`        | `{payeeId, accountId, billId}`: *Already have it*, a charge rule. `204`; `OWNER`, `MEMBER` |
| `GET` · `POST` · `PATCH` · `DELETE` | `/api/income[/{id}]`                 | `PATCH` with terms takes `effectiveFrom`      |
| `PUT`                               | `/api/income/{id}/paychecks/{date}`  | Mark received. Idempotent; creates the row; `recordDeposit` records the deposit (#87), `transactionId` links one, `requireDeposit` refuses a bare tick (#115) |
| `DELETE`                            | `/api/income/{id}/paychecks/{date}`  | Undo — back to the plan figure; removes a deposit it recorded |
| `GET`                               | `/api/periods/{period}/summary`      | Income, bills, envelopes, debts and what is left |
| `GET`                               | `/api/transactions/{id}/plan-candidates` | The unpaid occurrences or expected paychecks it could settle, one suggested (#112) |
| `GET`                               | `/api/bills/{id}/occurrences/{date}/transaction-candidates` | The transactions that could have paid it, within 14 days (#112); the one that looks like the payment is `suggestedBy` (#115) |
| `GET`                               | `/api/income/{id}/paychecks/{date}/deposit-candidates` | The deposits already recorded that could be this paycheck, within 14 days; one named like it is `suggestedBy` (#115) |
| `GET`                               | `/api/plan-candidates`               | The same, for a transaction not yet saved: within 7 days of `date`, suggested by rule or name only (#115) |
| `POST`                              | `/api/bank-candidates`               | The bank's rows Mark paid or Mark received could use; commit with `bankMatchToken` on the occurrence or paycheck `PUT` ([bank-connections](bank-connections.md), rule 30) |
| `POST`                              | `/api/transactions/{id}/plan-link`   | Attach it to an occurrence or a paycheck; `rememberRule` writes the charge rule, `recordDebtPayment` the debt's payment (#112) |
| `DELETE`                            | `/api/transactions/{id}/plan-link`   | Detach: back to `DUE` / expected, transaction stays (#112) |

`PUT` rather than `POST` for an occurrence: the URL is valid before anything exists at it, and
recording the same status twice is the same request twice. `{date}` is the occurrence's due date,
as `2026-08-15` — see ADR-0032 for why that, and not the month.

A date the bill's schedule does not imply is a `404`: the URL names an occurrence that does not and
cannot exist. The exception is an `IRREGULAR` bill, which projects nothing by definition — there,
recording against a date is what brings the occurrence into being.

A retired bill refuses new records (`bill-inactive`) and keeps the ones it has. It is retired, not
erased. A paycheck follows the same date rule, so a retired source still takes a receipt for a
paycheck on or before its end date.

An income source's response keeps `amount` (the plan paycheck under the terms in effect at the
period's end; the low end for an hourly one), `dates` and `expectedForPeriod` (the period's
income from that source, receipts included), and adds `payKind`, `hourlyRate`, `minHours`,
`maxHours`, `maxAmount` (the high-end paycheck), `startDate`, `endDate` and `paychecks`. A
`PATCH` sends terms wholesale: `payKind` with its own fields, or `amount` alone for a fixed
amount, as an older client does. `amount` alone against hourly terms (in effect from the change, or
dated after it) is a `409 income-pay-kind-required`, because that client cannot see them. Changing
only the terms still moves the source's `version`.

A `PAID` record without a `paidDate` is dated "today", and the server's clock is UTC: east of UTC,
the morning of the 1st is still the last day of the month before on the server. So the record takes
an optional `today`, the client's own date, which is what "today" means when it is sent. It must be
today somewhere on Earth (UTC−12 to UTC+14) or it is a `400 validation-failed` naming `today`;
without it the server's date is used. The weekly check-in's completion and an income `PATCH` (the
day an undated pay change or retirement takes effect) take the same field, and all go through
`HouseholdDay`.

## UI

`/bills` — headed **Bills & income**, reached from **Bills** in the nav, with four blocks in the order the designs show them, under a month
picker (previous / next) that every block follows at once:

1. **What's left** — the one figure the page is for, with **Income** and **Committed this month**
   beneath it, and the four parts of committed (**Bills**, **Envelopes**, **Debt payments**,
   **Goals**), each opening its breakdown in place (see
   [Committed this month](#committed-this-month)). Then a secondary line reading "£266.00 of £1,200.00 still to pay" — a sentence rather than the two
   figures with a slash between them, which reads as a ratio. The card also says in so many words
   that bills count whether or not they are paid: the headline not moving when you tick one off
   is correct, and is the thing people misread. It comes from
   `GET /api/periods/{period}/summary` rather than from adding the other blocks up, so the
   headline cannot disagree with them. **It is rendered negative when it is negative** — never
   clamped — and a negative figure is coloured with `--negative` (`--color-accent-text` before
   0.9.0), because the olive brand reads as success.
2. **Income** — sources and the month's total. A source shows what arrives each time (a range for
   hourly pay), the month's figure, and **one row per paycheck**: a fortnightly wage lands two or
   three times, and that is the month the household has rather than a figure averaged flat. Each
   row shows its date and plan figure with **Mark received**, which asks for the amount pre-filled
   with the plan figure; a received row shows what arrived, labelled, with **Undo**. The income
   dialog chooses **Fixed amount** or **Hourly** ("Take-home per hour", "Hours per week" from–to),
   takes an optional start date, and, when the pay changes, asks **from when** — the next
   paycheck, or a date. **Retire** asks for the last day it counts.
3. **Bills** — each bill with **one row per occurrence**, and each row its own due date, status
   and one-tap **Mark paid** (`PUT` to that row's date with the device's own `today`, and no
   amount or `paidDate`, so it is recorded on the household's today — see the API section). A
   weekly bill is four or five rows; a bill with no occurrence this month is still listed and
   says why. **Mark paid is the only control in the open**, and only on a row that is actually
   `DUE`: a weekly bill is five rows a month, and five buttons on each buries the one anybody
   taps — and on a skipped row it contradicted the tag beside it. The corrections live behind a
   **Correct this** disclosure: **Paid a different amount…**, **Skip**, **Mark as due**,
   **Forget** (only on a `recorded` occurrence, with a confirmation that says it is not the same
   as marking it due), and **Mark paid** when the row is skipped. An `IRREGULAR` bill gets
   **Mark paid**, which chooses the date, because recording against one is what brings its
   occurrence into being — and its amount field opens empty with a hint that says so, rather than
   promising a budgeted figure it has not got. **Paid from** in the payment sheet, and one-tap
   **Mark paid**, preselect the account this person last paid a bill from (one tap only when the bill
   names its own open account); "Not from an account" is
   always offered. A paid row says **Paid from Everyday Checking**, which opens the transaction.
4. **Envelopes** — a summary block using `envelopesAllocated`, linking to `/envelopes`. The
   block slice 6 deliberately did not build, because this page did not exist; it is a link and a
   figure, not a second envelopes screen.
5. **Owed** — the fourth block, added by slice 10 and linking to `/debt-plan`: `owed`, `debtCount`,
   and the counted-once sentence in the household's own language (*"Minimums · each counted once
   here (the car payment is its bill row) — £645"*). The **What's left** card shows
   `debtPayments` as **Debt payments**, so the car payment is listed with its debt. The card and
   the headline both come from
   `GET /api/periods/{period}/summary`, which composes them from the debt service — so the page
   cannot show an Owed card its own headline disagrees with.
6. **Goals** — slice 11 adds no block, only the fifth term. The **What's left** card shows
   `goalsSetAside` as **Goals**, with a one-line note on how a goal counts.
   The goals themselves are on `/goals`.

A bill whose every occurrence this month is paid or skipped is not listed with the others: the
bills block ends with one collapsed line, **Paid (N) · $X**, X being the paid actuals, and
tapping it lists those bills under it (collapsed on every visit, never remembered). Unpaid bills
stay above it in the server's order, then the bills with nothing due.

A bill that is overdue says so. A bill paid for other than its expected amount shows both figures,
labelled, and is tagged as not what was budgeted — and **one** figure when they agree, because the
difference is the useful number and there is no difference to report. A skipped row keeps its
figure struck through and labelled "not counted this month", so it is visible and visibly not part
of what the month costs.

A recorded occurrence says **how** it was recorded — "You recorded this" — so a figure somebody
asserted is never shown as one the app inferred. It does **not** say **which** person: no user is
stored against an occurrence. See Known gaps.

The bill and income dialogs share one schedule editor: a kind, and only the parameters that kind
uses. It takes its heading from the caller — "When it is due" for a bill, **"When it arrives"** for
income, because money coming in is not due. **Changing the kind clears the parameters that stopped applying**, and the request is built
from the same table the editor reads, because sending a parameter a kind has no use for is a
`400`. `amountVaries` and `tolerance` move together — the tolerance field appears only when the
box is ticked, and a patch sends both or neither.

A bill takes an optional **Ends on** in its dialog and sheet (web and phone, #85); an ended bill with
nothing in the month is listed under **Ended bills** ([A bill ends on a
date](#a-bill-ends-on-a-date-85-070)).

A `VIEWER` sees every figure, both totals, every occurrence row, and no write control at all.
Retiring a bill or a source is `PATCH active: false` (a source with its `endDate`) and is offered
as **Retire** with **Restore** beside the retired list; deleting is separate, destructive, and says what it keeps.

## Security considerations

- Household-scoped throughout; an id from a path is a lookup key and another household's is `404`.
- **The recorded-row pickers (#115, 0.8.0)**, threat-modelled before building:
  - *Assets*: the household's unplanned spending and deposits (payee, amount, date, account
    name) and which bill or paycheck they look like.
  - *Attacks considered*: another household's bill, source or account id in the path or
    `accountId` (refused: each is looked up through the caller's membership, `404`, and every
    query names the household, so `suggestedBy` cannot be reached for a row or name of theirs
    either); a `VIEWER` reading (allowed, as the ledger already shows them the same rows); a
    `VIEWER` acting on a pick (the `PUT`s and the attach stay `403`); a forged `transactionId` from
    the list (the link path re-checks household, direction, currency and ownership, under a row
    lock); a huge window (fixed at 14 days, 50 rows, never client-sized); an amount or payee in
    logs (records' `toString`s carry ids and counts only). *Ruled out*: the status codes tell
    "no such bill" from "no such account" only for ids of the caller's own household, which they
    can already list.
  - *Accepted*: a suggestion can be wrong (two charges to one payee in the window); it is only
    ever pre-selected in a dialog the person confirms, never linked by a tap alone, and a link is
    undone by detaching (ADR-0045).
  - *Tests*: `PlanLinkIT` (`…members_only_and_never_reaches_another_household` for both pickers,
    the `suggestedBy` cases, linking the suggested row leaves the balance unchanged) and the
    `deposit-candidates` entry in `AuthorizationEndpoints`.
- A `VIEWER` reads everything and marks nothing paid.
- **No amounts in logs.** A bill's amount is somebody's rent.
- The `period` in a path is parsed, not interpolated: a malformed one is a `400`, never a query.
- Every date an income request carries (`startDate`, `effectiveFrom`, `endDate`, the `{payDate}`
  path), a bill's `startDate` and `endDate` and a bill occurrence's `{date}` path fall in
  1900–9999, or are a `400` naming the field (`dueDate` for the occurrence).

## Out of scope

- **`ChargeRule` and auto-matching** — needs a connected account (slice 16).
- **`AUTO` income from history** — needs reporting (slice 13).
- **Reminders and notifications.** Nothing in the core may require a service we operate
  (non-negotiable #9), so this is a later, opt-in decision.

## Known gaps

- **Receiving an irregular paycheck from the list (#210).** An irregular income source is listed,
  and the server takes a receipt on any date in its range, but neither client offers Received for
  one with no paycheck yet; it is received by matching its deposit. A date picker like the
  irregular bill's Mark paid would close it.

- **A paycheck's deposit is not linked on its own yet (#176, AG1).** A synced or typed deposit is
  linked to its paycheck by hand (the paycheck's suggestion). Statement names on income, linking
  automatically when exactly one unreceived paycheck is within three days, are planned.

- Changing a bill's schedule re-projects **past** periods that nobody recorded anything against.
  ADR-0032 explains why that is the right trade; it is still a surprise worth knowing about.
- **A bill and an envelope can double-count the same plan.** Rent recorded as a bill _and_ given
  an envelope is subtracted twice from what's left. Nothing stops it, because nothing can tell the
  two apart, and the alternative — matching bills to envelopes by name or category — would be
  guessing. The page shows the three terms, so the double is visible rather than hidden.
- **An occurrence does not record who settled it.** `statusSource` says a person did it rather
  than a rule, which is what it is for, but not which person — so a household of two cannot tell
  who ticked a bill off. The column does not exist yet; nothing is lost by adding it later.
- The server can attach an existing transaction to an occurrence or a paycheck (see [Attaching an
  existing transaction](#attaching-an-existing-transaction-112)). The web offers it (the ledger's
  panel and the Bills page's *use a recorded transaction*); the phone has both (#112), and since #115
  the ledger's follow-up card is gone from both: the entry form carries the question instead.
- Marking a bill unpaid with the occurrence `PUT` (`DUE`) does not remove a debt payment an attach or
  a check-in logged for it; only unlinking the charge does. It does remove the one *this* mark
  recorded (next section).
- Deleting a transaction, or undoing the import that wrote it, returns an occurrence a charge rule
  auto-matched to `DUE`. One a person attached keeps its `PAID` record, unlinked, as it always did.
- An envelope entry, a goal contribution or a debt payment cannot link a transaction a bill or a
  paycheck already owns (`409 transaction-already-planned`); each takes the transaction's row lock
  first, as attaching does, so the two cannot both succeed.
- An `IRREGULAR` income source projects no paychecks. Since 0.10.2 it takes a receipt on any date
  within its start and end dates, and is offered for a deposit on that deposit's own date.

## Testing notes

- `PlanLinkIT` — candidates (suggestion by rule and by amount, ambiguity, paid ones not offered,
  money in, transfer / foreign / owned), attach (balance and transaction count unchanged, What's left
  drops by the amount), `409` for a second attach, a settled occurrence and an owned row, `403` for a
  `VIEWER`, `404` across households, `400` for a malformed body, CSRF and bearer, detach, and
  auto-attach on create and on import (tolerance, other account, paid and skipped never touched).
  The recorded-row pickers (#115, 0.8.0): the nearest row named like the bill is `suggestedBy`
  and a same-amount stranger is not; a charge-rule row that fits beats a nearer name match, and one
  that does not fit is no reason; a payee named like two bills suggests neither, and a bill that has ended does not share its name with a new one; linking the
  suggested row (bill or paycheck) leaves the row count and the account balance unchanged and drops
  it from the list; the deposit list leaves out money out, another currency and rows past 14 days;
  both lists are members-only and never reach another household.
- `BillIT` — projection across all five schedules, the clamped month end, overdue derivation,
  idempotent `PUT`, and that a projected period and an untouched one read identically.
- `BillPaidDateIT` — at 23:00 UTC on Aug 31, a mark-paid sent with `today` Sep 1 is paid on Sep 1,
  one without `today` on Aug 31, and a `today` nobody on Earth is living in is a `400` naming it.
- `BillProjectionTest` — the schedule arithmetic as a unit, including February and leap years.
- `IncomeIT`, `PeriodSummaryIT` — the figure the page leads with. `IncomePaycheckIT` — dated
  terms, the low-end plan, receipts overriding it, retiring with an end date, and the older
  client's requests. `IncomeChangeDayIT` — `today` on a pay change and a retirement.
  `IncomeTermsTest` — the paycheck arithmetic.
- `DebtPeriodSummaryIT` (slice 10) — the fourth term: the counted-once arithmetic on the designs'
  own 185 / 342 / 118, that `left` subtracts 303 and **not** 645, and that deleting the linked bill
  makes it 645. `PeriodSummaryIT`'s own cases stay green because a household with no debts has a
  fourth term of zero, which is the property that made this a safe change to a shipped figure.
- `GoalPeriodSummaryIT` (slice 11) — the fifth term, asserted as numbers: a plan of 110 with 0, 50
  and 200 recorded gives 110, 110 and 200; a withdrawal never raises it; a month that began reached
  counts only what was recorded; archived, foreign-currency and starting amounts count nothing; a
  plan step set for next month leaves this month unmoved; and `debtPlanExtra` is reported and not
  subtracted. `PeriodSummaryIT` and `DebtPeriodSummaryIT` stay green unchanged.
- `bills-data.spec.ts` — the request builders: a schedule sends only its own parameters, a kind
  change clears and re-requires them, `amountVaries` and `tolerance` travel together, an amount
  stays a string, and recording a status is a `PUT` to a date with no version.
- `bills.page.spec.ts` — what a person sees: `left` rendered negative and styled as bad, a weekly
  bill as four independently markable rows, Mark paid reaching the tapped date and no other,
  overdue and surprising, Forget offered only on a recorded occurrence, and a `VIEWER` with every
  figure and no button.

**As built (backend, #87)**

- `V54` adds `income_receipts.recorded_transaction` (default false, so every existing receipt keeps
  meaning "linked or nothing"), a CHECK that a recorded receipt has a `transaction_id`, and a
  `BEFORE UPDATE OF transaction_id` trigger that clears the flag when the foreign key's `ON DELETE
  SET NULL` removes the link, so deleting a deposit, its account or an import batch never trips the
  CHECK.
- Request: `ReceivePaycheckRequest.recordDeposit` (`Boolean`, optional). Response and the period's
  paychecks: `PaycheckResponse.recordedTransaction` (boolean). Both additive. Upgrade the server
  before the phone.
- `IncomeService.receive` and `undo` lock the source row (`findByIdAndHouseholdIdForUpdate`), so a
  double `PUT` queues and the second amends the first's deposit. The writes go through
  `TransactionService.recordDeposit` / `amendRecordedDeposit` / `deleteRecorded`, which join the
  caller's transaction.
- The weekly check-in only reads paychecks; its *Mark received* calls the same endpoint, so there is
  no second write path.
- **A deposit that is now half of a transfer** is not the receipt's alone, so, as for a bill
  payment, any re-PUT of that paycheck is `409 income-deposit-linked` whatever `recordDeposit` or
  `transactionId` say. Undo still works and leaves the transfer's legs.
- **Amending is conservative.** A re-PUT whose amount and date already match writes nothing. If the
  amount would change and the deposit is `RECONCILED` or carries an `external_id` (an import's
  bank identity, e.g. after *Same one*), it is `409 income-deposit-linked` rather than rewritten:
  undo the paycheck first. An unchanged amount on such a row is left alone, date included.
- **One plan item per recorded transaction.** A transaction a receipt recorded cannot be attached
  to a goal contribution, a debt payment or an envelope entry (`409 transaction-recorded-by-income`,
  the bill guard's twin), checked in `GoalService`, `DebtLinks` and `EnvelopeService` through
  `IncomeReceiptRepository.existsRecordedBy`.
- Undo after *Same one* is refused (`409 income-deposit-linked`): the statement has matched the
  deposit, so it stays until it is deleted from the ledger.

**As built (web, #87)**

- The Received dialog (`paycheck-dialog.component`) takes `accountName`; with one it shows an
  *Add to {account}* checkbox, ticked for a new receipt and, for a received paycheck, reflecting
  `recordedTransaction`. It sends `recordDeposit: true` or `false`; with no account the box is
  hidden and the field is left out. A received paycheck linked to a transaction it did not record
  offers no box (the server would refuse it as `income-deposit-linked`).
- The weekly check-in's *Mark received* reuses the dialog. The check-in line's account is the
  matched hint's, not the source's, so the page reads the source (`GET /api/income/{id}`) for its
  `accountName`; if that read fails the box is simply not offered.
- A received row with `recordedTransaction` reads *In {account}*. Errors `no-account`,
  `one-or-the-other`, `income-deposit-linked` and `transaction-recorded-by-income` have short
  messages in `en.json`; the shared `currency-mismatch` text was made neutral.
- Checked by `paycheck-dialog.component.spec.ts`, the page specs, and
  `tools/ui/specs/app/paycheck-deposit.spec.ts` (both viewports, both themes).

**As built (phone, #87)**

Same behaviour and wording as the web, from the same keys (`bills.income.addToAccount`,
`bills.income.inAccount`, the four new error keys). Needs the server upgraded first; against an
older server every new field is simply absent and the request is as it was.

- `Paycheck` reads `transactionId` and `recordedTransaction` leniently. `ReceivePaycheckSheet`
  takes `accountName`; with one it shows an *Add to {account}* checkbox, ticked for a new receipt,
  and sends `recordDeposit` true or false (`receiveBody`). With no account, or a received paycheck
  linked to a transaction it did not record (`Paycheck.linkedElsewhere`), no box shows and the
  field is left out. A received row has no *Received* button, so the sheet only opens on an
  unreceived paycheck today; the linked rule is kept for parity and covered at the model.
- The weekly check-in's *Mark received* reads the source (`GET /api/income/{id}?period=`,
  `readIncomeSource`) for its own `accountName`: the line's account is the matched hint's. A failed
  or 404 read means no box and no `recordDeposit`.
- A received row with `recordedTransaction` reads *In {account}* under its date and figure.
- Errors resolve by code through the generated lookup, so `no-account`, `one-or-the-other`,
  `income-deposit-linked` and `transaction-recorded-by-income` need no screen code.
- Checked by `bills_screen_test.dart` (ticked, unticked, no account, the note, no note when only
  linked), `check_in_test.dart` (the source's account, none, older server),
  `bills_requests_test.dart` (body, older-server parse), and the goldens
  `bills-paycheck-receive-sheet` and `bills-paycheck-recorded`, light and dark. The recordings
  predate `recordDeposit`, so those tests answer the PUT by hand (`intercept`) and the check-in's
  source read through `FixtureServer.incomeSource`; regenerate with `DemoFixtureIT` when the
  fixtures are next refreshed.

### As built (web, #104)

- **Forms.** `ONE_TIME` is the sixth choice of _How often_ on the bill, income and Planner forms
  (`SCHEDULE_KINDS`, `SCHEDULE_PARAMETERS`: its one parameter is `anchorDate`). Choosing it shows a
  single required **Date** field (`bills.oneTime.date`, with a hint) and clears the other schedule
  fields. On income it also hides the Hourly choice and forces `payKind` to `FIXED`, and "Starts on"
  is hidden on income, bills and the Planner (never sent: `startsOnItsOwn`, `buildPayload`).
- **Description.** `scheduleSaid` reads `bills.said.ONE_TIME`: "Once, on 14 Mar 2026". The Budget
  page's income and bill rows show it and a small **One time** tag (`bills.kind.ONE_TIME`).
- **Weekly check-in.** The week's lines carry no schedule, so the page reads the month lists for
  the months in the week and tags one-time lines, best effort: a failed read leaves the tag out.
- **Errors.** `bill-payment-transaction-linked`, `envelope-entry-transaction-linked` and
  `one-time-already-settled` are worded by `errorMessage` and shown wherever an error alert is: the
  Budget page's row alert (undo a payment), the Envelopes page's row alert (remove an entry) and the
  bill and income dialogs (a schedule edit of a settled item).
- **Tests.** `bills/components/one-time.spec.ts` (form switching, date required, hourly hidden,
  request, sentence, planner payload, the three messages); UI check `tools/ui/specs/app/one-time.spec.ts`
  with the mock's `oneTime` option, both viewports and themes.

## Redesign (A), 0.9.0

Issue #180, ADR-0085. Phase 5 of `../plans/redesign-a.md` (0.9.x); the page moves into the Budget
place in phase 1 as its second tab, *Bills & income*, unchanged until then. Mockup:
`../plans/redesign-a/bills-desktop-light.png`. Tokens from `design/tokens/warm.css`. **No rule above
changes.** What's left moves to Budget's *Still free* card (`envelopes.md`, *Redesign (A)*), so this
tab is the list of what is due and what is coming in.

### Layout

Desktop: the month switcher and **Add a bill** in the place header; three figure tiles in a row;
then two columns, about 3 : 2: **Still to pay** and **Paid** on the left; **Paid so far**, **Coming
in**, the bill suggestions and **Not due this month** on the right. Phone: one column, tiles stacked
in pairs.

**0.9.1 (owner request #3).** The right column ended a screen above the left. *Not due this month*
moved under *Coming in*, and a **Paid so far** card heads the column: one bar in three parts, paid
(`--chart-1`), overdue (`--negative`) and the rest still to pay (`--chart-3`), each a share of the
bills `total` through `amountFraction` (`outstanding` and `overdue`), so no money is summed or
subtracted. Its key says *"Paid: 4 of 8"* (the tile's count), *"Overdue: $186.00"* (left out at
zero, with the alert icon) and *"Still to pay: $608.00"*; the bar is a `role="img"` named *"4 of 8
bills paid in August 2026. $608.00 still to pay."* Not drawn for a month with no bills. The phone
app draws the same card under the tiles, above *Still to pay* (`PaidSoFarCard`, `paidShares` in
`bills_month.dart`); its key is excluded from semantics, so the bar's label is read once.

### Figure tiles

From `GET /api/bills?period={M}` and `GET /api/income?period={M}` only.

| Tile | Figure | Under it |
| --- | --- | --- |
| *Coming in* | income `total` | *"1 of 3 paychecks received"* (counted from `paychecks[].received`) |
| *Bills this month* | bills `total` | *"5 of 9 paid"* (occurrences counted by `status`) |
| *Still to pay* | `outstanding` | *"$186.00 overdue"* (`overdue`), left out at zero, in `--negative` with the alert icon |

The mockup's *"$220.00 received so far"* and *"$1,693.10 paid"* are cut: each is a sum or a
difference no field carries (`receivedTotal` and `paidTotal` are API gaps if the owner wants them).

### Still to pay

`h2` *"Still to pay"* and *"4 bills"*. A row per `DUE` occurrence, overdue first, then by date:
a date block (day over month, *"10 / AUG"*, `--surface-sunk`, `--radius-md`), the bill's `name`,
one meta fact (*"10 days late"* when `overdue`, from the date; else *"Every Friday · tomorrow"* from
`schedule`; a debt's bill *"Pays the Car loan · from Everyday Checking"* from `debtName` and
`paidFromAccountName`), the `expectedAmount`, and **Mark paid** (the existing sheet; not for a
`VIEWER`). An overdue row has the *Overdue* chip. A bill question from *Needs you* about one of these
bills sits under the list as the shared inbox card (`bank-connections.md`, *Redesign (A)*, kind 1).

### Paid

`h3` *"Paid"*, collapsed to the latest three with **Show all**. A row per `PAID` occurrence: the date
block, `name`, *"Matched from your bank · Aug 3 · Everyday Checking"* when `statusSource` is
`AUTO_MATCHED`, else *"You recorded this · Aug 7"*, the `actualAmount`, and a check chip
(`--positive-soft`). Tap opens the occurrence (Undo paid, unchanged).

### Not due this month

Bills with no occurrence in `{M}`: *"Every year on April 30"* from `schedule`; a one-time bill not
yet dated, *"No set date. Record it when it happens."* with **Mark paid**.

### Coming in

`h2` *"Coming in"* and **Add**. A row per paycheck of `GET /api/income?period={M}`: the source `name`,
*"Received Aug 7"* (`received`, `receivedAmount` as the figure) or *"Expected tomorrow · Everyday
Checking"* (`plannedAmount`, `accountName`) with **Mark received** (the existing Mark received sheet). The
mockup's *"When the deposit arrives from your bank, it's ticked for you."* is cut: deposits are not
matched by name.

### Looks like a bill

The existing suggestions (#98) show here as the shared inbox card (*Needs you*, kind 6) under Coming
in, at most three, with **See all** opening *Needs you*.

### States, phone, tests

Empty month: *"Nothing planned for {Month} yet."*, **Add a bill** and **Add a paycheck**. Loading:
tile and row shapes. Error: per section. `VIEWER`: no Add, Mark paid, Received or answers.
`bills_screen.dart` takes the same sections and copy. Tests: tile figures equal the endpoints;
the counts; ordering; `AUTO_MATCHED` wording; a `VIEWER` sees no buttons. Goldens light and dark.
User guide: *add-a-bill*, *mark-a-bill-paid*, *add-your-income* are recaptured.

### What was built (phase 5a)

Web `features/bills/` and phone `features/bills/`, both from one ordering and counting rule
(`data/bills-month.ts`, `domain/bills_month.dart`, the same test cases; no money arithmetic). The
phone is one column in the same order, with each row's *More* as a sheet.
Where it reads the sections above differently, and why:

- **Skipped occurrences count in neither tile number**, as the server's `total` leaves them out.
  They are listed under *Not due this month* with a *Skipped* chip, the amount struck through and
  *"not counted this month"*.
- **The tile counts run over every bill and source the server sends**, retired ones included,
  because `total` does too. The row lists show active bills only; a retired bill with a payment
  this month is the one case where the two differ.
- **A card-payment match keeps its words**, *"Paid by a card payment · Aug 3"*, not *"Matched from
  your bank"*: it was not matched from a bank.
- **Every correction moves into the row's *More***: Paid a different amount, Paid from another
  account, Use a transaction already recorded, Skip, Mark as due, Forget, Link a transaction, Edit,
  Retire, Delete, Amount history, the check-in mappings, and the bill's facts (schedule, starts and
  ends, paid from, category, *"Changes from…"*). Only **Mark paid**, **Mark received** and a bill's **Pay**
  link sit in the open. Each endpoint and request body is unchanged.
- **A source's *"Expected this month"* is a line in its paycheck's *More*.** Sources with no paycheck
  this month are listed under *"No paycheck this month"*; retired sources sit collapsed.
- **What's left, the money tips, Owed and Envelopes stay**, under one quiet heading *"How the month
  adds up"* below the columns, until Budget's *Still free* card (phase 4) takes them.
- **Each section reads and fails on its own** (bills, income, the month summary), each with **Try
  again**. A 403 still means no household.
- **The shared components carry the look**: the place header's month is
  `app-month-switcher`, still inside the *Choose a month* navigation landmark; the status chips are
  `app-chip`, in the phone's tones: *Overdue* `negative`, *Paid* `positive`, *Not what was budgeted*,
  *Paid, no transaction* and *No deposit* `warning`, *Skipped* `info`, *Mapped* `bank`. Each *Looks
  like a bill* suggestion is an `app-inbox-item` (kind 6): **Add it** (primary) and **Already have
  it** (only while there is an active bill) as its two answers, then **Not a bill** as a text
  button, with the *Which bill is it?* picker opening under them. The card's one line joins the
  amount, cadence and next date with where it was seen. Every answer calls what it called before.
  No payee avatars: the section above does not ask for them.
- **On the phone, *See all* under Looks like a bill opens Needs you** (`/more/bank`), as the web's
  opens `/bank-connections/questions`. Offline with no cached income, the *Coming in* tile is left
  out and its section says why.
- ***Needs you*'s bill question under Still to pay** (kind 1): a question from `GET
  /api/bill-matches` `asks` is shown under the Still to pay rows when any of its choices names one
  of those occurrences (bill and due date; `asksAbout` in `data/bills-month.ts` and
  `domain/bills_month.dart`, the same test cases). It is the same card, answers and Undo as Needs
  you (`app-bill-question-list` / `BillQuestionsSection` with `about:`), and the same endpoints:
  **Mark paid** marks the bill paid with the bank's charge, which is already recorded, so no money
  is recorded twice. The month is read again after an answer. Questions about other bills, and the
  card and debt questions, stay on Needs you alone. A failed read, or an older server, leaves only
  this card out.
- **Kind 6's note**: each *Looks like a bill* card says *"Adding it plans $15.49 monthly. No money
  moves."* (`bills.suggest.note`, the suggestion's amount and cadence words) under its answers, tied
  to **Add it**; a `VIEWER`, who has no answers, has no note (CLAUDE.md #13).
- **Not yet:** the screenshot recapture (one pass at the end of 0.9.0).

### One paycheck's own figures (0.9.2)

The owner's report: a paycheck's *More* (*"Northwind Pay · Dec 2, 2026"*) listed only the source's
facts (*"Each time $3,905.10"*, the terms in effect at the month's end), and its one **Edit** opened
the whole source on that amount, while the date planned $4,180.00 under an earlier dated change of
pay and received $4,179.85. There is **no per-date override** in the model: a paycheck's
`plannedAmount` is the terms in effect on its pay date (ADR-0044), its received figure is its
receipt. What regressed in the redesign (phone `30f0882e`, web `4b585316`) was where the date's own
figures show: before it, each source card listed its paychecks with *Planned* and *Received* side by
side and kept **Edit** on the source's header; the redesign put the source's facts and Edit under a
heading naming one date. Neither client ever had a per-paycheck change, so changing what arrived took
Undo and Received again.

- **The facts start with the date's own figures**: *"Planned {amount}"* (`plannedAmount`) and, once
  received, *"Received {amount}"* (`receivedAmount`), then the source's facts as before.
- **Change the amount received** (a received paycheck): the existing Received sheet or dialog,
  opened on `receivedAmount` with *"Prefilled with what you recorded…"*. What it sends depends on
  the deposit the paycheck already has (fixed after the 0.9.2 money review):
  - **One the receipt recorded** (`recordedTransaction`): `{receivedAmount, requireDeposit}`, **no
    `recordDeposit`**. The server's "absent" branch amends that deposit **in its own account**.
    `recordDeposit: true` would delete it and record it again in the source's *current* account, so
    a December paycheck corrected after direct deposit moved from one checking account to another would move its money
    to the new one. *"The deposit stays in its account. Its amount changes to match."* No other deposit
    is offered beside it, and a source with no account now can still correct it.
  - **One it is only linked to**: `{receivedAmount, transactionId: <the same one>,
    requireDeposit}`. The link stays and no money moves (the deposit is the ledger's). Without the
    `transactionId` the server reads a receipt with no deposit and refuses it (`422
    paycheck-needs-deposit`). *"The linked transaction isn't changed. Only this paycheck's figure
    is."*
  - **None** (*No deposit*): as Received, `recordDeposit: true`, which records one at the new
    amount in the source's account (or *Use a deposit already recorded*).
  - `IncomeDepositIT` asserts both accounts' balances after a change of account, the linked case,
    and the no-deposit case.
- **Change the planned amount** (not received, active, fixed pay): a one-field sheet or dialog,
  *"Planned for this paycheck"*, opened on that date's `plannedAmount`. It saves the source `PATCH`
  `{version, amount, effectiveFrom: payDate}`: this paycheck and later ones plan it, earlier ones
  keep theirs, and **terms that start on or after the date are deleted** (`IncomeService` replaces
  them), so a pay change already set for a later date is gone. The hint says it outright: *"This
  and later paychecks plan this. Any later pay change is replaced. No money moves."* An unchanged
  amount sends nothing. **No `payKind`** is sent, so the server's guard refuses an amount that would
  replace hourly pay set for a later date (`409 income-pay-kind-required`, shown as *"That pay is
  hourly, so a single amount can't replace it. Nothing was saved."*). Hourly sources are not offered
  it: their figure is rate × hours, not an amount to type.
  - **Not built: asking before a later pay change is replaced.** The clients cannot see later terms
    (an income source has no terms endpoint or `nextTermsChange`). An additive field would do it,
    but every committed phone fixture with an income response would need regenerating, which needs
    Docker; left for after 0.9.2, with the wording above in its place.
- **A `VIEWER`** sees the date's figures and neither change (tests on both clients).
- **From a paycheck, Edit reads *"Edit the whole schedule"***; a source with no paycheck this month
  keeps **Edit**.
- **No server change**; no new field. A phone a release behind keeps its two actions.
- **A true one-off figure for one date** (a bonus on one paycheck, nothing after it) is not in the
  model. It would need a per-paycheck plan row and an ADR; not built.

Two figures from the owner's screenshots, checked against the code:

- **"Counting from Dec 30, 2026"** is the stored fortnightly anchor. Neither client nor the server
  moves it on save: the form sends the schedule only when it differs (`sameSchedule`) and the server
  re-anchors nothing. A future anchor is harmless here: `Recurrence` steps from it in both
  directions (`floorMod`), so Dec 2, 16 and 30 are the same Wednesdays, and an income source, unlike
  a bill, takes no start date from its anchor, so no earlier paycheck is hidden.
- **"Expected this month $11,990.05"** is `expectedForPeriod`: received amounts plus the plan figure
  of each paycheck not received, each date's own. $4,179.85 (Dec 2) + $3,905.10 (Dec 16) + $3,905.10
  (Dec 30, planned) = $11,990.05, not 3 × $3,905.10 = $11,715.30.
