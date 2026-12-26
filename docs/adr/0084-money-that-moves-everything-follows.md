# ADR-0084: Money that moves, everything follows

- **Status:** Accepted
- **Date:** 2026-12-26
- **Deciders:** Repository owner (issue #176), implemented for 0.8.1
- **Amends:** [ADR-0083](0083-a-bill-is-matched-by-its-statement-name-the-amount-only-decides-auto-vs-flag.md)
  and [bills-and-income.md](../features/bills-and-income.md), where a bill marked paid by its
  statement name "never records a debt payment"; [ADR-0045](0045-every-real-movement-is-a-transaction-and-plan-items-link-to-it.md)
  is unchanged and is what this enforces

## Context

An audit of every way money moves against everything that should notice it (#176) found twelve
gaps of one shape: money moved and something did not follow. A bill marked paid by its statement
name left the mortgage where it was; a row a bill recorded, edited in Transactions, moved the
account and not the bill or the debt; *Log a payment* left the bill due, so paying it from Bills
took the money out twice; a loan "held at" checking vanished from net worth; the check-in's debt
box started unticked where Bills ticks it.

The cause was structural. Each consequence was wired into each entry point by hand, ownership was
followed from the plan item to the row but not back, the same choice had different defaults on
different screens, and nothing listed what a new path had to do. The two caches were sound because
they hang off one flush hook that no path can forget.

## Decision

1. **Every consumer of a money movement is stated, and tested.** `MoneyMovementMatrixIT` runs every
   way money moves on one rich household and states, for each of fourteen consumers (accounts,
   debts, planned extras, bills, paychecks, goals, envelopes, Budget left, the Planner, the debt
   plan history, net worth, Reports, the check-in, Needs you), what it must show, `unchanged()`
   included, then that undo puts every one back. `MoneyMovementCoverageTest` fails the build when a
   `@Transactional` path that writes transactions, transfers, debt payments or bill occurrences, or
   an automation reaching one, is not named by a row (or by the short, reasoned list of writes that
   move no money).
2. **A bill marked paid automatically pays down the debt behind it when that is certain.** One rule
   decides it (`PlanLinkDebts.paidAutomatically`): an installment debt in the plan, in the base
   currency, kept by hand (not a card), a date that was due, no payment answering it, and nothing
   logged on that debt that month. The statement-name matcher, the charge rules and Needs you's
   *Mark paid* go through one place (`AutomaticBillPayment`). Otherwise only the bill is marked, as
   before, and the person decides.
3. **Ownership follows in both directions.** An edit of a row in Transactions is published to
   whatever it pays (`LedgerRowChange.Amended`), as envelope entries and investment moves already
   were: the bill date, the debt payment, the paycheck and a goal withdrawal follow the row. What
   cannot follow is refused with a plain reason and where to change it.
4. **A payment logged on a debt answers its bill.** When it moves money, the bill's date in its
   month is marked paid by the payment's row; with two dates due, the person is asked which.
5. **One default per choice, per client.** Whether the debt box starts ticked is one function on
   each client, used by every place a bill can be marked paid.
6. **Only a card holds a debt.** New writes name a card or nothing; a debt held elsewhere before
   keeps its account and is counted in net worth again (a read-time rule, no migration).

Automatic only when certain; otherwise one plain question in the one *Needs you*. Every automatic
step is undoable, and undo removes only what it recorded (ADR-0045).

## Alternatives considered

| Option | Why not |
|---|---|
| Patch each gap where it was found | The next path forgets the list again; the matrix and the guard are what stop the class |
| Refuse every edit of a recorded row | Safe, but the owner fixes a typo in Transactions; following is what a person expects |
| Always log the debt payment on an automatic mark | Pays twice when the person already logged it on the debt's page that month |
| Migrate debts held at checking to no account | Rewrites what a person entered; counting them again is the fix and needs no write |

## Consequences

**Good:** the owner's by-hand mortgage works from Bills, the debt page, Transactions and the
check-in alike, and an automatic mark moves the debt it pays. A new money path cannot ship without
its consumers written down.

**Bad / costs:** the matrix builds a household per row (about three minutes for the table). A month
whose only payment is an extra still counts as paid in the estimate. Card paths (#176 phase 2,
#172) are stated as they behave today and still have gaps.
