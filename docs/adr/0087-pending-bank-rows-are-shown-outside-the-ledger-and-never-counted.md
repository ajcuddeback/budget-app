# ADR-0087: Pending bank rows are shown outside the ledger and never counted

- **Status:** Accepted
- **Date:** 2026-12-27
- **Deciders:** Repository owner
- **Amends:** [ADR-0066](0066-bank-connections-simplefin-first-credentials-sealed-with-an-instance-key.md)
  decision 4 ("Pending transactions are not synced")
- **Note:** the example names and amounts were anonymised on 2026-12-30.

## Context

ADR-0066 left pending rows out entirely: they change amount, date and text, or vanish, so ledger
rows made from them would need rewriting after people had worked with them. That still holds. But
the bank's balance **counts** its pending charges, and Budget Owl never saw them (#184). On the
owner's linked Citi the bank said -$710.07 and Budget Owl -$114.63; the -$595.44 between them was
pending charges. *Why they differ* explained only the other direction (rows typed by hand that the
bank has not got), and *Use the bank's balance* offered a correction that counts those charges a
second time once they post. The owner read it as "balances update but transactions are not added".

## Decision

1. **A sync asks for pending rows** (`pending=1`) and keeps each link's **current** set in its own
   household-scoped table, `bank_pending_rows`, outside `transactions`: the transaction id's hash,
   date, amount, payee and description. They get the posted rows' checks and cleaning; one that
   fails is dropped, never listed as unreadable. At most 200 per account.
2. **The set is replaced wholesale** by every successful sync of the link. A row that posts leaves
   the set and is written once as a posted row, exactly as before; one the bank drops leaves it.
   Unlink and disconnect delete it (the table cascades from the link). Decision 6 says when a
   sync that does not succeed clears it.
3. **Nothing that adds money up reads it.** Balances, budgets, What's left, bills, debts, goals and
   reports are unchanged. CLAUDE.md non-negotiable 13 and ADR-0045 are untouched: as far as Budget
   Owl records, no money has moved yet.
4. **It is shown, muted and labelled as not counted**: on the account and card page, in *Why they
   differ* (which now says how much of the gap pending explains), and as a warning before *Use the
   bank's balance*, which never blocks.
5. **A row is pending when the bank says so, or when it has not posted.** SimpleFIN's `pending`
   flag is optional and false when left out, so a row with no flag (or `null`, or `false`) is
   posted and checked as one: we follow the protocol rather than guess. The exception is the
   protocol's other sign: no `posted` date (missing, `null` or `0`) but a usable `transacted_at`.
   That row is pending, not unreadable; listing it as a bad date would ask somebody to type by hand
   a charge that is still moving, and it would arrive again once it posts. A row with neither date
   usable stays unreadable, and a `pending` that is not a boolean stays `BAD_PENDING`.
6. **When a sync cannot say what is pending, the set is cleared**, not kept: an account the answer
   leaves out, one over the row cap, or one in another currency. Only a sync that fails as a whole
   leaves the set as it was. A stale pending row shown as current would explain a gap that is not
   there.

## Alternatives considered

| Option | Why not |
|---|---|
| Keep ignoring pending (ADR-0066 as it was) | The gap is unexplained and the offered correction double counts |
| Write pending rows to the ledger and rewrite them when they post | ADR-0066's reason: they change or vanish after people have categorised, split or matched them |
| Subtract pending from the bank's balance before comparing | Hides the charges instead of showing them, and banks differ in whether their balance counts pending |
| Block *Use the bank's balance* while anything is pending | A bank whose balance leaves pending out would never be correctable; the household decides |
| Keep every pending row ever seen | A history nobody asked for, and more of the household's data to hold; the current set is what explains today's figure |

## Consequences

**Good:** the gap the owner saw is explained on screen, the correction that would double count is
warned about, and nothing in the ledger changes.

**Bad / costs:** one more table of the household's bank text, bounded per link and replaced every
sync; a pending row's id may change when it posts at some banks, so for up to one sync both the
pending row and the posted one can show (the posted one counts, the pending one does not).

**Follow-ups:** an account opened with the bank's balance (rule 6) already counts its pending
charges in that opening figure; when they post after the cutoff they are written too. That is
older than this ADR and is not changed by it.
