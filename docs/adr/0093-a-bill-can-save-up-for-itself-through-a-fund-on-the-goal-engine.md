# ADR-0093: A bill can save up for itself through a fund on the goal engine, and its due month counts only the share

- **Status:** Accepted
- **Date:** 2026-12-31
- **Deciders:** Repository owner (issue #212)
- **Amends:** [ADR-0064](0064-whats-left-counts-what-was-spent-past-the-plan.md) and the glossary's
  **Left over**, where a bill counts its occurrences' amounts in the month they fall due;
  [reporting.md](../features/reporting.md), where a report sums the ledger and nothing else

## Context

The owner pays car insurance, $600, every 6 months, and saves $100 a month in a savings account to
pay it. A bill puts the whole $600 in June's `bills`, so What's left reads $100 high for five months
and $500 low in June. A goal beside the bill counts the $100 every month, and its June withdrawal
offsets only `notInPlan`, never `bills`, so June still loses the $600. Reports show $600 of spending
in June. *"It will appear as though I am spending more and not saving more monthly."*

## Decision

1. **A bill paid every 2 months or more has a *Save up for it* switch and a savings account.**
   (`EVERY_N_MONTHS`, `YEARLY`, a dated `ONE_TIME`; not a bill that pays a debt.)
2. **The fund is a goal the bill owns** (`goals.bill_id`, V103): contributions, set-aside transfers,
   ownership, undo and effective-dated steps are the goal engine's. It is reached only through its
   bill: goal-id lookups filter it out, the engine's methods are package-private behind one facade,
   and an architecture test holds the line. Transaction-keyed paths still see it, so ownership holds.
3. **`bills` counts the bill's share every month of its cycle**, `max(planned, set aside)` with the
   plan capped at what the cycle still needs, **plus, in the due month only, what the fund cannot
   cover.** The occurrence's own amount is not counted. Funds are outside `goalsSetAside`.
4. **The fund covers only money actually in it** (`covered`), stored on the occurrence at payment
   (`fund_covered`) and projected before it. No withdrawal row, so nothing offsets other spending in
   `notInPlan`. A set-aside keeps the label month it was created with, so a later edit or a bank's
   re-dating only affects the next cycle; while a move back exists the payment's amount is frozen.
5. **Money moves as ledger rows (rule 13).** A set-aside records a transfer into the savings
   account, or links a money-in row in it, unowned, at that row's amount. **The shared engine's rule
   from 0.12.0, for every goal (new links only): a link is never a non-transfer outflow**, so no link
   can take spending out of `notInPlan`. #89's *Into* deposit link still works. A payment from another account moves `covered` back in the same save
   (not for a card).
6. **The check-in offers only the share still to set aside, at exactly that amount**, unticked,
   re-checked under lock at completion, so it never moves money the surplus counted.
7. **Reports spread it by set-aside:** each set-aside is the bill's spending in its month, a payment
   counts only what the fund did not cover. Balances and net worth stay real.

The owner confirmed on 2026-12-31: a month not set aside still counts the share; *Also move from
Savings* starts ticked; Reports spread by what was set aside.

The rules, formula and worked example are in
[save-up-bills.md](../features/save-up-bills.md).

## Alternatives considered

| Option | Why not |
|---|---|
| A goal plus a bill, as today | June still loses the full amount; the fix the owner asked for |
| A savings mechanism of its own on bills | A second engine for contributions, transfers, undo and steps |
| Store each payment's draw as a negative contribution | A copy of the payment that every edit must follow; `goalWithdrawals` would count it and raise the check-in surplus |
| Count only what was actually set aside | `left` rises in the month nothing was saved |
| Spread Reports evenly by the share | Shows spending in months nothing was saved; past months change when the amount does |
| Show the fund in Goals | Two places for one thing; Goals' actions would break the link |

## Consequences

**Good:** the owner's six months read the same: $100 saving, no crater. One switch, one place.

**Bad / costs:** a month not set aside counts twice (committed, then needed), so What's left reads
low, never high. A goal link a person could make before 0.12.0 can now be refused, and links made
before it are not re-checked. Reports no longer sum the ledger alone for these bills, and `kept` equals the
balance change only once a fund is empty. Every goal query carries `bill_id IS NULL`.

**Revised** the same day after the security review of 7a282e53 (two High, six Medium, five Low):
`covered`, the shared link rule, the check-in rule, the fund boundary, closed cycles, caps and
locks. Re-reviewed at f0c4043f: `covered` is stored at payment, labels never move, funds are read
by the months they were active in, and the link rule keeps #89. The owner's three answers are
unchanged.

**Follow-ups:** build #212 on web, phone and server together; the user guide from the running UI.
