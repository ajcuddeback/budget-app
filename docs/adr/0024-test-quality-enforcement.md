# ADR-0024: Measure test quality, not just test coverage

- **Status:** Accepted
- **Date:** 2026-09-07
- **Deciders:** Repository owner

## Context

ADR-adjacent guidance in `../guides/testing-style.md` now gates coverage in CI, and coverage is a
useful floor: it catches "nobody wrote tests". The owner's position — correct, and the reason for
this ADR — is that the number must be met **and** must not become a substitute for tests that
logically catch edge cases.

The problem with stopping at coverage is that it answers the wrong question.

> Coverage answers **"was this line executed?"**
> It cannot answer **"would any test notice if this line were wrong?"**

A test that calls a method and asserts nothing produces identical coverage to one that asserts
everything. So a coverage gate can be satisfied — entirely honestly, by someone trying to do the
right thing under time pressure — by tests that would not fail if the code broke. In an
application about people's money, that is the failure mode worth spending effort on.

Meanwhile, several rules this project cares about most are enforced only by prose: "every
repository method for financial data takes a household id", "controllers never call repositories",
"no `double` for money". A reviewer catches those on a good day.

## Decision

Four layers, each answering a question the one below it cannot.

| Layer | Question it answers | Tool | Where it runs |
|---|---|---|---|
| **Coverage** | Was this code executed by any test? | JaCoCo · Vitest · `flutter test --coverage` | Every gate run |
| **Mutation testing** | Would a test *fail* if this code were wrong? | PIT (Java) · Stryker (TS) | Changed code on PRs; full run scheduled |
| **Architecture tests** | Can the dangerous shape even be written? | ArchUnit (Java) | Every gate run — fast |
| **Property-based tests** | Does this hold for inputs nobody thought to enumerate? | JUnit 5: written-out edge cases plus a seeded random sample | Every gate run, for money and date logic |

### Mutation testing is the answer to the coverage critique

PIT changes the code — flips a conditional, replaces a return value, removes a call — and re-runs
the tests. If no test fails, the mutant "survived": that line is covered but unguarded. Mutation
score is therefore **not gameable by assertion-free tests**, which is precisely the property
coverage lacks.

It is slow, and pretending otherwise would guarantee it gets disabled. So:

- **On PRs: changed classes only**, with a mutation-score threshold. Fast enough to keep.
- **Full run on a schedule**, not blocking, reported as a trend.
- Thresholds start achievable and ratchet up. A threshold nobody can hit gets deleted, and then
  there is no signal at all.

### Architecture tests make the rules unwritable rather than reviewable

ArchUnit turns the prose in `../guides/` into failing builds. At minimum:

- No class in `web` may call a class in `persistence` — the layering rule in ADR-0002.
- Every repository method returning a financial entity **must** take a `householdId` parameter
  (ADR-0008/0017). This is the single highest-value structural rule in the codebase.
- No `double` or `float` in any type touching money (ADR-0006).
- Entities never appear in controller signatures — the mass-assignment rule.
- `@Transactional` appears in `service`, never in `web` or `persistence`.

These run in milliseconds and fail with a message naming the violating class.

### Property-based tests for the things examples miss

Money and dates are where example-based tests give false confidence, because the interesting
inputs are the ones nobody thought of. Each invariant is asserted over its edge cases written out
and over a sample drawn from a fixed seed, so the run is deterministic and a failure reproduces
(`../guides/testing-style.md`):

- A three-way split of any amount reconciles **exactly** to the original.
- Converting and rounding never creates or destroys value.
- Mixed-currency arithmetic always throws, for any pair.
- A budget period's boundaries behave across month lengths, leap years and DST transitions.

### And the part no tool covers

The mandatory test list in `../guides/testing-style.md` — unauthenticated `401`, another
household's resource `404`, `VIEWER` gets `403`, both transports identical — is still a
checklist a human or an agent works through. Tooling narrows the gap; it does not close it. The
`test-author` and `security-auditor` agents exist for the part that requires judgement.

## Alternatives considered

| Option | Why not |
|---|---|
| Coverage alone | The status quo this ADR exists to fix. Satisfiable by tests that assert nothing |
| Raise the coverage threshold instead | Makes the wrong metric stricter. Pushes people toward tests written to move a number, which is worse than fewer honest tests |
| Mutation testing on everything, every PR | Correct in principle, unusably slow in practice, and a slow gate is a disabled gate |
| Review discipline only | Depends on the reviewer's attention on the day. This project has one maintainer and a lot of AI-generated code |
| Nothing beyond the mandatory checklist | The checklist is good and would still be entirely unenforced |

## Consequences

**Good:** test quality gets a number that cannot be faked by writing empty tests. The structural
rules that protect against cross-household leakage and float-money become build failures rather
than review comments. Money edge cases get explored rather than enumerated.

**Bad / costs:** four tools instead of one, each with configuration to maintain. Mutation testing
adds real CI time even when scoped to changed classes, and surviving mutants take genuine thought
to interpret — some are equivalent mutants that cannot be killed, which is a known and irritating
false-positive class. ArchUnit rules need updating when the architecture legitimately changes, and
a stale rule blocking correct code is how these get deleted wholesale. Property tests fail with
generated inputs that take effort to read.

The honest summary: this buys a real answer to "are these tests any good", at the cost of more
machinery than a project this size would normally carry. It is justified here because the
codebase is largely AI-generated and the subject is other people's money — the two conditions
that make assertion-free tests both likely and expensive.

