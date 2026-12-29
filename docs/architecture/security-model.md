# Security Model

**Read this before changing anything that touches authentication, authorization, sessions,
cookies, headers, or user data access.** This app holds people's financial records. Treat every
change here as high-risk.

## Threat assumptions

We assume an attacker can: send arbitrary HTTP requests, control their own browser, get a user
to click a link, host a hostile page, and register their own account. We assume they cannot
read the server's environment or database directly.

The failures we most care about, in order:
1. **Broken object-level authorization** — user A reads or edits user B's financial data.
2. **Session hijacking / fixation** — an attacker acts as a logged-in user.
3. **CSRF** — a hostile page causes a state change in an authenticated session.
4. **Injection** — SQL or template injection through unvalidated input.
5. **Sensitive data exposure** — secrets, PII, or amounts leaking into logs, errors, or URLs.

## Authentication: sessions for web, opaque tokens for mobile (ADR-0018)

Two credential transports, **one** authentication system — same user store, same authorization,
same revocation. ADR-0018 supersedes ADR-0004; the reasoning for keeping sessions on the web is
unchanged, and mobile is added rather than swapped in.

**Web — server-side sessions.** As below. Still the most XSS-resistant option for a browser.

**Mobile — opaque bearer tokens.** Deliberately opaque and stored server-side rather than JWT, so
revocation stays a `DELETE`: a stolen phone's access dies immediately. Tokens carry a device
label and last-used time so the user gets a revocable "logged-in devices" list. On the device
they live in the platform secure store (Keychain / Keystore) and nowhere else. The token is looked
up on every dispatch of a request, the `ASYNC` one that ends a streamed response included
(`BearerTokenAuthenticationFilter.shouldNotFilterAsyncDispatch`): the continuation is authenticated
the same way as any request, and nothing is waved through for it. It runs after the body, so it does
not interrupt a body already written (gotchas.md).

**Optional OIDC.** Off by default, configurable by self-hosters who already run an identity
provider. It is an additional login route, never a requirement — ADR-0016 forbids depending on
any service we operate, and that includes one the user would have to stand up. Rules below.

### Email + password is permanent

**Password login is a permanent capability of Nightjar Budget and is always present in the build.**
It is not a fallback, not a legacy path, and not something a future release removes. A fresh
instance authenticates with email and password and needs nothing else configured.

This is a product guarantee, not just a default (ADR-0016): a self-hoster must be able to run
Nightjar Budget on a machine with no identity provider, no internet access and no account with us.

### Optional OIDC, and the lockout rule

- **Configured at runtime by an instance admin**, in the app, not by environment variable. A
  typo in an env var means editing a Compose file and restarting a container; a typo in a form
  is fixed in the browser. Self-hosters are configuring this at 11pm on a machine in a cupboard.
- **Additive.** Enabling OIDC adds a "Sign in with…" route. It changes nothing about how
  requests are authorized afterwards — an OIDC session and a password session are the same
  session, and an OIDC-authenticated user gets tokens on mobile the same way.
- **An admin may disable password login** on their own instance once they prefer their provider —
  but only through this safeguard:

  > **Password login cannot be disabled until at least one `OWNER` has completed a successful
  > OIDC login.** The setting is refused otherwise.

  This is a mechanism rather than a warning for a reason: "disable password login, then discover
  the OIDC config is wrong" locks the owner out of their own financial records on their own
  hardware, with no support desk to call. Proving the new route works before removing the old
  one is the only version of this that is safe.

- **Recovery path regardless.** A self-hoster has shell access to their own box, so an
  administrative command that re-enables password login must exist and be documented. This is
  the escape hatch when a provider changes its endpoints, a certificate expires, or a container
  is restored from a backup with stale configuration.

  It is `deploy/restore-password-login.sh`, described in `deploy/README.md` and in the install
  guide's "things that commonly go wrong", which is where an operator looks when they cannot sign
  in. **"And be documented" is half the requirement**: the command shipped in slice 9 with its
  name appearing nowhere but inside its own file, which is the same as not having it.
  `SchemaConstraintsIT.acceptsTheRecoveryUpdateThatDeployRestorePasswordLoginRuns` holds the other
  half — the statement it runs is one the constraints accept. Nobody exercises a recovery path
  until they need it, and that is the worst moment to find out it was wrong.
