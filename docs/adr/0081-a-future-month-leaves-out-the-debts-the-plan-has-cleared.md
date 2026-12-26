# ADR-0081: A future month leaves out the debts the payoff plan has cleared by then

- **Status:** Accepted
- **Date:** 2026-12-24
- **Deciders:** Repository owner (#84, from #54)

## Context

The month summary's debt term had no month in it. What's left for March 2027 counted every debt
unpaid **today**, with its bill, even one the payoff ladder clears in January. So the two pages that
show a future month disagreed: `/debt-plan` said the Visa was gone in January, and What's left (and
the Planner, which runs the same summary, ADR-0061) still took its minimum in March. Paying a debt
off early moved its debt-free date and nothing else.

The owner asked for the real summary to change, with an ADR, so the Planner picks it up with no
planner-only rule. The ladder already decides when each debt clears (ADR-0036, ADR-0046, ADR-0047,
ADR-0057), so the question is only how a month reads it.

## Decision

1. **A month reads the plan's payoff months from the one projection `/debt-plan` draws.**
   `PayoffPlanService.payoffsFor` projects the base-currency ladder with the inputs' plan row, debts
   and planned extras (`PlanPayoffs`). It is computed from the loaded inputs, so a scenario's extra
   moves its own months, and the real column and the scenario column each use their own.
2. **From the month after a debt's payoff month, it asks for no minimum.** It has no share, it is
   listed under the debt payments as not counted with reason `PAID_OFF_BY_PLAN`, and **its linked
   bill stops with it**, as a bill that ends on the last day of the payoff month does (#85): no
   projected occurrence after that, a recorded one still counts. The bill is listed as not counted
   with the same reason. The payoff month itself counts the debt as it always did.
3. **What the debt paid rolls on, as the ladder rolls it.** While a ranked base-currency debt that
   takes roll-over still owes, the cleared debt's own payment in the month (its bill's payments
   toward the loan, or its minimum, plus its own extra: `OwnPayments.paymentIn`) is part of the
   plan's extra (`debtPlanExtra`), committed and off What's left (ADR-0052). So **What's left does
   not rise while the money moves to the next debt**; the line it sits on changes.
4. **When no debt that takes roll-over still owes, the plan stops spending.** Its extra, what real
   payoffs freed and what cleared debts rolled on all leave the month, and What's left rises by
   them: from the month after the debt-free month, or once only debts that refuse roll-over are
   left. Those keep their own minimums. This is the rule `extraFor` already had for today's debts,
   read per month.
5. **A household with no plan row** still has its minimums roll on: the ladder `/debt-plan` draws
   for it rolls a cleared minimum down within the run, so the month counts it the same way.
6. **This month and earlier ones are unchanged.** No debt clears before the plan's first month, and
   the summary runs no projection for them. Recorded facts (payments, occurrences) are never
   overridden.
7. **The API only grows.** `PAID_OFF_BY_PLAN` is a new value of `notCounted[].reason`; a client that
   predates it shows the name alone. The Planner's `note` code `future-month-counts-todays-debts`
   is no longer sent; a comparison carries `paid-off-debts-left-out` when a debt was left out of the
   month on either side.

## Alternatives considered

| Option | Why not |
|---|---|
| Keep today's rule (the #54 decision) | The owner's complaint: the plan and the budget disagree about every month after the first payoff |
| A planner-only rule | A second copy of the maths (ADR-0061); the Budget page would still disagree |
| Drop the cleared debt's minimum and keep its bill | The money is counted twice: once as the bill and once rolled on to the next debt, so What's left falls below what the plan assumes |
| Drop the debt and its bill and roll nothing on | What's left rises while `/debt-plan` still spends the money on the next debt: the disagreement in the other direction |
| Free only the minimum and own extra on a projected payoff, as a real one does (ADR-0046) | The ladder rolls the whole own payment within a run, bill part included; freeing less would make the month and the plan differ by what the bill paid above the minimum |
| End the linked bill for real when the plan clears the debt | A projection writing to the household's bills; a read never writes |

## Consequences

**Good:** `/debt-plan`, the Budget page for a future month and the Planner agree on every month: a
debt paid off in month N is gone from month N+1, with an extra, a planned extra or none. Paying off
early now raises What's left from the new debt-free month. Pinned by `DebtPayoffMonthsIT`.

**Bad / costs:** a future month's summary now runs one ladder projection (bounded by the ladder's
cap; this month's summary, which Home reads, runs none). A future month's bills list shows a bill
that pays a cleared debt as not counted, which a household may not expect: the reason says why. The
debt plan's own wording that "the bill stops" at a payoff is now true of the projected months too.

**Upgrade:** no migration and nothing stored. After upgrading, an existing install sees future
months (on Budget, Home's month view and the Planner) leave out a debt the plan clears before them,
and What's left rise from the month after the debt-free month. This month, past months and every
recorded figure are unchanged.

**Follow-ups:** none.
