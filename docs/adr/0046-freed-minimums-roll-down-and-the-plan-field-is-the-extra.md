# ADR-0046: Freed minimums roll down; the plan's field is the extra

- **Status:** Accepted
- **Date:** 2026-11-29
- **Deciders:** Repository owner

## Context

The payoff plan used to store one figure, the monthly total. The owner typed $100 meaning "on top
of my minimums" and was told it was below them. So the plan now stores what the household chose,
`extra_amount`, and works out the total on every read (`V23`).

The first version of that total was the current minimums plus the extra. The ladder, though,
promises that a cleared debt's minimum rolls down to the next rung. Once a debt was really paid
off, its minimum left the total, the plan funded less than it had promised, and every later date
slipped. On the demo plan, paying off the Visa took the total from $905 to $720.

## Decision

1. **The plan stores the extra.** The total is derived on every read: the minimums of the debts the
   plan ranks, plus the minimums its paid-off debts freed, plus the extra.
2. **A debt that leaves the plan by being paid off frees its minimum.** The freed amount stays in
   the plan and rolls down like the extra. Paid off means out of the ladder at zero: settled
   (`paid_off_at`), or brought to zero by the balance estimate, which dates it to the day the
   assumed minimums cleared it. The ladder and the freed minimums share that one test, so a debt
   is never both, and the moment it left decides whether it frees. Settling keeps that moment: an
   already settled debt keeps its `paid_off_at`, and confirming an estimated zero settles it on the
   estimate's day. A debt reopened and paid off again frees from the new payoff. It is derived from the debts, never
   stored, each currency keeps its own freed minimums, and a currency with no debt still ranked
   frees nothing, since there is no rung for it to roll down to.
3. **A debt that is archived or deleted frees nothing.** The household took it out of the plan.
   Reopening a paid-off debt takes its minimum back into the ladder.
4. **The plan says what its strategic part is made of**: *"Extra $100 · plus $185 freed from
   Visa"*, on the web and on the phone.
5. **Only a payoff after the plan was set frees a minimum.** `payoff_plans.freed_since` is the
   cutoff. Existing plans take the upgrade, because their stored totals already allowed for every
   debt settled before it; a plan created later takes its creation. A household with no plan row
   frees nothing and is planned at its minimums.
6. **An older client's total is a total.** A `monthlyAmount` written now is read as the extra
   `max(0, total − minimums − freed)`. Only `V23` read a stored total below the minimums as the
   extra, once, for plans saved before the extra existed.

## Alternatives considered

| Option | Why not |
|---|---|
| Store the total, as before | The owner's case: a total cannot say "on top of my minimums", and a new debt's minimum would come out of the extra |
| Store a freed amount, adding to it at each payoff | A second figure to keep in step with the debts. A correction that reopens a debt, or an archive, would each need a write to undo it |
| Let every payoff free its minimum, including ones before the upgrade | An upgraded plan's total would rise by minimums the household stopped paying long ago |
| Free a minimum on archive too | Archiving is how a household takes a debt out of its plan. It would have no way left to do that |

## Consequences

**Good:** a real payoff leaves the total and every later rung's date where the plan said they
would be. The figure the household typed is the figure it sees.

**Bad / costs:** the total can be more than minimums plus extra, so a screen has to say why.
`freed_since` exists only so that no plan frees a payoff it was not set with. A household that
wants a paid-off debt's minimum back in its budget archives the debt.

**Known gaps:** SQL cannot roll an estimate forward, so `V23` counted a debt that only the estimate
had cleared before the upgrade as a minimum. After the upgrade that debt is neither ranked nor
freed (it cleared before `freed_since`), and that plan's total is lower by its minimum. Raising the
extra by that amount restores it. And a debt the estimate cleared but nothing has settled is
dated by the estimate on every read, so editing its minimum, rate or anchor can move that day
across `freed_since` and change whether it is freed; settling it on first read would make a read
write, which no read does.

**Follow-ups:** decide whether the known gaps are worth closing.
