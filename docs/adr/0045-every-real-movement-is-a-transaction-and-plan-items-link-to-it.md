# ADR-0045: Every real movement is a transaction, and plan items link to what fulfilled it

- **Status:** Accepted
- **Date:** 2026-11-28
- **Deciders:** Repository owner
- **Amends:** [ADR-0025](0025-bills-are-occurrences-not-generated-transactions.md) and
  [ADR-0035](0035-a-debt-payment-is-a-plan-record-not-a-transaction.md), where they say recording a
  plan item never writes a transaction

## Context

Plans (bills, envelopes, debt payments) and the ledger were kept apart so that no screen wrote
ledger rows behind the person's back, and so a later import would not double-count. The cost is
that one real payment takes two or three steps, and account balances drift from the plan
(`docs/features/money-flow.md`).

## Decision

1. **Every real movement of money is a transaction in the account it touched.** Between two of
   the household's accounts it is a transfer (ADR-0033).
2. **A plan item links to the transaction that fulfilled it**, through the `transaction_id` each
   one already has.
3. **Either side can record both, in one save, only when the person names the account.** "Paid
   with" on an envelope entry and "Paid from" on a bill payment write the spending transaction too;
   "Envelope" on a new transaction, or "Put in envelope", writes the entry. Leaving the account
   empty records the plan item alone, exactly as before.
4. **What a plan item recorded, it owns** (`recorded_transaction`). Undoing the plan item deletes
   that transaction; a transaction it was merely linked to is never deleted by it. An envelope
   entry and the transaction it recorded are one purchase: date, amount and payee stay the same on
   both, and deleting either deletes both.

## Alternatives considered

| Option | Why not |
|---|---|
| Keep plans and ledger apart (ADR-0025, ADR-0035) | Two or three steps per payment, and balances that never match the plan |
| Always write the transaction | Breaks cash and households without accounts, and writes rows nobody asked for |
| Match plan items to transactions automatically | Nothing files itself; the person decides (envelopes.md) |

## Consequences

**Good:** one action records a payment once, and every plan item can say what paid it.

**Bad / costs:** ADR-0035's double-counting worry stands for hand-recorded payments that later
arrive in an import; step 4 of the build order (import matching, always asked) answers it.

**Follow-ups:** card items, goals, debt payments and paychecks adopt the same rule in later steps.

**Update (0.6.0):** paychecks (#87), manual debt payments (#88) and goal withdrawals and check-in
surpluses (#89) have adopted it. A debt payment records its spending only when the request says so
(`recordTransaction`), so a client from before it still writes the payment alone; a transaction
recorded by a debt payment or a goal contribution cannot be linked to any other plan item.

**Amendment (0.6.4, #115): marking paid always records or links.** Decision 3's "leaving the account
empty records the plan item alone" is what produced bills that are `PAID` with no transaction and
balances that drift from the plan. The owner's rule is now: marking a bill paid, or receiving a
paycheck, either **records** the movement (`paidFromAccountId`, `recordDeposit`) or **links** an
existing transaction (`transactionId`, under the hand attach's rules); there is no bare tick. The
API only grows, so the rule is enforced for a client that opts in (`requireTransaction`,
`requireDeposit`: `422 bill-paid-needs-transaction` / `paycheck-needs-deposit`) and a client from
before keeps its bare tick, which is deprecated and becomes the refusal by default in a later release
once no supported client sends one. The weekly check-in's *Mark paid* is not changed by this. A
transaction entered later may fill an occurrence already paid with none, in place of counting it
twice (ADR-0041's amendment). Planner scenarios still touch no account.