- **No auto-join.** An OIDC login may provision a *user* if the admin allows it, but never grants
  membership of a household (ADR-0017). Household access comes from an invitation, always.
  Otherwise anyone in the provider's directory would land inside someone's finances.

Rules below apply to both transports unless stated otherwise.

Rules:

- Session cookie is `HttpOnly`, `Secure`, `SameSite=Lax`, `Path=/`. Never readable from JS.
- **Rotate the session id on login** (`changeSessionId`) — prevents session fixation.
- Invalidate the session server-side on logout. Clearing the cookie is not enough.
- Idle timeout **30 minutes**, absolute timeout **12 hours**. Both enforced server-side.
- Sessions are stored in Postgres (Spring Session JDBC) so they survive restarts and can be
  revoked administratively.
- Concurrent sessions per user are capped; the cap is configuration, not a magic number in code.

## Passwords

- Hash with **BCrypt** (strength ≥ 12) via `DelegatingPasswordEncoder`, so the algorithm can be
  upgraded later without a flag day.
- The application **refuses to start** with `BCRYPT_STRENGTH` below 12 (`SecurityProperties`). There
  is no override: the test suite swaps the encoder bean (`FastPasswordHashing`) instead. The
  shipped `docker-compose.yml` does not pass `BCRYPT_STRENGTH` to the api, so only an install that
  added it (an override file, an edited compose file, its own `docker run`) can have one, and
  `deploy/upgrade.sh` stops before changing anything when it would be below 12, saying to remove
  it.
- **A weaker stored hash is upgraded at sign-in.** A hash made at a lower cost (an install that once
  ran with a lower `BCRYPT_STRENGTH`) or with an older algorithm still verifies. After a successful
  sign-in, and only then, `AuthenticationService` encodes the password just typed at today's
  settings (`PasswordEncoder.upgradeEncoding`) and stores it with a guarded update
  (`PasswordCredentialRepository.upgradePassword`: only where the stored hash is still the one
  verified), so a password change racing the sign-in always wins. A hash already at today's cost is
  never rewritten, and nothing is re-encoded on a failed attempt (legacy defect 7). The upgrade runs
  after the sign-in's transaction commits, in its own (`PasswordHashUpgrader`, `REQUIRES_NEW`); a
  failure there is logged with the user id and the exception class only, and the sign-in still
  succeeds.
- A stored hash in a form the encoder cannot read (`{argon2}`, `{scrypt}`, `{sha256}`, a bare
  `$2a$`) is an ordinary failed sign-in (401), with one WARN, `unsupported password hash format`,
  naming the user id, and the dummy comparison still runs.
- **Accepted: a small timing difference while hashes upgrade.** The dummy hash an unknown address
  is compared against is made at today's cost; a user still on a cost-10 hash takes less time to
  refuse than an unknown address does at cost 12. That difference already existed before the
  upgrade path, and it shrinks as each user signs in once. No code change is planned.
- **Never** log, return, or include a password or hash in any DTO, error, or trace.
- Minimum length 12, no composition rules, and check against a breached-password list.
  Length beats complexity; NIST agrees.
- Login must be **constant-time with respect to account existence**: same response body, same
  status, same rough latency whether or not the username exists. Never "no user found at this
  username" — that is a user enumeration oracle. (The legacy app did exactly this; don't
  reproduce it.)
- Rate-limit login and registration per IP **and** per account. Lock out with backoff, not
  permanently.

## CSRF

Because we authenticate with cookies, CSRF protection is **mandatory** and must not be disabled.

- Spring Security CSRF enabled with `CookieCsrfTokenRepository` (cookie readable by JS, token
  echoed in the `X-XSRF-TOKEN` header). Angular's `HttpClient` does this automatically when the
  cookie is named `XSRF-TOKEN`.
- `SameSite=Lax` on the session cookie is defense in depth, **not** a replacement for tokens.
- **A `GET` must change nothing, not even an audit row or a lock.** CSRF covers only the unsafe
  methods, and a `Lax` cookie rides a cross-site top-level navigation, so a read with a side effect
  is sent as a `POST`. The log download is one: it records the download and takes the one-at-a-time
  pass (ADR-0090). No test proves this rule for every `GET`; review holds it. What
  `AuthorizationBrowserSweepIT` proves is the other half: every protected route that is **not** a
  `GET`, sent with a live session and no token, is `403 csrf-token-required`.
