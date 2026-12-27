# ADR-0090: Logs are stored in the instance's own database, redacted at write time

- **Status:** Accepted
- **Date:** 2026-12-27
- **Deciders:** Repository owner, implemented for 0.8.2
- **Amends:** [ADR-0070](0070-system-health-is-a-read-only-admin-page-fed-by-fixed-queries-and-a-host-written-record.md),
  where "upgrades and logs stay out of scope"; and [admin-console.md](../features/admin-console.md),
  "Out of scope: running or configuring backups, upgrades, logs, metrics … Upgrades and logs stay
  out". Logs are now in scope, as [logs.md](../features/logs.md). Upgrades stay out.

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
  returns. One daemon thread (`log-store`) writes batches of up to **500** rows, waiting up to a
  second for the first. At most **200 events a second** are kept. A full queue, an event past the
  rate cap, an unreadable event and a batch the database refuses are all **dropped and counted**;
  the count since start is on the page. The appender never blocks the thread that logged.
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
- `key=value`, `key: value`, `"key":"value"` and escaped `\"key\":\"value\"` where the key names
  a secret, with any prefix or suffix (`newPassword`, `setupTokenHash`: password, passwd,
  passphrase, secret, token, api key, access key, private key, credential, session id,
  code verifier). A quoted value goes to its closing quote, so a passphrase with spaces goes whole;
  an unquoted one to the next delimiter or the next `key=`;
- the same shapes where the key names a person, an account or money, with any prefix or suffix
  (`amountMinor`, `payeeName`, `accountNumber`: amount, balance, payee, description, memo, email,
  name, IBAN, account number, routing number, last four), and `pin`, `otp`, `cvv`, `cvc` exactly;
- email addresses, and an amount with a currency symbol on either side or a currency code before it
  (`$12.34`, `45.00 €`, `USD 12.34`);
- runs of 40 or more base64/hex-alphabet characters containing both a digit and a letter (keys,
  setup tokens, hashes). UUIDs and correlation ids are shorter and survive.

Then each field is capped (cut with `…`): logger 200, thread 100, message 2,000, exception 4,000
characters. The exception is never the whole trace: `ExceptionSummary` keeps at most 5 causes (class
and message, each message redacted and then cut to 500 characters) and at most 12 frames from
`com.budgetowl` code. **A database exception keeps no message**, only its constraint's name: by
class name (`SQLException`, `org.postgresql.`, Hibernate's and Spring's data-access exceptions),
because its message can quote the row.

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
- `DEBUG` and `TRACE` always expire: 1 to 72 hours, 24 by default. The scope then falls back to the
  app's level, and the app to `INFO`. A CHECK on `log_levels` requires an expiry for `DEBUG`/`TRACE`
  and forbids one otherwise; `INFO` is never stored.
- **Only `com.budgetowl` loggers can be changed.** `LogLevelControl` refuses any other name before
  `LoggingSystem` sees it, and also refuses anything on a hard-coded deny-list, `LogLevelControl.DENIED`,
  unit-tested in `LogLevelControlTest`: `org.apache.hc`, `org.apache.http`, `org.hibernate`,
  `org.springframework.security`, `org.springframework.web`, `org.springframework.jdbc`,
  `org.apache.coyote`, `org.apache.tomcat`, `org.apache.catalina`, `org.postgresql`, `com.zaxxer`,
  `org.flywaydb`, `jdk.event.security`, `sun.net.www.protocol.http`, `jdk.internal.httpclient`, and
  the root logger. The list is in code, not configuration, so no setting can shorten it. The pins in
  `application.yml` and the turbo filters (`HttpClientLogSilencer`, `CredentialPathLogFilter`) stay in
  front of everything.

### Retention

- `log_settings.retention_days`: 1 to 90, 14 by default (V100 inserts the row, so an existing
  install starts at 14).
