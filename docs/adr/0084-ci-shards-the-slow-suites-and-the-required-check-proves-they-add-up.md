# ADR-0084: CI shards the slow suites, and the required check proves the shards add up

- **Status:** Accepted
- **Date:** 2026-12-26
- **Deciders:** Repository owner
- **Amends:** ADR-0009 (one PostgreSQL container per JVM, not per run)

## Context

A pull request waited over an hour for CI. On the 0.8.0 release the Backend job took 65 minutes,
61 of them the integration tests: about 3,800 tests in 257 classes, one class at a time, in one
JVM against one PostgreSQL container. Mobile took 36 minutes, 29 of them `flutter test`, and UI
validation 25, 23 of them the live Playwright run. The owner's brief (#171): the tests are what
catch regressions and none may go, but the wait slows everything down.

The tests can run apart. The integration tests empty the tables before each test (`ApiTestBase`,
`PersistenceTestBase`) and reach the database only through the container `PostgresTestBase`
starts once per JVM. Flutter
runs each test file in its own process. Playwright already runs its tests in parallel workers.

Two GitHub facts shape the design. Branch protection requires checks **by job name**, so a split
suite still has to report under `Backend`, `UI validation`. And a required check whose job is
**skipped** counts as passing, which is how a check that never ran would turn green.

## Decision

The three slow suites run in shards on separate runners, and the job that keeps the required name
is an aggregate that proves the shards add up to the whole suite.

- **Each stack is a checks job, N shard jobs and an aggregate.** The checks job runs everything
  but the slow suite once (format, compile, unit and architecture tests, static analysis; for
  mobile, analyze and the APK). Each shard runs its share of the slow suite on its own runner: a
  backend shard is its own JVM with its own Testcontainers PostgreSQL. N is the length of the
  job's `matrix.shard` list: 6 for the backend and 4 for UI and mobile, from the first sharded run's
  timings (backend shards then took 10 to 19 minutes on the old weights).
- **The aggregate checks evidence, not intentions.** It reads what each shard reports it ran
  (failsafe's reports, Flutter's JSON reporter, Playwright's JSON report) and fails on a test no
  shard ran, one two shards ran, a failure, a unit that skipped every test (unless a committed,
  reviewed list names it), or a shard with no coverage data. For the backend it also compares the
  source-tree list with the concrete `*IT` classes javac compiled, read from their access flags, so
  a wrong guess in either fails rather than drops a class. Then it applies the
  coverage floor to the merged data: JaCoCo over the unit tests and every shard, lcov over every
  Flutter shard. The thresholds are unchanged.
- **The aggregate cannot pass by being skipped.** It runs `if: always()` and fails unless every
  job it needs finished as `success`. `tools/workflow-check.sh` refuses an aggregate without
  either or without an unconditional completeness check, a sharded job no aggregate needs, a
  required name that disappears, a secret in any job but the two that use one, and a pub or npm
  cache restored from `restore-keys`.
- **Assignment is deterministic and needs no list.** Every unit found in the source tree is
  weighted by its committed time in CI, or the median if it is new, and dealt heaviest first to
  the lightest shard. The timings only balance the shards; they never decide whether a test runs.
- **CI and a laptop run the same commands.** The shard steps are parts of a `tools/verify.sh`
  stage (`--part checks`, `--part tests --shard I/N`, `--merge`). Run without them a stage runs
  whole, so the local gate is unchanged.

This amends ADR-0009's "one shared container per test run": it is one container per JVM, which
was always what the singleton meant. CI runs one JVM per shard; `-Dit.forks=N` runs N locally.

## Alternatives considered

| Option | Why not |
|---|---|
| Run fewer integration tests per PR, the rest nightly | Drops coverage from the check that gates the merge. The owner ruled it out |
| Several failsafe forks on one CI runner | Four cores shared by four JVMs and four PostgreSQLs: a fraction of the gain, and timing-sensitive tests (rate limits, concurrency) made flakier. Kept as a local option |
| Committed per-shard class lists | A new class would have to be added by hand, and one that was not would silently not run, the failure this design exists to prevent |
| Hash the class name into a shard | Deterministic, but blind to weight: `AuthorizationIT` was 8 of the 61 minutes, and a hash puts heavy classes together |
| Flutter's `--total-shards` | Splits the tests inside each file, so every shard still compiles and loads all 167 files, about a minute a shard of repeated work. Splitting by file costs a timings file to balance, and gives the guard one fact per file to check |
| One required check per shard | The ruleset would have to change whenever the count does, and a forgotten name blocks every PR |

## Consequences

**Good:** the first sharded run took 20 minutes against 65 on 0.8.0; rebalanced on its own timings,
the slowest job should be about 11. Every test still runs on every PR, and a sharding mistake fails the required check
rather than losing tests. The completeness check is new protection: before, nothing proved that
every IT class had run at all.

**Bad / costs:** more runner minutes, roughly 25 a run, for set-up repeated on each runner (Spring
contexts start once per shard, the toolchains install once per job). The aggregate depends on
artifacts passed between jobs. Reports are spread over one artifact per shard.

**The authorization tests became four classes over one list.** `AuthorizationIT` was 8.5 of the
backend's minutes and set the finish time alone. Its sweeps moved into `AuthorizationBrowserSweepIT`,
`AuthorizationBearerSweepIT` and `AuthorizationRoleSweepIT`, the lists into `AuthorizationEndpoints`,
and `AuthorizationIT` kept the checks that the lists are complete. The same 757 cases run, and the
completeness check still fails on an endpoint dropped from the one list.

**Follow-ups:** refresh `tools/ci/timings/` when the shards drift apart. Raise the backend shard
count to 6 if 20 minutes is still too long. Make `Mobile` a required check; it is already built
like one.
