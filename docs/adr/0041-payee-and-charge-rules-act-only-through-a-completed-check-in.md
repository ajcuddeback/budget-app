# ADR-0041: Payee and charge rules act only through a completed check-in

- **Status:** Accepted
- **Date:** 2026-11-26
- **Deciders:** Repository owner (decisions 3 and 4 of `docs/features/weekly-check-in.md`)
- **Amended:** 2026-12-09 (issue #112) — see "Amendment: a charge rule also settles a bill as a charge arrives" below
- **Amended:** 2026-12-24 (issue #97) — payee rules are the rules of ADR-0076, and also file and
  rename new imported and synced rows
- **Note:** the example names and amounts were anonymised on 2026-12-30.

## Context

The weekly check-in (slice 14) introduces two kinds of standing rule:

- a **payee rule**, `payee → category`, written when a member ticks *"Always file {payee} here"*
  in step 2;
- a **charge rule**, `(payee, account) → bill`, written when a member maps a repeating charge to a
  bill in step 3 (*"Map it to your Internet bill?"*). It was planned for slice 16 (bank
  connections) because matching was thought to need a connected account. File import (slice 12)
  made real charges available without one.

A rule is only useful if it acts somewhere. The obvious places are where rows arrive: at import
and at manual entry. But two shipped rules stand in the way. `file-import.md` rule 8 says import
never sets a category, and transactions carry no column that says how a category was set. A
category written by a rule at import would be indistinguishable, in the ledger and forever after,
from one a person chose, and nobody would have seen it being written. A mixed payee (one shop that
sells groceries and electronics) filed one way at import would be a silent, durable error.

Bills already have `statusSource` with an `AUTO_MATCHED` value reserved for "the app inferred this
from a rule", so the bill side has somewhere to record provenance. Transactions do not.

## Decision

**A payee rule and a charge rule act only inside a check-in, and only take effect when a member
completes it.**

- In a later check-in, a row whose payee has a payee rule, or a charge whose `(payee, account)`
  has a charge rule within tolerance, arrives **pre-answered**. The pre-answer is derived on every
  read and never written by a `GET`. The member can see it, labelled *your rule*, and change it.
- Completing the check-in applies the pre-answers alongside the member's own answers, in one
  transaction, through the owning services. A charge-rule attach is recorded with `statusSource =
  AUTO_MATCHED`; one the member answered is `MANUAL`.
- **Rules do nothing anywhere else.** Import still never sets a category or attaches a bill, and
  neither does recording a transaction by hand. There is no background job.
- Rules are **created only by completing a check-in** (there is no `POST` or `PATCH`), and are
  listed and removable on the categories page and on Bills & Income.
- *"Always file here"* is **off by default** on every row.

## Alternatives considered

| Option | Why not |
|---|---|
| Apply payee rules at import and on manual entry | Changes `file-import.md` rule 8, which shipped. Writes categories nobody saw, with no column to tell them apart later. A mixed payee becomes a permanent silent mis-filing |
| Apply charge rules at import (auto-mark bills paid) | Writes a bill status nobody confirmed. `AUTO_MATCHED` records the provenance but not the fact that nobody looked. Belongs with bank connections (slice 16), where a feed makes it the only practical path and gets its own decision |
| Keep charge rules in slice 16 and ship step 3 as one-off attaches | Asks the same COMCAST question every month, leaves step 1's *prepaid* with nothing to stand on, and makes "Skips if all mapped" unbuildable |
| *"Always file here"* on by default | A mixed payee filed one way forever, from one tap the member did not make |
| A rule that applies immediately when created | Rewrites past rows the member is not looking at. The check-in's promise is that nothing changes until Finish, and only what was shown |

## Consequences

**Good:** every category and bill status the app writes on a rule's behalf is one a person was
shown, in a list they confirmed, at a moment they chose. Import and manual entry are unchanged, so
`file-import.md` and `transactions.md` stand as shipped. A rule is visible and removable, and a
wrong one costs one week's review rather than a ledger of silent errors.

**Bad / costs:** a household that never completes a check-in gets no benefit from its rules. Rows
imported on Tuesday stay uncategorised until Sunday. A category set by a rule is still
indistinguishable in the ledger from one typed, because transactions have no category-source
column; that is acceptable only because a person confirmed it. *"Not a bill"* is not remembered, so
a declined suggestion returns next month (no negative rule).

**Follow-ups:** rule-at-import, if ever wanted, needs its own decision, an ADR superseding this one,
and a category-source column on transactions so a rule-written category can be told apart.
Automatic matching for connected accounts is slice 16's, and it starts from this ADR.

## Amendment: a charge rule also settles a bill as a charge arrives (#112, 2026-12-09)

**Trigger.** With ownership counting (ADR-0064, amended), a charge is planned only when something
owns it, and a bill occurrence could own an existing transaction only through a completed check-in.
A household with a rule for its gym still saw each gym charge as unplanned spending until Sunday.

**Decision (the owner's).** Charge rules (not payee rules) also act when a transaction is created,
by hand through the API or as a plain row of a file import. Only a **new outflow with a payee, in the
household's currency, owned by nothing**, whose `(payee, account)` has a rule, whose bill is active,
and whose amount is within the bill's tolerance of the **unpaid occurrence nearest its date in its
own month**, is attached. That occurrence becomes `PAID` with `statusSource AUTO_MATCHED`. A paid,
skipped or already-linked occurrence is never touched, and neither is a transaction something
already owns.

**What this keeps.** The attach is the check-in's own `recordFromCheckIn` rule set (one owner per
transaction, the same indexes), and it links: no transaction is written and no balance moves. It is
visible (the occurrence says `AUTO_MATCHED`) and reversible (`DELETE /api/transactions/{id}/plan-link`
returns the occurrence to `DUE` and leaves the transaction). A rule is still *written* only by a
completed check-in or by a person choosing *remember* when attaching by hand. Payee rules are not
applied at import or entry, and `file-import.md` rule 8 stands.

**Costs.** A wrong rule now costs a wrong `PAID` the moment a charge arrives rather than a week's
review. The mitigation is the narrow match (exact amount, or the bill's tolerance) and the one-tap
detach. Deleting the transaction, or undoing its import, returns an auto-matched occurrence to `DUE`. Matching runs after the save has committed, in a
transaction of its own per row, so it can never fail the create or the import, and the create's
response does not show the match until the next read.
Unlinking a charge undoes the debt payment that linking that charge recorded, whichever surface
linked it (an attach by hand, or the check-in's ATTACH answer): the payment names the charge. A
payment logged by hand, or by the check-in's *Mark paid* (no charge), is never touched.

**Amendment (0.6.4, #115): what is suggested, and what a charge may fill.**

- **A suggestion is never the amount alone.** The attach-time suggestion is a charge rule for the
  payee and account (`RULE_MATCH`) or a payee whose name is the bill's (`NAME_MATCH`, whole words).
  `AMOUNT_MATCH` is gone; amount fit remains an informational flag. The owner's case: a $65 payment
  to ENT was suggested as the VOLTA bill.
- **A transaction can be linked as it is saved.** `planLink` on `POST`/`PATCH /api/transactions`
  attaches in the same database transaction, by the person's choice (the form's field). That row is
  saved without the auto-attach event, so no rule claims it first. This adds no rule-written
  attach: a person named it.
- **A charge rule also fills an occurrence that is `PAID` with no transaction.** The same
  narrow match as above, with the occurrence's paid amount in place of its budgeted one. It links the
  transaction and the paid amount and keeps the status and `statusSource` the person set, so it is
  not shown as inferred and deleting the transaction later leaves the bill paid. A card payment's
  auto match is excluded: the transfer is its record.
