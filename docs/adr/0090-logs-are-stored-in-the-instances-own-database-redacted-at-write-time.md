# ADR-0090: Logs are stored in the instance's own database, redacted at write time

- **Status:** Accepted
- **Date:** 2026-12-27
- **Deciders:** Repository owner, implemented for 0.8.2
- **Amends:** [ADR-0070](0070-system-health-is-a-read-only-admin-page-fed-by-fixed-queries-and-a-host-written-record.md),
  where "upgrades and logs stay out of scope"; and [admin-console.md](../features/admin-console.md),
  "Out of scope: running or configuring backups, upgrades, logs, metrics … Upgrades and logs stay
  out". Logs are now in scope, as [logs.md](../features/logs.md). Upgrades stay out.
- **Revised before it shipped** after a security review of the branch (same date): nothing can be
  set quieter than Info; a separate audit trail (its own logger, and `admin_audit_events`) that the
  person it records cannot silence or erase; a floor on what third-party loggers can store;
  redaction on the writer's thread in linear time with the review's holes closed; no message from
  any database exception in a chain; and a download that is streamed, escaped and one at a time.
  The sections below describe the revised design.

## Context

The owner asked: _"We should also have good debugging. And an admin page for logs. Logs should
default to 14 day period. Should be able to change log level in app and see them and they should be
deleted after a configurable amount of days. All configured via admin UI."_

Until now, finding out why something happened on a live instance meant `docker compose logs` or SQL
by hand, and the container's log is gone after a recreate. The administrator also uses the phone,
which has no shell.

Three things make this harder than "show the log file":

- **The log is where secrets leak.** Apache HttpClient prints the `Authorization` header and a
  SimpleFIN claim's response at `DEBUG`; Hibernate's SQL loggers print bind parameters; Spring
  Security and Tomcat print cookies and session ids (security-model.md, "Logging and errors"). A page
  that lets someone raise a level from a browser is a page that can turn those on.
- **Nothing may leave the instance** (ADR-0016, non-negotiable 9). No log service we run, no SaaS,
  and nothing the core needs beyond its own Postgres.
- **A log write must never slow or fail a request.** A household's request is worth more than a log
  line.

## Decision

