# ADR-0052: The debt plan's extra is committed money and comes off What's left

- **Status:** Accepted
- **Date:** 2026-11-30
- **Deciders:** Repository owner

## Context

`goals.md` decision 3 and `bills-and-income.md` reported the payoff plan's extra (`debtPlanExtra`,
`monthlyAmount − Σ minimums`) **beside** What's left and never subtracted it, warning in words when
it was more than `left`. The owner commits $1,000 a month to a plan and expects What's left to
reflect it: a month that has promised $1,000 to debt does not have it to spend.

## Decision

1. **The extra is a part of the debt payments, and so of `committed`.** It is its own row, *Debt plan
   extra*, in the breakdown (ADR-0049): `breakdown.debtPayments.planExtra`, counted in
   `debtPayments.amount`, `debtPayments` and `committed`. It is positive only; a plan with no extra
   adds no row.
2. **`left` subtracts it:** `left = income − bills − envelopes − debtMinimumsNotInBills −
   debtPlanExtra − goals`, still `income − committed`. Base currency only, the rule `debtPlanExtra`
   already had. A household with no plan, or a plan at its minimums, is unchanged to the cent.
3. **The warning is dropped.** `debtPlanExtraExceedsLeft` meant "the extra is more than `left`"; with
   the extra inside `left`, that month simply reads negative, which the page already says (*short
   this month*). The field stays in the response, always `false`, so a phone a release behind still
   decodes it and shows no warning. The web and phone sentences are removed.
4. **The API only grows.** `debtPayments.planExtra` is new and optional. Every field keeps its
   meaning except `left` (and `committed`, `debtPayments`, which now include the extra): **What's
   left now subtracts your debt plan's monthly extra.** The weekly check-in's figure is derived
   from `left` (ADR-0040), so it falls by the same amount.

This supersedes `goals.md` decision 3 (the plan's extra is reported and not subtracted) and the
matching rule in `bills-and-income.md`. The plan's `monthlyAmount` is still the household's own
figure and is still not computed from `left`.

## Alternatives considered

| Option | Why not |
|---|---|
| Keep it reported only | It is the owner's own commitment; a What's left that ignores it overstates what is free |
| Add it as an item of the debt payments | A phone a release behind reads every item as a debt with a name and an id and would fail on a row with neither |
| Keep the warning, meaning "over-committed" | `left < 0` already says that, with the figure itself |

## Consequences

**Good:** What's left is what is actually free, and one total, **Committed this month**, adds up what
the household has promised.

**Bad / costs:** every existing household with a plan extra sees a lower What's left after
upgrading, by exactly the extra, and a lower weekly check-in figure. Nothing else moves.

**Follow-ups:** none.
