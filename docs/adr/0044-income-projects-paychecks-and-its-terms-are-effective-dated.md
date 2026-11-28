# ADR-0044: Income projects paychecks, and its pay terms are effective-dated

- **Status:** Accepted
- **Date:** 2026-11-28
- **Deciders:** Repository owner

## Context

Slice 7 gave an income source one `amount` and said income "does not project occurrences": a
period's income was today's amount times the paydays the schedule put in it. Two things follow,
and a household living on the app met both.

- **A raise rewrites the past.** Every period is recomputed from the current amount, so changing
  it in January changes December. Retiring a source removes it from every period, and a source has
  no start date, so there was no way round it.
- **Pay that varies cannot be entered.** A wage paid hourly for 20–40 hours a week has no single
  amount, and nothing recorded what a paycheck really was.

Bills already solved the second shape of problem: ADR-0032 projects occurrences on read and writes
a row only when somebody records something, keyed on the date.

## Decision

**An income source projects paychecks the way a bill projects occurrences, and its pay terms carry
the date they took effect.**

- A paycheck is one date the schedule implies, within the source's start date and, once retired,
  its end date. It is addressed as `/api/income/{id}/paychecks/{payDate}`. Marking it received
  writes a row with the amount that arrived (and optionally the deposit transaction); undoing it
  deletes the row. The merge of projected dates and recorded rows is the bill's, shared.
- A period's income is the received amounts plus the plan figure of the paychecks not received.
- Terms are `FIXED` (an amount per paycheck) or `HOURLY` (a take-home rate and a weekly hours
  range). The plan counts an hourly paycheck at the low end until it arrives.
- Terms live in their own rows with an `effectiveFrom`. Each paycheck uses the terms in effect on
  its pay date. A change from a date replaces the terms that started on or after it. The first
  terms have no date: they have always applied, which is how every source from before this
  decision keeps its figures.
- Retiring sets an end date; a source retired before end dates existed has none and keeps
  counting in no period, which is what it meant when it was retired.

This extends ADR-0032 to income and replaces slice 7's "income does not project occurrences".

## Alternatives considered

| Option | Why not |
|---|---|
| Keep one amount and add a history of amounts only | Fixes the raise, not the hourly wage or the "what really arrived" question. The paycheck rows are what the owner asked for |
| Generate a paycheck row per payday | The job ADR-0032 rejects, with the same failure on a machine that was switched off |
| Date the whole source (schedule, account, name) | Nobody asked for a dated name, and dating the schedule makes projection a walk through versions. Pay is the figure that changes and the one past months show |
| Count an hourly paycheck at the midpoint or the top | Overstates what there is to spend whenever the hours come in short; the owner chose the low end |
| Store receipts in `bill_occurrences` | A different parent and a different meaning; a shared table would need a nullable foreign key to each and a status a paycheck does not have |

## Consequences

**Good:** past months stop moving when pay changes, and show what arrived once it is recorded. A
variable wage is representable. An older client keeps working: `amount` is still a paycheck (the
low end for hourly pay) and `expectedForPeriod` still the month's figure.

**Bad / costs:** two more tables, and "the terms in effect on a date" is a lookup every reader
makes through `IncomeService`. Changing the schedule still re-projects unrecorded past paychecks,
as it does for bills.

**Follow-ups:** an `IRREGULAR` source projects no paychecks, so it takes no receipts yet.