**We store the server's log events in the instance's own Postgres, in `app_logs`, and redact them
before they are written.** The console log (stdout, `docker compose logs`) is unchanged; the stored
copy is in addition. Events before the application context has started (the first seconds of
start-up, Flyway's lines) are in the console log only.

### Capture

- A Logback appender, `DatabaseLogAppender` (`com.budgetowl.logs.service.capture`), is attached to
  the root logger by `LogCaptureInstaller` once the context is up.
- `append` takes a snapshot of the event and offers it to a bounded queue of **5,000** events, then
  returns. The snapshot only copies: the formatted message cut at a word to 3,000 characters, and
  for an exception each cause's class name, its message cut at a word to 1,000 characters, and our
  own frames. **No pattern runs on the thread that logged**; redaction and the caps run on the
  writer's. One daemon thread (`log-store`) writes batches of up to **500** rows, waiting up to a
  second for the first. A full queue, an event past its rate budget, an unreadable event and a
  batch the database refuses are all **dropped and counted**; the count since start is on the page.
  The appender never blocks the thread that logged.
- **Three rate budgets of 200 events a second**: below Warn, Warn and above, and the audit trail
  (below). A flood of one kind cannot crowd out another, and the audit trail, which anyone can add
  to by failing a sign-in, is bounded too.
- **A floor for anyone else's code.** Below Info, an event from a logger outside `com.budgetowl` is
  never stored, whatever it is set to; `org.hibernate.SQL`, `org.hibernate.orm.jdbc.bind` and
  `org.hibernate.type` are never stored at any level. Root at `TRACE` therefore stores no SQL and no
  bound value (`LogsIT`), though the console still prints them. Not counted as dropped: the stored
  copy never meant to keep them.
- The writer's own events are never captured, so the store cannot feed itself.
- `budgetowl.logs.capture-enabled` (default `true`) turns capture off.

### What is stored, and redaction at write time

One row per event: timestamp, level, area (worked out from the logger name), logger, thread,
message, an exception summary, correlation id and household id. The household id is the id only,
with **no foreign key**: a log row outlives what it mentions, and deleting a household must never
wait on its log. Names, emails, amounts and payees are **never** stored, by rule.

Before storing, `LogRedactor` scrubs the thread name, the message and the exception summary:

- a URL's user-info (a SimpleFIN access URL carries its credential there);
- `Authorization`, `Proxy-Authorization`, `Cookie`, `Set-Cookie`, `X-XSRF-TOKEN` and `X-CSRF-TOKEN`
  values, to the end of the line;
- `Bearer …` tokens, and anything shaped like a JWT;
- PostgreSQL's `Failing row contains (…)` and anything after `Detail:`, to the end of the line, and
  its `Key (column)=(value)` detail: each quotes the row a constraint refused, which can hold a
  plaintext password, a token, a name or an amount (gotchas.md);
- `Basic` credentials outside a header (`Basic%20dXNl…`), and `bo_`-prefixed tokens of 16 or more
  characters;
- Bean Validation's `rejected value […]` (a password, the last four digits of a card) and Hibernate's
  bound parameters (`binding parameter (1:VARCHAR) <- […]` and the older `… as [VARCHAR] - […]`);
- `key=value`, `key: value`, `"key":"value"`, `'key': value` and escaped `\"key\":\"value\"` where
  the key names a secret, anywhere in it (`newPassword`, `setupTokenHash`, `BUDGETOWL_SESSION`:
  password, passwd, passphrase, pwd, secret, token, api key, access key, private key, credential,
  session, code verifier, remember-me, xsrf, csrf). A quoted value goes to its closing quote, so a
  passphrase with spaces goes whole; an unquoted one to the next delimiter or the next `key=`;
- the same shapes where the key names a person, an account or money (`amountMinor`, `payeeName`,
  `accountNumber`: amount, balance, payee, description, memo, email, name, IBAN, account number,
  routing number, last four), and `pin`, `otp`, `cvv`, `cvc` and `pass` as whole words, alone or
  after `_ . -` (`db_pass`, never `bypass`);
- email addresses, and an amount with a currency symbol on either side or a currency code before it
  (`$12.34`, `45.00 €`, `USD 12.34`);
- IBANs with or without their spaces, card numbers in groups of four, and any run of 8 or more
  digits on its own (an account or routing number): not inside a word or next to a dash, so UUIDs,
  ids, counts, ports and timestamps survive;
- runs of 40 or more base64/hex-alphabet characters containing both a digit and a letter (keys,
  setup tokens, hashes). UUIDs and correlation ids are shorter and survive.

**Linear time.** A hostile line must not make a pattern run for long on the writer, where every
other line waits behind it. The input is cut to 8,000 characters first; each pattern is anchored on
a literal, starts only at the beginning of a run (a lookbehind) or takes a run possessively, and
none nests a quantifier over the same characters. The `key=value` rules, which the review measured
at 50 to 120 ms on 8,000 characters of `a.a.a.…`, are no longer patterns over a key list: the scan
finds each `=` or `:` once and reads the key back from it (at most 80 characters). `LogRedactorTest`
times two dozen hostile 8,000-character shapes, each under 20 ms once warm; they measure 1 to 7 ms.

Then each field is capped (cut with `…`): logger 200, thread 100, message 2,000, exception 4,000
characters. The exception is never the whole trace: `ExceptionSummary` keeps at most 5 causes (class
and message, each message redacted on the writer and then cut to 500 characters, its line breaks
made spaces) and at most 12 frames from `com.budgetowl` code. **If any link of the chain is a
database exception, no link keeps a message**, only the class names and a constraint's name: any
link that is an `SQLException`, a Spring `DataAccessException` (so `JpaSystemException` and
`CannotAcquireLockException`), a JPA `PersistenceException` or a Hibernate `JDBCException`, tested
with `instanceof` on the throwable as `RedactedThrowable` does, or a class whose name looks like
one. Its message, or its wrapper's, can quote the row.

**Redact before cutting.** A cut can leave half a URL or half a key that no rule recognises, so any
cut made before redaction (the 3,000-character cap on the queued message, the 8,000 the redactor
reads) goes back to the last whitespace; text with no whitespace is one token and is not kept.

**And at the source.** The JDBC URL sets `logServerErrorDetail=false`, so the PostgreSQL driver
leaves the refused row out of the exception's message in the first place; the constraint's name,
which the error mapping reads, is unaffected.

### Levels

- Levels are set per scope — `APP` (every `com.budgetowl` logger), `BANK_SYNC`, `IMPORTS`, `AUTH`,
  `DEBT`, `PLANNER`, `WEB_REQUESTS` — through Spring's `LoggingSystem`, stored in `log_levels`, and
  applied only after the row commits. `LogSettingsService.reconcile` runs at start-up and every
  minute on every instance: it removes expired rows and reapplies what is stored, so a second
  instance follows within a minute.
- **Nothing is ever set quieter than `INFO`.** A level is `INFO` (normal), `DEBUG` or `TRACE`, for
  every scope; `WARN` and `ERROR` are refused `400 validation-failed` naming `level`. Three layers:
  the service refuses them, the CHECK on `log_levels` allows only `DEBUG` and `TRACE`, and
  `LogLevelControl.apply` puts any other level back to start-up. Otherwise the administrator could
  quieten the lines that record what they did, then act unrecorded.
- `DEBUG` and `TRACE` always expire: 1 to 72 hours, 24 by default. The scope then falls back to the
  app's level, and the app to `INFO`. The CHECK requires the expiry; `INFO` is never stored.
- **Only `com.budgetowl` loggers can be changed.** `LogLevelControl` refuses any other name before
  `LoggingSystem` sees it, and also refuses anything on a hard-coded deny-list, `LogLevelControl.DENIED`,
  unit-tested in `LogLevelControlTest`: `org.apache.hc`, `org.apache.http`, `org.hibernate`,
  `org.springframework.security`, `org.springframework.web`, `org.springframework.jdbc`,
  `org.apache.coyote`, `org.apache.tomcat`, `org.apache.catalina`, `org.postgresql`, `com.zaxxer`,
  `org.flywaydb`, `jdk.event.security`, `sun.net.www.protocol.http`, `jdk.internal.httpclient`, the
  audit trail (`com.budgetowl.audit`) and the root logger. The list is in code, not configuration,
  so no setting can shorten it. The pins in
  `application.yml` and the turbo filters (`HttpClientLogSilencer`, `CredentialPathLogFilter`) stay in
  front of everything.

### Retention

- `log_settings.retention_days`: 1 to 90, 14 by default (V98 inserts the row, so an existing
  install starts at 14).
- `LogPurge` (job `LOG_PURGE`, registered with System health) runs every 5 minutes, first 2 minutes
  after start. It deletes rows past the retention, then the oldest rows past a hard row cap,
  `budgetowl.logs.max-rows` (default 200,000, clamped to 10,000–2,000,000 rather than refused, so a
  typo cannot stop the server starting). Each batch of 1,000 is its own transaction and picks its
  rows `FOR UPDATE SKIP LOCKED`, so several instances can purge at once without waiting on each
  other or deleting a row twice.
- **The row cap never evicts a line of the audit trail** (`logger = 'com.budgetowl.audit'`): the
  cap counts and deletes only the other rows. Audit lines go with the retention alone, so a flood
  that fills the cap cannot push out who signed in or who downloaded (`LogAuditTrailIT`).
- The same job deletes `admin_audit_events` rows **365 days** old, a fixed rule no setting changes.

### Correlation ids

- `CorrelationIdFilter`, ahead of Spring Security, puts a fresh server-made id in MDC and in the
  `X-Correlation-Id` response header for every request. An id the client sends is never used: it
  would let a caller write what it liked into the log and tie its lines to someone else's request.
- `JobRecorder.run` does the same for every job run that is not already inside a request.
- `ApiProblem.newCorrelationId` returns the request's id, so an error response's `correlationId`
  is the same one, and "Show everything from this request" finds every line of it.

### Access

Every route is the instance administrator's, checked by `AdministratorAccess.requireAdministrator`
(ADR-0029).

### The audit trail: not silenced or erased by the person it records

The administrator tunes the stored log: its levels and how long it keeps. A record of what they did
cannot live only there. So:

- **Its own logger.** Sign-ins that succeed and fail, phone tokens issued, devices signed out, level
  changes (and their expiry), retention changes and downloads are written to `com.budgetowl.audit`
  (`AuditLog`), not the class's own logger. `application.yml` pins it at `INFO`, so a level set on
  `com.budgetowl` never reaches it; no `LevelScope` covers it and `LogLevelControl` refuses it by
  name. The row cap never evicts its lines (Retention).
- **Its own table.** Level changes, retention changes and downloads are also a row in
  `admin_audit_events` (V99), written in the same transaction as the change: id, `occurred_at`, the
  actor's user id, the action, and a small JSON detail built by PostgreSQL from bound values (an
  area and a level, a number of days, a format and a row count — never a filter, a search term or a
  secret). Triggers make it append-only for any role but the owner: no update, and no delete of a
  row written less than 365 days ago, with `created_at` always the database's clock at insert, so
  no row can be backdated; only the table's owner could drop or switch off the triggers, and the
  application never connects as the owner and cannot `TRUNCATE` (ADR-0030,
  `ApplicationRoleRestrictionsIT`). The log's retention never touches it; the purge removes it at
  365 days.
