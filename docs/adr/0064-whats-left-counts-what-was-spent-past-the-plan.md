# ADR-0064: What's left counts what was spent past the plan

- **Status:** Accepted
- **Date:** 2026-12-07
- **Deciders:** Repository owner (issue #108)
- **Amended:** 2026-12-09 (issue #111) — see "Amendment: a category is a label" below
- **Amends:** [ADR-0040](0040-next-weeks-figure-is-built-from-the-plan.md) and
  [ADR-0049](0049-whats-left-is-income-less-one-committed-figure.md)

## Context

`left = income − committed` used only the **plan**. The owner overspent an envelope by $200 and
spent $200 outside any envelope, and What's left still said they had the same amount. They went
negative thinking they had $200 more than they did.

Two facts from the design review shaped the answer. A paid bill occurrence already counts what was
actually paid, so a bill paid $200 over its amount already lowers `left`. And the weekly check-in's
`UnbudgetedSpending` already defines "spending the plan had not set aside" for a week (ADR-0040,
decision 2), so there was a definition to reuse and not a second one to write.

## Decision

`left` and `committed` gain two terms, each shown with the items behind it:

```
committed = billsExcludingDebts + envelopesAllocated + debtPayments + goalsSetAside
          + overPlan + notInPlan
left      = income − committed
```

1. **Bills: no change.** A paid occurrence keeps counting what was paid. Once a bill is paid, money
   under its amount is free.
2. **Envelopes: `overPlan`.** Each unarchived envelope adds `max(0, spent − allocated)`, where
   `spent` is the sum of its entries, and all spending from an archived envelope is added. The
   Envelopes line stays `allocated`, so each envelope counts `max(allocated, spent)`. Underspending
   never raises `left` before the month ends, the rule goals already use.
3. **Unplanned spending: `notInPlan`.** One definition, in the `period` package (`UnplannedSpending`
   and a read-only `PeriodLedgerRepository`), and the check-in delegates to it:
   - rows are in base-currency accounts of any type, dated in the month, and not a transfer;
   - a row that a bill occurrence, debt payment, goal contribution, envelope entry or income
     receipt owns is excluded, so a bill paid with Paid from, a card spend filed in an envelope and
     a paycheck are never counted twice;
   - the sale of an asset (a Sold metal entry, or `assets.sold_transaction_id`) is money in and is
     excluded. **A purchase of an asset is not excluded**: gold bought from checking leaves the
     account and is not free to spend;
   - interest or an annual fee (`card_charge`) on a card that is a debt in the plan (unarchived,
     base currency, not paid off, `balance_from_account`) is excluded, because the debt's payments
     carry it. On a card that is not in the plan it counts;
   - ~~rows in an EXPENSE category (refunds net against them) and uncategorised outflows count;
     rows in a budgeted category are excluded as `COVERED_BY_PLAN`~~ — superseded by the
     amendment below: every unowned outflow counts and inflows are ignored;
   - `notInPlan = max(0, unplanned − goalWithdrawals)`: money taken out of a goal pays for
     spending, so it offsets it and is not counted twice.
4. **Income is unchanged.**
5. **The API only grows.** `overPlan`, `notInPlan` and `breakdown.overPlan` and
   `breakdown.notInPlan` are new, optional fields. `left` and `committed` keep their names and now
   include the two terms: they read lower than before for a household that spent past its plan.
   That is the fix, and it is documented on `PeriodSummary` and `PeriodController`.
   `breakdown.notInPlan` lists the 50 largest outflows and carries `itemCount`, `truncated`,
   `refunds`, `goalWithdrawals` and `notCounted`.
6. **The weekly figure counts it once.** `left(M)` already lost the month's unplanned spending and
   the check-in's `unbudgeted` is the same spending through the week, so
   `free(M) = left(M) + notInPlan(M) − unbudgeted(1st..Sunday, answers applied) − CHECK_IN debt
   payments`. Whether an answered row was in the total at all is the same query's judgement
   (`PeriodLedgerRepository.countedAmong`), not the narrower attach-offering predicate. The
   check-in still depends on no envelope service: it reads `left` and `notInPlan`
   from `PeriodSummaryService` and the rule from `UnplannedSpendingService`.
7. **The planner** compares both terms. Its envelope rows carry `spent` and `categoryId`; an added
   envelope starts at spent 0 and budgets no category, and a removed one keeps its spending in
   `overPlan`. The ledger is loaded in `load()`, so `summarise(PlanInputs)` stays pure.
8. **Performance.** No per-row queries: one spent-per-envelope query, one grouped total query, one
   top-50 items query, plus the household's categories and one goal-withdrawals sum. Existing
   indexes; no migration.

## Alternatives considered

| Option | Why not |
|---|---|
| Count an unpaid bill at `max(amount, paid)` | A paid occurrence already counts what was paid, and an unpaid one has nothing paid yet. Nothing to change |
| Count only the overspent envelopes, not unfiled spending | The owner's second case, $200 outside any envelope, would still not lower `left` |
| Let underspending raise `left` | `left` would rise on the 3rd of the month because little had been spent yet. Goals already refuse this |
| A second definition in the new term, next to the check-in's | The defect `docs/memory/gotchas.md` records: a figure composed from two definitions falls between them |
| Subtract `unbudgeted` from the check-in's `left` unchanged | The same spending would come off twice, once in `left` and once in the week |
| Rename `left` to leave the old figure alone | Every client shows `left`; the point is that the one figure be honest |

## Consequences

**Good:** What's left falls when money goes past the plan, on the web, the phone, Home and the
check-in's weekly figure, with items behind the number.

**Bad / costs:** `left` is lower than it was for any household that has spent past an envelope or
outside one. An upgrade changes the number an existing instance sees; the page says why. The
summary reads the ledger now: three batched queries more, bounded by the month.

**Known gaps:**

- A typed envelope entry plus the same purchase imported unfiled double-counts until the imported
  row is filed: the entry counts in `overPlan` or inside the allocation, and the unfiled row counts
  as unplanned.
- ~~An unfiled row in a category an envelope or bill budgets is not caught.~~ Fixed by the
  amendment below: a category covers nothing.

**Follow-ups:** the web and phone render the two lines.

## Amendment: a category is a label; only ownership counts (#111, 2026-12-09)

**Trigger.** A $150 "United Explorer Fee" filed under Other, while a bill also used Other, was
listed as `COVERED_BY_PLAN` and counted nowhere. Coverage by category hid real overspending, which
is what #108 set out to show.

**Decision (the owner's).** A category is a label and carries no logic. A transaction belongs to the
plan only when something owns it: an envelope entry, a bill occurrence, a debt payment, a goal
contribution, an income receipt or an asset sale.

```
notInPlan(P) = max(0, Σ unowned outflows in P − goalWithdrawals(P))
```

- The structural exclusions are unchanged: base currency, transfers (so card payments), interest or
  a fee on a card that is a debt in the plan, an asset sale. An asset purchase still counts.
- **Removed:** the EXPENSE-kind test, `covered()`, the budgeted-category reading
  (`budgetedByBills`, `EnvelopePlan.budgetedCategories`, `budgetedIn`) and `COVERED_BY_PLAN` as a
  live reason. The same rule runs in What's left, the weekly check-in and the planner.
- **Inflows are not netted.** Without categories a refund cannot be told from an unmarked paycheck,
  and netting a paycheck would overstate what is left, the unsafe direction. `refunds` is always 0.
- **API only grows.** `breakdown.notInPlan.refunds` (always 0) and `notCounted` (always empty) stay,
  and `COVERED_BY_PLAN` stays in the enum so a client built for 0.6.2 still parses it. No field was
  added.
- **The check-in** follows the same rule. A category answer no longer changes the weekly figure;
  attaching a row to a bill, an envelope or a goal does, because that makes it owned. `free(M)` is
  still `left(M) + notInPlan(M) − unbudgeted(1st..Sunday)`, and both sides are now the same sum, so
  nothing is lowered twice.
- **The planner** compares the same ledger figure in both columns: a scenario overlays the plan,
  not the ledger, so editing an envelope neither covers nor uncovers a row.

**Trade-offs, accepted.**

- A bill payment not yet marked paid (or attached) shows as outside the plan until it is, and the
  bill's own amount counts as well. Marking it paid attaches it and the double count ends.
- A purchase that is really an envelope's spending counts as unplanned until it is linked as an
  envelope entry. Linking it moves it to `overPlan` when it is past the allocation.
- A refund of an unplanned purchase does not reduce the figure.
- The earlier double-count gap (a typed entry plus the same purchase imported unfiled) remains until
  the imported row is linked.

An upgrading instance sees `left` fall, never rise: by every unowned outflow that was filed under
an envelope's or a bill's category, and by every unowned inflow that used to net against unplanned
spending as a refund. Linking those outflows to their envelope or bill brings it back.

**Note (0.6.4, #115).** One more way the double count ends: a bill marked paid before anything
recorded it counted at its paid amount while the real charge counted again as unplanned spending.
Linking the charge to that occurrence (by hand, as it is saved, or by a charge rule) makes the
charge owned and settles the occurrence at the charge's own amount, so `committed` moves by only the
difference and `notInPlan` does not count the charge.
