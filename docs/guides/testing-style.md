# Testing Style Guide

A feature without tests is not done. This guide says what "enough" means so nobody has to guess.

## The pyramid

| Level | What | Speed | Where |
|---|---|---|---|
| Unit | Domain logic, `Money`, validators, mappers. No Spring context | ms | `*Test.java` |
| Slice | `@WebMvcTest` (controller + security), `@DataJpaTest` (repository + real Postgres) | fast | `*Test.java` |
| Integration | `@SpringBootTest` end to end against Testcontainers Postgres | seconds | `*IT.java` |
| E2E | Playwright, the critical user journeys only | slow | `frontend/e2e` |

Most tests should be unit tests. Integration tests cover wiring, migrations, and security —
not every branch.

## The tests that are mandatory

For **every endpoint**, without exception:

1. **Unauthenticated request → `401`.**
2. **A resource that is not the caller's → `404`.** Not `403` — `403` confirms the row exists.
   An instance holds one household (ADR-0026), so this is now mostly about ids that belong to
   nothing: a random UUID, a deleted row, an id from another entity's table. Keep writing the
   household-scoped query anyway; the shape is what makes the dangerous call unwritable.
3. **Invalid input → `400`** with a problem response naming the field.
4. The happy path.

For **every endpoint**, under **both credential transports** (ADR-0018):

5. **Session cookie and bearer token behave identically.** An endpoint that authorizes correctly
   for the web and not for mobile is a real and easy bug. Neither path may skip a check the
   other applies.

For **every state-changing endpoint**, additionally:

6. **Missing or invalid CSRF token → `403`** (session transport; CSRF does not apply to bearer).
7. **A `VIEWER` gets `403`, and on anything administrative a `MEMBER` does too.** Since ADR-0026
   removed multi-household deployments, **this is the single highest-value authorization test in
   the codebase** — it replaces the cross-household test, which no longer has a second household
   to prove anything against. Do not read that removal as one less thing to check: the same total
   risk now rests on fewer controls, so role enforcement and authentication carry what household
   scoping used to share. Only an `OWNER` may invite, remove members, delete the household, or
   reach the admin console.

For **anything handling money**:

8. Scale and rounding: does a three-way split of `10.00` reconcile to exactly `10.00`?
9. Currency mismatch throws.
10. Negative, zero, and absurdly large amounts behave as specified.

## Naming

Method names are sentences describing behavior:

```java
@Test
void returns403WhenViewerAttemptsToCreateTransaction() { }

@Test
void rejectsTransferWhenCurrenciesDiffer() { }
```

Not `testGetAccount1`. The name is the failure message a future reader sees at 2 a.m.

## Structure

Given / When / Then, with blank lines separating the three. Comment the sections only when the
test is long enough that it helps.

```java
// given
var account = accounts.save(anAccount().ownedBy(alice).build());

// when
var response = mvc.perform(get("/api/accounts/{id}", account.id()).with(user(bob)));

// then
response.andExpect(status().isNotFound());
```

## Rules

- **One behavior per test.** A test with three unrelated assertions fails ambiguously.
- **Assert on behavior, not implementation.** `verify(repo).save(any())` tests that you wrote
  the code you wrote. Assert on the resulting state or response instead.
- **No shared mutable state between tests.** Each test builds what it needs. Order-dependent
  suites are worse than no suite.
- **Never mock what you own and can use for real.** Mock the clock, external HTTP, and email.
  Don't mock your own repositories in an integration test.
- **Test data builders**, not sprawling `@BeforeEach` setup. `anAccount().withBalance("10.00").build()`
  makes the relevant detail visible and the irrelevant ones invisible.
- **Fixed clock.** Inject `Clock`; never call `LocalDate.now()` in production code. Time-dependent
  tests that pass in August and fail in January are a real and stupid failure mode.
- **A flaky test is a broken test.** Fix it or delete it. Never retry it into green, never
  `@Disabled` it and move on — a disabled test is a lie that CI is green.

## Frontend

- Vitest + Angular Testing Library. Query by role, label, and text — what a user perceives —
  never by CSS class or test-id-as-a-crutch. Vitest is Angular's own default runner; the
  `angular-developer` skill's testing guidance assumes it (ADR-0014).
- Test components through their public surface: inputs in, rendered output and outputs out.
- Mock HTTP at `HttpTestingController`, not by stubbing the service under test.
- Playwright E2E covers: sign up, log in, add a transaction, see the balance update, log out.
  Keep it to journeys — E2E is where suites go to become flaky.

## Fixtures are read as examples

Test fixtures and harness specs get copied. An agent writing a new spec starts from an existing
one, so a fixture that models a bad pattern propagates it into real code.