- **On the page.** The newest ten are in the settings response (`changes`) and listed as "Changes to
  logging" (who, what, when) on the web and the phone.

### Downloads

- **A `POST`** (`POST /api/admin/logs/export`, the filters as query parameters, no body). It reads,
  but it writes the audit row and takes the pass, so it is a state change and the session
  transport's CSRF check must cover it; as a `GET` a cross-site navigation carried the
  `SameSite=Lax` cookie (CodeQL, before 0.8.2 shipped).
- **Streamed** (`StreamingResponseBody`): rows are written as the database returns them, through a
  cursor, never held whole. The count (for `X-Log-Export-Truncated`) and the audit row come first,
  in one transaction; the rows follow in another.
- **One at a time per instance**: a second is `409 log-export-busy`. A pass that a body never
  returned lapses after five minutes.
- **No line can be forged.** In the text file every field has its line breaks, tabs and
  backslashes escaped, so an entry is one line; each exception line starts with a tab and `| `, and
  no escaped field can contain a tab.
- The `ASYNC` dispatch that ends a streamed response runs the security chain again. A bearer
  request's context is in no session, so the bearer filter now runs on that dispatch too and looks
  the token up again; nothing is waved through (gotchas.md).

### What the audit of existing log lines found

The existing `INFO` and `WARN` lines in bank, auth and imports carry ids and counts only; the auth
lines also carry the source IP, which security-model.md requires for the audit trail. There were no
`DEBUG` or `TRACE` lines there before this change, so raising those areas exposes only the lines
written for it, which are counts and ids (bank-connections.md, "What a sync logs").

