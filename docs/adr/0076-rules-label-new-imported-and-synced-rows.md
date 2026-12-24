# ADR-0076: Rules label new imported and synced rows, and touch past rows only when asked

- **Status:** Accepted
- **Date:** 2026-12-24
- **Deciders:** Repository owner (issues #97 and #98), implemented for 0.7.0

## Context

ADR-0041 made payee and charge rules act only through a completed check-in: a payee rule
pre-answered the next check-in and nothing else, and file import (decision 8) and bank sync (rule
26) left every row in *Needs a category*. With bank linking (ADR-0066), every synced row lands in
that queue, so the sorting grows with every sync. Issue #97 asks for rules that run on import and
on connection pulls, carry over the existing payee rules unchanged, never override a category a
person set, show what they did at import, and apply to old rows only when asked, with undo.

Issue #98 asks for steady charges to be offered as bills, worked out deterministically on the
instance.

## Decision

1. **The payee rules are the rules.** `payee_rules` is extended in place (V81) with a text match
   (contains, starts with, exactly; case-insensitive), an optional account and amount range, an
   optional rename, and a position. A rule from the check-in keeps naming its payee and matches
   that payee's current name exactly. Rules are tried in order; the first match wins.
2. **Rules act on new rows only**: the plain rows a file import writes and the rows a bank sync
   writes. They set the category and/or the payee and nothing else. They never act on a typed
   row, an adopted row, a card payment or pairing, or any row already in the ledger.
3. **The import preview shows every row a rule will change**, and the commit takes `skipRules`
   to save chosen rows as the file has them. A bank sync has no review; its rows arrive filed.
4. **Past rows are touched only by an explicit, previewed *Apply to past rows***, only rows that
   still need a category (so a person's choice is never overwritten), at most 2,000 a run, and
   each run is recorded (`rule_runs`, `rule_run_rows`) so its undo puts back exactly what it
   changed and leaves rows changed since.
5. **Nothing is re-filed on upgrade.** Existing payee rules start acting on new imported and
   synced rows from the next import or sync.
6. **"Looks like a bill" is computed on read** from the household's own outflows (no job, as
   ADR-0032 argues for the check-in), plain date and amount arithmetic, and never creates a bill.
   *Not a bill* is stored per payee (V82); *Already have it* writes the check-in's charge rule.

## Alternatives considered

| Option | Why not |
|---|---|
| A new `transaction_rules` table beside `payee_rules` | Two lists with no order between them, and the check-in and a phone a release behind would read one while import read the other |
| Rules on typed rows too | A person typing a row chooses its category as they type; #97 names import and connection pulls |
| Rules set an envelope or mark a transfer | A transaction never files itself into an envelope (envelopes.md); a transfer is two rows paired by hand (ADR-0033, file-import rule 10) |
| Regular-expression matching | A ReDoS surface on every imported row, for little a household needs over contains / starts with |
| Re-apply rules to every uncategorised row on upgrade | Changes data nobody asked to change; #97 says nothing re-categorizes on upgrade |
| A scheduled job for recurring detection | Falls behind while an instance is off; on-read over a bounded window costs one query |

## Consequences

**Good:** bank linking and file import arrive mostly filed; the check-in's Categorize step shrinks;
old payee rules start helping at once; every automatic change is either reviewed (import) or
visible and reversible (ledger, Apply's undo).

**Bad / costs:** a synced row can be filed by a rule nobody looks at, and a too-broad rule files
many rows; the cap, the order and the ledger are the controls. `payee_rules` now holds two shapes
(payee or text). The check-in's step 2 pre-answers only from a payee's own rule.

**Follow-ups:** flag changes on existing bills ("went up", "not seen yet", #98); tags and fixed
splits once the splits issue lands; text rules pre-answering the check-in.

Amends ADR-0041 (rules now act on new imported and synced rows) and file-import.md decision 8.
