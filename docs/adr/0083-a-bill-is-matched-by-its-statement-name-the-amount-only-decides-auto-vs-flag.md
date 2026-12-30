# ADR-0083: A bill is matched by its statement name; the amount only decides auto or ask

- **Status:** Accepted
- **Date:** 2026-12-25
- **Deciders:** Repository owner (issue #163), implemented for 0.8.0
- **Amends:** [bank-connections.md](../features/bank-connections.md) rule 27 ("never attaches"),
  for bills only; [ADR-0076](0076-rules-label-new-imported-and-synced-rows.md) is unchanged
- **Note:** the example names and amounts were anonymised on 2026-12-30.

## Context

A linked bank brings every bill payment in as a row, and the person then ties each one to its bill
by hand. The owner wants that done for them, safely:

> "If the auto bill stuff goes based on amount alone, some bills are not going to be the same... I
> think what we should do is have some kind of mapper. 'This name on statement = this bill' or
> something along those lines. And if the bill is over or under the expected range a bill can be,
> it won't auto mark it and will instead flag it on home page."

An earlier suggestion matched on amount alone and picked VOLTA for a $65 payment to ENT (#115). The
check-in's charge rules (ADR-0041) and "Looks like a bill" (#98) already tie a payee and an account
to a bill, but only for rows typed by hand or imported from a file, and only by payee id.

## Decision

1. **A bill carries its statement names.** Each is text with a kind (contains, starts with, is
   exactly; case-insensitive) and an optional account: *"How it shows on your statement"*. They
   are matched against the payee name a row has in the ledger, with the rules' own matcher
   (`RuleMatcher`), so the two can never disagree about what "contains" means. They are stored per
   bill (`bill_statement_names`, V91), not as rules.
2. **The name decides which bill; the amount only decides whether to ask.** A row is marked paid on
   its own only when all hold:
   - its statement names point at **exactly one** active bill;
   - it is money out, in the household's currency, not a transfer or balance correction, owned by
     nothing (rule 30's *unattached*), not dated in the future, and in the bill's *Paid from*
     account when the bill names one;
   - the bill has **exactly one** unpaid date whose due date is from 10 days before the row's date
     to 5 days after it (paid up to 5 days early or up to 10 late);
   - the amount is in the bill's range: exactly its amount, or within its *give or take* when the
     amount varies, on the terms in force on that due date.
3. **Marking paid links; it never records.** The row becomes the payment through the hand attach's
   own path (`attachToBill`), stored as linked, not recorded (ADR-0045). No second row, no balance
   change. *Undo* unlinks only, puts an occurrence that was *Paid, no transaction* back as it was,
   and that row is never marked again.
4. **Anything else asks, in the one *Needs you* list.** A name match whose amount is out of range,
   a bill with two unpaid dates near the row or none, or a name two bills share, is one item there
   with *Mark paid* and *Not this bill*. Home shows only the count. A guess is never made.
5. **When it works, it is quiet.** One line on Home, *"Budget Owl marked 2 bills paid · Review"*,
   lists them with Undo. **Amended (0.8.0 integration, with ADR-0082):** the marks are counted in
   Home's one line beside the bank's own matches, *"Budget Owl matched 3 things from your bank ·
   Review"*, and Review lists both on *Needs you* with Undo; the questions use the same inbox item.
6. **When it runs:** after each bank sync writes rows, and after a row is typed or imported, in a
   transaction of its own per row, after the writer has committed, so it can never fail a sync or
   a save. Each row is decided once (`bill_match_outcomes`, unique per row), under the row's lock.
7. **Nothing set before is lost.** Every charge rule (the check-in's and #98's payee + account
   links) is copied as an *is exactly* statement name for its bill and account, and every new
   charge rule writes one too. Removing the charge rule removes its copy.

## Alternatives considered

| Option | Why not |
|---|---|
| Match on amount | The owner's own case: VOLTA for a $65 payment to ENT |
| A rule action "Pays bill X" in `payee_rules` | Rules are first-match-wins and only label (ADR-0076); a bill needs every match to see when two bills share a name, and an attach is not a label |
| Pick the nearest bill or date when there are two | A guess; the owner asked for a flag |
| A wide window (the month either side) | A weekly or fortnightly bill then always has two unpaid dates and nothing is ever automatic |
| Record a new payment row | The bank's row is the payment; a second one counts it twice |
| Flags as their own card on Home | The owner asked for a simple Home: one inbox, one count |

## Consequences

**Good:** a linked bank settles the steady bills by itself, only when the name and the amount agree,
and every automatic mark is listed once with Undo. The amount-varies bills the owner worried about
are asked about, not guessed.

**Bad / costs:** a too-broad statement name ("contains A") would match many rows; the bill form's
preview shows what it matches before it is saved, and every match still has to fit the amount and
date. A scheduled sync has no person behind it, so it acts as the household's first owner.

**Follow-ups:** the check-in's charge rules can be retired in favour of statement names once no
supported phone reads `/api/charge-rules`.