- If you find yourself writing `.csrf(csrf -> csrf.disable())`, stop. That line does not belong
  in this codebase. If a specific endpoint genuinely needs an exemption (a webhook with its own
  signature verification), exempt that one path and document why in the feature doc.

## Authorization (ADR-0008, amended by ADR-0017 and ADR-0026)

**Every** query that reads or writes financial data is scoped to a **household the authenticated
user is a verified member of** — and then checked against their **role** in it.

```java
// WRONG — trusts the path variable to imply ownership
accountRepository.findById(accountId);

// WRONG — scopes to a household id taken from the request
accountRepository.findByIdAndHouseholdId(accountId, request.householdId());

// RIGHT — household resolved from verified membership, never from the request
accountRepository.findByIdAndHouseholdId(accountId, membership.householdId());
```

**Three axes, all enforced in the service layer:**

1. *Which household* — resolved from the authenticated user's membership, never from the request.
2. *What may this role do* — `VIEWER` reads only; only `OWNER` may invite, remove members, or
   delete the household. Every write endpoint needs a test proving a `VIEWER` gets `403`.
3. *Is this the instance administrator* — a separate axis entirely, read from
   `users.is_instance_admin`, not from any household role. See below.

**An instance holds exactly one household (ADR-0026), and its `OWNER` is the instance operator.**
Read the consequences of that ADR before relying on axis 1 for anything: with one household there
is no second household to leak to, so *role enforcement and authentication now carry the weight
that household scoping used to share*. Keep writing the scoped query anyway — the shape is what
makes the dangerous call unwritable, and it is what a managed deployment would need.

**The admin console is on a third axis, and `OWNER` is not it.** This section used to say the
console belonged to the household `OWNER` and that "there is no separate instance-admin role".
ADR-0029 settled otherwise, and the shipped code follows ADR-0029: `/api/admin/**` is guarded by
`AdministratorAccess.requireAdministrator`, which reads `users.is_instance_admin` from the database
on every request and refuses everybody else with `403 not-instance-admin` — a household `OWNER`
exactly like a `VIEWER`. Being trusted with the household's money is not being trusted with the
server's login configuration, and on a single-household instance those two happen to be the same
person only by default, not by rule. `AdminIT` proves it with a *second* `OWNER`, because
the seeded one is also the administrator and would pass for the wrong reason.

So: **every admin endpoint needs a test proving a household `OWNER` who is not the administrator
gets `403`.** A test that only refuses a `MEMBER` proves nothing about the axis.

- Never derive the acting user from a request body, query parameter, or path variable. It comes
  from the `SecurityContext`, always.
- A missing row and a row owned by someone else must be **indistinguishable** to the caller:
  both return `404`. Returning `403` for "exists but not yours" tells an attacker the row exists.
- Authorization lives in the service layer. Method security (`@PreAuthorize`) is fine as an
  additional gate, not as the only one.
- Every new endpoint needs a test proving a lower-privileged caller is refused: a `VIEWER` gets
  `403` on any write, and on `/api/admin/**` a household `OWNER` who is not the instance
  administrator gets `403`. Since ADR-0026 this is the single highest-value authorization test in
  the codebase — it replaces the cross-household test, which no longer has a second household to
  prove anything against. See
  `docs/guides/testing-style.md`.

### The members of a household can see each other's finances

This is by design (ADR-0026), and it is the honest consequence of not encrypting data against the
person who runs the server. The security requirement is therefore a **disclosure** one: anyone
accepting an invitation must be told, in plain words and before the account exists, that the
person hosting the instance can see everything they record. An invitation flow that omits that is
a security defect, not a copy problem.

## Retry-safe writes: `Idempotency-Key` (ADR-0063)

A money-recording request may carry an `Idempotency-Key`; a repeat is answered from a stored
response instead of writing again. The stored response is a financial record, so:

- **Scoped to `(household, user)`.** The household is the caller's verified membership, never a
  value from the request, and the user is the authenticated one: another user's identical key never
  matches, so a key cannot read or suppress anyone else's write. `idempotency_keys.household_id` is a
  direct column like every financial table's.
- **Authorised before it is stored.** A `VIEWER` is refused `403` before any row exists, and CSRF,
  authentication and the bearer filter run before the interceptor sees the request. Both transports
  reach the same code.
