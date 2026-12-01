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

1. **One time zone per instance, set by the administrator in the admin console.** It is an IANA
   region name such as `America/New_York`, stored in `instance_settings.time_zone`. One household
   per instance (ADR-0026), so the instance's zone is the household's. It is not an environment
   variable: the people who run Budget Owl change it in the app, like every other setting.
2. **The injected `Clock` runs in it.** Every `LocalDate.now(clock)` and `YearMonth.now(clock)` is
   the household's date. The zone is held in memory, loaded at start-up and replaced when a save
   commits, so a change needs no restart and a read never queries the database.
3. **Not chosen yet means UTC.** The column is `NULL` until someone chooses, and reads as UTC,
   which is what every instance had before. The first time the administrator opens the console on
   the web while it is `NULL`, the browser's zone is saved once. A zone that was chosen, UTC
   included, is never overwritten that way, and the picker always lets the administrator change it.
4. **The server decides what is a zone.** Only names the tz database lists, spelled exactly:
   offsets such as `+05:00`, `UTC+5` and `Z`, blank values and unknown names are refused with
   `400`. Only the administrator may change it.
5. **Instants are stored as they are.** Only dates read from the clock change. A stored metal
   price's day is the day it was taken in this zone.
6. Writes still accept the client's own date; that check is unchanged.

## Consequences

- Households in different zones on one instance would share one zone; a per-household zone can
  come later if ADR-0026 is ever relaxed.
- An existing install sees no change until the administrator opens the console (or picks a zone):
  then "today" moves to that zone for everyone at once.
- The phone app does not set the zone; its admin screen shows no picker. It keeps working against
  a server that has one.

## Amended 0.5.3

The phone does set the zone, as the web does (web and phone never drift). The server lists the
names it accepts at `GET /api/admin/time-zones` (administrator only), so both clients pick from
one list: UTC and `Area/City` names, without `Etc/`, `SystemV/` and country-prefixed aliases such
as `US/Eastern`, and `timeZone` accepts exactly that list. A name saved earlier is still read
back as it is. The web picker is a dropdown grouped by region rather than a free-text box. The
phone asks the platform for its IANA name through our own `app.budgetowl/time` channel (no
permission, nothing sent anywhere), and, like the web, only when no zone has ever been chosen. The
`flutter_timezone` package was tried and dropped: its build script put about 160 old Gradle
components (AGP 7.3, Kotlin 1.7) on the build that holds the signing key, for one line of native
code.

## Alternatives considered

- **An environment variable.** Simple, but a self-hoster would edit a compose file and restart to
  fix a setting the app should own, and a wrong value stopped the app from starting.
- **A per-household zone.** More general, but needs a zone passed into every service that reads
  today, for a case ADR-0026 rules out.
- **The client sends its zone on every read.** It spreads to every endpoint, and two phones in two
  zones would see two different months.
