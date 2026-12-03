# ADR-0057: Planned extra payments are month rows the projection reads

- **Status:** Accepted
- **Date:** 2026-12-03
- **Deciders:** Repository owner

## Context

The plan has one regular extra that applies every month. Households know about one-off money in
advance, such as a third paycheck, a bonus or a tax refund, and want it in the plan for its month
(#68). It must move payoff dates and What's left for that month only. It must also never be
counted twice once the money is actually paid.

## Decision

- **Rows, not terms.** A planned extra is a row in `debt_planned_extras`: a month, an amount, and
  either a debt or *Let the plan decide*.
- **The projection reads them.**
  - Future months count the whole amount.
  - The current month counts the amount less the parts of logged payments linked to it.
  - Past months are ignored, because logged payments already moved the balance the plan starts
    from.
- **A payment links to a planned extra.** It records how much of it fulfils the row
  (`planned_extra_part`), pre-filled and capped at the payment amount. This link is the only
  thing that stops a planned extra and a payment both counting.
- **What's left** counts the part the plan can spend, in that month only (extends ADR-0052).
- ***Let the plan decide*** is resolved on read, the way the plan's own extra is. No target is
  stored, so a strategy change retargets it.
- **Pay extra** is the existing log-payment form framed as an extra payment. It adds no new
  record type.

## Consequences

- Payments logged before this release carry no link, so their months show totals only.
- Overflow beyond a debt's balance follows the existing roll-over rules (ADR-0046).

## Alternatives considered

- **Write a payment in advance:** rejected. It would move today's balance before any money moves.
- **Store a planned extra's target:** rejected. It would go stale on a strategy change.
