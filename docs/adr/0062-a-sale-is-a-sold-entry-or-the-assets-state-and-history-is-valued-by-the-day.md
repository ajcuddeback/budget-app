# ADR-0062: A sale is a Sold entry or the asset's state, and net worth values a metal by the quantity held that day

- **Status:** Accepted
- **Date:** 2026-12-05
- **Deciders:** Repository owner
- **Builds on:** [ADR-0045](0045-every-real-movement-is-a-transaction-and-plan-items-link-to-it.md),
  [ADR-0055](0055-net-worth-history-is-rebuilt-from-the-data-and-stored-only-as-a-cache.md)

## Context

#103 lets a household sell a holding into an account. A metal holding already has dated Bought and
Sold entries (#80); a home, vehicle or other asset has none. The sale must stop the asset counting
without losing its history, and net worth history must keep the days before it. Net worth history
valued a live-priced metal at its *current* quantity on every past day, so any sale would have
rewritten every earlier day of that holding.

## Decision

1. **A sale of a metal holding is a Sold entry** carrying the amount received and, with an account,
   the money-in transaction it owns. **A sale of any other asset is a state of the asset**
   (`sold_on`, `sold_amount`, `sold_transaction_id`); there is no sales table. The sale that takes a
   metal to nothing also sets `sold_on`.
2. **A sold asset is worth nothing from its sale date** (not unknown, and not deleted), in today's
   figures and in every past day's. The days before keep their value.
3. **Net worth values a live-priced metal at the quantity it held on that day**, from its entries,
   not at today's quantity. A day before the holding's first entry reads as that entry's quantity.
4. A sale, a purchase and their undo write and remove only their own transaction (ADR-0045), refusing
   a reconciled or bank-matched one.

## Alternatives considered

| Option | Why not |
|---|---|
| A `sales` table for every asset | A second place for a metal's history, which already is its entries |
| Write a zero value entry when sold | Replaces a same-day value, and undo cannot restore it |
| Delete or archive the asset | Loses its history and its place in net worth history |
| Keep valuing a metal at today's quantity | A sale rewrites every earlier day |

## Consequences

**Good:** one rule for "sold" across kinds; history is computed on read, so undo puts it back.

**Bad / costs:** a manual metal keeps its typed value after a part sale, until the household revalues
it. Past days of a live-priced metal now follow its entries, so a hand-dated entry moves them.