**Known residual gaps.** A handled exception's message can carry a short bare number, such as a
`NumberFormatException`'s `For input string: "1234.56"`, and free text with no key and no shape
(`amount 1234.56 payee Blue Bottle`, a name in a sentence) is not recognisable as anything. The
redactor does not treat a number under 8 digits without a currency symbol as money, because ids,
counts and statuses look the same; a token shorter than 40 characters with no key in front of it
(`token was 0123…ef01`, 34 characters) is kept for the same reason. Mitigated by the log statements
themselves, which carry ids and counts only, by the `ExceptionSummary` caps, and by the log being
the administrator's only.

## Alternatives considered

| Option | Why not |
|---|---|
| Read back a log file | No filtering or paging without parsing it on every request; rotation and location vary by host and by how the container was started; the phone cannot reach it. |
| An external log stack (Loki, ELK) | A service the core would require, which non-negotiable 9 forbids, and the household's log would sit in a second system to secure. A self-hoster who wants one can still ship stdout to it. |
| Stdout only, as before | Kept: stdout is unchanged. On its own it answers nothing from the admin page, and it is gone after a container is recreated. |
| Redact when the page reads a row | A secret would sit in the database, in every backup of it and in every export, until read. Redacting at write time means a secret that reaches a log statement is never stored. |
| Let the administrator raise any logger | Raising HttpClient, Hibernate, Spring Security or Tomcat prints credentials and bind values. The administrator's session would be one request from that. |
| Let a level be set quieter (Warn, Error) | The person whose actions the log records could quieten it, act, and put it back. Info is the floor; nobody needs less. |
| Keep the audit trail only as log lines | The administrator sets the log's retention, so they could age their own record away. A table with its own fixed retention and an append-only trigger cannot be. |
| Permit the streamed download's `ASYNC` dispatch without authentication | It would work, but it is a `permitAll` on a protected route. Looking the bearer token up again keeps every dispatch authenticated. |

## Consequences

**Good:** the administrator can read what the server did, from the web or the phone, without a
shell, and follow one request or job run by its correlation id. More detail turns itself off. A
secret that slips into a log statement is not kept.

**Bad / costs:**

- The log now lives in the database, and so in its backups. Retention and the row cap bound it; the
  redaction is a second line of defence, not a reason to log anything sensitive.
- Events are dropped under a flood, by design. The page shows how many. There are separate budgets
  of 200 a second below Warn, at Warn and above, and for the audit trail, so a caller sending
  refused requests cannot crowd out who changed a level. Such a caller can still fill the row cap
  and push older ordinary history out sooner, but never the audit trail's lines; the console log is
  unaffected.
- The Changes to logging list and `admin_audit_events` add a year of rows; they are small (one per
  change or download) and bounded by the fixed 365 days.
- A raised level is ended by a check every minute on every instance, on its own switch
  (`budgetowl.logs.level-check-enabled`), separate from the purge. When that check cannot reach the
  database it ends levels from what this instance last applied, so Debug never outlasts its time
  because the database is down.
- The redactor is greedy: a harmless value next to a word like `name=` or `token=` reads
  `[redacted]`.
- The deny-list and the scopes are code: adding an area is a code change and a migration (the CHECK
  on `log_levels.area`).

**Follow-ups:** any new log statement still follows security-model.md: ids and counts, never
values. A new security-relevant event goes to `AuditLog`, not its class's logger.
