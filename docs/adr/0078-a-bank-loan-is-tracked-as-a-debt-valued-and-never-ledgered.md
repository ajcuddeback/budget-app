# ADR-0078: A bank loan is tracked as a debt, valued and never ledgered

- **Status:** Accepted
- **Date:** 2026-12-25
- **Deciders:** Repository owner

## Context

SimpleFIN returns loans (a personal loan, a car loan, a mortgage) as accounts like any other. Link
accounts offered only accounts and investments ([ADR-0066](0066-bank-connections-simplefin-first-credentials-sealed-with-an-instance-key.md),
[ADR-0071](0071-investments-are-valued-from-holdings-or-the-bank-and-prices-are-an-opt-in-keyed-feed.md)),
so the owner's personal loan, which is in SimpleFIN, could not be linked. Budget Owl keeps a loan as
a **debt** with a payoff plan ([debt-plan.md](../features/debt-plan.md)), not as an account. The
payment already leaves the account it is paid from, and that account may itself be linked.

## Decision

1. **A bank loan links to a debt** (`bank_loan_links`, V87): an existing installment debt (Personal
   loan, Car loan, Student loan, Mortgage, Medical, Other) in the same currency, or a new one named
   after the bank's account, with the type, rate and monthly payment the household gives.
2. **Each sync records the bank's figure as the debt's anchor** for the bank's day, with the source
   `LINKED_STATEMENT`, through the same step Confirm balance takes: a figure that disagrees with the
   arithmetic writes a correction row, and every anchor is kept for the history. A day keeps one
   bank correction at most (`debt_payments.from_bank`, unique per debt and day): a second differing
   figure that day amends it, and one back at the arithmetic removes it. Bank corrections do not
   count toward the 2,000 payments a debt may hold, so a daily-interest loan can never stop the
   household logging a payment. The sign is
   dropped: what is owed is the size of the bank's figure, negative (SimpleFIN's liability
   convention) or positive. A figure older than the debt's anchor is not recorded; one dated ahead
   is recorded for today; the same figure for the same day writes nothing.
3. **It never writes a ledger row.** Rows on the loan account are the other side of payments that
   already left a checking account, so writing them would count the money twice
   ([ADR-0045](0045-every-real-movement-is-a-transaction-and-plan-items-link-to-it.md)).
4. **It never fails a sync.** Each loan is recorded in its own transaction, which takes the debt's
   lock and then writes the link's figure or flag with an update that matches no row once the
   link is gone; the sync's own transaction never writes a loan link's row, so a debt deleted
   mid-sync cannot roll the rest of the sync back. A missing balance, another currency, or a debt
   that can no longer be kept flags the link and leaves the debt.
5. **A line of credit is not a loan link.** It is revolving and spent from, so it is an account
   whose rows sync, linked as a card.

## Alternatives considered

| Option | Why not |
|---|---|
| A "Loan" account type whose rows sync | The loan's rows are the other side of payments already recorded from checking: double counting |
| Store the bank's figure beside the debt in a new column | A second "what is owed" next to the anchor; every screen and the history would have to choose |
| Skip the correction row and move the anchor silently | Hides the gap between the arithmetic and the bank, which Confirm balance logs on purpose |
| Allow lines of credit | Their balance moves with spending, which only an account's rows can explain |

## Consequences

**Good:** a linked loan's balance, payoff plan, net worth and history follow the bank with no
typing, through the anchors they already read. Unlinking keeps the debt and its balances.

**Bad / costs:** at most one correction row per day the bank's figure disagrees with the arithmetic
(usually the interest), outside the payments cap, so a loan's history grows by up to a row a day. A household confirmation is replaced by the next sync's figure. The rate and payment
of a new debt must still be typed, because SimpleFIN does not send them.

**Follow-ups:** none required. A loan's interest could later be split out of the correction row.
