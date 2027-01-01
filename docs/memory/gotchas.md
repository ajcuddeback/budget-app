# Gotchas

Things that cost someone real time. Add with `/remember` the moment you hit one — the trigger
is "huh, that's not what I expected."

Format: what happened, why, what to do.

---

### `BigDecimal.equals` compares scale, `compareTo` does not

`new BigDecimal("1.10").equals(new BigDecimal("1.1"))` is **false**. Scale is part of equality.

`Money.equals` must normalize scale (`setScale(4, HALF_EVEN)`) before comparing, and comparisons
in business logic use `compareTo(...) == 0`. Assertions in tests should use
`isEqualByComparingTo`, not `isEqualTo`, or they'll fail for reasons that have nothing to do
with the behavior being tested.

*Added 2026-08-27 — with ADR-0006.*

---

### JSON numbers are doubles

Most JSON parsers, including JavaScript's `JSON.parse`, deserialize numbers as IEEE-754 doubles.
Sending `{"amount": 1234.56}` means the client may receive something that is not exactly
`1234.56`, no matter how exact the server's `BigDecimal` was.

Serialize money as a **string**. This is why ADR-0006 says so.

*Added 2026-08-27.*

---

### Legacy `server/models/User.js` re-hashed the password on every update

Its `beforeUpdate` hook ran `bcrypt.hash` unconditionally, so any user update — changing a
display name — re-hashed the already-hashed password and destroyed the credential.

If you migrate legacy data, some hashes may be double-hashed and unrecoverable. Affected users
need a password reset. Do not assume every legacy hash is valid.

*Added 2026-08-27 — found while reading the legacy app for `docs/domain/legacy-app.md`.*

---

### Spring `@Transactional` doesn't apply to self-invocation

Calling `this.someTransactionalMethod()` from inside the same class bypasses the proxy, so the
annotation silently does nothing. No error, no warning — just no transaction.

Split the method into a different bean, or inject self. Splitting is usually the better design.

*Added 2026-08-27.*

---

### `.claude/settings.json` hooks only load if the directory was watched at session start

If you add `.claude/settings.json` to a repo that didn't have one when the session started, the
hooks won't fire until the config is reloaded — open `/hooks` once, or restart the session.
The file can be perfectly valid and still appear to do nothing.

*Added 2026-08-27 — while building this harness.*

### Playwright's pinned version and a container's pre-baked Chromium drift apart

`@playwright/test` resolves a browser by *revision*, not "whatever Chromium is installed".
Pinning 1.56.1 made it look for `chromium-1234` while the container shipped `chromium-1194` —
so it reported a missing browser despite a perfectly good Chromium being present, and
`npx playwright install` in that environment is either blocked or downloads a second copy.

`tools/ui/helpers/browser.ts` resolves an existing browser under `PLAYWRIGHT_BROWSERS_PATH`
first and passes it as `executablePath`. A mismatched-but-close revision drives fine over CDP.
Override with `UI_CHROMIUM_PATH`.

*Added 2026-08-28 — while building the UI validation harness.*

---

### `@axe-core/playwright` can pull a second copy of `playwright-core`

Its peer range is `>= 1.0.0`, so npm happily hoisted `playwright-core@1.62.1` alongside
`@playwright/test`'s own `1.56.1`. Two copies means two incompatible `Page` types, and
`new AxeBuilder({ page })` fails to typecheck with a confusing "Type 'Page' is missing the
following properties from type 'Page'".

Fixed with an npm `overrides` entry pinning `playwright-core` to one version. Prefer that over
casting the argument — a cast hides the skew rather than resolving it, and the skew can be real
at runtime too.

*Added 2026-08-28.*

### `new Function()` inside `page.evaluate` breaks under our own CSP

The doc-capture overlay first built its highlight ring via `new Function(...)` inside the page.
Playwright's `page.evaluate` itself is fine under a strict CSP — it goes through the debugger
protocol, not `eval` — but `new Function()` *inside* the page is ordinary dynamic evaluation and
`script-src` without `unsafe-eval` blocks it. Our security model mandates exactly that CSP, so
the annotation would have silently failed on our own app while working on a data: URL fixture.

Pass a plain inline callback to `page.evaluate` instead.

*Added 2026-08-28 — caught while building the user-guide capture pipeline.*

### Playwright route precedence: the LAST registered handler wins

A spec registered `page.route('**/accounts', ...)` to serve an app shell, after the doc fixture
had already registered `page.route('**/api/**', ...)`. The broad pattern matched
`/api/accounts` too, and because it was registered later it took precedence — so the page's own
`fetch('/api/accounts')` was answered with HTML. The symptom was a bare timeout waiting for
content, with nothing in the console pointing at routing.

Register the narrowest pattern you can, and prefer an exact URL for a page shell. When a mock
seems not to be applied, check whether a later route is shadowing it.

*Added 2026-08-28 — while building the fixture-backed capture pipeline.*

### Vendored skills are symlinks, and Windows checkouts can break them

`npx skills add` puts real files in `.agents/skills/<name>/` and symlinks
`.claude/skills/<name>` to them. Git stores the symlink correctly (mode 120000) and it resolves
on macOS and Linux.

On Windows without symlink support enabled (`core.symlinks`, which needs Developer Mode or an
elevated clone), git checks the symlink out as a **plain text file containing the target path**.
The skill then silently does not load — no error, it just is not there.

If Angular guidance seems missing on Windows, check whether `.claude/skills/angular-developer`
is a directory or a one-line text file.

*Added 2026-08-28 — ADR-0014.*

### A substring-matching Bash guard will block prose about itself — and lock you out of fixing it

A `PreToolUse` Bash hook enforcing "scaffold only into frontend/" matched any command
*containing* `ng new`. It then blocked the heredoc writing the documentation for that very rule,
and later a test script whose payload contained a chained command. Worse, once installed, the
buggy hook blocked every `cat > .claude/hooks/guard-bash.sh <<EOF` attempt to fix it — the guard
prevented its own repair. The way out was the Write tool, which the Bash matcher does not gate.

Two rules for command guards:

1. **Match invocations, not mentions.** Only a line that *begins* with the command counts.
   Splitting on `;`, `&&` and `|` sounds more thorough but re-introduces the bug, because prose
   and JSON payloads contain those characters too.
2. **Keep an edit path that does not go through the guard**, and remember it exists. A guard on
   `Bash` that you can only fix with `Bash` is a trap you set for yourself.

Also: `while IFS= read -r line; do ... done < <(printf '%s' "$x")` never executes the body for a
single-line input, because `read` returns non-zero at EOF without a trailing newline. Use
`printf '%s\n'`. This silently disables a guard rather than erroring — the tests looked like
they passed because nothing was output at all.

*Added 2026-08-28 — ADR-0014.*

### `codeql-action/init` silently ignores an unknown input — `language` vs `languages`

Our CodeQL step passed `language: ${{ matrix.language }}`. The correct input is **`languages`**
(plural). An unknown input is only a warning, buried at the end of the job log:

    ##[warning]Unexpected input(s) 'language', valid inputs are ['tools', 'languages', ...]

So the matrix was silently ignored and CodeQL auto-detected everything it could find — which is
why `actions.sarif` (workflow analysis) appeared alongside `javascript.sarif` even though the
matrix named only `javascript-typescript`. The job still reported success.

Two lessons beyond the typo. **CodeQL analyses your workflow files**, not just application code —
`.github/workflows/*.yml` is scanned by the `actions` query pack for unpinned third-party
actions, excessive secret exposure, and missing permissions. And **a job-level `permissions:`
block replaces the workflow-level one rather than merging**, so a job declaring only
`security-events: write` silently loses `contents: read`.

*Added 2026-08-29 — while chasing CodeQL alerts on PR #1.*

---

### A green workflow run and a green PR check are different things

The CI workflow run for PR #1 reported `conclusion: success` with all four jobs green, while the
**CodeQL check on the PR failed**. They are separate objects: the workflow job runs the analysis
(and succeeded at doing so), while the code-scanning check reports whether any *alerts* are open.

When a check fails but every job succeeded, stop reading job logs for an error — there isn't
one. Read the alerts instead.

*Added 2026-08-29.*

### CodeQL does not parse JS inside a template literal — so my first guess was unfalsifiable

Chasing three CodeQL alerts, I assumed the cause was an `innerHTML` assignment in a fixture's
inline `<script>`. It was not: that script lives inside a TypeScript **template literal**, so
CodeQL sees an opaque string, not analysable JavaScript. It was never flagged, which is why the
alert counts did not move after "fixing" it.

