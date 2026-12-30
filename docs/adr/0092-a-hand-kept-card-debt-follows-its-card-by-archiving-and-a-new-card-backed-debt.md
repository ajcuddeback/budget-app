# ADR-0092: A hand-kept card debt follows its card by archiving it and creating a card-backed debt

- **Status:** Accepted
- **Date:** 2026-12-30
- **Deciders:** owner, agent (0.10.1)

## Context

An owner's Accounts showed one card twice (example figures): the bank-linked card (*−$4,812.40, Matches your
bank*) and a credit-card debt typed in by hand earlier in the debt plan (*$4,790.00, 24.99%,
$96.00 a month*). A card is shown, planned and counted once only when its debt reads the card's
ledger (`debts.balance_from_account`, set by **Add to debt plan**, and `updatable = false`). Add to
debt plan refuses a card that a hand-kept debt is held at (`409 card-has-debt`), and nothing on
either client could archive or delete a debt, so there was no way out.

Net worth (`NetWorthRules`) leaves a debt out only when its balance is already in a card that
counts: one held at the card, or reading it. A hand-kept debt **not** held at the card is counted
beside the card's balance, so that household's net worth carried the card twice. Nothing on the debt
says it is that card; the plan never infers a link by name (debt-plan.md, *The minimum is counted
once*).

Two designs were open: flip the existing debt to read the card, or archive it and create the
card-backed debt in its place.

## Decision

1. **Follow the linked card is `POST /api/debts/{id}/follow-card` `{accountId, version}`**, an
   additive endpoint (`201`, the new debt's detail, `Location` at it). Household-scoped, `OWNER` or
   `MEMBER`; a `VIEWER` is `403`, another household's debt or card `404`.
2. **The hand-kept debt is archived, not rewritten.** Its payments, kept balances, terms rows,
   paid planned extras and bill-occurrence payments stay on it exactly as they were, readable on its
   page. It leaves the plan and net worth as any archived debt does.
3. **A new debt is created as Add to debt plan creates one** (held at the card, balance from its
   ledger, `CONFIRMED` today), with the old debt's name, type, servicer, pay address, custom place,
   roll-over choice, and the minimum, APR and extra per month in force this month (the card's APR
   when the debt has none). It names the old debt in a new nullable column, `debts.replaces_debt_id`
   (V101, composite foreign key, `ON DELETE SET NULL`, unique among debts in the plan: an archived
   follower does not hold the place, and a race is answered `409 debt-follows-card`). `balance_from_account` stays
   `updatable = false`.
4. **What moves, explicitly:**
   - the **bill link** moves to the new debt and is cleared on the old (a card-backed debt may name
     a bill, ADR-0058);
   - **planned extras** of this month or later with nothing paid against them are retargeted to the
     new debt; a row with a payment linked stays with the old debt (PlannedExtraService already
     holds such a row to its debt) and, archived, counts for nothing;
   - **logged payments** stay on the old debt. The card's ledger already holds the money that
     reached the card, so nothing is copied and nothing is counted twice.
5. **Refused:** a debt that already reads a card or is archived or paid off; a debt that is not
   the revolving kind (`400 validation-failed`, `reason: not-a-card-debt`); an account that is not
   a card (`404`), archived, or in another currency; a card that already has a card-backed debt,
   archived or not (`409 card-in-debt-plan`); a card another hand-kept debt is held at (`409
   card-has-debt`); a stale version.
6. **Putting back never makes two records of one card.** `POST /api/debts/{id}/unarchive` is
   refused with `409 debt-follows-card` while the other half of a follow is in the plan, and with
   `409 card-has-debt` for a hand-kept debt held at a card whose card-backed debt is in the plan (or
   the reverse). Putting back a debt whose card-backed follower is out of the plan **moves the bill
   link back** to it in the same transaction, so the bill pays its minimum again and the month counts
   that minimum once.
7. **Removing a debt from the plan keeps its past** (V101 `debts.archived_at`, set when archived,
   cleared when put back). Net worth's history and the plan's history count an archived debt on the
   days before it left. A debt a card-backed debt took over is counted until the sooner of that day
   and the first day the card's ledger is known, so no day counts both. A debt archived before V101
   has no date and keeps the behaviour it had.
8. **Lock order.** Add to debt plan, Follow the linked card and Remove from plan / Put back of a debt
   at a card hold the card account `FOR UPDATE` before the debt, as every card path does.
9. **The confirm says what does not carry over:** terms changes set for later months, the unpaid
   rest of a part-paid planned extra, and the bill's split, which is confirmed again.

## Alternatives considered

| Option | Why not |
|---|---|
| (a) Flip the debt in place: set `account_id`, make `balance_from_account` updatable (V101), set it | The same row would carry hand-logged payments, statement corrections and dated terms *and* read the card's ledger. Every reader that assumes a card-backed debt has no debt payments (the planned-extra ledger, Pay extra, the check-in, the plan's history) would have to learn the mixed case, and the old figures would be reinterpreted on the debt's own page: the history would no longer mean what it meant |
| Infer the link in net worth by name or last four | A guess. The plan never links by name; a wrong guess hides a real debt from net worth |
| Only offer delete-and-re-add | Loses the hand-kept history, and the owner cannot do it today (no archive or delete on either client) |

## Consequences

**Good:** every existing figure keeps its meaning: the old debt's page shows what it always
showed, and the new debt behaves exactly like a card added with Add to debt plan. One action, one
transaction; undo is Remove from plan on the new debt and Put back on the old.

**Bad / costs:** the household has two debt rows for one card's life, joined by
`replaces_debt_id`. A current-month planned extra that was partly paid stays with the archived debt,
so its unpaid rest is no longer planned (the person can add it again). Future-month terms changes
scheduled on the old debt are not carried, and the bill's split is confirmed again; the confirm says
all three. Unarchive gained refusals it did not have.

**Follow-ups:** none required. A later release may show the old debt's history on the new debt's
page through the link.
