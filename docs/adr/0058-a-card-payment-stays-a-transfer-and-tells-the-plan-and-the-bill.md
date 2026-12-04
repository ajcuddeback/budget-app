# ADR-0058: A card payment stays a transfer and tells the plan and the bill

- **Status:** Accepted
- **Date:** 2026-12-03
- **Deciders:** owner, agent (#66)

## Context

Paying a credit card is recorded as a transfer from the paying account into the card (ADR-0033),
with **Pay from** allocating it to the card's unpaid items (`money-flow.md`, "Card items"). Nothing
else knew about it: a card tracked as a **manual** debt did not count the payment, a bill for the
card stayed unpaid, and one bank payment covering two cards had no shape. #66 asks for card
payments as a feature without a new kind of money movement.

## Decision

- A card payment **stays a transfer**: two rows sharing a `transfer_group_id`, never spending.
- A **lump sum** across 2–5 cards is one transfer per card, tied together by a
  `card_payment_groups` row that each leg points at. The group, not a third kind of row, is what an
  import can later match to one bank line (#65).
- Paying a card **also writes what depends on it, in the same database transaction**: a debt
  payment on a manually tracked debt linked to the card (pointing at the transfer), and an
  auto-matched paid status on the bill for the card's debt in that month. Undoing the transfer
  undoes both. A hand-set status is never overwritten.
- A card-ledger debt keeps counting the card's ledger directly; no debt payment is written for it.

## Alternatives considered

| Option | Why not |
|---|---|
| A new `CARD_PAYMENT` transaction kind | A new kind of money movement every report, import and check-in would have to learn; the issue forbids it |
| One transfer with several destination rows for a lump sum | Breaks "a transfer is two rows", which split, pair and undo all rely on |
| Count transfers into the card for a manual debt, without a debt payment | A manual debt's figures come from its payments; mixing in ledger reads is the double-count ADR-0043 avoided |
| Ask before marking the bill paid | The owner chose automatic, undoable and marked as auto-matched |

## Consequences

**Good:** one action updates every place a person would otherwise fix by hand; undo stays one step.

**Bad / costs:** the transfer delete path now has side effects to undo, with a trigger as backstop;
lock order cards → debts → bills must hold everywhere.

**Follow-ups:** #65 matches imported bank lines to a group.