- **One transaction with the write.** The key row, the write and the stored response commit together
  or roll back together, so a failure never leaves a key that turns a retry into a false success, and
  two concurrent duplicates cannot both write (the unique index serialises them).
- **A key is not a credential.** It authorises nothing and is not a secret; it is still never logged
  or echoed in an error, and its alphabet is narrow so it cannot carry a header or a query.
- **Bounded.** 24-hour retention with an hourly bounded purge, a 5-second wait for a duplicate (then
  `409 record-busy`), and a 256 KiB body cap when the header is sent. Request and response bodies are
  read and held only for a handler marked `@Idempotent` that was sent a key; every other route, and
  every request without the header, is untouched.

## The assistant (ADR-0027)

The assistant needs the whole financial picture to answer anything useful, which makes it the
largest privacy surface in the product. It is constrained structurally rather than by policy:

- It runs **on the instance, in a separate optional container**. There is no configuration in
  which financial data is sent to a third-party model or to any endpoint we operate — those
  options were removed, not deferred.
- The sidecar is reachable **only on the internal container network**. It is never published to
  the host or the internet, and the Compose file must not expose its port.
- **Prompts and responses are not logged.** A prompt contains the user's finances by construction,
  so logging one writes financial data into a file that outlives the request and often leaves the
  box in a bug report. Log that a request happened, its duration and its outcome — never content.
- The assistant reads through the same **household-scoped, role-checked services** as everything
  else. It is not given a privileged database connection because it is "internal", and a `VIEWER`
  asking it a question must not receive data a `VIEWER` could not otherwise see.
- Anything it **proposes** — a changed goal contribution, a moved envelope amount — is a proposal
  until a human confirms it. The model never writes to financial data directly.

## Outbound requests the server makes (ADR-0050)

A fresh instance makes no request to the internet. The one built-in outbound call is **live metal
prices**, off until an instance administrator turns it on in Admin, which states what is sent and
to which host before the switch is used:

- **Only a public symbol leaves the box.** One `GET {base}/price/{XAU|XAG|XPT|XPD}` per metal,
  with no household, holding, account or user data, no cookie and no credential. The provider
  learns the server's IP address and that it holds some interest in metal prices; nothing more.
- **Server-side only, on a schedule.** The browser and the phone never call the provider. A
  background task refreshes at most every few hours; no user request triggers a fetch, so a
  user cannot make the server send anything.
- **The destination is configuration, not input.** `BUDGETOWL_METAL_PRICES_BASE_URL` is read at
  startup, must be `https://` with a host and nothing else (no user-info, query or fragment), and
  defaults to `https://api.gold-api.com`. No API field can change it.
- **The response is untrusted.** Redirects are not followed; one deadline covers the whole
  exchange, body included, and cancels it on expiry, so a provider that stalls mid-body cannot pin
  the scheduler's thread. The body is capped at 16 KB and parsed with a streaming parser under
  tight limits. A price must be a JSON number in plain decimal text (no sign, no exponent, at most
  7 + 8 digits), checked before any `BigDecimal` exists: `1e600000000` is a short token whose
  scaling would cost minutes and gigabytes. Non-positive, absurd (≥ 1,000,000 USD/oz) or
  implausibly moved prices (more than ×2 from the last within a week) are refused and the previous
  stored price stays; the provider's timestamp is held to the week before receipt.
- **A failure degrades, never breaks.** Holdings keep the last stored price with its date, and an
  offline instance works exactly as before. Every try, failed or not, waits the full refresh
  interval, and an unforeseen error is caught and counted as a try.

**Investment prices** (ADR-0071) are the second built-in outbound call, built the same way and off
the same way, with three differences:

- **It carries a ticker, and a key.** One `GET {base}/tiingo/daily/{ticker}/prices` per ticker held
  in a USD investment valued from its holdings, at most every 12 hours per ticker, under a per-run
  and per-day cap. The key travels with every request, so the provider can tie every ticker to this
  instance: it learns which tickers are held here and, from when requests start and stop, roughly
  when each starts and stops being held. Quantities, values and names are never sent; the switch
  says all of this before it is used. The administrator's own API key, `BUDGETOWL_SECURITY_PRICES_API_KEY`, goes in the
  `Authorization` header, never the URL, is checked against a narrow pattern at startup, and is
  never logged, returned by the API or shown on screen: the API says only whether one is set.
