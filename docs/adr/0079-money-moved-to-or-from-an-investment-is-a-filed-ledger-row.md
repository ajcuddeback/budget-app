# ADR-0079: Money moved to or from an investment is a filed ledger row, and the value follows it only where the bank does not value it

- **Status:** Accepted
- **Date:** 2026-12-25
- **Deciders:** Repository owner (issue #161: "the other way around should work too")

## Context

ADR-0071 made a brokerage an `INVESTMENT` **asset**, valued from the bank, its holdings or by hand,
and deliberately not a ledger account. A household that moves money every month from checking or
savings into its brokerage, IRA or robo account then sees half a movement: the checking side arrives
(typed or synced) as an outflow with no partner, a transfer needs two accounts, so the row sits in
*Needs a category* and the only way out is to file it under a spending category, which is wrong. Money
taken out of the investment into checking reads as income, which is also wrong.

Four things had to be decided: what marks such a row, what it does to every total, what it does to
the investment's value (without counting the money twice where the bank already values it), and how
starting it from the investment records money per CLAUDE.md rule 13 without doubling a later bank
row.

## Decision

1. **A filed row.** The ledger row stays the record of the money. A new `investment_moves` row (V89)
   files it to one investment as a **contribution** (the row is money out) or a **withdrawal**
   (money in); the row's sign says which, and a trigger keeps it so while filed. The move holds no
   amount or date: they are the row's. One move per row; never with a transfer leg, a balance
   correction, or a row any plan item owns, and the reverse holds too (no plan item, envelope or
   pairing may take a filed row).
2. **Neither spending nor income.** Every query that sums the ledger leaves a filed row out with one
   predicate (`MovedRows.NOT_MOVED`), as it leaves out a transfer leg: reports, *Needs a category*,
   the check-in's queues and figures, unplanned spending, "Looks like a bill", rule candidates, plan
   link candidates, bank row candidates and the bank's relink. What's left is not overstated: the
   month's **net money moved into investments** (never below zero) is its own term,
   `movedToInvestments`, in `committed` and off `left`, as a goal set-aside is.
3. **The value, by how the investment is valued** (one rule each, never two):
   - **bank-linked**: nothing. The bank's next balance already contains the money; the move only files.
   - **typed by hand (`MANUAL`)**: one value entry of source `CONTRIBUTION` or `WITHDRAWAL`, owned by
     the move, worth *the entry before it plus or minus the money* (never below zero). Move entries
     are worked out again from the entries before them whenever one is added or removed
     (`ValueChain`), so undoing an earlier move takes its money out of later ones and a typed value
     is the new starting point for the moves after it.
   - **from its holdings (`HOLDINGS`)**: an *Added* or *Taken out* entry on its cash line, under the
     holdings' own rules (never below zero, value cap, entry limit).
   A person who deletes that entry by hand releases it (`ON DELETE SET NULL`): the move then only
   files, and nothing is counted twice.
4. **From the investment, rule 13 and ADR-0045.** *Add money* and *Take money out* write the
   account's row (no category, the investment's name as payee) and the move in one save; the move owns
   that row and its undo deletes it, unless the bank or a statement has had its say in it (`409
   investment-move-settled`). With a bank match token (rule 30) the bank's row is filed instead and
   undo leaves it. A bank row of the same money already filed to the investment (by a rule) refuses
   a second recording (`409 investment-move-already-filed`). A row recorded first and synced later
   is the existing *Same one?* question (rule 22); one synced first and recorded later is rule 28a.
5. **Rules** may name an investment instead of a category (`payee_rules.investment_asset_id`): a new
   imported or synced row that matches is filed, and *Apply to past rows* files past ones, recorded
   by its run so its undo takes them back. A rule never forces: a row it cannot file (another
   currency, an investment sold, a withdrawal the cash line cannot cover, an investment a member is
   writing to that instant) is left for a person.
6. **Lock order:** the investment, then the account, then the row, the order a sale already uses
   (ADR-0071). Every path that waits for an investment's lock takes it before any account:
   - A member's move, filing, undo and growth read.
   - An edit or delete of a filed row: the ledger tells the move before it takes the account. If a
     row was filed between that and the edit's write, the edit takes the investment only if it is
     free at once, and otherwise answers `409 stale-version` to be retried.
   - An import's undo: it locks the investments its rows are filed to, in id order, before it
     touches an account.
   - A typed value added or deleted: it rebuilds the move entries after it under the lock the
     value writer already holds.
   A sync or import already holds its accounts when its rules run, so it takes an investment only
   if it is free at once (`SKIP LOCKED`). No path waits for an investment while holding an
   account, so none of these can deadlock on it.
7. **Growth is worked out, never stored:** over a range, *value at the end − value at the start −
   (put in − taken out)*, money moved on the first day counted inside the starting value, and the
   end is the value's own day for an investment valued by an entry. Shown as worked out.

## Alternatives considered

| Option | Why not |
|---|---|
| Make the investment a ledger account and record a transfer | ADR-0071 rejected it: the account's balance would have to be a market value, and every money feature reads it |
| A hidden "Investments" category | A category is a label (#111) and carries no logic; every total would have to special-case one name, and the row would still be spending to anything that forgot |
| A flag column on `transactions` | Simpler predicates, but the move also owns a value effect, a rule run and its recorded row; a table keeps them together and leaves the hot table alone |
| Exclude contributions from What's left entirely | Overstates what is free to spend by the amount moved, the unsafe direction ADR-0064 avoids |
| Always add a value entry, bank-linked or not | Counts the money twice: once in the entry, once in the bank's next balance |
| Compute the moved value on read instead of storing entries | Every reader of value history (net worth, its history, the trend, the value page) would learn a new rule; stored entries reach them all as they are |
| Refuse a rule-filed row the cash line cannot cover | A sync or import would fail on it; a rule only files what it can |

## Consequences

**Good:** the owner's monthly transfers stop being spending, file themselves by rule, and the
investment says what went in and what it grew by. No total double counts the money, the value is
the bank's where the bank values it, and both directions use one mechanism.

**Bad / costs:** another table every ledger sum must exclude, held by one predicate and a test per
total. A value typed for a day before later moves changes those moves' entries (they follow it),
which is the intended reading of a typed value but can surprise. A bulk delete outside the ledger's
own paths (an import's undo is hooked) leaves a move entry standing until the next move on that
investment works the chain out again. A move entry keeps its date when *Same one* moves a recorded
row to the bank's date (within three days).

**Follow-ups:** split rows (#96): file a split line, not only a whole row; the import preview could
say which rows a rule will file as money moved; a release that merges V84 to V88 after this one must
keep V89 last.
