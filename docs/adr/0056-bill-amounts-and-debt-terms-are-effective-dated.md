# ADR-0056: Bill amounts and debt terms are effective-dated

- **Status:** Accepted
- **Date:** 2026-12-02
- **Deciders:** Repository owner

## Context

ADR-0044 made income terms effective-dated, so a raise no longer rewrites last year. Bills and
debts were left with single current values. Editing a bill's amount re-prices every unpaid
occurrence, past ones included. Editing a debt's minimum, APR, escrow, insurance, fees or own extra
changes every past month's debt figures on Bills & income, and an APR edit changes the interest the
rebuilt histories (ADR-0055) estimate for months long gone. Escrow rises every year, rates change and
loans are refinanced, so for a household that keeps years of data this is a correctness problem,
not an edge case (#61).

## Decision

**A bill's amount terms and a debt's terms live in dated rows, as income terms do. Every figure
reads the row in force at its own date or month.**

- **Bills are dated by day.** `bill_terms` holds `expected_amount`, `amount_varies` and `tolerance`
  with an `effective_from` date. An occurrence uses the row in force on its due date. A paid
  occurrence keeps the expected amount it stored, as before.
- **Debts are dated by month.** `debt_terms` holds `apr`, `minimum_payment`, `payment`,
  `months_left`, `payoff_month`, `original_term_months`, the three per-payment parts and
  `extra_per_month` with an `effective_month`. Interest is charged once per month (ADR-0043) and
  the plan is a monthly ladder, so a day inside a month would be a precision nothing downstream
  can use. Month *m* uses the row in force in *m*. That covers past summaries, the rebuilt
  histories and projections: a change scheduled for next January takes effect in January's
  projection.
- **Each table's first row has no date and has always applied.** Upgrading writes it from today's
  values, so every existing figure is unchanged until somebody changes something.
- **A change from a date or month replaces the rows that start on or after it.** Any later row
  except the first can be removed.
- **An edit that does not say when** applies to a bill from today, and to a debt from the current
  month. An older client therefore keeps every month before this one as it was, which is the point
  of the change.
- **The `bills` and `debts` columns stay**, written as a mirror of the row in force on the day of
  the write, for a release that reads them. This release never reads them back as terms.
- **A refinance is a terms change from a month** (new APR, minimum and term). It has no separate
  kind and no separate table.

## Consequences

- Every reader of a bill's amount or a debt's terms must ask for a date or month. A reader that
  goes on reading the column silently returns today's terms for the past, so architecture tests
  forbid it outside the terms services.
- A terms change from month *m* marks the rebuilt histories dirty from *m*'s first day.
- Schedules, names, accounts and categories are still not dated, as for income (ADR-0032 governs a
  schedule change).

## Alternatives considered

- **Snapshot each month's figures when the month closes.** This needs a job (ADR-0032 rejects
  jobs), and a household that edits a month before the job runs still loses history.
- **Date debts by day.** Rejected: interest and the ladder are monthly (ADR-0043), so a day would
  be a precision with nowhere to go, and a harder question to ask on a form.