- **No key, no switch.** Turning prices on without a key is refused (`422 security-prices-no-key`),
  and with the switch off no request is made at all.
- **The same untrusted-response rules**, with a 64 KB body cap, a plain-decimal check before any
  `BigDecimal`, a price no older than ten days and no later than tomorrow, and a price outside ×10
  of the lowest or highest stored for that ticker in the past 7 days (by its day) refused, so steps
  under ×10 cannot walk past it; after a gap the latest stored price is the reference. A ticker's
  first price is judged against the latest typed or bank price for it in the past 30 days, which, like
  the latest stored price after a gap, may refuse a price but cannot block the feed for ever: three
  refused prices that agree within ×1.5 on three days of a fortnight override either.


**Notifications** (ADR-0074) are the third outbound path, and the first whose destination a
**member** chooses rather than the environment. Off until the administrator switches them on; then
each member may name their own ntfy topic or webhook:
- **The destination is a secret.** The URL (with the topic) and any token are sealed with the
  instance key (`BUDGETOWL_CONNECTIONS_KEY`, or the key file the server makes itself, ADR-0077),
  bound to the member, household and purpose, and never
  returned: the API says only the kind, the host and whether a token is saved.
- **Every send is address-checked at connection time** on the exact addresses the socket uses:
  loopback, link-local, metadata, the Docker bridge gateway, the server's real default gateways
  (failing closed when the routing table cannot be read), the first host of each of its subnets,
  its own interface addresses and other non-public addresses always refused. A private address, `http://` (to private addresses
  only) or a single-label name only for a destination whose host and port are on the
  administrator's list of at most 10 exact entries; nothing unlisted on the home network. A name
  entry trusts that name's DNS for any private address on that port: where the administrator does
  not control the DNS, list the IP address instead. The list is shown to the administrator only,
  and an unlisted private address reads as unreachable, so members cannot map internal names. Only
  a send that failed before connecting is retried. Direct (no proxy), no redirects, one 5-second
  deadline, at most 32 response headers of 1 KB and 4 KB of the body read, and never shown.
- **The content is minimal by default**: no names or amounts unless the member turns them on; never
  balances or account numbers. Alerts are worked out as the member, through the services their own
  screens read. A send is claimed in the database before it is made, so it is never repeated.

## The calendar feed: the one public route with financial data (ADR-0075)

`GET /cal/{token}.ics` answers with no session, because a calendar app can never send one. The
token in its path is the credential, and ADR-0075's controls are the condition of the route
existing: off by default at the instance (and turning it off deletes every link), opt-in per
member, only a SHA-256 stored, one `404` for every refusal, the feed built as its member through
the ordinary household-scoped services, deleted on a password change like every other credential,
no amounts unless chosen and never an account, the token
kept out of nginx's access log, the API's log (`CredentialPathLogFilter` drops any line carrying a link, so
`FilterChainProxy` and `DispatcherServlet` cannot print one at `DEBUG`) and every `Referer`, and rate limits per token and, for misses only, per address: behind a TLS proxy every client
shares one address, so a working link is never address-limited.
Removing any one of them reopens the decision.

## Database privileges (ADR-0030)

**The application does not connect as the role that owns the schema.** Two roles: the owner runs
Flyway, and the connection pool serving requests holds `SELECT, INSERT, UPDATE, DELETE` and
nothing else.

This is what makes the rest of the database's guarantees real rather than advisory. An owner can
`TRUNCATE` past row triggers, `ALTER TABLE ... DROP CONSTRAINT` and `ALTER TABLE ... DISABLE
TRIGGER`, so while the runtime was the owner, every `CHECK` and every constraint trigger could be
removed by the process they were meant to constrain. It is also the containment for threat #4:
injection that reaches a statement can no longer drop a constraint, create a table or empty one —
the blast radius is reading and writing rows, which is what the application does anyway.

- Flyway's credentials are `spring.flyway.user` / `password` (the owner); `spring.datasource.*`
  is the application role. Never the other way round, and never one pair for both.
- Privileges are granted by migration (`V10`), conditionally on the role existing, so a developer
  machine and the test suite — which have one role — still migrate cleanly. **Neither exercises
  the restricted path**, which is why `ApplicationRoleRestrictionsIT` creates a genuinely
  restricted role and asserts PostgreSQL's refusals. Any change to the privilege model belongs in
  that test, with the statement executed and the error asserted; a grant table says what was
  said, not what the database means.