The real three were `js/file-system-race` (existsSync-then-readFileSync), `js/incomplete-
sanitization` (escaping `|` without first escaping `\`), and `actions/unpinned-tag`.

Two lessons. **Don't infer an alert's location from the code you find suspicious** — the bot
posts the file and line as a PR review comment, so read those (`pull_request_read` with
`get_review_comments`) instead of guessing. And **HTML-in-a-template-literal is a static-analysis
blind spot**: real application code in `.html`/`.ts` files gets analysed, fixture strings do not,
so a fixture cannot be relied on to surface a pattern that would be caught in production code.

*Added 2026-08-29 — PR #1.*

---

### Escaping one metacharacter without escaping the escape character is incomplete

`v.replace(/\|/g, '\\|')` looked fine for markdown table cells and is what CodeQL flags as
`js/incomplete-sanitization`. A value ending in a backslash escapes our own escape: `"C:\\"` +
`"|"` becomes `C:\\ \|`, which markdown renders as a literal backslash followed by a **live**
pipe — splitting the cell.

Always escape the escape character first: backslashes, then the metacharacter. Same rule for
newlines in a table row.

*Added 2026-08-29.*

### My own push-retry loop hid a failed push — pipes mask exit codes

The retry loop used throughout this project was `if git push 2>&1 | tail -2; then echo "PUSH OK"`.
A pipeline's exit status is the **last** command's, so it reported success from `tail`, not from
`git push`. A rejected push printed its rejection and was announced as OK in the same breath.

Capture the status explicitly:

```bash
out=$(git push 2>&1); rc=$?
printf '%s\n' "$out" | tail -2
[ "$rc" -eq 0 ] || { echo "failed (exit $rc)"; }
```

This is the same class as the `while read` bug already recorded here: a shell construct that
silently reports success. Both were found only because the *visible output* disagreed with the
*claimed result* — which is the argument for always printing the real output next to the verdict
rather than just the verdict.

Related: `--force-with-lease` fails with "stale info" when the remote branch no longer exists —
GitHub deletes the branch on merge, so a stale `origin/<branch>` tracking ref makes the lease
reference something gone. `git remote prune origin`, then a plain push.

*Added 2026-09-05.*

### `hashFiles()` at GitHub Actions *job* level always returns empty

Guarding a whole job with `if: hashFiles('backend/pom.xml') != ''` looks right and never runs.
Job-level `if` is evaluated **before** `actions/checkout`, when the workspace is empty, so
`hashFiles` finds nothing and the condition is always false — silently, with the job showing as
skipped rather than failed.

Put the guard on the **steps**, after checkout. (Step-level guards inside the `gate` job already
worked for this reason; the mutation job was written with a job-level guard first and would have
never executed.)

*Added 2026-09-07 — while wiring mutation testing.*

---

## Spring Boot 4 split autoconfiguration into per-technology modules

`flyway-core` on the classpath is no longer enough. Without
`org.springframework.boot:spring-boot-flyway`, the application **starts perfectly happily and
simply never migrates** — no warning, no error, just no tables.

This is the dangerous shape: a silent failure, not a loud one. It was caught only because the
slice-1 integration test asserts a row exists in `schema_metadata`, not merely that the context
loads. A context-loads test would have been green.

The same split applies elsewhere — `@AutoConfigureMockMvc` and `TestRestTemplate` are no longer on
`spring-boot-starter-test`'s classpath either. When something that "should just be there" is
missing under Boot 4, look for a `spring-boot-<technology>` module rather than assuming a version
problem.

**Lesson worth keeping:** assert the *effect*, not the *wiring*. "The context loaded" proves
almost nothing; "the migration ran" proves the thing you cared about.

## Spring Security answers an unauthenticated API request with 403, not 401

With `httpBasic` and `formLogin` both disabled there is no authentication entry point, so Spring
Security has nowhere to send the caller and falls back to `403`. Our own mandatory test list says
unauthenticated must be `401`.

Fix is one line — an explicit `HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED)` — but nothing tells
you it is missing until a test asserts the status, and `403` looks close enough to correct to slip
through a review.

## ArchUnit fails a rule that matched nothing, and the obvious fix disables it forever

`failOnEmptyShould` is on by default, so a layering rule written before the packages exist fails
the build. `allowEmptyShould(true)` makes it pass — and keeps passing silently if a later feature
names its packages differently (`..controller..` instead of `..web..`), at which point every
layering rule is checking zero classes and protecting nothing.

`ArchitectureTest.every_feature_class_is_in_a_known_layer` is the guard: it fails the moment a
class appears outside the documented layer packages, so emptiness can only ever be genuine. Same
failure mode as the `while read` bug in `guard-bash.sh` — a control that quietly stops applying is
worse than no control, because the green tick is still there.

## Angular 22 needs Node >= 22.22.3

The dev container ships 22.22.2 and `ng new` refuses outright. CI pins Node 24. If the CLI
complains about the Node version, that is the reason — not a corrupt install.

## A renamed CI job silently stops being a required check

GitHub branch rulesets require status checks by literal job name. Rename a job in `ci.yml` and
the ruleset keeps requiring the old name — which never reports — so the pull request blocks
forever showing "Expected — waiting for status" rather than failing with a reason. The new job
runs, passes, and is required by nobody.

Rename in both places in the same change. The required set is listed in `docs/roadmap.md`.

Two related settings that make a ruleset decorative if you get them wrong: enforcement status
defaults to **Disabled**, and the repository owner is bypassable unless the bypass list is empty.
A rule that does not apply to the only person who pushes is not a rule.

## Bumping a base image tag does not fix OS-package CVEs for long

An image's rebuild cadence lags the distro's package updates, so even the newest `nginx:alpine`
ships packages that already have patches published. Chasing the tag is a treadmill:

- `nginx:1.27-alpine` → scan failed on openssl, libxml2, musl, nghttp2, zlib
- `nginx:1.31-alpine` → cleared all five, and failed on libexpat, patched after 1.31 was built

`RUN apk upgrade --no-cache` in the runtime stage takes the current patches at build time and
ends the cycle. The cost is that two builds of the same commit can contain different package
versions. For an image gated on a vulnerability scan and holding financial data, that trade is
worth taking — but it is a real trade, so it is written in both Dockerfiles rather than left as
a line someone deletes while tidying.

**This cannot be verified in the dev container.** `apk` cannot validate TLS through the agent
proxy (`server certificate not trusted`), and a docker build cannot reach the npm registry, so
image changes are verified by CI rather than locally. Check the package version in the base with
`docker run --rm --entrypoint sh <image> -c "apk list --installed"` — that much does work, and it
is how the libexpat finding was confirmed.

## `citext` is compared case-SENSITIVELY when the parameter comes from JDBC

`users.email` is `citext`, so `'Ada@Example.com' = 'ada@example.com'` is true in psql. It is
**false** from Java. Hibernate binds a `String` as a JDBC `varchar`, and the `citext` extension
creates `varchar → citext` as an *assignment* cast rather than an implicit one — so PostgreSQL
resolves `citext = varchar` by casting both sides to `text` and calling `texteq`.

Proven against PostgreSQL 16:

```sql
PREPARE p(varchar) AS SELECT count(*) FROM users WHERE email = $1;
EXECUTE p('B@Example.com');   -- 0 rows, with the row present
PREPARE q(varchar) AS SELECT count(*) FROM users WHERE email = CAST($1 AS citext);
EXECUTE q('B@Example.com');   -- 1 row
```

A derived `findByEmail(String)` therefore looks right, passes any test that types the address the
same way twice, and fails for the one user who capitalises their own name — at login, which is
where it is worst. Every email lookup in `com.budgetowl.auth.persistence` and
`com.budgetowl.household.persistence` is a native query with an explicit `CAST(:email AS citext)`
for this reason, and `UserAccountRepositoryIT` asserts the case-insensitive behaviour directly.
Uniqueness is unaffected: the unique index is on the `citext` column and is case-insensitive.

*Added 2026-09-26 — slice 2.*

## A PostgreSQL constraint violation puts the failing row, or the failing key, in the error DETAIL

`ck_users_password_hash_encoded` exists so a plaintext password cannot be stored. When it fires,
PostgreSQL's `DETAIL` line contains the entire failing row — *including the plaintext password
that was rejected*. pgjdbc puts that in the exception message, and Spring's translator carries it
into `DataIntegrityViolationException.getMessage()`.

It is not one constraint, and not only `CHECK`. Verified against real PostgreSQL:

| Constraint | What `DETAIL` contains |
|---|---|
| `ck_users_password_hash_encoded` | the whole row, including the rejected plaintext password |
| `ck_household_invitations_token_hash_sha256` | the whole row, including the invitation token |
| `ck_auth_tokens_token_hash_sha256` | the whole row, including the bearer token |
| `uq_users_email` | `Key (email)=(ada@example.com) already exists.` |

The two token cases are worse than the password one: the token is the credential itself, so a
line in a log file is a working credential with no cracking required. And `uq_users_email` is not
an edge case at all — a duplicate registration is a routine path, and every one of them wants to
write somebody's address into the log.

So: **never log the message or the cause of a `DataIntegrityViolationException`.** Not for `users`,
not for anything. There is no way to suppress `DETAIL` per constraint, and no way to tell a safe
failure from an unsafe one at the call site — the two calls look identical, which is why
documenting it is not enough.

`common/RedactedThrowable` is the mechanism, and its shape is the only safe one: it keeps the
class names in the cause chain and the *name* of the violated constraint, and throws away
everything else — message, cause, server error text. An allowlist of "safe constraints" would be
wrong, because the row is in `DETAIL` regardless of which constraint failed and a later migration
can add a secret to a table whose constraints were on the list. A denylist would be worse: it
fails open for every constraint nobody thought about. The constraint name is the one field that is
a fixed identifier chosen by us rather than data supplied by a user, so it is the one field that
can be kept — and it is enough for both the operator reading the log and
`ApiExceptionHandler`, which branches on `ck_households_at_least_one_owner`.

*Added 2026-09-26 — slice 2. Extended after the slice-2 security audit.*

## ArchUnit's `..persistence..` also matches `jakarta.persistence`

`domain_is_plain_java` forbade `..domain..` from depending on `..persistence..`. That pattern
matches any package with a `persistence` segment, so it fired on `@Entity`, `@Table` and
`@Column` — 112 violations the moment the first entity was written, for a rule whose intent is
"domain must not depend on *our* repositories". It had been silently passing because there were no
entities yet.

Qualify layer patterns with the root package when the rule looks at *dependency targets*:
`com.budgetowl..persistence..`. The `that()` selector does not need it, because `@AnalyzeClasses`
only imports `com.budgetowl`.

*Added 2026-09-26 — slice 2.*

## Spring MVC logs the request body at DEBUG, and a record prints every component

`Read "application/json;charset=UTF-8" to [LoginRequest[email=ada@example.com, password=...]]`.

That is one DEBUG line from `AbstractMessageConverterMethodArgumentResolver`, and the value in it
is a real password, because a record's generated `toString` prints all of its components. Turning
on debug logging to chase an unrelated bug would have collected every password anyone typed —
which is how credentials are actually stolen: not by breaking the hash, but by reading a log or a
bug report somebody pasted into an issue.

**Any record that holds a credential must override `toString`.** `SecretsAreNotPrintableTest`
enforces it: it constructs every record in the codebase with a component named like a secret,
asks it to print itself, and fails naming the class if the sentinel comes back.

*Added 2026-09-26 — slice 2, found by the disclosure test rather than by review.*

## Spring Security's request cache creates a session for every unauthenticated request

`ExceptionTranslationFilter` saves the request before invoking the entry point, so a form login can
replay it afterwards. Saving it means `request.getSession(true)`. With Spring Session JDBC that is
an **INSERT**, on an unauthenticated request, as fast as an attacker can send them.

This API has no form login and nothing to replay, so the cache is pure cost:
`.requestCache(cache -> cache.requestCache(new NullRequestCache()))`.

Noticed only because a logout test asserted the session table was empty afterwards and found a row
with a null principal. A test that asserted "the old cookie is rejected" alone would have passed.

*Added 2026-09-26 — slice 2.*

## A filter added before `AuthorizationFilter` runs after `AnonymousAuthenticationFilter`

Our bearer-token filter checked `SecurityContextHolder.getContext().getAuthentication() == null`
before doing anything — the obvious guard — and never ran, because the anonymous filter has already
put an `AnonymousAuthenticationToken` there for every unauthenticated request.

The symptom is the worst kind: every bearer request answered `401`, which is exactly what a wrong
token looks like. Add an authentication filter **before `AnonymousAuthenticationFilter`**, and treat
anonymous as "nobody yet" rather than as somebody.

*Added 2026-09-26 — slice 2.*

## BCrypt refuses a password over 72 bytes by throwing — from `matches` as well as `encode`

Spring Security 6.3+ validates the length rather than silently truncating, so an over-long password
is an `IllegalArgumentException` and therefore a **500 on a login attempt**, where the answer should
have been "no". Every path that hands a submitted password to the encoder has to check the byte
length first (`PasswordPolicy.isEncodable`).

The first thing it broke was this feature's own dummy hash for the constant-response login, which
was two UUIDs — 73 bytes — and took the whole application context down at startup.

*Added 2026-09-26 — slice 2.*

## RFC 7807's `instance` is the request URI, and a token can be in the URI

`POST /api/invitations/{token}/accept` carries a credential in its path, so an error response built
with `request.getRequestURI()` as its `instance` hands the link back inside the problem body — and
made four failures that must be indistinguishable (used, revoked, expired, never existed) tell
themselves apart by their instance.

Use the handler's matched pattern (`HandlerMapping.bestMatchingPattern`), which is template-shaped.
Before routing there is no pattern, so redact long opaque path segments; leave UUIDs alone, because
an id is not a credential and support needs to see which row was asked for.

*Added 2026-09-26 — slice 2.*

## `SET CONSTRAINTS ALL IMMEDIATE` makes first-run setup fail, confusingly

The last-owner rule is a `DEFERRABLE INITIALLY DEFERRED` constraint trigger
(`ck_households_at_least_one_owner`, `V3__households.sql`), and it is deferred for a reason: a
household is legitimately created with no owner and given its `OWNER` a statement later in the
same transaction. First-run setup does exactly that.

A session that runs `SET CONSTRAINTS ALL IMMEDIATE` — a pooled connection carrying it over, a
psql session, a test helper, a future tool trying to "fail fast" — turns that into an error on the
`INSERT INTO households` itself, saying the household would be left without an `OWNER` when the
owner is two lines further down. The transaction is correct; the session is not.

If setup or a test fails that way, look at the session's constraint mode before looking at the
code. V3 cannot say so in its own header comment: merged migrations are frozen (ADR-0007).

*Added 2026-09-26 — from the slice-2 security audit.*

## Angular guards: `inject()` after an `await` has no injection context

An `async` route guard that awaits something and *then* calls `inject(Router)` throws NG0203 —
and only on the branch that reaches the `inject`, so a signed-in visitor sails through and every
signed-out one gets a blank page and a console error. Unit tests that only exercise the happy
branch will not see it; the UI harness did. Inject everything on the first lines of the guard,
before the first `await` (`core/auth.guards.ts`).

*Added 2026-10-02 — slice 2 frontend.*

## Chromium logs every 4xx as a console error, and the app is meant to receive some

`GET /api/auth/me` answers `401` to anyone not signed in — it is how the SPA finds out — so every
signed-out page load puts "Failed to load resource … 401" in the console. `ui.noErrors()` used to
fail on that. It now ignores 4xx `Failed to load resource` lines (an answer the app handles) and
still fails on 5xx and on real page errors. Do not "fix" it by making the app skip the probe: the
session cookie is `HttpOnly`, so the client cannot know whether it has one.

*Added 2026-10-02 — slice 2 frontend.*

## `ng test` needs `--coverage`; `npm test` alone fails schema validation

`angular.json` configures `coverage` as an object (thresholds), which the unit-test builder rejects
unless the flag is on the command line. Use `npm run test:coverage` — it is what `tools/verify.sh`
runs. Pre-existing from slice 1.

*Added 2026-10-02 — slice 2 frontend.*

## nginx resolves a literal upstream hostname once, at startup

`proxy_pass http://api:8080;` with the hostname written inline is resolved when nginx loads its
config and then cached forever. On a self-hosted Compose stack that gives two failures, both of
which look like the app is broken rather than the proxy:

- `docker compose up` leaves the **web container dead** if the API is still starting, because
  nginx refuses to boot on an unresolvable upstream. `depends_on` without a health condition does
  not prevent this.
- An API that restarts comes back on a **new IP that nginx never notices**, so every request 502s
  until the web container is restarted too.

Going through a variable forces per-request resolution, which is why the resolver line is
required rather than decorative:

```nginx
resolver 127.0.0.11 valid=10s ipv6=off;   # Docker's embedded DNS
set $api_upstream http://api:8080;
proxy_pass $api_upstream;
```

Caught by running `nginx -t` with no `api` host present — which is exactly the state a
self-hoster's first `up` is in. `nginx -t` against the real config is worth doing in CI.

