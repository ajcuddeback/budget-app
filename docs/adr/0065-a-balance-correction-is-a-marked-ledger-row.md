# ADR-0065: A balance correction is a marked ledger row

- **Status:** Accepted
- **Date:** 2026-12-18
- **Deciders:** Repository owner
- **Builds on:** [ADR-0045](0045-every-real-movement-is-a-transaction-and-plan-items-link-to-it.md),
  [ADR-0006](0006-money-representation.md), [ADR-0063](0063-retry-safe-money-writes-with-idempotency-key.md)

## Context

#133. A household that enters everything by hand drifts from the bank and has no way to say "the
account should read this". The only tools were editing the opening balance, which leaves no trail
and has no date, and typing a transaction with a made-up payee and category, which then pollutes
Insights, "Needs a category", the check-in and What's left with money that was neither earned nor
spent. The balance is derived from the ledger (`opening + sum of rows`), so a correction has to be
a row, or the derivation breaks.

## Decision

1. **Correct balance records one ledger row.** The person states the bank's balance and the day it
   was true; the server computes `difference = stated - (opening + rows dated on or before that
   day)` and writes one `CLEARED` row for it, dated that day. Deleting the row undoes it and nothing
   else (ADR-0045).
2. **The row is marked** with `transactions.balance_correction boolean NOT NULL DEFAULT false`
   (V65), and a check forbids a marked row from carrying a payee, category, transfer, card charge,
   card payment group, import batch or external id. It is not a new status: a status says whether a
   row settled, and an older client may read it as a closed list.
3. **Every query that means real income, spending or an unowned row excludes it**: Insights, "Needs
   a category", the duplicate warning, the check-in, What's left, plan-link candidates, the import's
   match and pairing candidates, and card items. The balance, day totals and net worth history keep
   it. Attaching one to an envelope, a transfer pair, a bill, paycheck, debt payment or goal is
   refused.
4. **Only its note can be edited** (`409 balance-correction-fixed` otherwise); delete and correct
   again.
5. **It does not publish `TransactionsCreated`.** It is not written through `TransactionService.create`,
   so no charge rule can claim it.
6. **The write locks the account row and nothing else**, so two corrections to one figure record one
   row and the second is `422 balance-already-matches`. It is `@Idempotent` (ADR-0063).
7. **Logged by id only** (`balance correction recorded`); the figure and the note never reach a log,
   and request and response records redact `toString`.

## Alternatives considered

| Option | Why not |
|---|---|
| Edit the opening balance | No date, no trail, and it rewrites every earlier balance |
| A transaction the person types with a payee and category | Counts as income or spending everywhere, which it is not |
| A new `TransactionStatus` | An older client reads status as a closed list; status also means "settled" |
| A separate corrections table summed into the balance | Every balance, day total and net worth query would need a second term, and a delete would not be the undo |
| Infer the marker from "no payee, no category, cleared" | Indistinguishable from an ordinary uncategorised row, which is the work queue |

## Consequences

**Good:** one step makes the balance match the bank, leaves a visible, labelled, logged row, and
moves no report figure.

**Bad / costs:** a marker every new query over transactions must remember. The architecture does not
yet make a forgotten one unwritable; the list in `docs/features/accounts.md` is what a reviewer
checks. On a card a negative correction raises what is owed without being an item, so "owed" can
exceed "unpaid items" by the corrections, as it already does for spending from before card items.
A phone a release behind shows the row as an ordinary transaction with no payee.

A correction is never a card item: Pay a card refuses it (`not-a-card-item`) and the V66 trigger
backstops that, because an allocation against it would skew the unpaid total and block its undo.

**Follow-ups:** none.
