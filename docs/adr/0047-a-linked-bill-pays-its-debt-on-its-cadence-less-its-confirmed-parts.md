# ADR-0047: A linked bill pays its debt on its cadence, less its confirmed parts

- **Status:** Accepted
- **Date:** 2026-11-29
- **Deciders:** Repository owner

## Context

A debt's projection paid its minimum, or the plan's allocation, once a month (`debt-plan.md`,
How a projection is computed). A linked bill only decided the first payment month and kept the
minimum from being counted twice in What's left. Two owner cases broke that:

- The car loan is paid every two weeks through a linked bill. Twenty-six payments a year pay one
  more month than twelve, and *Gone by* ignored it.
- The mortgage's $2,100.00 bill carries a $1,346.68 minimum, $600.00 of escrow and $153.32 of extra
  principal. Only $1,500.00 of it reduces the balance. Reading the bill as the payment would count
  $753.32 of escrow as principal and pull *Gone by* years early.

The change moves a figure that has shipped, on a live instance.

## Decision

1. **A linked bill with a cadence pays its debt on the bill's dates.** `MONTHLY`, `FORTNIGHTLY` and
   `WEEKLY` bills, active and in the debt's currency, have a cadence (12, 26, 52 a year). The debt's
   payment in a month is what goes toward the loan per payment times the bill's dates that month.
   Any other bill leaves the debt paid its minimum monthly. The month's interest is still charged
   once, on its opening balance (ADR-0043); payments within a month are summed.
2. **Toward the loan is the bill less its parts.** A debt records `escrowPerPayment`,
   `insurancePerPayment` and `feesPerPayment`, all optional. Toward = `max(0, bill − parts)`; the
   extra shown is `max(0, toward − minimum per payment)`, where the minimum per payment is
   `round(minimum × 12 ÷ payments a year)`. Parts larger than the bill are stored and the page says
   so.
3. **A difference above the minimum counts only once the household confirms the split.** Until
   `billSplitConfirmed`, a bill above the minimum per payment is projected at the minimum per
   payment, and the debt's page asks what the rest is. A bill at or below the minimum needs no
   answer. Saving the parts, or confirming, sets the flag; linking another bill clears it.
4. **A debt may carry its own `extraPerMonth`.** The plan's extra is unchanged and not reallocated.
   A cleared debt's own payment rolls down like a minimum, and a debt paid off frees its minimum and
   its own extra (ADR-0046); what its bill paid above the minimum is not freed.
5. **A bill payment recorded against the debt records what went to the loan**, by the same rule.

## Alternatives considered

| Option | Why not |
|---|---|
| Treat `bill − minimum` as extra at once | On upgrade the owner's mortgage would count $753.32 of escrow a month as principal, silently, and *Gone by* would move years early |
| Convert the bill to a monthly figure (`bill × 26 ÷ 12`) and keep one payment a month | Simpler arithmetic, but the projection's months would not match the bill's dates the household sees, and a three-payment month would be invisible |
| Accrue interest between fortnightly payments | Closer to a lender, but the projection is monthly by decision (ADR-0043, debt-plan.md) and the stored splits are monthly; two interest rules would disagree every month |
| Store "split confirmed" true for every debt whose bill is not above the minimum | A later raise of the bill would then count as extra unasked; deriving "nothing to confirm" from the amounts asks again when it matters |

## Consequences

**Good:** *Gone by* reflects the cadence the household actually pays on, and no part of a payment
that does not reduce the balance is projected as if it did. Existing installs see no date move from
escrow, because nothing is counted until the household answers.

**Bad / costs:** a debt on a fortnightly or weekly bill moves on upgrade, by the timing of its
payments, at the same yearly total until the split is confirmed. The plan's month total now varies
from month to month for such debts, while `monthlyAmount` still reports minimums, freed and extra.
The household has one more question to answer on a mortgage page.

**Follow-ups:** a part that changes over the loan's life (insurance dropping off, an escrow review)
is out of scope.