## PIT inherits surefire's exclusions, so `*IT` tests are invisible to mutation testing

`backend/pom.xml` has surefire exclude `**/*IT.java` (failsafe owns them). PIT derives its test
set from surefire's configuration, so **every integration test is invisible to it** — in slice 2
that was 174 of 293 test methods, and all of the ones that exercise controllers, services and the
security chain.

The symptom is not an error. It is a *plausible-looking low score*: PIT reported 43% and
"229 mutations with no coverage", of which 216 were in `service` and `web` — the layers whose
tests it had been told not to run. It reads like a test-quality problem and is actually a
classpath exclusion.

If mutation score drops after adding integration tests, check **where** the uncovered mutations
are before writing a single test:

```bash
# which layers are reported as having no coverage
python3 - <<'PY'
import xml.etree.ElementTree as ET, collections, glob
r = ET.parse(glob.glob('backend/target/pit-reports/**/mutations.xml', recursive=True)[0]).getroot()
agg = collections.defaultdict(collections.Counter)
for m in r.iter('mutation'):
    parts = m.findtext('mutatedClass', '').split('.')
    agg[parts[3] if len(parts) > 3 else parts[-1]][m.get('status')] += 1
for layer, c in sorted(agg.items(), key=lambda kv: -kv[1]['NO_COVERAGE']):
    print(f"{layer:<16}{c['NO_COVERAGE']:>6} no-cov {c['KILLED']:>5} killed {c['SURVIVED']:>4} survived")
PY
```

Resolved by excluding those layers from PIT and leaving them to JaCoCo, which *does* see the
failsafe run. See the 2026-10-04 amendment to ADR-0024 for the reasoning and the cost.

*Added 2026-10-04 — slice 2 CI.*

## Trivy and OWASP dependency-check disagree, and both are load-bearing

Slice 2's first CI run: `Dependency vulnerabilities` (OWASP dependency-check, `failBuildOnCVSS 7`)
**passed**, while Trivy failed the image scan on **five HIGH CVEs in Jackson 3.1.5** — the version
Spring Boot 4.1.1 manages. Different databases, different latencies; OWASP's NVD feed had not
caught up.

So neither scanner is redundant, and a green dependency check is not evidence the image is clean.
They also look at different things: OWASP reads the dependency graph, Trivy reads what is actually
inside the built jar and the base image.

Overriding a Boot-managed version is one property — the name is not `jackson.version`:

```xml
<jackson-bom.version>3.1.7</jackson-bom.version>
```

Find the real name with `mvn help:evaluate -Dexpression=<guess> -DforceStdout` rather than
guessing; a property Boot does not use is silently ignored and the version does not move.

*Added 2026-10-04 — slice 2 CI.*

## A green `tools/verify.sh` is not a green pull request

The script does not run mutation testing (opt-in, `tools/verify.sh mutation`), CodeQL, or the
Trivy image scan. Slice 2 passed the full local gate and then failed CI on three checks. The
script now prints what it does not cover, but the habit matters more than the line: when the
work is security-relevant, check the PR, not the terminal.

*Added 2026-10-04 — slice 2 CI.*

## A bearer-authenticated request will mint a session cookie unless you stop it

Setting `SecurityContextHolder` in a per-request authentication filter is not inert. With
`sessionManagement` configured, `SessionManagementFilter` sits downstream, sees an authentication
the `SecurityContextRepository` has no record of, and persists it — with
`HttpSessionSecurityContextRepository` that creates a real session and returns
`Set-Cookie: BUDGETOWL_SESSION`.

For a bearer transport that is a second credential nobody asked for, and it is **not** revoked
with the token: `AuthTokenService.revokeOwn` deletes the token row, so the token answers `401`
while the minted session keeps answering `200` with full `OWNER` access until it idles out. It
also grows `spring_session` by a row per request and fills the devices screen with identical
`Web browser` entries.

The symptom is invisible from the test suite if the harness clears cookies when a bearer token is
set — `ApiClient.withBearerToken` did exactly that, so no test in the suite could express "bearer
client that also has cookies", which is why a green build shipped it.

Blocking creation beats deleting afterwards; by the time a session exists its cookie is already on
the response:

```java
chain.doFilter(authenticatedByToken ? withoutSessionCreation(request) : request, response);
// wrapper overrides getSession(boolean) to super.getSession(false)
```

Assert the effect, not the wiring: `TransportIT.leavesNoSessionBehindOnABearerRequest` checks both
that no `Set-Cookie` names the session cookie and that `spring_session` gained no authenticated row.

*Added 2026-10-04 — slice 2 security audit.*

## A security control described in prose is not a security control

Two CSRF bypasses in slice 2 lived in the gap between a method's own javadoc and what it did. The
comment said the exemptions were "both of them requests with no ambient credential". The code
tested for the presence of an `Authorization` header — a value the caller picks. Proven: `201`
creating an `OWNER` invitation with the victim's cookie and no CSRF token.

Both were unreachable from a browser only because there is no CORS configuration, so setting
`Authorization` cross-origin needs a preflight that never succeeds. Incidental protection from an
unrelated subsystem is not a control, and it reads exactly like one in a review.

When a comment states an invariant, check that something *tests* the invariant. If the sentence is
true and the code is right, the test costs nothing; if it is wrong, the test is the only thing that
will ever say so.

*Added 2026-10-04 — slice 2 security audit.*

---

### Two framework loggers echo user data at `DEBUG`, and redacting `toString` does not stop either

`AccountDisclosureIT` asserts that `lastFour`, account names and amounts never reach a log. With the
root logger at `DEBUG` — what an operator turns on when something is wrong — it found two leaks that
nothing in our own code could have prevented:

- **`org.hibernate.orm.core`** prints every column of every flushed entity through Hibernate's own
  `EntityPrinter`: `name=Northbank Sapphire, lastFour=4412, openingBalance=-9876.5432`. It reads the
  values off the persister, so a redacted `toString` on the entity (which `Account` has) changes
  nothing.

  It prints **every mapped column of every entity in the persistence context at flush**, so the
  blast radius is wider than the field that found it: an account's `name`, `last_four` and
  `opening_balance`, a user's `email` and `display_name`, **and `PasswordCredential.passwordHash`**:

  ```
  com.budgetowl.auth.domain.PasswordCredential{userId=2bbe4e92-…,
      passwordHash={bcrypt}$2a$04$4eRA1/L7b6g/2Oj9DPYv0eCdS4emVoZ0hMMaRAZbIWA2xnqZbtYKW}
  ```

  **That one is now fixed structurally**: `PasswordService` detaches the credential as soon as
  verification is done, so no managed entity survives to the flush and no log level can print it
  (`CredentialDisclosureIT.keepsTheStoredHashOutOfTheLogEvenWithHibernateUnpinned` fails if the
  detach is removed). The pin remains for everything else, which is still only protected by it.

  **The pin was the only thing protecting that hash until then.** An earlier version of this entry claimed the
  opposite — that the hash was safe "because of its mapping", on the strength of a probe that ran
  only a first-user registration. Registration and login never flush a `PasswordCredential`;
  `POST /api/auth/password` does, and prints the *previous* hash twice, at the moment the user has
  just proved they know the matching plaintext. Two lessons, both general:

  - **Proving a leak absent in one flow proves nothing about the others.** Enumerate the paths that
    flush the entity, not the paths that are convenient to test.
  - **A missing getter is irrelevant to `EntityPrinter`**, which reads values off the Hibernate
    persister by field access. Redacting `toString` and omitting accessors are good practice and
    neither of them is a logging control.
- **`ExceptionHandlerExceptionResolver`** logs the exception it resolved, and a Bean Validation
  failure carries the value that failed: `rejected value [98765]`. Our problem responses never echo
  a rejected value — that line is the framework's, not ours.

Both are pinned to `INFO` in `application.yml` with the reasoning next to them. **A redacted
`toString` is not a logging control**; it only covers the places something calls `toString`. If a
field must not reach a log, the only thing that proves it is a test that captures the log at the
level an operator will actually use.

Pinning stops at `DEBUG`. A root logger set to `TRACE` still binds JDBC parameters into the log,
which is a deliberate act rather than a default.

*Added 2026-10-11 — slice 3 (accounts).*

---

### Jackson coerces a JSON number into a `String` field, so a string-typed amount is not a defence

Amounts are declared as `String` on request DTOs so a malformed one fails Bean Validation and is
answered as `validation-failed` *naming the field* — a deserializer failure can only be a
`malformed-request` naming nothing. But `{"openingBalance": 1234.56}` then arrives as the string
`"1234.56"`, the custom `BigDecimal` deserializer never runs, and the request is accepted with a
`201`. The digits in it are already whatever the client's double rounded to.

Fixed globally in `CoreConfig` with a Jackson coercion config refusing `Integer`, `Float` and
`Boolean` input shapes for every `LogicalType.Textual` target. The type of a DTO field decides
which deserializer runs, so "we registered a strict deserializer for `BigDecimal`" says nothing
about a field that is not a `BigDecimal`.

*Added 2026-10-11 — slice 3 (accounts).*

---

### `@Version` is incremented at flush, so a write that answers before flushing returns a stale version

`AccountService.update` mutated the entity and built its response from it. The response carried the
version the caller already had, because Hibernate increments `@Version` when the change is flushed,
not when the setter runs. The caller's next `PATCH` then sent that version and was refused with
`409 stale-version` — the optimistic lock firing against a conflict that never happened.

If a response reports a version, the write has to flush first. `AccountRepository.saveAndFlush`
does, and it stays within ADR-0017's rule because it takes the entity rather than an id.

*Added 2026-10-11 — slice 3 (accounts).*

---

### The formatting hook reformats files outside `frontend/`, because the prettier config lives there

Prettier's config is `frontend/.prettierrc` (`singleQuote`, `printWidth: 100`). Editing a
TypeScript file anywhere else — `tools/ui/fixtures/demo-data.ts`, say — runs prettier with its
*defaults* instead: double quotes, 80 columns. A four-line content change came back as a 346-line
diff that also undid the fixture file's deliberate one-row-per-line layout.

Change a file outside `frontend/` with `sed` or a small script rather than an editing tool, or
check `git diff --stat` straight afterwards and restore the file if the line count is absurd. The
real fix is a repository-root `.prettierrc` (or `frontend/.prettierrc` moved up with an
override), which is a tooling change rather than something to do mid-feature.

*Added 2026-11-14 — slice 3 frontend.*

---

### A `<dialog>` removed by `@if` cannot restore focus with the native `close()`

`ModalDirective` closed the dialog in `ngOnDestroy` and left focus to the browser. Escape worked —
there the browser closes a dialog that is still in the document — but every other way out (Cancel,
Save, a confirmed Archive or Delete) left `document.activeElement` on `<body>`, so the next Tab
started from the skip link. Angular detaches an embedded view's DOM *before* it runs the destroy
hooks, so by the time `close()` is called the element has no document to return focus within.

The directive now remembers `activeElement` before `showModal()` and focuses it back on destroy,
guarded by `isConnected` for the case where the action removed the opener as well. A spec that
only presses Escape will not catch this; assert the Cancel path too.

*Added 2026-11-16 — UI validation of the accounts screen.*

---

### Flyway substitutes `${...}` in migration SQL — comments included

`V10`'s header comment explained that the runtime used to connect as `${DB_USER}`. Flyway's
placeholder replacement does not care that it is inside a `--` comment: the migration failed at
startup with `Unable to parse statement in db/migration/V10__application_role_grants.sql at line 1
col 1 ... No value provided for placeholder: ${DB_USER}`, which reads like a SQL syntax error and
points at a line that is a comment.

Write an environment variable in a migration as `DB_USER`, with no braces. If a migration ever
genuinely needs a literal `${`, the escape is `spring.flyway.placeholder-prefix` or
`placeholder-replacement: false`, not creative quoting.

*Added 2026-11-16 — ADR-0030.*

---

### A Compose `${VAR:-}` default makes a variable *set* to an empty string

`DB_APP_PASSWORD: ${DB_APP_PASSWORD:-}` looks like "pass it through if it is set". It is not: the
variable arrives in the container as an empty string, and an empty value is **set** as far as a
Spring placeholder default is concerned — `${DB_APP_USER:${DB_USER:budgetowl}}` resolves to `""`
rather than falling back, and the app tries to log in as nobody with a blank password.

To pass a variable through only when it exists, give the key no value at all:

```yaml
environment:
  DB_APP_USER:
  DB_APP_PASSWORD:
```

Compose reads those from the shell **or `.env`**, and leaves them genuinely absent from the
container when they are unset (confirmed with `docker compose run --rm x env`). `docker compose
config` renders them as `null`, which is the tell.

*Added 2026-11-16 — ADR-0030.*

## A nullable JPQL parameter inside `IS NULL` or `LIKE` can have no SQL type

**Symptom.** `GET /api/transactions` returned `500` for any request with a date range, and before
that for any request at all. Two different PostgreSQL errors, same root cause:

- `could not determine data type of parameter $6`
- `function lower(bytea) does not exist`

**Cause.** Hibernate renders *every occurrence* of a named parameter as its own placeholder, so the
idiomatic optional filter

```sql
(:from is null or t.date >= :from)
```

becomes `(? is null or date >= ?)` — **two binds**. The second takes its type from the column it is
compared against; the first has no context at all. Whether that is fatal depends on the driver:
pgjdbc sends a `UUID` with its type OID, so `? is null` resolves, but it sends a `LocalDate`
*unspecified*, and the server gives up. A `like` pattern has the same problem, and `lower(:param)`
fails even earlier because the untyped bind is guessed as `bytea`.

**What does not work.** An HQL `cast(:from as LocalDate)` or `cast(:search as String)`. The Java
type already matches the cast target, so Hibernate emits no SQL cast and nothing carries the type.

**What works.** Do not bind null. Express "no filter" as a value that matches everything:

- dates → `LedgerFilter.EARLIEST` / `LATEST` (`0001-01-01`, `9999-12-31`)
- `like` patterns → `"%"`
- lowercasing → do it in Java, on the pattern, and `lower()` only the column

Keep `(:id is null or ...)` for UUIDs: those binds are typed, and there is no sentinel UUID that
would read more clearly than the null.

**How it was found.** The ledger integration tests exercise each filter *separately*. An unfiltered
list passes while every filtered one fails, so a single "the ledger returns rows" test would have
shipped this.

---

## A `smallint` column fails schema validation against an `Integer` field

**Symptom.** Every integration test in a new feature errors at once, with one line buried in the
context-startup failure:

```
Schema validation: wrong column type encountered in column [day_of_month] in table [bills];
found [int2 (Types#SMALLINT)], but expecting [integer (Types#INTEGER)]
```

**Cause.** `ddl-auto: validate` compares the entity's JDBC type to the column's. `Integer` maps to
`INTEGER`, and a migration that writes `smallint` — which is the right type for a day of the month —
does not match. The application does not start at all, so it reads as "the whole feature is broken"
rather than "one column is two bytes narrower than Hibernate assumed".

**Fix.** Keep the narrow column and spell the JDBC type out:

```java
@JdbcTypeCode(SqlTypes.SMALLINT)
@Column(name = "day_of_month")
private Integer dayOfMonth;
```

Not a `Short` field: that pushes the narrower type through every value object and caller for no
gain. Not a wider column either — the schema is right and the mapping was incomplete.

---

## Jackson refuses a record whose primitive component is missing from the body

**Symptom.** A request that leaves an optional-looking field out is a `400 malformed-request` with
no field named, while the same request with `"amountVaries":false` present is a `201`.

**Cause.** A record component declared `boolean` has no absent state. Jackson does not default it —
it refuses to construct the record, and the failure surfaces as a deserialization error rather than
as validation, so the problem body names nothing.

**Fix.** Box it, and say what absent means:

```java
Boolean amountVaries,
...
public boolean varies() {
    return Boolean.TRUE.equals(amountVaries);
}
```

**Why it matters more than it looks.** The fields this bites are exactly the ones most requests omit
— a flag that is false for the common case. The first test written for the endpoint sends a full
body and passes; the defect is in the request every real client makes. `BillIT`'s
`a_bill_needs_nothing_but_a_name_an_amount_and_a_schedule` exists to catch it.

---

## An `effect` that refills a form from its input wipes what the user typed

**Symptom.** A dialog or settings form is filled from an `input()` by an `effect`. A failed save
re-reads the record to say what somebody else changed — and the person's unsaved edits vanish,
because the re-read replaced the input the effect was watching.

**Cause.** `effect` tracks every signal it reads. `effect(() => this.form.reset(fromValue(this.record())))`
re-runs on *any* change to `record`, and "the page re-read the server's copy" is one.

**Fix.** Make the reset depend on a signal that means _refill now_, and read the data untracked:

```ts
readonly resetKey = input(0); // the page bumps it on load and after a save
effect(() => {
  this.resetKey();
  const settings = untracked(this.settings);
  this.form.reset(/* from settings */);
});
```

The page then has two separate moves: `settings.set(latest)` updates what the screen *says*, and
bumping `resetKey` is the only thing that discards what the person typed.

**Why it matters.** The two cases that need them apart are exactly the ones a form gets wrong:
`409 stale-version`, where the UI must show the new truth beside the old input, and an error whose
explanation is only useful next to the value that caused it. `features/admin` does this; the
accounts dialog avoids the problem by keeping the conflicting copy in a separate field instead.

---

## A figure composed from two services can fall between their definitions

**Symptom.** `left` on Bills & Income read £342 too high — but only for a household that had
retired the bill its car loan pointed at. Every test was green, including one for the delete case.

**What happened.** The counted-once rule says a debt's minimum is not subtracted when a bill
already carries it, and the obvious implementation asks the debt: *does it have a `bill_id`?* The
other half of the subtraction asks the bills service, which has its own idea of which bills are in
a month. Three states satisfy both exclusions at once — the link survives, so the debt code thinks
a bill covers it, and the bill contributes nothing to the month, so the bills total does not:

- the bill was **retired**: an inactive bill projects no occurrences at all;
- the bill is **yearly** and this is not its month: it projects none in eleven months of twelve;
- the occurrence was **skipped**: `SKIPPED` is excluded from the bills total by name.

**Why the tests did not catch it.** There *was* a test for deleting the bill, and it passed —
deleting nulls the link (`ON DELETE SET NULL (bill_id)`), so the minimum starts counting. Retiring
looks like the same operation from the debt's side and is the opposite from the bill's. A test for
one is not a test for the other. The first fix only handled the retired case and was still wrong
for the other two; a security review found them.

**The shape to look for.** Whenever one figure is composed from two services, each with its own
idea of which rows are "in", the gap is a row one of them counts and the other has excluded.
Enumerating the gaps and patching each one does not close the class — the third one is always
waiting. **Make the two halves read the same object.** Here, the caller now passes in the set of
bills whose amounts the month's own bills term was summed from, so the rule is true by
construction and there is no second derivation to go stale. Then write the test for the state in
between, not only for the two obvious ones.

**Where.** `PeriodSummaryService.billsThisTermCarries`, `DebtService.figures`, and the three tests
`DebtPeriodSummaryIT.retiring_the_bill_…`, `…a_minimum_whose_bill_is_not_due_this_month_…`,
`…skipping_the_bill_…`.

---

## Angular's coverage thresholds were configured in a shape the builder ignores

**Symptom.** None. That is the whole problem. `tools/verify.sh frontend` printed
`✓ unit tests + coverage threshold` and the threshold was not being checked.

**What was wrong.** `angular.json` had the `@angular/build:unit-test` builder's coverage options
nested:

```json
"coverage": { "thresholds": { "statements": 80, ... }, "exclude": [...], "reporters": [...] }
```

The builder wants them flat — `coverageThresholds`, `coverageExclude`, `coverageReporters` — and an
option it does not recognise is **dropped without a word**. Not a schema error, not a warning.

**How it was proved.** Set `statements` to 99.9 against a real 88.28% and run
`npm --prefix frontend run test:coverage`:

- nested form → **exit 0**, no mention of a threshold anywhere in the output;
- flat form → **exit 1**, `ERROR: Coverage for statements (88.28%) does not meet global threshold
  (99.9%)`.

That is the test to repeat if anyone touches these keys again. Reading the config proves nothing;
only raising a threshold past the actual figure does.

**What it cost.** Nothing yet — the real figures are above all four thresholds. But the frontend
could have drifted under 80% at any point in slices 1–10 and the gate would have passed.

**The general lesson, which this repository keeps relearning.** A tool that silently discards
unknown configuration turns every config file into a claim nothing enforces. For anything whose job
is to *fail*, the only evidence it works is watching it fail: break it on purpose, see the error,
put it back. A green check beside a threshold is not evidence the threshold exists.

**Where.** `frontend/angular.json`, `@angular/build` 22.2.7.

---

## A random UUID is not a tiebreak, and a test that depends on one passes two runs in three

**Symptom.** The payment history showed a payment leaving `$6,162.62` printed *above* the
statement correction that had since brought the balance to the `$6,180.00` the page's own
headline was reporting. The "Balance after" column is a running figure, so it stopped reconciling
with everything around it.

**What was wrong.** `order by p.paidDate desc, p.id desc`. Several rows routinely share a
`paidDate` — logging a payment and then confirming the statement that followed it writes two rows
dated the same day — and `id` is a **random** UUID, so the tiebreak was a coin flip.

**The part worth remembering.** Running the same test three times against the broken ordering:

```
run 1  Tests run: 1, Failures: 1   <-- failed
run 2  Tests run: 1, Failures: 0
run 3  Tests run: 1, Failures: 0
```

Identical code, identical data, two passes and a failure. A green run proved nothing, and this
would have read as "flaky test, re-run it" for as long as anybody tolerated it. It was found by
*looking at the screenshot*, not by the suite.

**The rule.** If a sort is not total, it is not a sort. Order by something monotonic — here
`createdAt`, the row's own insertion time, which separates two requests — and keep the id as the
final tiebreak so the result is at least stable. Rows written inside one transaction still tie,
because PostgreSQL's `now()` is the transaction's start time, so the id is doing real work as the
last key.

**The second cost.** Non-deterministic ordering also made the generated demo fixtures
non-deterministic: every regeneration mints new ids and could flip the two rows, so the drift
check would fail on a difference that was not a difference.

**Where.** `DebtPaymentRepository.findForDebt`,
`DebtIT.two_rows_on_the_same_day_come_back_in_the_order_they_were_written`.

---

## `@Validated` on a controller turns a 400 into a 500

**Symptom.** `GET /api/debt-plan/projection?monthlyAmount=abc` returned `500 internal-error` with a
stack trace at `ERROR`. So did `DELETE /api/auth/devices/not-a-handle`, and — worst —
`POST /api/invitations/{300 characters}/accept` from an **anonymous** caller.

**What it is.** Spring Framework 6.1+ validates a constrained `@RequestParam` or `@PathVariable`
**natively**, and throws `HandlerMethodValidationException`, which `ApiExceptionHandler` answers as
a `400` naming the field. Mark the controller class `@Validated` and Spring instead wraps it in the
AOP method-validation proxy, which throws `jakarta.validation.ConstraintViolationException` —
**which nothing handles**. So the annotation that reads as "make my constraints work" is the one
thing that breaks them.

**How it was found.** By accident, adding a new endpoint: I put `@Validated` on `DebtController`
believing a `@Pattern` on a query parameter needed it, wrote a test sending `1e999`, and got a 500.
Removing the annotation gave a clean 400. That was enough to suspect every other `@Validated`
controller, and all four had it:

| Controller | Route | Who could reach it |
|---|---|---|
| `InvitationController` | `POST /api/invitations/{token}/accept`, token over 256 chars | **anyone, unauthenticated** |
| `DeviceController` | `DELETE /api/auth/devices/{id}`, malformed handle | any signed-in user |
| `DebtPlanController` | `GET /api/debt-plan/projection?monthlyAmount=` | any member, **a `VIEWER` too** |
| `DebtController` | the new payment preview | caught before commit |

The invitation route is the one that matters: it is public, so an anonymous caller could write a
full stack trace to the log at `ERROR` on every request, in a loop — and the constraint fires
*before* the service, so the auth rate limiter inside `InvitationService` never saw the request. A
slice-10 security review read all of this code and missed it, because nothing about `@Validated`
looks wrong.

**Be precise about what that was.** It was a log *flood*, not log *injection*. The logged text was
fixed — `accept.token: size must be between 0 and 256` and stack frames that do not vary with the
input — because the AOP proxy builds its exception message from the property path and the
constraint message only, and Hibernate Validator 9.1's `ConstraintViolation.toString` carries no
invalid value. The attacker controlled how often, not what. That makes it Medium on the public route
(audit burial, disk fill) rather than anything worse. This entry first said "attacker-chosen stack
trace"; the follow-up security review corrected it.

`DeviceController`'s own javadoc said *"a malformed one is a `400` naming the parameter."* It had
never been a 400. Nothing had ever sent a malformed handle.

**The control.** `ArchitectureTest.nothing_is_validated_at_class_level` fails the build if **any**
class is `@Validated`, directly or through a meta-annotation. Its first version only checked
`@RestController` classes for a direct annotation, and Spring's own lookup is wider than that — it
searches superclasses and meta-annotations — so a `@Validated abstract class ScopedController`, a
composed `@ApiController`, or a `@Validated` *service* would each have put the 500 back while the
rule stayed green. Each route also has an HTTP test sending one malformed value. Fixing four and
waiting for the fifth was not the answer.