Concretely: a harness fixture once built a table with `innerHTML` and string concatenation from
a fetched response. Harmless in itself — the data was our own fixture — but CodeQL flagged it as
high-severity XSS, and `docs/guides/angular-style.md` bans exactly that pattern in application
code. A fixture in this repo should not demonstrate what the style guide forbids.

Write fixtures to the same standard as production code, even when the fixture cannot be
attacked. The cost is a few extra lines; the alternative is teaching the pattern.

## Coverage — a floor, not a target

Coverage is gated in CI and a drop **fails the PR**. That is not a contradiction of "we don't
northbank a number", but it does need stating precisely, because the two ideas get confused.

**What the gate is for:** catching the case where tests were not written at all. It is a smoke
alarm, not a quality measure. Code can be 100% covered by tests that assert nothing.

**Where it applies:**

| Scope | Line | Branch |
|---|---|---|
| `service/`, `domain/` — rules, money, authorization | 85% | 75% |
| Everything else (backend, aggregate) | 70% | 60% |
| Frontend `features/`, `core/` | 80% | 70% |

**Excluded**, because covering them measures nothing: DTOs and records with no behaviour,
generated code (MapStruct, `freezed`, `json_serializable`), configuration classes, and framework
entry points.

**The threshold is met, not chased.** Those two are different and both matter: the number is a
hard gate that fails the PR, *and* meeting it proves almost nothing on its own. Do not treat
hitting it as evidence the feature is tested.

**What the gate never substitutes for:** the mandatory tests above. An endpoint with 95% coverage
and no cross-household test is a data leak with good statistics. If you are ever choosing between
raising coverage and writing one of the mandatory tests, write the mandatory test.

**Never** add a test purely to move the number. A test that exists to satisfy a threshold is
noise that will be maintained forever, and it makes the metric lie about the thing it exists to
detect.

## What actually measures whether the tests are any good

Coverage answers *"was this line executed?"*. It cannot answer *"would a test fail if this line
were wrong?"* — and an assertion-free test scores identically to a thorough one. Three further
layers close that gap (ADR-0024):

### If you have not met these tools before

**ArchUnit** is a Java library for writing unit tests *about your architecture*. It reads your
compiled classes, so a rule is an ordinary JUnit test that runs in milliseconds:

```java
@Test
void webNeverCallsPersistence() {
    noClasses().that().resideInAPackage("..web..")
        .should().dependOnClassesThat().resideInAPackage("..persistence..")
        .check(new ClassFileImporter().importPackages("com.budgetowl"));
}
```

Add a repository field to a controller and that fails, naming the class. Package rules are
near one-liners; the "every financial repository method takes a `householdId`" rule needs a
custom predicate over method signatures — real work, written once.

**PIT** does *mutation testing* for the JVM. It runs your tests, then makes small deliberate
changes to the bytecode — `>` becomes `>=`, `return x` becomes `return null`, a call is deleted —
and re-runs the covering tests. A test fails: the mutant is **killed**, your tests noticed. All
tests pass: the mutant **survived**, and that code could be wrong with nothing to tell you.

This example is the whole argument:

```java
Money fee(Money amount) {
    return amount.multiply(new BigDecimal("0.02"));
}

@Test void calculatesFee() {
    calculator.fee(Money.of("100.00", USD));   // 100% line coverage. Asserts nothing.
}
```

Coverage says 100%. Mutation score says 0% — PIT changes `0.02`, the test still passes. That gap
is why coverage alone is not enough.

**Stryker** is the same idea for TypeScript: mutates the source, re-runs Vitest, reports killed
and survived.

**What they cost.** Both are slow — every mutant re-runs the tests covering it. And *equivalent
mutants* (a change that produces semantically identical code) can never be killed, so 100% is not
achievable and chasing the last few percent is wasted effort. Treat surviving mutants as questions
worth looking at, not a list to zero out.

**Neither replaces thinking.** They tell you where the tests are weak. They cannot tell you that
you forgot "two owners removing each other simultaneously" — that is the feature doc's edge-cases
section and your own head.

### The layers

**Mutation testing — the real answer.** PIT (backend) and Stryker (frontend) change the code
deliberately and re-run the tests, as above. Mutation score cannot be faked by writing tests that
assert nothing, which is exactly what coverage cannot detect.

