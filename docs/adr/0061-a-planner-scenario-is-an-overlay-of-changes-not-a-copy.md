# ADR-0061: A planner scenario is an overlay of changes, not a copy

- **Status:** Accepted
- **Date:** 2026-12-04
- **Deciders:** Repository owner

## Context

The Planner (#54, `docs/features/planner.md`) lets a household try changes to its plan (a new bill, a
raise, an extra on a debt) and see one month, real beside scenario. The issue requires that the
real services run the figures, so there is no second copy of the arithmetic, and that an unedited
scenario equals the real plan. Scenario data must never reach What's left, the check-in, Home,
reports or imports. The owner decided that a scenario is shared with the household, follows the
real plan, and compares **one chosen month** (this month up to 24 months ahead), not a series.

## Decision

1. **A scenario stores only its changes** (`scenarios`, `scenario_changes`). Each read loads the
   live plan once, applies the changes in memory in the order made, and runs the same compute
   functions the live endpoints run. The real column and the scenario column of a comparison come
   from one load in one request.
2. **The seam is load / compute.** Each read service is split into a *load* (repositories, by
   household) that returns an immutable input record, and a *compute* over that record. The live
   endpoints are load then compute, so every existing test exercises the function the planner
   uses. **What is a value and what is not, exactly.** What the overlay replaces is a value
   record: bills and bill terms (`BillRow`, `BillTermRow`), income sources and terms, one month's
   envelopes and repeats, and the payoff plan (`PlanRow`). What it only reads is not all records:
   recorded bill occurrences, received paychecks, categories, accounts and each debt's `DebtFacts`
   (which carries its `Debt`) are loaded entities, read and never changed. The overlay builds, holds
   and mutates no entity, and a scenario value is never stored in one, so dirty checking has nothing
   to flush. An architecture rule (`PlannerArchitectureTest`) refuses a void call or a factory on a
   domain type from the overlay.
3. **A change's payload is stored in the shape of the live request DTO**, with money as strings.
   The API only grows, so a payload saved by one release parses in every later one, and no future
   migration has to know scenarios exist.
4. **A change can outlive its target.** Each edit records the target's live `version`. A target that
   moved is `TARGET_CHANGED` (still applied), one that is gone is `TARGET_GONE` (shown, skipped),
   and a payload that no longer binds is `UNREADABLE`. None of them fails the read.
5. **Only `planner.service` builds an overlaid input**, and it never calls `EnvelopeService.fill`
   (the live read writes repeating copies; the planner must write nothing).
6. **Apply-back is a call to the real write methods**, one change per request, version-checked, and
   the change is deleted in the same transaction.

## Alternatives considered

| Option | Why not |
|---|---|
| A full copy into scenario tables | Equals the real plan only at the instant of copying; every later migration must also change and backfill the copy; a second loader per table is a second mapping of every column |
| A shadow household in the live tables | Isolation would rest on every query, backup and count remembering to exclude it; contradicts ADR-0026 |
| Compute on the client | Two more copies of the maths |

## Consequences

**Good:** an unedited scenario equals the real plan at every moment, by construction. There is one
loader and one compute. Upgrade safety comes from a rule the API already follows.

**Bad / costs:** the read services had to be split into load and compute first (shipped alone,
changing no response). A change can go stale, and the planner has to say so.

**Follow-ups:** future months' What's left keeps today's rule for debts the plan clears (#84). Dated
bill changes need the bill model first (#85).
