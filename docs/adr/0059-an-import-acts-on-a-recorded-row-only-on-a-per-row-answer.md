# ADR-0059: An import acts on a recorded row only on a per-row answer

- **Status:** Accepted
- **Date:** 2026-12-04
- **Deciders:** owner (money-flow decision 1, #65), agent

## Context

Statement import only ever inserted rows (`file-import.md` rules 9 and 10). A payment typed by hand
then arrived again in the statement, and the import could only skip it or add it twice. A card
payment in a checking statement became uncategorised spending, so card purchases were counted twice.
#57 and #65 ask the import to adopt a recorded row and to write card-payment transfers.

## Decision

- The import may **adopt** a recorded row (take the bank's id, date and, where empty, payee) or
  **write a transfer** to a card, but **only for a row the person answered** in the review. An
  unanswered row behaves as before.
- What it may act on is **re-derived on commit** from the server's own match; the client names rows
  and cards offered by the preview, never an arbitrary transaction id.
- A card payment it writes is exactly a **Pay a card** payment (ADR-0058), so items, the plan and
  the bill follow; a match against the card's own statement is a pairing (rule 12).
- Every adoption and pairing is recorded per batch, so undoing the import restores what it changed.
- A chosen card is remembered as a **rule that only ever pre-selects**.

## Alternatives considered

| Option | Why not |
|---|---|
| Merge likely matches automatically | Owner decision 1: always asked; two real payments of the same amount happen |
| Keep the checkbox and add a separate "link" screen after import | Two places to finish one job; the double count exists until the second step |
| Store an issuer per card to attribute payments | A migration and a field nobody fills in; last four, the card's name and a learned rule cover it |
| Apply a rule without showing it | "Never guessed silently" (#65) |

## Consequences

**Good:** one review settles duplicates and card payments; re-importing a statement stays idempotent.

**Bad / costs:** commit can now change existing rows, so undo needs per-batch records; the commit
locks cards and rows.

**Follow-ups:** a cost basis for nothing here; tips may later read the rules.