It runs **nightly on `main` and on every push to `main`**, never on a pull request (ADR-0024,
amended for issue #195): it had not failed once in 20 runs, so it bought a pull request nothing.
Run it yourself with `tools/verify.sh mutation` when a change is mostly about test strength.
Thresholds start achievable and ratchet up — a threshold nobody can hit gets deleted, and then
there is no signal at all.

**Architecture tests — making the dangerous shape unwritable.** ArchUnit turns rules in this
guide into failing builds rather than review comments:

- a repository method returning a financial entity **must** take a `householdId`
- `web` never calls `persistence`
- no `double`/`float` in any type touching money
- entities never appear in controller signatures
- `@Transactional` only in `service`

These run in milliseconds. When one blocks legitimate code, fix the rule deliberately — do not
delete it, because that is how the whole layer quietly goes away.

**Invariant tests — for edge cases nobody enumerated.** Write the edge cases out in a
`@ParameterizedTest` (zero, one minor unit, `.005`, the `NUMERIC(19,4)` limits, negatives, month
ends, leap days), then assert the same invariant over a loop of cases drawn from
`new Random(<fixed seed>)` (`com.budgetowl.domain.Samples` draws decimals), naming the seed and the
failing input in the assertion message so any failure reproduces. jqwik was removed 2026-11-29:
its maintainer shipped a prompt injection aimed at AI agents; use seeded JUnit tests. Use them
wherever the interesting cases are unbounded:

- a split of *any* amount reconciles exactly to the original
- rounding never creates or destroys value
- mixed-currency arithmetic throws for *any* pair
- period boundaries hold across month lengths, leap years and DST

**And the part no tool covers.** The mandatory list above is still a checklist worked through by
a person or an agent. Tooling narrows the gap; judgement closes it. Whoever writes the code
writes its tests (the `spring-api`, `angular-ui` and `flutter-ui` agents each carry this list), and
`security-auditor` reviews what touches money, auth or data boundaries — use it.

Enforced by `jacoco:check` (backend), Vitest coverage thresholds (frontend), and
`flutter test --coverage` (mobile), all run inside `tools/verify.sh`.

## What runs in CI, and what cannot be skipped

`tools/verify.sh` is the gate locally *and* in CI, but it behaves differently in the two places,
deliberately:

- **Locally**, tooling that is unavailable (no Docker, no Flutter) prints a warning marked `!`
  and the run still passes, so you can get partial signal while working.
- **In CI** (`CI=true`), the same condition is a **failure**. Integration tests and coverage
  cannot silently not-run.

The distinction that matters: a stack that *does not exist yet* is a benign skip in both places;
tooling that *should have been there* is a failure in CI. "A skip is not a pass" was printed
advice for weeks before it was enforced — the enforcement is the point.

CI additionally asserts Docker is present before running the integration tests, so a runner
without it fails with a message naming the reason rather than quietly skipping the tests that
matter most.

## How CI splits the slow suites

Three suites are too slow for one runner: the backend integration tests (about an hour in one
JVM), the Flutter tests (half an hour) and the live UI run (25 minutes). CI runs each as a job of
checks, four or six shards on as many runners, and one aggregate job that keeps the name branch
protection requires (ADR-0084):

| Required check | Checks job (once) | Shards | The aggregate proves |
|---|---|---|---|
| `Backend` | `Backend checks`: format, compile, unit + architecture tests, SpotBugs, PMD | `Backend ITs (i/6)`, each with its own Testcontainers PostgreSQL | every IT class ran exactly once; the JaCoCo floor on unit + every shard's data, merged |
| `UI validation` | `UI harness checks`: self-checks, user-guide check, the non-local refusal, the full test list | `UI tests (i/4)`, whole spec files balanced by time, each with its own dev server | every Playwright test ran exactly once |
| `Mobile` (not required yet) | `Mobile checks`: lockfile, format, tokens, strings, analyze, guards, APK | `Mobile tests (i/4)`, a quarter of the test files each | every test file ran exactly once; lib/core ≥ 80% on the merged lcov |

What to know when you touch it:

- **Nothing is skipped, and nothing can quietly stop running.** The aggregate checks what the
  shards *report they ran*, not what they were asked to run: a class or file no shard ran, one two
  shards ran, a failure, a shard with no coverage data, each fails it (`tools/ci/shards.mjs
  check`; its `--selfcheck` proves each refusal, and runs in every `tools/verify.sh`).
- **The backend's list of ITs is checked against javac's.** The shards are assigned from a walk of
  the source tree; `Backend checks` also lists the compiled top-level `*IT` classes that are
  neither abstract nor interfaces, from the class files' own flags (`compiled-its`), and the
  Backend job fails on any difference between the two, or a compiled class no shard ran. Flutter
  finds its tests by file name alone (`*_test.dart` under `test/`), which is exactly the walk, so
  there is no second list to compare.
- **A class or test that skipped every test fails the aggregate**, unless
  `tools/ci/all-skipped.txt` names it, with a reason. It is empty: nothing skips everything today.
- **A skipped required check passes**, so every aggregate runs `if: always()` and fails unless
  every job it needs *succeeded* (`tools/ci/shards.mjs require-success`). `tools/workflow-check.sh`
  refuses an aggregate without either, and a secret in any job but the two that use one.
- **Assignment needs no list.** `tools/ci/shards.mjs pick` weighs every unit found in the source
  tree by `tools/ci/timings/<suite>.tsv`, or by the median there if it is new, and deals them
  heaviest first to the lightest shard. A new IT class or test file lands in a shard by itself.
  The timings only balance the shards; refresh them from a green run's artifacts when the shards
  drift apart (the command is in the file's header).
- **The shard count is the length of the job's `matrix.shard` list**, and nothing else names it.
  Six backend shards keep each near 7 minutes of tests on a typical runner. Runners differ by half
  again in speed, which no weighting can fix, so the timings keep each unit's fastest run.
- **The authorization tests are four classes over one list.** `AuthorizationEndpoints` holds every
  protected and public endpoint and the role lists; `AuthorizationIT` proves those lists name
  every controller endpoint and that every mapped route answers `401`, and carries the single role
  cases; `AuthorizationBrowserSweepIT`, `AuthorizationBearerSweepIT` and `AuthorizationRoleSweepIT`
  sweep the lists. Split for #171, when the one class was 8.5 of the backend's 52 minutes and set
  the finish time alone; the 757 cases are the same. Add an endpoint to `AuthorizationEndpoints`,
  or to its feature's `everyRoute()`, and every sweep reads it. Each case still costs about 0.7 s,
  mostly the database reset before it; letting the 401 sweeps share one reset is the next saving,
  and a change to test support worth its own review.
- **CI and a laptop run the same commands.** Every backend and mobile step is a part of a
  `tools/verify.sh` stage: `--part checks`, `--part tests --shard I/N`, then `--merge`. Run without
  them, a stage runs whole, as it always has: a laptop never shards and checks coverage directly.
- Flutter's own `--total-shards` splits the tests *inside* each file, so every shard would still
  compile and load all 167 files. The shards split by file instead (ADR-0084).

## Running

```bash
tools/verify.sh              # everything: the gate, which CI runs sharded
tools/verify.sh changed      # what you run locally: only what the diff from origin/main touches
mvn -f backend test          # backend unit + slice
mvn -f backend verify        # + integration (needs Docker)
mvn -f backend verify -DskipUnitTests -Dit.test=DebtIT,GoalIT    # named ITs only
mvn -f backend verify -Dit.forks=3   # the ITs in 3 JVMs, each with its own PostgreSQL
npm --prefix frontend test          # vitest
```

### Locally `tools/verify.sh changed`; the gate runs in CI

It runs the tests the diff from the merge-base with `origin/main` touches (`--base REF` for
another branch), and prints each one with the reason it was picked (`tools/changed.sh`):

- **Backend:** every unit and architecture test (they take seconds), the ITs named after a changed
  class or its feature or whose source names the class, and `AuthorizationIT`'s three route checks
  (`listsEveryControllerEndpoint`, `everyListedEndpointReachesAController`, the 401 sweep over
  every mapped route), which find an endpoint nobody listed wherever it was added.
- **Mobile:** the checks but the APK, then the test files that import the changed feature, a
  feature whose code imports it, or the whole app.
- **Frontend:** lint, format, typecheck, the unit tests and the build; npm audit when the
  lockfile changed. Not the live UI run: run `tools/ui-check.sh --serve` before calling a frontend
  change done (non-negotiable 8).
- **The whole stage** when a name cannot say which test cares: a migration, `pom.xml`,
  `application.yml`, `config/`, `common/`, shared test support, `lib/core`, `pubspec`; and
  whatever decides who may do what, which every endpoint relies on: `household/service/`,
  `AdministratorAccess`, and any `security/` or `auth*/` folder, main or test.
- Always: the repository, docs and user-guide checks every run does, which include the workflow,
  copy and changelog checks.

It guesses from names, and a guess can miss a test the change breaks. That is why CI's run of the
full `tools/verify.sh` is what "done" means. CI runs it on every pull request, sharded across
about 25 jobs (about 20 minutes, against about 2½ hours on one machine). Work reaches CI through
its release's pull request: open it as a draft early, and every push runs the gate. A session
token can't dispatch the workflow; the owner can, from the Actions tab.
Running the full gate locally is still allowed, for example with no network. It is just never
worth queueing several agents behind one machine's verify lock for it.

### Several JVMs locally: `-Dit.forks`

Each failsafe fork is its own JVM, so `PostgresTestBase` starts one container per fork, and the
only file two ITs share (system health's backup record) is kept per fork
(`${surefire.forkNumber}`). A fork never sees another's rows, and inside one the classes run one
after another as before; a class that leaned on rows another left behind would already fail in
CI's shards, which run a different mix in a different order. It costs about 2 GB of memory per
fork. CI keeps one fork per shard: six
runners already, and a timing-sensitive test is not worth making flakier on a busy runner.

Testcontainers' container reuse is not used: it saves a container start of a few seconds, and a
database left from another branch carries that branch's migrations, which Flyway then refuses or,
worse, accepts.