**Follow-ups:** wire PIT and ArchUnit with the backend skeleton (slice 1) so the rules
exist before there is code to violate them. Stryker with the frontend. Start thresholds low and
ratchet.

## Amendment — 2026-09-26: the scoped mutation run no longer exists

PIT 1.20 removed the `scmMutationCoverage` goal, so "scoped to changed classes on PRs, full on a
schedule" is no longer available from the plugin. CI runs the full analysis on every trigger
instead.

That is currently free — 40 mutations, a few seconds — and a scoped run that does not exist is
worse than a full one that does. The reasoning in this ADR still holds, though: when the full run
starts costing minutes, it will need scoping again, either by computing changed classes in the
workflow and passing `-DtargetClasses`, or by a plugin that provides it. The first person to find
this job slow should treat that as the signal, not as an annoyance.

First recorded score: **70% mutation, 80% test strength**, threshold 60%.

## Amendment — 2026-10-04: PIT mutates only what PIT's tests can reach

Slice 2 took the mutation score from 70% to **43%**, below the 60% threshold, and the first CI run
of the full backend failed on it. The tests had not got worse. The cause was arithmetic:

- Surefire excludes `**/*IT.java`; failsafe owns the integration tests.
- PIT derives its test set from surefire's configuration, so it never runs them.
- 174 of the backend's 293 test methods are `*IT` — every test that exercises a controller, a
  service or the security chain against real HTTP and a real database.

PIT was therefore mutating the service and web layers while being told not to run the tests that
cover them. **216 of its 229 "no coverage" mutations were in exactly those two layers.** The score
was not measuring test quality; it was measuring a classpath exclusion.

JaCoCo, which *does* see the failsafe run, reports 90–100% line coverage for the same packages,
under the stricter 85%/75% per-package rule this ADR's sibling guidance already applies to
`*.service`, `*.domain` and `common`.

**Decision:** PIT's `excludedClasses` now covers `com.budgetowl.*.service.*` and
`com.budgetowl.*.web.*`. PIT guards the pure logic — domain, money, tokens, error mapping —
where unit tests are the proof. JaCoCo's per-package rule guards the layers that need a database
to exercise, where integration tests are the proof.

Running the ITs under PIT was considered and rejected: PIT re-runs the covering tests once per
mutation, and these boot a Spring context and a Testcontainers database. Correct in principle,
and the kind of gate that gets deleted within a month.

The honest cost: **a unit test added for service-layer logic is no longer mutation-checked.** That
is the thing to watch. `testStrengthThreshold` is now set to 75 alongside the 60% score threshold
specifically so that widening these exclusions again cannot silently buy back score — strength is
computed over covered mutations only, so excluding more code does not improve it.

Score after the change: **76% mutation, 81% test strength**, over 207 mutations whose classes are
92% line-covered (was 43%).

## Amendment — 2026-11-16: Stryker does not fit this frontend, and that is a finding

This ADR promised Stryker alongside PIT, and three slices later it is still unwired. That was
recorded as an unfinished follow-up. It is not: it is blocked on something structural, and leaving
it as "to do" invites the next person to spend a day rediscovering why.

**Angular 22 runs unit tests through its own builder, not through a vitest config file.**
`@angular/build`'s unit-test builder calls `startVitest` programmatically, assembling the config in
memory from Angular's plugins (`createVitestPlugins`, `createVitestConfigPlugin`) plus the
project's setup files. `npm test` is `ng test`. There is no `vitest.config.ts` anywhere in
`frontend/`, and running `npx vitest` directly fails with `describe is not defined`, because the
globals and the Angular transform come from that in-memory config.

Stryker's vitest runner needs a vitest it can configure and drive. The only way to give it one here
is to hand-write a second vitest config that replicates what the Angular builder does — the
TestBed setup, the compiler plugins, the setup files, the zoneless configuration.

**That second config is the problem, not the work of writing it.** It would be a parallel
definition of how this project's tests run, and the two would drift: a change to Angular's builder,
a new setup file, or an Angular upgrade moves one and not the other. Mutation testing exists to
tell us whether the real tests would catch a real defect. A mutation score produced by running the
tests a *different* way answers a question nobody asked, and does it with enough authority to be
believed.

**Decision: no Stryker until Angular's builder can be driven by it, or Stryker supports the
builder.** The frontend keeps its coverage threshold and its behavioural specs, and
`tools/verify.sh mutation` skips the frontend with this reason rather than a bare "not wired yet".

The backend keeps PIT, which has no equivalent problem — Maven runs the real tests and PIT mutates
the real classes.

**What to watch for:** either `@angular/build` gaining a way to emit or export its vitest config,
or `@stryker-mutator/vitest-runner` gaining an Angular-builder mode. Either one makes this a small
piece of work; neither exists today. Revisit then, not before.

## Amendment — 2026-12-29: mutation testing runs nightly and on main, not on pull requests

Owner decision on issue #195. The `Mutation testing` job runs on the nightly schedule, on a push to
`main` and on a dispatch, and is skipped on a pull request. It had not failed once in 20 CI runs and
finished about 5 minutes before the slowest shard, so on a pull request it cost about 10
runner-minutes and caught nothing. It is no longer a required check; a skipped job counts as passing,
so it stays harmless in the ruleset until the owner takes it out.

The cost: a change that lowers the score below the threshold merges, and the nightly run on `main`
goes red the next morning instead. The fix is then a follow-up pull request, which is acceptable for
a measure of test strength, not of correctness. The CI schedule moved from weekly to nightly for it,
so the whole gate now also runs on `main` every night.