- `LogPurge` (job `LOG_PURGE`, registered with System health) runs every 5 minutes, first 2 minutes
  after start. It deletes rows past the retention, then the oldest rows past a hard row cap,
  `budgetowl.logs.max-rows` (default 200,000, clamped to 10,000–2,000,000 rather than refused, so a
  typo cannot stop the server starting). Each batch of 1,000 is its own transaction and picks its
  rows `FOR UPDATE SKIP LOCKED`, so several instances can purge at once without waiting on each
  other or deleting a row twice.

### Correlation ids

- `CorrelationIdFilter`, ahead of Spring Security, puts a fresh server-made id in MDC and in the
  `X-Correlation-Id` response header for every request. An id the client sends is never used: it
  would let a caller write what it liked into the log and tie its lines to someone else's request.
- `JobRecorder.run` does the same for every job run that is not already inside a request.
- `ApiProblem.newCorrelationId` returns the request's id, so an error response's `correlationId`
  is the same one, and "Show everything from this request" finds every line of it.

### Access and audit

Every route is the instance administrator's, checked by `AdministratorAccess.requireAdministrator`
(ADR-0029). A level change, a retention change and a download each log one `INFO` line with the
actor's user id and what moved (a download logs format, row count and whether it was cut short,
never its filters). Those lines land in the stored log.

### What the audit of existing log lines found

The existing `INFO` and `WARN` lines in bank, auth and imports carry ids and counts only; the auth
lines also carry the source IP, which security-model.md requires for the audit trail. There were no
`DEBUG` or `TRACE` lines there before this change, so raising those areas exposes only the lines
written for it, which are counts and ids (bank-connections.md, "What a sync logs").

**Known residual gap.** A handled exception's message can carry a bare number, such as a
`NumberFormatException`'s `For input string: "1234.56"`. The redactor does not treat a number
without a currency symbol as money, because ids, counts and statuses look the same. Mitigated by the
`ExceptionSummary` caps and by the log being the administrator's only.

## Alternatives considered

| Option | Why not |
|---|---|
| Read back a log file | No filtering or paging without parsing it on every request; rotation and location vary by host and by how the container was started; the phone cannot reach it. |
| An external log stack (Loki, ELK) | A service the core would require, which non-negotiable 9 forbids, and the household's log would sit in a second system to secure. A self-hoster who wants one can still ship stdout to it. |
| Stdout only, as before | Kept: stdout is unchanged. On its own it answers nothing from the admin page, and it is gone after a container is recreated. |
| Redact when the page reads a row | A secret would sit in the database, in every backup of it and in every export, until read. Redacting at write time means a secret that reaches a log statement is never stored. |
| Let the administrator raise any logger | Raising HttpClient, Hibernate, Spring Security or Tomcat prints credentials and bind values. The administrator's session would be one request from that. |

## Consequences

**Good:** the administrator can read what the server did, from the web or the phone, without a
shell, and follow one request or job run by its correlation id. More detail turns itself off. A
secret that slips into a log statement is not kept.

**Bad / costs:**

- The log now lives in the database, and so in its backups. Retention and the row cap bound it; the
  redaction is a second line of defence, not a reason to log anything sensitive.
- Events are dropped under a flood, by design. The page shows how many. There are separate budgets
  of 200 a second below Warn and at Warn and above, and the log's own audit lines (`com.budgetowl.logs`)
  are never limited, so a caller sending refused requests cannot crowd out who changed a level.
  Such a caller can still fill the row cap and push older history out sooner; the console log is
  unaffected.
- A raised level is ended by a check every minute on every instance, on its own switch
  (`budgetowl.logs.level-check-enabled`), separate from the purge. When that check cannot reach the
  database it ends levels from what this instance last applied, so Debug never outlasts its time
  because the database is down.
- The redactor is greedy: a harmless value next to a word like `name=` or `token=` reads
  `[redacted]`.
- The deny-list and the scopes are code: adding an area is a code change and a migration (the CHECK
  on `log_levels.area`).

**Follow-ups:** the web page and the phone screens (in progress in the same change), and the user
guide. Any new log statement still follows security-model.md: ids and counts, never values.