- A new grant is a deliberate decision. If a feature needs one, it needs a reason in the
  migration next to it.
- The owner's credentials are still present in the running container, because Flyway runs at
  application start-up. Moving migrations out of start-up is the stronger version of this and is
  recorded as a follow-up in ADR-0030, not done.

## Input validation and output encoding

- Bean Validation (`@Valid`) on every request DTO. Validate types, ranges, lengths, and formats
  at the edge — before the value reaches a service.
- Amounts: reject non-finite, absurd magnitudes, and wrong scale explicitly rather than letting
  them through to the database.
- Use JPA parameter binding or named parameters exclusively. **Never** concatenate user input
  into JPQL, native SQL, or an `ORDER BY`. Sort fields come from an allowlist enum, not a string.
- Angular's default interpolation escapes output. Do not reach for `bypassSecurityTrustHtml`;
  if you think you need it, you need a different design.

## Headers and transport

Set at the gateway or in Spring Security config:

- `Strict-Transport-Security: max-age=31536000; includeSubDomains`
- `Content-Security-Policy` — no `unsafe-inline`, no `unsafe-eval`, explicit allowlist
- `X-Content-Type-Options: nosniff`
- `Referrer-Policy: no-referrer`
- `X-Frame-Options: DENY` / `frame-ancestors 'none'`
- `Cache-Control: no-store` on every authenticated JSON response

CORS: an explicit origin allowlist with `allowCredentials=true`. **Never** `*` with credentials —
that combination is rejected by browsers anyway and signals a misunderstanding.

## Secrets and configuration

- No secrets in source, `application.yml`, tests, fixtures, or docs. Environment variables only.
- `application.yml` holds structure and non-secret defaults; every secret is `${ENV_VAR}` with
  **no fallback default**. A missing secret must fail startup loudly, not silently use a default.
- **One exception, the connections key** (ADR-0077): the server makes it itself when
  `BUDGETOWL_CONNECTIONS_KEY` is not set, as `connections.key` (0600) in its own key folder (0700,
  the `budgetowl-keys` volume), and never in the database or a backup. The folder and file are held
  to the backup scripts' ownership and mode rules (`ConnectionsKeyFile`); anything doubtful leaves
  bank connections and notifications **unavailable**, not the server stopped, with one log line.
  The key, its id and its path never reach a response, a log line or System health: only where it
  came from (`ENVIRONMENT`, `MANAGED`, `UNAVAILABLE`). An existing key file is never replaced.
- A `PreToolUse` hook blocks writes containing likely secrets. If it fires on real content,
  fix the content — do not restructure the string to sneak past the check.

## Logging and errors

- Never log: passwords, session ids, CSRF tokens, full account numbers, or auth headers.
- Amounts and balances are sensitive. Log identifiers, not values, unless you have a reason.
- **A redacted `toString` is not a logging control, and two framework loggers are pinned because
  of it.** Hibernate's `EntityPrinter` prints every column of every flushed entity at `DEBUG`
  reading values off the persister, so it ignores the entity's own `toString`; Spring's
  `ExceptionHandlerExceptionResolver` logs a Bean Validation failure's `rejected value [...]`.
  Both would put a partial account number, an account name, an amount, an email, a display name
  or a stored password hash in a log
  the moment an operator turned `DEBUG` on — which is exactly when they would. `application.yml`
  pins `org.hibernate.orm.core` and that resolver to `INFO`, with the reasoning beside them. If a
  field must not reach a log, the only thing that proves it is a test that captures the log at the
  level an operator will actually use: `CredentialDisclosureIT` and `AccountDisclosureIT` do.
