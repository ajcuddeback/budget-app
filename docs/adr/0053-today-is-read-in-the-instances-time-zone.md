# ADR-0053: Today is read in the instance's time zone

- **Status:** Accepted
- **Date:** 2026-12-01
- **Deciders:** Repository owner

## Context

The server's clock was UTC, so "today" and "this month" were Greenwich's. In New York after 7 p.m.
on November 30 the server was already on December 1. Net worth listed a December month, and every
read that asks for today (bills overdue, envelopes, reports, the debt plan's month) was a day
ahead. Writes already carry the client's own date (ADR-0043, `HouseholdDay`). Reads had nothing.

## Decision

1. **One time zone per instance**, `BUDGETOWL_TIME_ZONE`, an IANA name such as `America/New_York`.
   The injected `Clock` runs in it, so every `LocalDate.now(clock)` and `YearMonth.now(clock)` is
   the household's date. Unset, it is UTC, which is what every instance had before.
2. **Instants are stored as they are.** Only dates read from the clock change. A stored metal
   price's day is the day it was taken in this zone.
3. **A zone that does not exist stops the app at start-up**, rather than silently using UTC.
4. Writes still accept the client's own date; that check is unchanged.

## Consequences

- A self-hosted instance is one household or a few in one place, so one zone fits. Households in
  different zones on one instance would share one; a per-household zone can come later if needed.
- Existing installs see no change until the variable is set. Set, today moves to that zone at the
  next start.

## Alternatives considered

- **A per-household zone in the database.** It's more general, but needs a migration, a setting
  in the UI, and a zone passed into every service that reads today. Not worth it for one household.
- **The client sends its zone on every read.** It spreads to every endpoint, and two phones in two
  zones would see two different months.