**A second-order effect worth knowing.** Removing the annotation is not free on a route that has a
constrained parameter *and* a `@Valid` body. `POST /api/invitations/{token}/accept` has both, so
Spring now validates the body inside method validation, and it reaches `ApiExceptionHandler` as one
`ParameterErrors` rather than a `MethodArgumentNotValidException`. Mapped per parameter, a long
display name came back as `{"field":"body"}` where it had always said `{"field":"displayName"}`, and
the existing test asserted only the status, so nothing noticed. The handler now unpacks a body's own
field errors — field name and message, never the rejected value, since on that route the body holds
a password.

**The general lesson.** A constraint is only proven by sending something that violates it and
reading the status code. A green suite full of *valid* requests says nothing about what an invalid
one does — and the invalid one is the one an attacker sends.

## At `DEBUG`, Spring MVC truncates the body it logs, so a redaction test there cannot fail

**Symptom.** `ReportDisclosureIT` ran at `DEBUG` and passed. Then the redacted `toString` was
deleted from the two outermost report response records, and it still passed.

**What it is.** `AbstractMessageConverterMethodProcessor` logs `Writing [<body>]` through
`LogFormatUtils.formatValue(body, !traceOn)`, which cuts the text to 100 characters unless the logger
is at `TRACE`. A report's first 100 characters are its periods and its currency, so no figure ever
reached that line, redacted or not. **At `TRACE`, the whole body is printed**, and a record that
prints every component puts a household's income in the log.

There is a second trap. `application.yml` pins `com.budgetowl` to `INFO`, so setting only the root
logger to `DEBUG` never captures our own `log.debug` lines, and a figure logged by our code at
`DEBUG` goes unnoticed. An operator chasing a bug turns both on, and the test has to as well.

**The control.** `ReportDisclosureIT` captures at `INFO`, at `DEBUG` with `com.budgetowl` lowered
too, and at `DEBUG` with `org.springframework.web` at `TRACE`. Both sabotages, a logged figure and
the missing redaction, now fail it. Disclosure tests written before this one ran at `DEBUG` only,
so they share the blind spot for any response whose first 100 characters hold no secret.

**The general lesson.** Prove a disclosure test can fail by removing the control it guards, not by
reading that it ran.

*Added 2026-11-25 — slice 13 (reporting).*

## Spotless rewrites `\uXXXX` escapes in Java source to the literal characters

`CsvWriter`'s list of formula triggers was written `"=+-@\t\r＝＋－＠"`.
`mvn spotless:apply` (google-java-format) rewrote it to the four literal full-width characters,
`＝＋－＠`. Nothing broke, but a `sed` meant to sabotage the escaper by deleting `＠` then
matched nothing. The file was unchanged, the test passed, and the run read as "the test cannot
catch this" when it had never been tried.

Search for and edit the character as it now appears, and check that a sabotage actually changed the
file before reading anything into a green run.

*Added 2026-11-25 — slice 13 (reporting).*
---

## Hibernate's `@CreationTimestamp` ignores the application's `Clock`

**Symptom.** A generated fixture that read back goal responses differed on every run, although
`DemoFixtureIT` fixes the clock before it reads.

**Cause.** `@CreationTimestamp` and `@UpdateTimestamp` are stamped by Hibernate from the JVM's own
clock. They do not use the `Clock` bean `CoreConfig` provides and the fixture test replaces. Every
other date a response carries goes through that bean, so only `createdAt` and `updatedAt` move. The
debt fixtures never saw this because their responses carry neither field.

**Fix.** The goal scenario pins both to the demo instant before it compares
(`DemoFixtureIT.pinTimestamps`). No figure depends on them. Do not order anything a fixture prints
by them alone. The goal history orders by date first, then `createdAt`, then id, so ties fall to
the id.

*Added 2026-11-25 — slice 11.*

---

## `DemoFixtureIT.render` writes keys exactly as given, so a key may not contain a double quote

**Symptom.** The first generated goal fixture was not valid TypeScript. A key such as
`POST /api/goals/…/projection-preview {"monthlyAmount":"110"}` closed its own string literal.

**Cause.** `render` writes `"` + key + `"` with no escaping, which was safe while every key was a
method and a path.

**Fix.** Key a request body by a quote-free label rather than by its JSON. The goal previews use
`monthlyAmount=110&targetAmount=4000`, keys in alphabetical order, or `unchanged` for an empty body.
`DemoFixtureIT.previewLabel` builds it on one side and `mock-api.ts`'s `previewLabel` on the other.
`render` was left alone so the debt fixtures do not move.

*Added 2026-11-25 — slice 11.*

---

## `git checkout -- file` cannot undo a sabotage proof on a file git has never seen

**Symptom.** After proving two frontend tests could fail, the restore step reported nothing and
the sabotaged code was still there.

**Cause.** The files were new in this slice and not yet committed, so they were untracked. `git
checkout -- path` restores from the index, which had no copy. With its error sent to `/dev/null`,
it failed silently, and the shell went on as though the restore had worked.

**Fix.** Commit, or at least `git add`, before breaking anything on purpose. Then confirm the
restore by grepping for the sabotage, not by trusting the command's silence. This is the same class
as the other entries here about a shell construct that reports success it did not have.

*Added 2026-11-25 — slice 11.*

---

## `AmountText.parse` is not a safe backstop for text nobody validated

**Symptom.** Its Javadoc calls it the backstop for anything that arrives without a DTO `@Pattern`.
It is not one. It calls `new BigDecimal(text)`, which accepts exponent notation, and
`1E+10000000` passes its scale check and then costs about 4.4 s of CPU in `Money.of`'s `setScale`
(measured 2026-11-25). A file of 10,000 such cells is most of a day.

**Why nobody noticed.** Every JSON caller is protected by a DTO `@Pattern` that refuses the
exponent before `AmountText` sees it. Text from anywhere else — a statement file, a future CSV
export round-trip — is not.

**What to do.** Never hand untrusted text to `new BigDecimal(String)`. File import has its own
strict lexer (`ImportAmountLexer`, file-import.md rule 7) that refuses exponents, non-ASCII digits,
more than 15 integer digits and more than 4 decimals **before** a `BigDecimal` exists, and an
ArchUnit rule keeps `double`, `float`, `NumberFormat` and `DecimalFormat` out of the import
package. `AmountText` itself should refuse exponents and non-ASCII digits too; that is a follow-up.

**Fixed (#154).** `AmountText.parse` now refuses anything that is not plain ASCII decimal notation
before it builds a `BigDecimal`, and `AmountTextExponentTest` pins it. The rule above still holds
for any other place that reads an amount from text.

_Added 2026-11-25 — slice 12. Fixed 2026-12-24._

## Spring spools a multipart body to disk before any controller says no

**Symptom.** A route that only accepts JSON still writes an uploaded file to `java.io.tmpdir` when
somebody sends it as `multipart/form-data`. `DispatcherServlet` parses multipart eagerly, through
the `MultipartResolver` that Spring Boot registers by default, and Tomcat writes every part to
disk (the default file-size threshold is 0). The controller then answers `415` — after the file
was already written.

**Why a test did not see it.** The parts are deleted when the request ends, so a test that looks
for new files _afterwards_ passes with multipart on or off. Sabotage proved it: turning multipart
back on left `aMultipartUploadIsRefusedAndLeavesNothingOnDisk` green.

**What to do.** `spring.servlet.multipart.enabled: false` (application.yml) — no route in this API
takes multipart, and file import takes base64 inside JSON (ADR-0038). The test now also asserts
that **no `MultipartResolver` bean exists**, which is the control itself rather than its
after-effects.

_Added 2026-11-25 — slice 12._

## nginx buffers a request body to a temporary file, and deletes it before you can look

**Symptom.** nginx's default `proxy_request_buffering on` writes any body larger than
`client_body_buffer_size` to `client_body_temp` before proxying it. For a statement upload that
is the whole file, on disk, on the proxy — exactly what ADR-0038 forbids.

**Why a test did not see it.** The temporary file is removed when the request completes, so
"nothing in `/var/cache/nginx` afterwards" passes either way. Sabotage proved it.

**What to do.** `location /api/imports` sets `proxy_request_buffering off` and
`proxy_max_temp_file_size 0`. `tools/nginx-check.sh` checks the **error log**, where nginx says
"a client request body is buffered to a temporary file" at the moment it does it; that line must
never appear for an import.

_Added 2026-11-25 — slice 12._

## A `[value]` binding on a `<select>` loses to options that render after it

**Symptom.** `<select [value]="role">` with `@for` options inside showed the first option, not
`role`, when the options and the value arrived in the same change detection. The value was set
on the element before the matching `<option>` existed, so the browser had nothing to select and
fell back to the first.

**What to do.** Bind `[selected]="option === current"` on each `<option>` as well (the import
mapping does), or use a reactive form control, which re-applies its value when the options change.
A spec that reads the select's `.value` after render catches it; one that only reads the signal
does not.

_Added 2026-11-25 — slice 12._

## The UI mock's household section answers every `DELETE` with `204`

**Symptom.** A new `DELETE` handler added near the end of `tools/ui/helpers/mock-api.ts` was never
reached: undoing an import "worked" on screen, but the history still offered Undo, because the
household section's catch-all `if (method === 'DELETE') return 204` answered first.

**What to do.** Put a new feature's handlers **above** the household section (file import's are),
or match your path before any catch-all. When a mocked write seems to do nothing, log the calls
and the responses from the page — `calls` from `mockApi` shows which handler's answer came back.

_Added 2026-11-25 — slice 12._

## A logged debt payment carries a whole month of interest, so a small extra one raises the balance

**Symptom.** The check-in's debt choice said paying the $63 surplus to the Visa moved its payoff
month **later**. `DebtPaymentService` splits every logged payment as `interest = balance × APR ÷
12`: $117.94 on the canvas Visa, so a $63 payment had a principal of −$54.94 and the balance went
up. The payoff projection then charges the same month's interest again.

**What to do.** A payment that is an *extra* on top of the month's plan must not carry a month of
interest. The check-in's `CHECK_IN` payment is principal only (`weekly-check-in.md`, What slice 14
has built). A hand-logged extra payment still has the problem; it is a debt-plan known gap. When a
preview says paying more makes something later, suspect a double-counted period before the solver.

_Added 2026-11-26 — slice 14._

## An entity's `@Version` does not move if `updatedAt` is all that changed and the clock is stopped

**Symptom.** Answering a check-in must bump the draft's version, and the draft's only change is
`updatedAt`. Under the tests' stopped clock the timestamp was identical, Hibernate saw no dirty
field, and the version stayed put, so "whoever finishes has seen every answer" silently failed.

