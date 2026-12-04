# ADR-0055: Net worth history is rebuilt from the data and stored only as a cache

- **Status:** Accepted
- **Date:** 2026-12-02
- **Deciders:** Repository owner (issue #69)

## Context

Net worth history (#69) needs a value per day. Balances in Budget Owl are derived: an account from
its opening balance and transactions, a debt from anchors and payments, an asset from its values and
stored metal prices. Households import statements late and backdate transactions, so the data for a
past day keeps changing after the day has passed. The owner chose that the line show the truth as
the data now stands, back as far as every part can be rebuilt, broken down by type.

## Decision

We compute each day's net worth **as of that day from the stored data**, by the same rules as
`/api/net-worth`, and store the result in `net_worth_points` only as a cache. Writes that can move a
past balance publish an event that marks the household dirty from the earliest affected day. A
background job rebuilds dirty ranges every few minutes, and rebuilds everything nightly as a safety
net. Today's point is always computed live. History starts on the latest first known day among the
items held today, and the response names the item that sets it.

## Alternatives considered

| Option | Why not |
|---|---|
| A frozen daily snapshot (record what the app showed) | A late import leaves the line wrong forever; the owner chose recompute. A missed day (server off) would also be a permanent gap. |
| Compute every point on each request, no table | Rebuilding a year of days per page load, for each member and the phone, costs far more than a cache; #73 needs the same per-month values. |
| Recompute only a rolling window (say 90 days) | A statement imported for last year would never be corrected. |
| Fill unknown parts with zero before an item's first value | A total missing a mortgage is a guess that looks like a fact. |

## Consequences

**Good:** the line is always the truth of the data; nothing is lost while the server is off; the
backfill is just the job's first run, with no arithmetic in SQL; #73 reuses the dirty mark and job.

**Bad / costs:** every write path that can move a past balance must publish the event. A path that
forgets is corrected only by the nightly rebuild, so a missing event shows as a line that is up to a
day stale. The as-of computation must stay identical to `NetWorthService`, which a property test
pins.

**Follow-ups:** #73 monthly debt actuals on the same job; a stacked breakdown chart if wanted.
