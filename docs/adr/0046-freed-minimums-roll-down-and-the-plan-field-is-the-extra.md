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
   the plan and rolls down like the extra. Paid off means settled (`paid_off_at`). It is derived
   from the debts, never stored, and each currency keeps its own freed minimums.
3. **A debt that is archived or deleted frees nothing.** The household took it out of the plan.
   Reopening a paid-off debt takes its minimum back into the ladder.
4. **The plan says what its strategic part is made of**: *"Extra $100 · plus $185 freed from
   Visa"*, on the web and on the phone.
5. **Existing plans keep the totals they had.** Their stored totals already allowed for every debt
   paid off before the upgrade. `payoff_plans.freed_since` is set for them, and only a payoff at or
   after it frees a minimum. A plan created later has no cutoff.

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
`freed_since` exists only so that upgraded plans keep their totals. A household that wants a
paid-off debt's minimum back in its budget archives the debt.

**Follow-ups:** none.