**What to do.** `CheckIn.touch(Instant)` moves `updatedAt` strictly forward by at least a
microsecond (PostgreSQL's resolution). Any entity whose version is the contract must change a
field that is guaranteed to differ, not one that usually does.

_Added 2026-11-26 — slice 14._

## Riverpod 3 retries a failed provider on its own, up to ten times

**Symptom.** A provider whose read throws is re-run with backoff by default, so one failed
request becomes several — against a server that is down, or that has already said `401`.

**What to do.** The app's `ProviderScope` and every test `ProviderContainer` pass
`retry: noRetry` (`mobile/lib/app.dart`). A failure is shown, and the person retries.

_Added 2026-11-26 — slice 15._

## On Android, Dart's TLS ignores user-installed CAs whatever the network security config says

**Symptom.** A self-hosted server whose CA was installed on the phone works in Chrome and fails in
the app as "certificate not trusted". `network_security_config.xml` governs the platform's Java
networking; `dart:io` reads the system store only.

**What to do.** Hand Dart the CAs, and trust **at most one per server**; never relax the check.
`MainActivity` reads the user-installed CAs (`KeyStore.getInstance("AndroidCAStore")`, aliases
starting `user:`) through the read-only `app.nightjar/trust` channel. Trusting all of them was
the first version and was wrong: the user store also holds whatever an employer's device
management pushed, which can inspect TLS. So the server is pinned when it is connected to —
nothing if the system roots verify it, else the SHA-256 of the one user CA that does — and the
transport trusts the system roots plus that CA alone (`PhoneTrustAdapter` in
`mobile/lib/core/http/http_adapter.dart`), re-reading the store on every return to the
foreground. Any failure means the system roots only. Never add a `badCertificateCallback` to
"fix" a certificate error — the guards refuse one. The channel needs checking on a device. Two
residuals: a CA already intercepting at connect time is the one pinned, and a system CA disabled
in Settings is still trusted (Dart reads the system directory itself).

_Added 2026-11-26 — slice 15; updated the same day in phase 2 (the channel), and again in round
2 (pinned to one CA per server)._

## Asynchronous file I/O stalls a widget test that only pumps

**Symptom.** A sign-out marker written with `await file.writeAsString(...)` left start-up on its
spinner and a sign-out half done in widget tests (`pumpAndSettle timed out`): real I/O completes
only when real time passes, and `tester.pump` does not let it.

**What to do.** For a few bytes on a session's critical path, use the synchronous calls
(`createSync`, `writeAsStringSync`, `deleteSync`); otherwise wait with `settleUntil`, which lets
real time through.

_Added 2026-11-27 — slice 15 phase 2, round 7._

## Two clean-up steps in one `try` means the first failure skips the second

**Symptom.** Round 5 moved sign-out's state change into a `finally` but left the token's removal
and the wipe in one `try`: when secure storage refused to delete the token, the revoke and the
whole wipe were skipped, and the screen still said signed out, with the token, cache and key on
the phone.

**What to do.** Give each independent clean-up step its own `try`, then check the outcome that
matters (here: is the token still stored?) before saying the job is done.

_Added 2026-11-27 — slice 15 phase 2, round 6._

## A `FutureProvider` answers from its cache: invalidate it after changing what it reads

**Symptom.** A test set `TestPhone.temporaryDirectoryFails` after start-up and expected the next
wipe to meet the failure. It never did: `temporaryDirectoryProvider` had resolved at start-up and
kept its value, so the test passed with the fix removed.

**What to do.** After changing what a resolved provider reads, `container.invalidate(provider)`
before acting, and prove the test fails with the fix removed.

_Added 2026-11-27 — slice 15 phase 2, round 5._

## Helper scripts in a shared scratchpad: run Python with `-I`

**Symptom.** `python3 script.py` failed inside `import pprint` with a traceback from someone
else's `inspect.py`: Python puts the script's directory first on `sys.path`, and the scratchpad
is shared with other agents' scripts, so a file there shadowed the standard library.

**What to do.** `python3 -I` (isolated: no script directory, no user site) for any helper run from
a shared directory, and never name a helper after a standard module.

_Added 2026-11-27 — slice 15 phase 2, round 5._

## `dart format lib` reformats the generated strings, and the generator check then fails

**Symptom.** `generators_test` ("the ARB and the lookup are what tools/mobile-l10n.sh generates")
failed after a change that touched no string: `lib/l10n/message_lookup.g.dart` had been run
through `dart format` along with the code, and the generator writes it differently.

**What to do.** Format the directories you changed, never `lib/l10n/` (the gate's format step
excludes it). If it happened, run `tools/mobile-l10n.sh` again.

_Added 2026-11-27 — slice 15 phase 2, round 4._

## Write Unicode ranges in Dart as code points, not `\u` escapes, when an agent edits the file

**Symptom.** A regex meant to strip direction overrides held the literal U+202A–U+202E characters,
not their escapes, after an agent edit; the analyzer flagged
`text_direction_code_point_in_literal`.

**What to do.** Compare runes with integer literals (`0x202A`) and build characters with
`String.fromCharCode`, as `cleanCaName` and `isolated` do; in tests, `String.fromCharCodes`.

_Added 2026-11-27 — slice 15 phase 2, round 4._

## Dio runs interceptors asynchronously, so "sent" is later than the call

**Symptom.** A test meant to hold a slow `/api/auth/me` across a sign-out passed with the fix it
proved removed: the request had not yet reached the auth interceptor when `signOut()` took the
token, so it went out with no token at all and got another answer.

**What to do.** A test of a request in flight waits until the adapter has seen it (count the
adapter's requests), then acts. In app code, never assume the token a request will carry is the
one held when the call was made: the interceptor reads it when it runs.

_Added 2026-11-26 — slice 15 phase 2, round 3._

## A TLS test that switches servers behind one origin must not use keep-alive

**Symptom.** A pinning test that pointed one origin at a second server failed now and then as
"unreachable": the client reused a keep-alive connection the test's front had just cut.

**What to do.** Behind a switching front, have the server close each connection
(`response.persistentConnection = false`); test keep-alive on its own, against a direct server.
Run a socket test 20 times before believing it (`mobile/test/core/user_trust_test.dart`).

_Added 2026-11-26 — slice 15 phase 2, round 2._

## Uri.parse is not a validator, and `Uri.origin` throws

**Symptom.** A stored token origin of `''` or `owl.lan` hung the phone on its starting spinner:
`Uri.parse('')` and `Uri.parse('owl.lan')` both succeed (a relative path), and `.origin` then
throws `StateError` inside an unawaited start-up that nothing caught. `Uri.tryParse` alone does
not help: it returns the same parsed relative URI.

**What to do.** Check the scheme is `http` or `https` and the host is not empty before calling
`.origin` (`TokenStore.originOf`), and treat anything else as a value storage was not trusted to
hold. A future run with `unawaited`/`scheduleMicrotask` needs its own `catch`, or its failure is
invisible.

_Added 2026-11-26 — slice 15 phase 2._

## A public write from a client with no cookie jar still needs the CSRF pair

**Symptom.** The phone's `POST /api/setup/first-user` and invitation accept came back `403`:
public, but CSRF-protected for the web, and a bearer client keeps no cookies.

**What to do.** Read `XSRF-TOKEN` from the `Set-Cookie` of a fresh `GET /api/setup/status` and send
it as both `X-XSRF-TOKEN` and `Cookie: XSRF-TOKEN=…` (`csrfForPublicWrite` in
`mobile/lib/core/session/session.dart`). `DemoFixtureIT` records exactly that exchange.

_Added 2026-11-26 — slice 15._

## The flutter and dart tools phone home unless told not to

**Symptom.** A mobile test run logged around 200 refused proxy connections to `www.google.com`.
Nothing in the app or its dependencies makes them: it is the `flutter` and `dart` command-line
tools' own usage reporting, which is on by default on a fresh machine or CI runner.

**What to do.** Every repo script that runs them exports `FLUTTER_SUPPRESS_ANALYTICS=true` and
`DART_SUPPRESS_ANALYTICS=true` (`tools/verify.sh`'s mobile stage, `tools/mobile-*.sh`,
`tools/promo.sh`), and CI's workflows set both; `tools/verify.sh` fails a script that runs either
tool without them (0.9.0). `flutter --disable-analytics` is per machine and cannot be committed, so
on a machine you work on, also run `flutter config --no-analytics` and `dart --disable-analytics`
once (CONTRIBUTING.md says so).
ADR-0016: nothing we ship or run may report to a service on anyone's behalf.

_Added 2026-11-27 — slice 15._

## A locking query hands back the entity you already loaded, unlocked state and all

**Symptom.** A check-in completion read its debts for the picture, then locked them with a Spring
Data `@Lock(PESSIMISTIC_WRITE)` finder and decided against a paid-off flag from before the wait.
The `SELECT … FOR UPDATE` did run and did wait. But the persistence context already held those
entities, so Hibernate returned the managed instances as they were first loaded and threw away the
fresh row.

**What to do.** Lock the row by id, then refresh the entity. `DebtLocks` runs a household-scoped
native `SELECT id … FOR UPDATE`; when it returns nothing the debt is not there (it may have been
deleted by the very transaction this one waited for), and when it returns the id the row is held,
so `entityManager.refresh(entity)` re-reads it as committed. `DebtLocks` also sets `SET LOCAL
lock_timeout` so the wait is bounded.

Two tempting alternatives fail. `entityManager.refresh(entity, PESSIMISTIC_WRITE)` locks and
re-reads in one step, but when the row was deleted while it waited it throws
`EntityNotFoundException`, and Hibernate marks the whole transaction rollback-only on the way out:
catching it does not save the request, which ends as a `500`. `em.lock(entity, PESSIMISTIC_WRITE)`
compares the `@Version` and fails with a stale-state error instead of reading the new state.
`DebtLockingIT.a_completion_decides_against_the_debt_as_it_is_once_locked…` and
`DebtLockingIT.a_debt_deleted_while_a_payment_waits_for_it_is_a_404` are the proofs.

_Added 2026-11-27 — ADR-0043, rounds 3 and 4._

## CI's UI run uses Chromium's headless shell, and a click leaves the button under it hovered

**Symptom.** `admin.spec.ts`, "turning the provider off is confirmed", failed in CI, run after run and
retry after retry, with one axe finding, on the phone viewport in the dark theme only:
`.btn-danger`, contrast 1.2:1 (`#643312` on `#413024`). Locally, `tools/ui-check.sh` passed.

**Why.** Two things had to line up. The phone layout puts the dialog's "Turn it off" button where
the Save button that opened it was, so the pointer Playwright left there hovers it. And CI runs
Playwright's default headless browser, `chromium_headless_shell`, which applies that `:hover`; the
container's pre-baked full Chromium (`helpers/browser.ts` picks it through
`PLAYWRIGHT_BROWSERS_PATH`) did not. The hover rule then set the text to `--color-accent-800`, a
light-theme ramp step that is near-black brown on the dark theme's tint.

**What to do.** A colour that must change with the theme is a role token in `tokens.css`, set in
all three theme blocks, never a ramp step in a component rule (`--color-accent-text-hover` then;
from 0.9.0 `tools/token-roles-check.sh` fails the gate on a component that reads a ramp).
To see what CI sees, run the suite against the shell:
`UI_CHROMIUM_PATH=$PLAYWRIGHT_BROWSERS_PATH/chromium_headless_shell-*/chrome-headless-shell-linux64/chrome-headless-shell CI=1 tools/ui-check.sh …`
(expand the glob first). That reproduced this failure exactly.

_Added 2026-11-28 — fixing CI on PR #7._

## A test that walks the system temp folder must expect directories it cannot open

**Symptom.** `import_test.dart`, "the statement is never written to the phone", passed locally
and failed in CI's Mobile job with `PathAccessException: Directory listing failed, path =
'/tmp/systemd-private-…-ModemManager.service-…' (Permission denied)`.

**Why.** The test searches the phone's folders and `Directory.systemTemp` for any trace of the
statement. A recursive `listSync` throws at the first subdirectory it may not list. The runner
runs tests as an ordinary user, and its `/tmp` holds root-only `systemd-private-*` folders; this
container runs as root, which may list everything, so it never saw the failure.

**What to do.** Walk the tree yourself and skip a subdirectory that refuses listing (the test's
own process can list whatever it creates), but never skip the roots (`filesUnder` in
`import_test.dart`). To reproduce as root, drop the capabilities that bypass permissions and
point `TMPDIR` at a folder holding a `chmod 700` subdirectory owned by `nobody`:
`setpriv --inh-caps=-dac_override,-dac_read_search --bounding-set=-dac_override,-dac_read_search flutter test …`.
In this container Flutter then needs a root-owned copy of the SDK (`PATH` pointed at it),
because the stock one is owned by `ubuntu` and Flutter writes into its own cache on start.

_Added 2026-11-28 — the first CI runs of the Mobile job._

**Second cause (2026-12-05): other tests' files in the shared temp folder.** Under a full
`tools/verify.sh mobile` the same test failed now and then and passed alone. Other test files
running in parallel write the same fixture statement into `Directory.systemTemp`, and the test
found them. It now runs inside `IOOverrides.runZoned(getSystemTempDirectory: …)` with a temp
folder of its own, and scans that plus the phone's temp, cache and support folders. A test that
asserts "nothing was written to temp" must own its temp folder, never scan the shared one.

## Fixture recorders: rows that tie on the sort key come back in random order

Entities get random UUIDs, and the demo is seeded through the API. So any query that breaks a
tie with `id` (same-day transactions ordered `date desc, id desc`, check-in items) returns tied
rows in a different order on every run. A committed fixture then fails compare mode at random,
locally and in CI. Where a natural key exists, the product sorts by it: same-day paychecks sort
by income name. Where none exists, the recorder's `orderTiesByCanonicalId` (`DemoFixtureIT`)
puts tied rows in the server's own direction under their canonical ids. Never splice a fixture
by hand to keep an old order: the next run flips it back.

_Added 2026-11-29 — PR #44's Backend check._

---

## A trigger's `RAISE ... CONSTRAINT = 'name'` is not in the exception's message

**Symptom.** A test asserting `hasMessageContaining("ck_card_item_payments_not_over")` on a
`JdbcTemplate` insert failed although the trigger refused the row exactly as written.

**Cause.** The name travels in the server error's `constraint` field, which
`RedactedThrowable.violatedConstraint` reads and `ApiExceptionHandler` branches on. Spring's
message carries only the `RAISE` text.

**What to do.** Branch on the constraint name through `violatedConstraint` (V25's card triggers map
to `card-item-paid` and `card-payment-allocated` that way); in a JDBC test, assert on the `RAISE`
text instead.

_Added 2026-11-29 — money-flow step 2._

---

## V24 and V25 were edited in place before release: reset a database that ran the old ones

**Symptom.** The backend refuses to start on a dev database or an old worktree with `Validate
failed: Migrations have failed validation` and a checksum mismatch for version 24 or 25.

**Cause.** `V24__debt_types.sql` and `V25__card_items.sql` were changed in place while 0.5.0 was
still unreleased, which the append-only rule allows only because no live instance had run them. A
database that ran the earlier text records the old checksums, and `validate-on-migrate: true`
(`application.yml`) refuses the mismatch rather than guess which text is right.

**What to do.** Reset that database (drop the dev volume, or `flyway clean` on a throwaway one)
and let it migrate from scratch. Never `repair` it: that stamps the new checksum over a schema
built from the old text. Never edit a migration once it is in a release.

_Added 2026-11-29 — the debt projection batch's audit follow-up._

---

## A fixture recorder must never read the real clock

**Symptom.** `MobileAccountsFixtureIT` (cards) and `MobileWeeklyFixtureIT` (import) passed on
the day they were re-recorded, 2026-11-30, and failed in compare mode on every other day. They
failed locally and in CI. `DemoFixtureIT`'s debt fixture had the same leak with no date anywhere
in its diff: the Visa's interest/principal splits moved.

**Cause.** The stories ran at real time, apart from Home's reads. "Add to debt plan" took the
debt's balance date from today, and so did its payoff months and pace. Home's check-in week in
the import story was today's week. Logging a debt payment splits it against today's balance
(`DebtPaymentService.log`, a known gap), so a payment seeded at real time records different
arithmetic every day. A date literal is not the only possible leak: grep finds `"2026-11-30"`,
but it will not find a split that depends on the day.

**What to do.** Seed only what needs real time: tokens and invitations, because their
`expires_at` must not come before the database's `created_at`. Then
`clock.moveTo(DemoFixtureIT.DEMO_TODAY)` before anything is seeded or read. Move the clock a
second on before each payoff-plan change, because snapshots are unique on `taken_at`. To prove a
recorder is clean, shift the `SettableClock`'s real-time base by some days in a local,
uncommitted run. Pass `-Dbudgetowl.security.session.absolute-timeout=1000d`, because web
sessions are created at real time. Re-record with `-Dfixtures.write=true`: `git diff` must stay
empty.

_Added 2026-11-30 — the fixture recorders that broke CI the day after they were recorded._

- **CI downloads Java dependencies from Google's Maven Central mirror** (2026-12-03). Maven Central
  answers GitHub runners with 429 at busy times, so `tools/ci/use-central-mirror.sh` points Maven and
  Gradle at `maven-central.storage-download.googleapis.com` first. Gradle artifacts are still checked
  against `mobile/android/gradle/verification-metadata.xml`, whatever host served them. Maven's
  `--strict-checksums` only catches corruption: the `.sha1` comes from the same host, so for the
  backend the mirror is a trusted party, as Central was. Accepted for CI only. Release builds and
  the owner's server (`MAVEN_MIRROR_URL` unset) still fetch from Central.

- **Every workflow that runs Gradle or Maven needs `tools/ci/use-central-mirror.sh`, the release APK build included.** The 0.6.0 APK build failed on a Maven Central 429 because only `ci.yml` had the mirror. A workflow dispatched on a tag runs the workflow file *at that tag*, so a fix to the workflow cannot rescue a release already tagged: re-run its failed job, or ship the next patch.

## An Idempotency-Key belongs to the request it was first sent with, so the client derives it from the request

**Symptom.** Reusing one key "for the screen" across a retry works until the person edits the amount
between the failure and the second tap: the same key now carries a different body and the server
answers `422 idempotency-key-reused`. Making a fresh key for every tap fails the other way, and a
dropped connection records the payment twice.

**What to do.** Both clients key an action by method, URL and body (`IdempotentWrites` on the web,
`IdempotencyKeys` on the phone): the same request sent again keeps its key, an edited form gets a new
one, and a success forgets it. Mark a request as covered only where ADR-0063 lists it; a key on a
request the server does not annotate is ignored, but a hidden "key every POST" interceptor would
silently swallow two deliberate identical payments.

**The phone's gate costs a read.** There is no capability flag, so the phone decides from
`GET /api/release-notes` (`serverHasReleaseAfter(versions, '0.6.1')`). Reading the screens'
`releaseNotesProvider` for it does not work: it is `autoDispose` (a read from a writer is gone before
it answers) and refreshes on every write. `ApiClient` asks once per launch instead and sends no key
until it has a yes. A covered write waits for that read (up to 5 s) rather than going without a key; only a failed or timed-out read means no key.

_Added 2026-12-05 — #55 clients._

## Apache HttpClient 5 logs secrets at DEBUG, and closing a response drains it

(2026-12-23, bank connections.) `org.apache.hc.*` writes the request line, the `Authorization`
header and whole bodies at `DEBUG`. A level in `application.yml` is undone by one environment
variable, so `HttpClientLogSilencer` drops everything below `WARN` with a Logback turbo filter.
Closing a response reads the rest of its body, and after `request.cancel()` it throws instead:
`SimpleFinHttpClient` closes the client (`CloseMode.IMMEDIATE`) and never the response.

## Maven Central answers a cloud machine's Gradle with 429

(2026-12-24, #119.) `flutter build apk` on a cloud session failed with `429 Too Many Requests`
from `repo.maven.apache.org`; Maven itself was fine. Point Gradle at Google's mirror of Central with
a machine-local init script (`~/.gradle/init.d/`, never in the repo) that **rewrites the Central
URL in place** in each repository list. Adding the mirror as a new repository instead breaks the
build twice over: `settings.gradle.kts` prefers settings repositories, and a plugin marker POM
fetched from a different repository than the one `verification-metadata.xml` recorded fails
dependency verification. With the rewrite, the debug APK builds and verification passes.

## A change to `upgrade.sh` does not run during the upgrade that brings it

Bash keeps reading the old file after `git checkout` replaces it, so a new step in `upgrade.sh`
first runs on the following upgrade.

## Parallel branches with reserved migration numbers must merge lowest first

(2026-12-23, 0.7.0.) Flyway runs in order and `outOfOrder` is off. When branches reserve version
numbers ahead of time (bank `V68`/`V69`, investments `V74`/`V75`), an install that has already
applied a higher version refuses a lower one it has not seen ("Detected resolved migration not
applied to database") and the app does not start. Merge and ship them together, or renumber the
later-merged branch above the highest released version before it reaches `main` (bank's `V80` was
renamed `V69` for this reason). Never turn on
`outOfOrder` to paper over it: the lower migration would run after schema it did not expect.

## The nightly secret scan reads all history; the pull-request scan reads only new commits

(2026-12-24, #109.) gitleaks on a pull request scans that pull request's commits, so a finding in
an older commit, or one a merge brings in, first fails the nightly run on `main`. Generated planner
`itemKey`s (`bill.bill-rent.2026-07-01`) trip `generic-api-key`; `.gitleaks.toml` exempts exactly
that line shape in `mobile/test/fixtures/*.generated.json`, for that rule only, so regenerating a
fixture never needs a new entry. A made-up key in a hand-written test does: read it, then list its
fingerprint (`commit:file:rule:line`, printed by the failing run) in `.gitleaksignore` with why.
Better, write test keys that do not look like keys. CI runs gitleaks 8.24.3, and
`tools/gitleaks-check.sh --selfcheck` (CI's secret-scan job, and verify.sh when gitleaks is installed)
proves the exception merges with the default rule and stays narrow. To run it here:
`go install github.com/zricethezav/gitleaks/v8@v8.24.3`.

## A dev server started for a UI run must be stopped by its process group

(2026-12-24.) `( npm start ) &` then `kill $!` stops only the subshell: npm's `sh -c ng serve` and
`ng serve` live on, reparented to init, still serving the port and still holding every descriptor
they inherited. One started by `userguide-capture.sh --serve` under `flock /tmp/budgetowl-ui.lock`
kept the lock for an hour and served its worktree's build to other worktrees' `--serve` runs, which
found the port already answering. `tools/dev-server.sh` starts the server with `setsid` and stops the
whole group (`kill -- -PGID`), and both UI scripts refuse to start over a port that already answers.
`tools/dev-server.sh --selfcheck` proves it, in verify.sh.

## Two `SecretSealer` callers must not share an AAD shape

(2026-12-24, notifications, ADR-0074.) The bank credential's AAD starts with the ASCII purpose
`budgetowl:bank-credential` and a provider byte. A second kind of sealed secret under the same key
uses `SecretBinding`: a leading `0x02` and a length-prefixed purpose, so no binding's AAD can equal a
bank AAD and one purpose's ciphertext never opens as another's. Add a purpose there; never reuse
`SecretContext` for something that is not a bank credential.

## A symlinked `node_modules` in a worktree is not ignored

A worktree can borrow the main checkout's `node_modules` with a symlink. `frontend/`'s is ignored,
but `tools/ui/`'s shows as untracked, because a pattern ending in `/` matches only a directory.
Exclude it when adding (`git add -A -- . ':!tools/ui/node_modules'`), and never commit the link.

## The gate never tests "whatever answers on :4200"

`tools/verify.sh` used to run the live UI checks against any app already answering on port 4200.
With several worktrees on one machine, that was often another checkout's build — the gate then
passed or failed on code it was not checking. It now uses a running app only when `UI_BASE_URL`
names it, and otherwise starts this checkout's own server under `flock /tmp/budgetowl-ui.lock`
(override with `UI_LOCK`), so it waits its turn instead of borrowing someone else's.

## A credential in a URL reaches the log three ways, and a level stops none of them

(2026-12-24, #157.) An invitation token is in the path of `/join/<token>` and
`POST /api/invitations/<token>/accept`. It reached a log by: Spring's `FilterChainProxy` and
`DispatcherServlet` request lines at `DEBUG`; nginx's default access log, at its normal level, which
writes every path and every `Referer`; and the `Referer` itself, because `location = /index.html`
had its own `add_header` and so dropped the server's `Referrer-Policy` (nginx inherits `add_header`
only into a location that has none). A redacted `toString` or a pinned level fixes none of these.
`CredentialPathLogFilter` drops the API's lines and `frontend/nginx.conf` logs a redacting format;
a new credential-bearing path must be added to both, with a test at `DEBUG`. Any new `add_header`
in a location must repeat the security headers it needs.

## A connections key added to `.env` replaces the one the server made

(2026-12-25, #158, ADR-0077.) `BUDGETOWL_CONNECTIONS_KEY` wins over the server's own key file. So
once a server has made its key (`/var/lib/budgetowl/keys/connections.key`, the `budgetowl-keys`
volume), adding a key to `.env` does not add a second key: it replaces the first, and every bank
connection and notification destination sealed under the file's key reads `KEY_UNAVAILABLE` until
the line is removed. That is why `deploy/upgrade.sh` stopped adding one. To move a managed key into
`.env`, copy the file's content, not a new `openssl rand`. The server logs a warning when both are
there. Two smaller traps met on the way: `/proc/self` is a symlink, so its owner (the process's uid)
must be read following links; and `docker compose down -v` now deletes the key with the database.

## The shared test Postgres runs out of connections

Spring caches every distinct test context, and each keeps its own Hikari pool open against the one
container in `PostgresTestBase`. With Postgres's default `max_connections=100`, a full
`mvn verify` failed late with *"FATAL: sorry, too many clients already"* in whichever ITs started a
new context then (the bank ITs and `ApplicationIT`), not in the tests that caused it. The container
now starts with `max_connections=400`, room for the 32 contexts the cache holds. A new test that
needs its own context should also keep its pool small (`spring.datasource.hikari.maximum-pool-size`), as the bank tests do.

## A skipped required check counts as passing

GitHub treats a required status check whose job was **skipped** as satisfied. Splitting a suite
into shards behind one required name (ADR-0084) invites exactly that: an aggregate with the default
`if: success()` is skipped when a shard fails, and the pull request shows the required check as
green. So `Backend`, `UI validation` and `Mobile` run `if: always()` and then fail unless every job
they need finished as `success` (`node tools/ci/shards.mjs require-success`); `skipped` and
`cancelled` fail too. `tools/workflow-check.sh` refuses an aggregate that drops either half.

*Added 2026-12-26 — #171.*

## JaCoCo skips, and the build passes, when there is nothing to measure

`jacoco:check` with no `target/classes` or no execution data logs *"Skipping JaCoCo execution due
to missing classes directory"* (or *"…execution data file"*) and exits 0: the coverage floor reads
as met because nothing was measured. Data recorded against different class files is the same
story with a warning: those classes count as uncovered. Neither happened while one `mvn verify`
produced both; merging shards' data in another job makes both possible. `tools/verify.sh` runs the
check through `jacoco_gate`, which fails on either message.

*Added 2026-12-26 — #171.*

## `flutter test --total-shards` splits the tests inside every file

package:test shards by test, not by file: each shard loads every test file and runs a slice of
each one's tests. Every shard therefore compiles and starts all 167 files. CI's mobile shards
pass each shard its own list of files instead (`tools/ci/shards.mjs pick mobile`), and record what
ran with `--file-reporter json:` so the Mobile job can prove each file ran exactly once.

*Added 2026-12-26 — #171.*

## The Angular CLI reports usage to Google once anyone accepts its prompt

`ng` asks on a terminal whether to share usage data and, on a yes, records an id and sends to
`www.google-analytics.com` from then on; `frontend/angular.json` now says `"analytics": false` and
verify.sh, `tools/dev-server.sh` and CI set `NG_CLI_ANALYTICS=false` (ADR-0016). *Added 2026-12-26.*

## Two GitHub runners can differ by half again in speed

In the second sharded run, one backend shard ran every class about 1.7 times slower than the same
classes ran elsewhere, and `Backend checks` spent four minutes in `actions/checkout`. Neither was
the code. Weighting cannot fix a slow runner, so `tools/ci/shards.mjs timings` keeps each unit's
fastest run, and more, smaller shards limit what one slow runner costs. Downloading a run's
artifacts from a cloud session goes through `productionresultssa<N>.blob.core.windows.net`, and `N`
changes from run to run, so the environment may need another host allowed. *Added 2026-12-26.*

## On the phone, a `wght` font variation beats `fontWeight`

(2026-12-26, phase 0 of the warm redesign.) On this Flutter engine a `FontWeight` sets a variable
font's `wght` axis by itself, and an explicit `FontVariation('wght', …)` in the same style wins over
it. The 0.8.0 `typeface()` set both, so every `style.copyWith(fontWeight: FontWeight.w600)` on a
theme style drew at the base weight, and nobody saw it: the bolds were simply missing. Measured with
`TextPainter` widths: Nunito at `FontWeight(750)` plus a 450 variation lays out exactly as 450.
`typeface()` now sets the weight with `FontWeight(weight)` only and keeps variations for the axes a
weight cannot reach (Fraunces' `SOFT`, `WONK`, `opsz`). Also: the Nunito file's default instance is
ExtraLight (200), so a style with no weight at all is 400 only because `FontWeight` defaults to it.

## The phone's shell must not change its body's height

(2026-12-27, phase 1 of the warm redesign.) `StatefulShellRoute.indexedStack` keeps every place's
pages alive offstage. When the shell drew the place tabs above `shell` and dropped them on a page
without tabs, the body grew by the strip's height, the offstage branches were laid out again, and a
loading spinner started there kept its ticker running: `pumpAndSettle` timed out in two money-flow
tests, and on a phone it would have been a frame scheduled forever. Each tab's route now draws its
own strip (`TabbedPage` in `lib/core/routing/shell.dart`), so the shell's body is the same height on
every page. Anything else the shell adds above or below the branches has to keep that true.

## Regenerating phone fixtures reshuffles rows that share a date

(2026-12-27, phase 3 of the warm redesign.) `-Dfixtures.write=true` rewrites every exchange, and the
ledger's order for rows on the same `date` is not stable between runs, so a regeneration that only
adds two reads shows tens of thousands of changed lines and reorders rows other tests may expect.
Do **not** append by hand to keep the diff small: the fixture checks compare the whole file as a
string, so appended exchanges (out of the recorder's order) fail `the_committed_*_fixtures_are_what
_the_application_returns` in CI. Regenerate every fixture IT with `-Dfixtures.write=true`, then
prove the churn is order only: key each exchange by state, method, path, auth and request, and
compare the old and new responses with lists sorted. Then run the ITs once more without the flag
to see that the output is stable. Also:
a recorder that reads "today" must use `DEMO_TODAY`, never `clock.instant()`. Some fixture ITs
follow real time, so their month comes out as the month the run happened in. Testcontainers needs a
running Docker daemon; in a cloud session, start `dockerd` first. *Added 2026-12-27.*
A merge of two branches that both regenerated the fixtures can auto-merge without a conflict and
still be wrong: the same request ends up recorded twice with two answers (one with a field the other
branch's server had not added yet), and `FixtureServer` refuses the file (`answers ... two different
ways`), failing hundreds of phone tests at once. Regenerate after the merge; never pick sides by hand.
Only the mobile methods need `-Dfixtures.write=true`
(`-Dit.test='com.budgetowl.api.DemoFixtureIT#the_committed_mobile*,com.budgetowl.api.Mobile*FixtureIT'`),
which leaves the web's `tools/ui/fixtures` alone. *Added 2026-12-27.*
A recorder that walks a ledger page must not record in the page's order either: same-date rows are
ordered by their random ids, so "every payee in order of first appearance" changed between runs and
failed the committed-file check about one run in two. `readPayeeHistories` sorts by payee name.
*Added 2026-12-28.*

## A bare Logback `LoggerContext` in a test has no MDC adapter

A `new LoggerContext()` built by hand in a unit test (as `DatabaseLogAppenderTest` does) has no MDC
adapter until one is set, so `ILoggingEvent.getMDCPropertyMap()` throws. `DatabaseLogAppender`
catches that as an unreadable event and **counts it dropped**, so the test sees nothing stored and
no error. Call `context.setMDCAdapter(new LogbackMDCAdapter())` before logging through it.
*Added 2026-12-27 — ADR-0090.*

## The test suite's application contexts share one Logback context, so log ITs re-install capture

Spring's test context cache keeps several application contexts alive at once, and they all log
through the one JVM-wide Logback `LoggerContext`. `LogCaptureInstaller.install()` replaces any
appender of the same name on root, so whichever context installed last owns capture, and every
line is written through *that* context's repository. An IT that reads stored lines (`LogsIT`) calls
`capture.install()` in `@BeforeEach` to get its own context's writer; without it, the lines it
expects are written, or not, by another cached context's appender. *Added 2026-12-27 — ADR-0090.*

## Never leave Flyway gaps across parallel branches

Never leave Flyway gaps across parallel branches — the live instance refuses a lower version once a
higher one ran; renumber at merge. Admin → Logs was numbered `V100` "clear of" release 0.8.2's `V97`;
had `V100` shipped first, an instance that ran it would refuse `V97` ("Detected resolved migration
not applied to database") and stop starting. It was renumbered `V98`/`V99` to follow `V97`, which
merges first. Pick the next number after what the branch that merges first adds, and renumber at
merge when the order changes. See also "Parallel branches with reserved migration numbers must merge
lowest first" above. *Added 2026-12-27 — ADR-0090.*

## A streamed response re-runs the security chain, and a bearer request has no session to come from

A `StreamingResponseBody` (the log download) finishes with an `ASYNC` dispatch of the same request,
and Spring Security authorizes every dispatch type. A session request's context is read back from
the session; a bearer request's is in no session, and `OncePerRequestFilter` skips async dispatches
by default, so the continuation was unauthenticated and the phone's download was cut off mid-chunk
(`LogsIT.a_phone_downloads_the_log_streamed_whole_as_text_and_as_json` found it; the session tests
all passed). `BearerTokenAuthenticationFilter.shouldNotFilterAsyncDispatch()` returns `false`, so the
token is looked up again on that dispatch. Do not answer it with a `permitAll` for `ASYNC`. Any new
streamed or async route needs a bearer test. *Added 2026-12-27 — ADR-0090.*

## A branch-deletion check that restores old mtimes leaves Maven running stale classes

What happened: a mutation (branch-deletion) check deleted a branch, ran the ITs, then put the
file back by moving the saved copy into place. The moved copy kept its old modification time,
older than the class just compiled from the mutated source, so the next build said "Nothing to
compile" and the full gate ran the mutated `CheckInCompletion` class: one IT failed with a double
payment the code did not have (0.8.3, round 4 on ba28a2a2).

Why: Maven's stale-source check compares timestamps, not contents.

What to do: restore by writing the file afresh (or `touch` it after restoring), and run
`mvn clean` before any gate that follows a mutation check. *Added 2026-12-28.*

## An upgrade IT that lists migration versions by hand breaks on the next migration

What happened: `UpgradeFrom0611IT` and `LogsUpgradeIT` asserted the applied versions as a typed
list ("68", "69", "71" … "99"). 0.8.3 added `V100`, both failed in CI, and a money fix waited on a
test that had nothing to do with it (#195).

What to do: assert against `UpgradeDatabase.migrationVersionsFrom(n)`, which reads the migration
files on the classpath. The numbers never used (`V29`, `V33`–`V39`, `V70`, `V86`) are absent there
too; say so with a `doesNotContain` if the gap matters to the test. *Added 2026-12-29.*

## A user-guide capture merges every committed manifest part, not only yours

What happened: `userguide/images/.manifest-parts/` holds 157 committed part files from earlier
runs. `tools/userguide-capture.sh --grep <one guide>` ends with `mergeManifest()`, which folds
**all** of them into `manifest.json` and deletes the folder, so a one-guide capture showed 157
deletions and a 600-line manifest diff (#196). `tools/userguide-mobile.sh` likewise re-copies every
phone shot whose golden has drifted.

What to do: after a capture for one guide, restore `.manifest-parts/` and `manifest.json` from
`HEAD`, add only your guide's entries to the manifest, and restore any other guide's images the
copy touched. The nightly job owns the rest. *Added 2026-12-29.*

## A phone `Overline` draws its text in capitals

What happened: a widget test looked for `find.text('Give it a category')` and found nothing:
`Overline` (`shared/widgets/screen.dart`) renders `text.toUpperCase()` (#196).

What to do: find a section heading with `find.text(l.key.toUpperCase())`. *Added 2026-12-29.*

## A new read the phone makes is a miss in every widget test that predates it

What happened: 0.10.1's debt screens read `GET /api/debts?includeArchived=true` (Show archived,
Follow the linked card). No recording has it, so every debt and accounts widget test would have
failed on an unrecorded request, though nothing about those screens had changed.

What to do: teach `test/support/fixture_server.dart` a fallback that says what the server would
answer for the recorded households, as it does for `includeArchived=true` (the plan's own list: none
of them has archived a debt), and answer the new states a test needs by hand in a `*_shape.dart`.
Record the read in the backend's fixture generator when a CI round is available. *Added 2026-12-30.*

## Docker's build cache grows with every upgrade, and nothing removes it

What happened: `deploy/upgrade.sh` runs `docker compose build --pull` on every upgrade, and each
build adds to Docker's build cache. On the classic image store, it also leaves the replaced images
behind as dangling `<none>` images. Docker removes neither by itself. On one real install the build
cache reached 21.6 GB, the disk filled, Postgres stopped, and the 0.10.1 upgrade left the app down.
A second install had 16 GB.

What to do: `upgrade.sh` now checks free space before the backup, and cleans up after a healthy
upgrade (`check_disk_space` and `clean_up_after_upgrade` in `deploy/lib.sh`; deployment.md rules
26a and 28a). Three things surprised us:

- `--reserved-space` on its own keeps **nothing**, and from Docker 28 `--keep-storage` is an alias
  of it. Cap the cache with `--max-used-space`, and fall back to `--keep-storage` only on 24 to 27.
- Cache that a dangling image still holds cannot be freed. Prune the images first.
- dockerd mounts its data root onto itself, so compare disks by device, not by `df`'s mount point.

Never reach for `docker system prune`, `--volumes` or `-a` to free space here: the database is in a
volume. *Added 2026-12-30.*

## BillService cannot hold the goal engine or the transfer service in its constructor

`TransferService` reaches `CardPaymentEffects`, which holds `BillService`; `GoalService` holds
`TransferService`. So anything `BillService` holds by constructor that reaches either one is a
bean cycle, which Spring Boot refuses at startup, and no unit test starts the context to notice:
only CI's integration tests would. Saving up for a bill (#212) needs both, so `SaveUpFunds` holds
`ObjectProvider<BillFunds>` and `BillService` holds `ObjectProvider<BillSaveUpService>`, resolved on
use, as `TransactionService` already does for `OwnedChargeDeletion`. Keep any new reach from the
bill service into goals or transfers behind an `ObjectProvider`. *Added 2026-12-31.*

## A re-check under a lock must read with a scalar query, not an entity query

A JPQL query that returns an entity hands back the instance already in the persistence context,
without refreshing it. So "read, take the lock, read again and compare" silently compares the first
read with itself when the second read is an entity query: a change committed in between is never
seen. Import undo's check for a move from Savings (#212, L2) had exactly this bug, and only
`@Version` happened to save it. Read the fields you compare with a constructor or scalar projection
(`BillOccurrenceRepository.findFundMoves`), or `entityManager.refresh` after the lock. *Added
2027-01-01.*

## Tests that use the real clock break on 1 January

Several UI specs and ITs used the browser's or the server's real clock against fixtures dated in
2026, and failed at midnight on 2027-01-01: a date in another year prints its year, "this month"
became January, and month-past rules refused the fixtures' months. Some would also have failed on
certain days of any month. A test whose data is dated must fix the clock: `page.clock.setFixedTime`
at the fixtures' day in UI specs, `ReportTestBase.MovableClock` in ITs (seed at real time, then move
the clock, because sessions and invitations check the database's own `now()`). *Added 2027-01-01.*
