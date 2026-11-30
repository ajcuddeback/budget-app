# ADR-0051: A repeating envelope is a series that copies itself into each month

- **Status:** Accepted
- **Date:** 2026-11-30
- **Deciders:** Repository owner (#51), agent

## Context

An envelope has one `period` and nothing carries it forward (ADR-0031). The owner set up
*Groceries, $2,000* for one month, and the next month Bills & Income said *$0 set aside in
envelopes*. Setting a dozen envelopes up again every month is the irritation `envelopes.md` already
listed as a gap. Issue #51 asks for an envelope that **repeats every month**, with:

- each month its own envelope — same name, category and amount — with its own entries and remaining;
- an amount change that applies to **this month only** or **this month and later**;
- **Stop repeating** from a chosen month, never changing a past month;
- the repeat present in a month as soon as that month is looked at or planned, future months too,
  so What's left and Home are right ahead of time;
- never two copies in one month, however requests race.

The instance is live. An envelope's meaning, its entries and every month's What's left must stay
what they are for existing data, and an older phone must keep working.

## Decision

1. **A repeating envelope is an `envelope_series` row plus one ordinary `envelopes` row per month**
   (`envelopes.series_id`). The series holds what later months copy: name, category, amount, its
   first month, its optional last month, and `filled_through`, the latest month it has been
   copied into. A month's copy is a normal envelope: it has its own id, entries, remaining,
   archive and delete, and every existing endpoint and client works on it unchanged.
2. **Copies are written on read, idempotently.** Listing a month's envelopes, and reading a month's
   summary, first copies every series into every month after its `filled_through` up to that month
   (`INSERT … SELECT … ON CONFLICT DO NOTHING`), then advances `filled_through`. `UNIQUE (series_id,
   period)` makes a duplicate impossible: two requests racing both insert, one wins per row, the other
   does nothing. A month where the household already has an envelope of the same name gets no copy
   (the name index), so a repeat never doubles a single-month envelope.
3. **A summary read inside a read-only transaction projects instead of writing.** The weekly
   check-in reads What's left within its own read-only transaction. There, the envelopes term adds
   each series that would be copied into the month by exactly the rule in 2 (same bounds, same name
   test). A month that has been filled reads only its rows; a month that has not reads its rows plus
   the projection. Both give the same figure, and `EnvelopeRepeatIT` asserts it.
4. **A series fills forward only.** A new series starts filled through `max(its first month,
   last month)`, so it never writes into a month before the current one other than the one it was
   made in. A deleted copy stays deleted: its month is at or before `filled_through`, so nothing
   refills it. Copies are written only up to **24 months ahead** of the server's month, the goal
   plan's bound, so a read of year 9999 writes nothing.
5. **This month and later** changes the copy, every later copy and the series. Earlier copies keep
   their figures, because every month up to `filled_through` already has its own row. **This month
   only** is the old `PATCH`, and is the default, so an older client's edit means what it meant.
6. **Stop repeating from M** (M at or after the current month) sets the series' last month to M−1,
   deletes its copies from M on that have nothing logged, and keeps any with entries as single
   envelopes. Months before M are untouched.
7. **Existing envelopes are single-month.** The migration creates no series and links nothing;
   nothing is guessed. `repeats` is optional on create and defaults to false. A month that has
   last month's single envelopes and no envelope of the same name is offered **Repeat this every
   month?**, which makes that envelope the first month of a new series.
8. **Writing a copy during a `VIEWER`'s read is not a `VIEWER` write.** It brings the household's own
   plan, set by an `OWNER` or `MEMBER`, into a month; the viewer chose nothing. Creating, changing,
   repeating and stopping a series are writes and are refused to a `VIEWER` (`403`), checked before
   any lookup. At most 100 series repeat at once per household (`409 envelope-limit-reached`): a
   series counts while it still copies into the current month or a later one, a stopped one
   included until its last month passes, and the count is taken under a lock on the household row
   on create and on repeat, so concurrent requests cannot pass it. The rows one read can write are
   then bounded by 100 × 24 plus the months since each series last filled.

## Alternatives considered

| Option | Why not |
|---|---|
| Project the repeat on every read and write nothing until somebody logs spend (ADR-0032's bill model) | A projected envelope has no id, so logging, archiving or opening its log would first have to create it, and an older phone, which only knows envelopes with ids, could not log into one at all |
| A `repeats` flag on the envelope and copy last month's row forward | Nothing would hold "this month and later" or a last month; a copy deleted on purpose would come back; and an amount change could not reach a month nobody has looked at yet |
| A job that copies series at the turn of the month | No scheduler (bills, goals and the debt plan refuse one too): an instance switched off over the 1st would be wrong when it came back, and future months would not be right ahead of time |
| Copy every month from the series' start on every read | Re-checks years of months on every page view, and refills a month whose copy was deleted on purpose |
| Write copies into past months back to the series' first month | Changes What's left for months already lived through; past months are never changed |

## Consequences

**Good:** a month's envelope is still just an envelope, so remaining, entries, Paid with, archive,
every endpoint and both clients work on copies unchanged. Duplicates are impossible by construction.
What's left is right for future months before anyone opens them. Existing data means what it meant.

**Bad / costs:** a `GET` can write. Listing and the period summary are read-write transactions now,
and a `VIEWER`'s read can insert rows. The figure has a second reading (the projection in 3) that
must keep matching the first; one test holds them together. Renaming a series can collide with an
envelope of that name in a later month (`409 envelope-name-taken`).

**Follow-ups:** rollover (ADR-0031) is still not built; a series is the natural place to carry an
unspent amount if it ever is. Nothing records who stopped or changed a series.
