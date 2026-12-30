# ADR-0086: Money that moves, everything follows

- **Status:** Accepted
- **Date:** 2026-12-26
- **Deciders:** Repository owner (issue #176), implemented for 0.8.1
- **Note:** the example names and amounts were anonymised on 2026-12-30.
- **Amends:** [ADR-0083](0083-a-bill-is-matched-by-its-statement-name-the-amount-only-decides-auto-vs-flag.md)
  and [bills-and-income.md](../features/bills-and-income.md), where a bill marked paid by its
  statement name "never records a debt payment"; [ADR-0045](0045-every-real-movement-is-a-transaction-and-plan-items-link-to-it.md)
  is unchanged and is what this enforces

## Context

An audit of every way money moves against everything that should notice it (#176) found twelve
gaps of one shape: money moved and something did not follow. A bill marked paid by its statement
name left the mortgage where it was; a row a bill recorded, edited in Transactions, moved the
account and not the bill or the debt; *Log a payment* left the bill due, so paying it from Bills
took the money out twice; a loan "held at" checking vanished from net worth; the check-in's debt
box started unticked where Bills ticks it.

The cause was structural. Each consequence was wired into each entry point by hand, ownership was
followed from the plan item to the row but not back, the same choice had different defaults on
different screens, and nothing listed what a new path had to do. The two caches were sound because
they hang off one flush hook that no path can forget.

## Decision

1. **Every consumer of a money movement is stated, and tested.** `MoneyMovementMatrixIT` runs every
   way money moves on one rich household and states, for each of fourteen consumers (accounts,
   debts, planned extras, bills, paychecks, goals, envelopes, Budget left, the Planner, the debt
   plan history, net worth, Reports, the check-in, Needs you), what it must show, `unchanged()`
   included, then that undo puts every one back, the very payments and bill dates included.
   `MoneyMovementCoverageTest` fails the build when a `@Transactional` entry or an automation that
   reaches a money write, following calls across classes, is not named: by a row, by the IT that
   states its consumers, or in the short, reasoned list of writes that move no money. The writes are
   the ledger, transfers, debt payments and debts with their anchors, bill occurrences, paychecks
   received, goal contributions, envelope entries, the import ledger's bulk writes, the feed move,
   the card's payments, allocations and planned-extra counts, planned extras, and the money
   entities a flush writes (debts, goal contributions and envelope entries among them). A path is
   any writing `@Transactional` entry, any listener, **any method that opens a transaction by hand
   (`TransactionTemplate`) and any scheduled job**, and what a lambda in it calls is followed (the
   security review of phase 2, F2). An IT named for a write must exist and claim it
   (`@CoversMoneyWrites`), so the list cannot name a test that does not cover it.
2. **A bill marked paid automatically pays down the debt behind it when that is certain.** One rule
   decides it (`PlanLinkDebts.paidAutomatically`): an installment debt in the plan, in the base
   currency, kept by hand (not a card), a date that was due, no payment answering it, and nothing
   logged on that debt that month. The statement-name matcher, the charge rules and Needs you's
   *Mark paid* go through one place (`AutomaticBillPayment`). Otherwise only the bill is marked, as
   before, and the person decides.
3. **Ownership follows in both directions.** An edit of a row in Transactions is published to
   whatever it pays (`LedgerRowChange.Amended`), as envelope entries and investment moves already
   were: the bill date, the debt payment, the paycheck and a goal withdrawal follow the row. What
   cannot follow is refused with a plain reason and where to change it.
4. **A payment logged on a debt answers its bill.** When it moves money, the bill's date in its
   month is marked paid by the payment's row; with two dates due, the person is asked which.
5. **One default per choice, per client.** Whether the debt box starts ticked is one function on
   each client, used by every place a bill can be marked paid.
6. **A debt held anywhere but a card is still owed.** Net worth counts a card's balance in place
   of a debt held at it, and counts every other debt whatever it is held at (a read-time rule, no
   migration). The current clients offer cards only. The API accepts any of the household's
   accounts, because the API only grows and an older phone lists them all (security review of
   phase 1, L4). A debt that reads its balance from its account is carried by that account whatever
   its type says now (L5).
7. **A debt is paid down once for one payment** (security review of phase 1, M1 to M3). Logging a
   payment by hand in a month the debt's bill already paid it down is refused with `409
   debt-already-paid-this-month` until the person says it is another payment
   (`confirmSecondPayment`), and both clients say so first, from the preview's `paidByItsBill`.
   Every automatic decision to pay a debt down is taken again under the debt's lock. A payment a
   person logged that marked its bill (`debt_payments.marked_its_bill`, V93) is theirs: un-paying the
   bill leaves it, and deleting it returns the bill to due.
8. **Which bill date a payment pays is one rule, in the matcher's own window** (the review of
   84ae9df9). `BillClaims` resolves it for every caller with `StatementMatch`'s constants (a due
   date up to ten days before the payment, five after), never a mirror or a copy of them. An
   automatic mark that holds a pay-down back for a hand payment says so on the date (V95): Needs
   you asks about it however old it is, and deleting or un-claiming that hand payment records the
   bank's payment when nothing else may be it. A payment the person calls extra (V96) claims no
   date.
9. **A held date with no payment on it is always recorded or asked about, never silent** (the
   review of 993b8a2f). Needs you's *Mark paid* holds a date back as an automatic mark does. The
   hold is spent when a payment answering the date is logged, or the person says to leave the debt
   as is, so a payment deleted once never comes back. Deleting, un-claiming or editing a hand
   payment records the bank's payment only for the dates that payment claimed or may have claimed;
   every other held date that nothing claims asks *"Your bank paid {bill} {amount} on {date}.
   Record it on {debt}?"*, which is the backstop for every edge the paths leave.

Automatic only when certain; otherwise one plain question in the one *Needs you*. Every automatic
step is undoable, and undo removes only what it recorded (ADR-0045).

## Alternatives considered

| Option | Why not |
|---|---|
| Patch each gap where it was found | The next path forgets the list again; the matrix and the guard are what stop the class |
| Refuse every edit of a recorded row | Safe, but the owner fixes a typo in Transactions; following is what a person expects |
| Always log the debt payment on an automatic mark | Pays twice when the person already logged it on the debt's page that month |
| Migrate debts held at checking to no account | Rewrites what a person entered; counting them again is the fix and needs no write |
| Store each payment's resolved bill date, with a unique index of one claim per debt and date | Considered in the review of 84ae9df9 and not taken for 0.8.1: an existing install's payments would need their dates backfilled by the bills' recurrence rules (Java, not SQL), every path that moves a payment's date would have to re-resolve it, and a refused insert would roll back a whole bank import instead of asking. The one resolver and the held-date flag close the findings; revisit if a further double pay-down is found |

## Consequences

**Good:** the owner's by-hand mortgage works from Bills, the debt page, Transactions and the
check-in alike, and an automatic mark moves the debt it pays. A new money path cannot ship without
its consumers written down.

**Bad / costs:** the matrix builds a household per row (about three minutes for the table). A month
whose only payment is an extra still counts as paid in the estimate. Card paths (#176 phase 2,
#172) are stated as they behave today and still have gaps.

## Amendment (0.8.2): the Transactions link, and the doors

**What happened.** The AutoFin loan's bank row ($852.40 on 25 December) was linked to its bill
from the phone's Transactions tab. It landed on 7 January, two weeks ahead, not the overdue 24
December a day before, and the loan never moved. Decision 5 said one default per choice, per
client; the Transactions link (the row's card and the form's *Pays a bill*, on both clients) was a
place a bill is marked paid that did not use it and started the box unticked, and an absent
`recordDebtPayment` meant "never". The matrix only had a row with the box ticked, so nothing
noticed. The phone listed every open date of the bill in its three months as equals and chose none.

**Decided.**

10. **One rule: one real payment pays the loan down at most once, a payment that really went to
    the loan always pays it down, and ambiguity is never silent.** It is decided by **claims,
    never by nearness** (round 3 on 6645e877, which found "near" matched the *previous*
    installment of any bill due more often than about every fifteen days). Every payment on the
    loan answers exactly one bill date: the occurrence it names, or the date it claims
    (`BillClaims.claimedDue`), **stored as it was written** (decision 14). A bank row stands for
    exactly one real payment. `BillClaims.verdict` answers a link:
    1. **Answered**: a payment answers **the chosen date** (it names that date's occurrence, or it
       is typed on the loan and claims it). Nothing more is logged (`debtPaymentSkipped:
       ALREADY_LOGGED`).
    2. **Asked** (`BillClaims.mayBe`), a payment that may be this row's: one typed on the loan
       that claims no date and *may* pay the chosen one (one from before decision 14 with the
       date in its window, or the possible tier); one that answers **the date the
       row's own date claims** (`BillClaims.claimedDueForRow`, never a date a different row
       holds; the AutoFin loan's $852.40 typed on 25 December claims the 24th, as the bank's row of
       the 25th does, so that row linked to 7 January is asked about, never skipped silently, even
       when an older phone sends an explicit `true`); one typed within three days of the row for
       its very amount that claims no date; or a *Paid from* tick on the date the row's own date
       would claim, recorded by the bill within three days of the row at the row's amount (if they
       are the same money, the account and the loan would both move twice, and pairing cannot heal
       a row a debt payment names). The pay-down is held back (V95), a ticked box's answer says
       `debtPaymentSkipped: ASKED` (both clients: *"We'll ask you in Needs you"*), and Needs you
       asks the claim
       question, naming that payment: *"Was your {amount} payment on {date} the {due} payment for
       {bill}?"*. *Yes* claims the date for a typed payment, or spends the hold for a tick's, and
       records nothing; *No* records the bank's payment once.
    3. **Nothing else counts**, however near: the loan is paid. A held date only on a debt its
       bill pays down by itself, where Needs you can ask; on any other, the person's tick pays.

    The rule is the one test for every hand link (the plan-link `POST`, a transaction's
    `planLink`, Needs you's *Mark paid*, the occurrence `PUT`'s link), for a check-in's linked
    charge (`CheckInCompletion`, through `PlanLinkService.linkedPayment`: answered logs nothing,
    asked holds the date), for the extra offer (`BillMatchInbox.countExtra` offers plain *Mark
    paid* unless the rule would pay, so its question never comes back as a `409`), for the
    automatic marks (`AutomaticBillPayment`: anything but nothing holds the pay-down and asks;
    round 5), for Needs you's questions (`PossibleClaimQuestions` asks what the rule asks, and
    logs only on the person's own *No* or *Yes, record it*) and for recording a held date when a
    hand payment is deleted or un-claimed. `BillPaysItsLoanArchitectureTest` fails the build for
    a writer of a bill date's loan payment that does not ask it. A tick (*Mark paid* with the box,
    the check-in's) is the person's own account of a payment and records its own row. A retried bank-row *Mark paid* whose yes the rule answered (already on
    the loan, or held) answers as before instead of `409 bank-match-stale`.
    - `recordDebtPayment` absent: logged when the debt pays down by itself
      (`paidAutomatically`) and the verdict is neither answered nor asked; never on a fill.
    - `true`: logged, unless the verdict is answered (the answer says `debtPaymentSkipped:
      ALREADY_LOGGED`, never a `409`, which an older client would read as a failed link) or asked
      (held, and Needs you asks). Only `true` with `secondDebtPayment: true` (the box ticked past
      the "already logged" note, as decision 7's `confirmSecondPayment`) logs one all the same.
    - `false`: the person's no.
    - **The occurrence `PUT`** (with a `transactionId` or a `bankMatchToken`) keeps absent =
      never on purpose: it is the Bills sheet, which phones a release behind start ticked and send
      nothing for when the person unticks it (the security review of e4fd48dc, M2). It takes
      `secondDebtPayment` as the attach does, and answers `debtPaymentRecorded` (a payment on the
      loan answers the date now) and `debtPaymentSkipped`: every screen says what the server did on
      the loan, never the box as it was sent, and an older server's silence claims nothing.
    - Candidates compute `existingPayment` by the same rule for the row. Answered: a client
      starts the box unticked with "already logged" beside it. Asked, on a debt Needs you can ask
      about: `mayBe: true`, and the client says *"This may already be on the loan … We'll ask you
      in Needs you"*, starts the box as with nothing logged and never sends `secondDebtPayment`
      past it, so the server holds the date and asks rather than the client unticking it as a
      fact. The Bills sheet's rows carry their own.

    CLAUDE.md rule 11 says a field's absence keeps the old behaviour; on the Transactions link the
    old behaviour broke rule 13 for the very phones a release behind.
11. **A link offers each bill on its nearest open date first**, the earlier of two as near, others
    behind *Another date*, and never a date before the start or a settled one.
12. **The doors are fixed and tested.** Only `BillService` sets a bill date paid, and only
    `PlanLinkService`, `AutomaticBillPayment`, `PossibleClaimQuestions` and `CheckInCompletion` log a
    bill date's debt payment (`BillPaysItsLoanArchitectureTest`). Every row of the matrix states,
    worked out by hand, how many payments it adds to the mortgage and what they total, and the
    balance must follow (an oracle that never asks the rule); and no bill date or bank row is paid
    down twice (`loansFollowTheirBills`).
13. **What 0.8.2 already got wrong is left as it is.** There is no migration, no automatic
    rewrite and no one-off repair screen: code whose only job is to mend data an earlier release
    got wrong would stay in the app for good (the owner's decision). A bank row 0.8.2 linked to a
    far date with the loan unpaid stays so after the upgrade (`BankRowPaysItsLoanIT`), and the
    household corrects it by hand: unlink and link again, which now follows decision 10, or log
    the payment on the loan. A *Mark paid* tick that recorded its own transaction is that row's
    real payment. A bank row within three days of it at the same amount, linked to the next date,
    holds and Needs you asks (decision 10), since pairing cannot merge a row a debt payment names;
    one further off, or for another amount, is another installment and pays.

**Considered and not taken.** One service method every PAID write goes through, recording the debt
payment itself: the writers differ in what they hold (a check-in's draft, a card payment's
allocation, a fill that must not pay down), and folding them would have been a rewrite of the
money paths in a point release. The fixed doors, the arch rule and the invariant after every
matrix row give the same guarantee: a new door fails the build. A System health count: the
admin page is about the instance and reading households' bill dates for it would cross the per
household boundary. "This covers two payments": the owner's payment was one first payment; the
default stays one payment on one date at the amount paid.

## Amendment (0.8.3): a claim is decided once, when the payment is written

**What happened.** Five review rounds each found a new way for an inferred claim to point at the
wrong date. Until round 3 a payment typed on the loan claimed whichever date was near; round 4 made
the claim stable (the bill's date nearest the payment, read again on every check); round 5 found
the weekly and fortnightly early payment: the 24th's installment paid on the 20th and typed on the
loan claimed the 17th, nearest, already paid by its own bank row, so the 24th's row found nothing
claiming the 24th and the loan was paid down twice with no question, on the automatic path and the
hand path alike. Every fix inferred the claim from the payment's date at read time; each inference
was right for the case in front of it and wrong for the next.

**Decided.**

14. **A typed loan payment's bill date is decided once, as it is written, and stored**
    (`debt_payments.claimed_due_date`, `claim_decided`, V100). It is the `billDueDate` the person
    chose, or else the one bill date in the matcher's window around it that the loan still
    **owes** (not skipped, answered by no payment on the loan, whether still due or paid by a row
    or a tick that left the loan as it was: a bare tick then the payment typed on the debt's page,
    or a late installment typed after its row was linked with the debt box unticked; round 6),
    whatever its amount: the AutoFin loan's first payment was $852.40 against a $418.20 bill. With
    two or more owed there, the log form asks
    *"Which bill date is this for?"* on both clients, from the preview's `billDatesNear`, and the
    answer is stored; with none, it claims none, and the form asks *"Is this the {date}
    payment?"* of the first owed date after the window (`possibleDueDate`). Counting only dates
    still due (round 5) let a late payment for the 17th, typed on the 27th after the 17th's row had
    left the loan as it was, claim the 31st silently, so the 31st's own row then never reached the
    loan. **When the one date owed near it already shows paid** (by a row or a tick) and a later
    owed date exists within two months, both are offered and nothing is claimed alone (round 7,
    the owner's rule): the person may have left the loan as it was on purpose, and this be the
    next installment paid early. With no answer the payment stays undecided, and an undecided
    payment may pay the dates in its window and the first date after it, so every link it may be
    asks; claiming the paid date alone let a fortnightly installment paid a week early and typed
    on the loan claim the 17th the person had said No to, and its bank row then paid the loan a
    second time. **Nothing reads the
    claim again** from the payment's date or what other payments reached since. The rule reads
    stored claims only: a bank row's date answers the date the row claims, a typed payment answers
    its stored claim, and nothing else. Only the person's own writes move a claim: *Yes, that was
    it* in Needs you (any of the bill's dates, however far from the payment), undoing it (the
    payment is undecided again), or a correction that moves the payment to a date its claim cannot
    be paid from (decided again, once, from the new date). **A bill's schedule is free to change
    under a stored claim** (its day, frequency, start or end, or the debt linked to another bill):
    a claim on a date the bill no longer has is never rewritten, and reads as no claim, so the
    payment is undecided and a link it may be asks (round 6: a claim on the 24th, then the bill
    moved to Fridays, left the 25th's row paying the loan a second time). The *"the bill already recorded this"*
    question (decision 7) still asks about the nearest date as the payment is written, so a payment
    typed beside the bank's own is caught before it is logged; it is a question, never a claim.
    **A payment from before V100 keeps a null claim and is never guessed**: `claim_decided` is
    false on every existing row, and such a payment answers no date. It *may* pay any of the
    bill's dates in its window or the first one after it (so one typed within two months of a
    bill date may be asked about once after the upgrade), and one within three days of a row at
    the row's amount may be the
    row's: either holds the pay-down and Needs you asks, never paid down silently and never skipped
    silently. An older phone that does not ask which date leaves the payment undecided, which
    reads the same way. *Why stored now, when 0.8.1 refused it* (`docs/features/debt-plan.md`): the refusal rested on
    backfilling every existing payment's date and re-resolving it on every move; neither is needed
    once existing rows are left undecided and asked about, and only the person moves a stored
    claim.

**Considered and not taken.** A refusal (`409`) until a payment with two open dates says which:
an older phone would read it as a failed log; an undecided payment that is asked about later is
as safe. A claim that requires the bill's exact amount: the owner's own first payment carried a
fee.
