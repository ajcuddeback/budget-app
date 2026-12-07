# ADR-0049: What's left is income less one committed figure, with debts shown as debts

- **Status:** Accepted
- **Date:** 2026-11-29
- **Deciders:** Repository owner
- **Amended by:** [ADR-0064](0064-whats-left-counts-what-was-spent-past-the-plan.md): `committed`
  and `left` now also carry `overPlan` and `notInPlan`

## Context

Bills & Income led with `left = income − bills − envelopes − debtMinimumsNotInBills − goals` and
printed the five terms beside it. Three things went wrong for the owner:

- Nothing said what all of that came to. The page showed four outgoing figures and no total.
- A bill linked to a debt sat under **Bills**, while the debts it did not cover sat under a line
  called "debt minimums". The car payment was a debt payment in one place and a bill in the other.
- A line read **$0** with goals, envelopes or debts on the instance, and nothing said why. A goal
  that plans nothing this month, one in another currency and an archived one all read the same.

`left` has shipped and a live instance reads it. It must not move.

## Decision

1. **`committed` = bills + envelopes + debt payments + goals, and `left = income − committed`.**
   The same terms as before, regrouped: no figure is added, removed or re-derived.
2. **A bill moves to Debt payments when its debt's minimum is the one it carries.** That is the
   existing counted-once rule read the other way: a carried bill linked to an unarchived, unpaid,
   base-currency debt. It moves at the amount the bills term counted for it, so
   `billsExcludingDebts + debtPayments = bills + debtMinimumsNotInBills` exactly. Any other linked
   bill stays under Bills.
3. **Each line is an amount, the items it adds up, and the items of that kind it leaves out with a
   reason**: `NOTHING_THIS_MONTH`, `OTHER_CURRENCY` or `ARCHIVED`. The server builds all four in the
   summary request from the same objects it sums, so a line and its breakdown cannot disagree.
4. **The API only grows.** `committed`, `debtPayments`, `billsExcludingDebts` and `breakdown` are
   new, optional fields. Every existing field keeps its meaning, so a phone a release behind keeps
   working and shows what it showed.

## Alternatives considered

| Option | Why not |
|---|---|
| Let each client build the breakdown from `/bills`, `/envelopes`, `/debts` and `/goals` | Four definitions of one month on two clients: the drift the summary endpoint exists to prevent (`docs/memory/gotchas.md`) |
| Move a linked bill at the debt's minimum | After ADR-0047 a linked bill can be more than the minimum, so totals would change |
| Rename `debtMinimumsNotInBills` to `debtPayments` | A rename breaks every phone a release behind |
| Hide a $0 line | The owner's question was why it was $0; hiding it removes the place to answer |

## Consequences

**Good:** one total to read, debts shown together, and every $0 line with items behind it says why
and links to where to change it. `left` is unchanged for every existing household.

**Bad / costs:** the summary now reads each kind's items, not only their sums: one more query each
for envelopes, archived bills and debts, and the goals. Bounded by each kind's per-household cap.

**Follow-ups:** none.