- **A credential in a URL is dropped from every log, by a filter rather than a level (#157).** Two
  routes carry one in the path: a calendar link (`/cal/{token}.ics`) and an invitation (`/join/{token}`,
  which the page sends as `POST /api/invitations/{token}/accept`). Spring Security and Spring MVC print
  request lines at `DEBUG`, so `CredentialPathLogFilter`, a Logback turbo filter, drops any line from
  any logger at any level whose message, arguments or exception messages carry one of those paths or a
  query parameter named like a token. A logger level would be one environment variable from undone.
  The frontend's nginx writes its access log in a format that redacts those paths, token-named
  query parameters and what a person searched for (`typed=`, `search=`, `q=`: payee names and
  notes), and never writes the `Referer`; the page every route is served from sends
  `Referrer-Policy: no-referrer`, so the join page never offers its URL as one; and the acceptance
  route and `/cal/` log only critical errors, because nginx's error log names the request line and
  cannot be given a format. Tomcat's access log is off and must stay off: it would write every path. At
  `TRACE`, Spring MVC prints a handler's arguments, the bare token among them, with no path to match;
  the `HandlerMethod` pin is what holds there, and `InvitationLogDisclosureIT` tests it at `TRACE`.
  `InvitationLogDisclosureIT`, `CalendarFeedIT` and `tools/nginx-check.sh` hold this. **A new route
  must never take a credential in its path or query**; if one truly has to, it joins the filter's
  pattern and nginx's map in the same change, with a test at `DEBUG`. Credentials in a body (a
  password, a bank setup token, a notification token) are kept out by redacted `toString`s and the
  pins above, and `CredentialDisclosureIT`, `BankDisclosureIT` and `NotificationLogDisclosureIT`
  capture the log at `DEBUG` to prove it.
- **The stored log (Admin → Logs) is a second copy, and it is scrubbed before it is written
  ([ADR-0090](../adr/0090-logs-are-stored-in-the-instances-own-database-redacted-at-write-time.md),
  [logs.md](../features/logs.md)).** Log events also go to the instance's own `app_logs` table, and
  nowhere else: nothing leaves the instance. Below `INFO`, nothing from outside `com.budgetowl` is
  stored, and Hibernate's SQL and bind loggers never are, whatever the levels. `LogRedactor`
  removes URL user-info, credential headers, bearer and Basic credentials, JWTs, `bo_` tokens,
  secret-named and person- or money-named `key=value` pairs, Bean Validation's `rejected value
  […]`, bound parameters, PostgreSQL's `Key (…)=(…)` detail, emails, currency amounts, IBANs, card
  numbers, runs of 8 or more digits and long opaque runs before a row is stored, on the writer's
  thread and in linear time; every field is capped. A database exception anywhere in a chain keeps
  no message at all. Redaction is the second line, not a licence: the rules above still decide what
  a log statement may say. Only `com.budgetowl` loggers can be raised from the page, a hard-coded
  deny-list (`LogLevelControl.DENIED`) refuses HttpClient, Hibernate, Spring Security and Web,
  Tomcat, JDBC, the pool, Flyway, the JDK's HTTP loggers, the audit trail and root whatever is
  asked, and the pins and turbo filters above stay in front. **Nothing is ever set quieter than
  `INFO`**; `DEBUG` and `TRACE` expire (1–72 hours, 24 by default). Every route is the instance
  administrator's.
- **The audit trail cannot be silenced or erased by the person it records (ADR-0090).** Sign-ins
  that succeed and fail, phone tokens issued, devices signed out, level and retention changes and
  log downloads go to their own logger, `com.budgetowl.audit` (`AuditLog`), pinned at `INFO` in
  `application.yml` and outside every level the page can set; the stored log's row cap never evicts
  its lines. Level changes, retention changes and downloads are also rows in `admin_audit_events`:
  append-only by trigger for any role but the owner (no update, no delete before 365 days, and
  `created_at` stamped by the database so nothing can be backdated), kept 365 days by a
  fixed rule, never touched by the log's retention, and listed on the Logs page as "Changes to
  logging".
- Error responses are RFC 7807 `application/problem+json` with a generic message. Stack traces,
  SQL, and framework internals never reach the client. The correlation id does — so support can
  find the real error in the logs. It is the id `CorrelationIdFilter` made for the request (never
  one the client sent) and returned as `X-Correlation-Id`, so it finds every stored line of that
  request.
- Log authentication events (success, failure, logout, lockout) with user id and source IP.
  These are the audit trail.

## Dependencies

- `mvn dependency-check` / OWASP scanning and `npm audit` run in CI; a high or critical
  vulnerability fails the build.
- Pin versions. No version ranges, no `latest`.

## When you are unsure

Ask. A question costs a minute; a broken authorization check costs a user's financial privacy.
Use the `security-auditor` agent on any change touching this document's subject matter —
including your own.
