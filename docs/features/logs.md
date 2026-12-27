# Feature: Logs (Admin → Logs)

- **Status:** In progress for 0.8.2 — backend built (API, capture, levels, purge); web and phone in
  progress in this same change; user guide not yet written
- **Owner:** Repository owner
- **Last updated:** 2026-12-27
- **Related:** [ADR-0090](../adr/0090-logs-are-stored-in-the-instances-own-database-redacted-at-write-time.md)
  (where logs live and how they are kept safe), ADR-0029 (one instance
  administrator), ADR-0070 (System health), ADR-0016 (nothing leaves the instance),
  [admin-console.md](admin-console.md), [system-health.md](system-health.md),
  [bank-connections.md](bank-connections.md) (the sync summary's field names),
  `docs/architecture/security-model.md` "Logging and errors" (**mandatory**)
- **Designs:** None, like the rest of the console. Built from the console's existing language:
  a page title and lede, then one card per block, every value a token.

## Purpose

The owner, in their words: _"We should also have good debugging. And an admin page for logs. Logs
should default to 14 day period. Should be able to change log level in app and see them and they
should be deleted after a configurable amount of days. All configured via admin UI."_

Before this, finding out why something happened on a live instance meant `docker compose logs` or
SQL by hand, and the container log is gone after a recreate. Now the server keeps its own log for a
set number of days, and the administrator reads it in Admin → Logs, on the web or the phone: what
the last bank sync did and why, which request failed with the correlation id a person was shown,
what an import refused. They can turn up the detail for one part of the app for a while, and it
turns itself back down.

## User stories

- As the administrator, I open Admin → Logs and see the last 14 days, newest first, so that I can
  see what the server has been doing without a shell.
- As the administrator, I filter to warnings and errors in Bank sync, or search for a word, so that
  I find the one line that matters.
- As the administrator, I open an entry and tap "Show everything from this request", so that I see
  the whole story of one request or one job run.
- As the administrator, I turn Bank sync up to Debug for an hour, so that the next sync says why it
  did what it did — and I do not have to remember to turn it back.
- As the administrator, I choose how many days logs are kept, and I see how much is stored.
- As the administrator, I download what I filtered as a text or JSON file, to read it elsewhere or
  attach it to a bug report I write myself.

## Rules and behaviour

### 1. Who

Every route is the **instance administrator's** (ADR-0029), checked by
`AdministratorAccess.requireAdministrator` in the service on every request, like the rest of
`/api/admin/**`. A household `OWNER` who is not the administrator, a `MEMBER` and a `VIEWER` get
`403 not-instance-admin`. Nobody else sees the link.

### 2. What is stored

The server's own log events, as they happen, from every logger, at the levels the loggers are set
to. One row per event:

| Field | Bound | Notes |
| --- | --- | --- |
| `loggedAt` | | The event's instant, UTC |
| `level` | `ERROR` `WARN` `INFO` `DEBUG` `TRACE` | |
| `area` | see rule 4 | Worked out from the logger name when stored |
| `logger` | 200 chars | Full logger name, kept for the detail view |
| `thread` | 100 chars | |
| `message` | 2,000 chars | After redaction (rule 6), then cut with `…` |
| `exception` | 4,000 chars | A summary (`ExceptionSummary`): up to 5 causes, each its class and redacted message (500 chars at most), and up to 12 frames from our own code in all. Never the whole trace |
| `correlationId` | 64 chars, `[A-Za-z0-9-]` | The request's or the job run's (rule 7) |
| `householdId` | uuid | Where the code had resolved one; otherwise none |

**Never stored, by rule:** names, emails, amounts, payees, account names, account numbers, secrets.
The log statements are written not to carry them (security-model.md), and redaction (rule 6)
catches what slips.

The console log (`docker compose logs`) is unchanged: this is a second copy, not a replacement.
Events logged before the application context has started (the first seconds of start-up, Flyway's
migration lines) are only in the console log.

### 3. Capture never slows a request

A Logback appender (`DatabaseLogAppender`, in `com.budgetowl.logs.service.capture`, attached to the
root logger by `LogCaptureInstaller`) hands each event to a bounded in-memory queue (5,000 events)
and returns. One
background thread writes batches of up to 500 rows every second. If the queue is full, or more than
200 events a second arrive in a budget (one below Warn, one for Warn and above), the event is
**dropped and counted**; the log's own audit lines (`com.budgetowl.logs`) are never limited, so a
flood of refused requests cannot hide who changed a level; if the database refuses a batch,
the batch is dropped and counted. The count since start is shown on the page. A log line is never
worth a request waiting.

### 4. Areas

Raw logger names are not the interface. The page and the level settings speak in areas:

| Area | Label | Budget Owl packages |
| --- | --- | --- |
| `BANK_SYNC` | Bank sync | `com.budgetowl.bank`, `.bankmatch`, `.bankpair` |
| `IMPORTS` | Imports | `com.budgetowl.imports` |
| `AUTH` | Sign-in and accounts | `com.budgetowl.auth`, `.household` |
| `DEBT` | Debt | `com.budgetowl.debt` |
| `PLANNER` | Planner | `com.budgetowl.planner` |
| `WEB_REQUESTS` | Web requests | `com.budgetowl.common.web` |
| `OTHER` | Other Budget Owl | Any other `com.budgetowl` logger |
| `FRAMEWORK` | Server software | Everything else (Spring, the database pool, Flyway) |

`OTHER` and `FRAMEWORK` are filters only; levels are set for the app overall (`APP`, every
`com.budgetowl` logger) and the six named areas.

### 5. Changing the level

- Levels: `ERROR`, `WARN`, `INFO` (the default), `DEBUG`, `TRACE`. Set for `APP` or one area.
- Applied at once through Spring's `LoggingSystem`, to the area's Budget Owl packages and nothing
  else, and stored (`log_levels`) so it survives a restart. Every instance reapplies the stored
  levels every minute, so a second instance follows within a minute.
- **`DEBUG` and `TRACE` expire by themselves**: the request names a duration of 1 to 72 hours
  (the clients offer 1 hour, 4 hours and 24 hours; 24 is the default). When it passes, the setting
  is removed and the area falls back to the app's level, and the app to `INFO`. `ERROR`, `WARN` and
  `INFO` do not expire.
- Setting an area to its default (`INFO`) removes its stored row.
- **Never raised, whatever is asked:** any logger outside `com.budgetowl`. On top of that, the
  deny-list `LogLevelControl.DENIED` is hard-coded and tested: Apache HttpClient (`org.apache.hc`,
  `org.apache.http` — wire and headers), Hibernate's SQL and bind parameters (`org.hibernate`),
  Spring Security's and Spring Web's filter debug (`org.springframework.security`,
  `org.springframework.web`), `org.springframework.jdbc`, Tomcat's request plumbing
  (`org.apache.coyote`, `org.apache.tomcat`, `org.apache.catalina`), the JDBC driver and pool
  (`org.postgresql`, `com.zaxxer`), Flyway (`org.flywaydb`), the JDK's HTTP and security event
  loggers (`sun.net.www.protocol.http`, `jdk.internal.httpclient`, `jdk.event.security`), and the
  root logger. A name that is not
  under `com.budgetowl`, or is on the list, is refused before `LoggingSystem` sees it. The
  pins in `application.yml` and the turbo filters (`HttpClientLogSilencer`,
  `CredentialPathLogFilter`) stay in front regardless.
- Every change is logged at `INFO` with the administrator's user id, the area, the level and the
  expiry (the admin audit pattern: the actor and what moved). An expiry is logged too. Those lines
  land in the stored log, so the page shows its own history.

### 6. Redaction, at write time

Before a message or exception text is stored it is scrubbed (`LogRedactor`), and each pattern has a
unit test:

- a URL's user-info (`https://user:pass@host` → `https://[redacted]@host`) — a SimpleFIN access URL
  carries its credential there;
- `Authorization`, `Proxy-Authorization`, `Cookie`, `Set-Cookie`, `X-XSRF-TOKEN` and `X-CSRF-TOKEN`
  values;
- `Bearer …` tokens;
- anything shaped like a JWT (`eyJ….….…`);
- `key=value` / `key: value` / `"key":"value"` / escaped `\"key\":\"value\"` where the key names
  a secret, with any prefix or suffix: password, passwd, passphrase, secret (so `clientSecret`),
  token (so `setupTokenHash`), api key, access key, private key, credential, session id, code
  verifier. A quoted value goes to its closing quote (a passphrase with spaces goes whole), an
  unquoted one to the next delimiter or the next `key=`;
- the same shapes where the key names a person, an account or money, with any prefix or suffix:
  amount (so `amountMinor`), balance, payee (so `payeeName`), description, memo, email, name (so
  `firstName`, `accountName`), IBAN, account number, routing number, last four; and `pin`, `otp`,
  `cvv`, `cvc` by their exact names;
- long opaque runs: 40 or more characters of a base64/hex alphabet with a digit and a letter in
  them (a SimpleFIN setup token is base64 of a URL);
- email addresses;
- an amount with a currency symbol on either side or a code before it (`$12.34`, `45.00 €`,
  `USD 12.34`);
- PostgreSQL's `Failing row contains (…)`, anything after `Detail:`, and its `Key (column)=(value)`:
  each quotes the row a constraint refused.

A database exception (`SQLException`, the driver's, Hibernate's and Spring's data-access ones) keeps
only its class and constraint name in the exception summary, never its message, and the JDBC URL
sets `logServerErrorDetail=false` so the driver leaves the row out to begin with. Any cut made
before redaction goes back to the last whitespace, so no half-token escapes a rule; each cause's
message is redacted before it is cut.

A bare number is not redacted (ids, counts and statuses look the same), so a handled exception's
message such as `For input string: "1234.56"` can be stored; ADR-0090 records this as the known
residual gap.

The log statements themselves were audited for what is unsafe at `DEBUG` (bank, auth, imports); see
the ADR's "audit" section.

### 7. Correlation ids

- **Requests:** a filter ahead of Spring Security gives every request a fresh id in MDC
  (`correlationId`) and sends it back as `X-Correlation-Id`. An error response's `correlationId` is
  the same id, so "the error said `4f2c…`" finds every line of that request. An id the client sends
  is never used.
- **Background jobs:** every run through `JobRecorder.run` gets its own id, so one bank sync pass
  reads as one story. A run started inside a request keeps the request's id.
- `householdId` is put in MDC where the bank sync knows it.
- At `DEBUG`, `WEB_REQUESTS` logs one line per request: method, the **route pattern** (never the raw
  path — ids and tokens stay out), status and duration.

### 8. The bank sync explains itself

Each linked account a sync touches logs one counts-only line at `INFO`:

`bank sync link done runId=… connectionId=… linkId=… fetched=… written=… skipped=… held=…
rejected=… watermark=…`

(The names follow [bank-connections.md](bank-connections.md)'s run counts, which lists every bank
sync line.) The `pending` and `leftOut` counts come from a parallel 0.8.2 branch and are appended
to this line when the two merge. The reasons — why a row was skipped,
held or rejected — are at `DEBUG`, by row position and reason code. No amount, payee, description or
account name, at any level.

### 9. Retention and the row cap

- "Delete logs after N days": default **14**, from 1 to 90, stored in `log_settings` (V100).
- `LOG_PURGE`, every 5 minutes, deletes rows older than that, then the oldest rows past the row cap
  (`BUDGETOWL_LOGS_MAX_ROWS`, default 200,000, clamped to 10,000–2,000,000), in batches of 1,000 with
  `FOR UPDATE SKIP LOCKED`, so two instances purging at once neither block nor double-count. It
  registers with System health ("Log clean-up").
- The settings show the storage now: rows, the oldest entry, the space the table takes, the row
  cap and the events dropped since the server started.

## Data model

V100 (numbered clear of the sibling 0.8.2 work), additive only:

- `app_logs` — the rows above, `id uuid` primary key, `created_at`. Indexes on `(logged_at DESC)`,
  `(level, logged_at DESC)`, `(area, logged_at DESC)` and `(correlation_id)` where not null. No
  foreign key to `households`: a log row outlives what it mentions, and deleting a household must
  not be held up by its log.
- `log_settings` — one row forever (`id = 1`), `retention_days` (CHECK 1–90, default 14),
  `version`, `created_at`, `updated_at`, `updated_by`. V100 inserts it, so an existing install
  starts at 14 days.
- `log_levels` — `area` primary key (CHECK the seven names), `level` (CHECK), `expires_at`
  (required for `DEBUG`/`TRACE`, forbidden otherwise, by CHECK), `created_at`, `updated_at`,
  `updated_by`. Empty after V100, which is "everything at `INFO`".

`updated_by` is a plain uuid, not a foreign key, like the log rows.

## API

All under `/api/admin/logs`, all the administrator's (rule 1), CSRF on the writes, both transports.

| Method | Path | Purpose |
| --- | --- | --- |
| `GET` | `/api/admin/logs` | The page of entries |
| `GET` | `/api/admin/logs/{id}` | One entry in full |
| `GET` | `/api/admin/logs/export` | The filtered set as a file |
| `GET` | `/api/admin/logs/settings` | Levels, retention and storage |
| `PATCH` | `/api/admin/logs/settings` | Retention |
| `PUT` | `/api/admin/logs/levels/{area}` | One level |

**Filters** (`GET /api/admin/logs` and `/export`), every one optional:

| Param | Rule |
| --- | --- |
| `from`, `to` | ISO instants. Default the last 14 days to now. `from` before `to`, at most 90 days apart, else `400` naming the field |
| `level` | The **lowest** level shown: `WARN` means warnings and errors |
| `area` | One of the eight areas in rule 4 |
| `q` | 1–100 characters, matched case-insensitively against the message and the logger, as text: `%`, `_` and `\` are escaped, never a pattern |
| `correlationId` | 1–64 of `[A-Za-z0-9-]` |
| `page`, `size` | Default 0 and 50; `size` clamped to 200 |

`GET /api/admin/logs` →

```json
{ "content": [ { "id": "…", "loggedAt": "2026-12-27T09:00:00Z", "level": "INFO",
    "area": "BANK_SYNC", "logger": "com.budgetowl.bank.service.BankSyncService",
    "thread": "bank-sync-1", "message": "bank sync link done …", "hasException": false,
    "correlationId": "4f2c…" } ],
  "page": 0, "size": 50, "totalElements": 1, "totalPages": 1,
  "from": "2026-12-13T09:00:00Z", "to": "2026-12-27T09:00:00Z" }
```

`GET /api/admin/logs/{id}` → the same fields plus `exception` (text or null) and `householdId`
(uuid or null). An unknown id is `404`.

`GET /api/admin/logs/export?format=TEXT|JSON` (default `TEXT`) → `text/plain` or
`application/json`, `Content-Disposition: attachment`, newest first, at most 5,000 entries;
`X-Log-Export-Truncated: true` when there were more. JSON is the `content` array's shape with
`exception` added.

`GET /api/admin/logs/settings` →

```json
{ "retentionDays": 14, "minRetentionDays": 1, "maxRetentionDays": 90,
  "levels": [ { "area": "APP", "level": "INFO", "defaultLevel": "INFO", "expiresAt": null,
                "changedAt": null } ],
  "debugDurationsHours": [1, 4, 24], "defaultDebugDurationHours": 24, "maxDebugDurationHours": 72,
  "storage": { "rows": 1200, "oldestAt": "2026-12-13T09:00:00Z", "bytes": 532480,
               "maxRows": 200000, "droppedSinceStart": 0 },
  "version": 0 }
```

`levels` always lists `APP` then the six areas, in that order.

`PATCH /api/admin/logs/settings` `{ "retentionDays": 30, "version": 0 }` → the settings.
`retentionDays` outside 1–90 is `400`; a `version` that is not the stored one is
`409 stale-version`.

`PUT /api/admin/logs/levels/{area}` `{ "level": "DEBUG", "durationHours": 4 }` → the settings.
`area` is `APP` or one of the six; `durationHours` (1–72) applies to `DEBUG`/`TRACE` only and is
ignored otherwise; omitted, it is 24. Anything else is `400`.

## UI

### Web — `/admin/logs`

Its own lazy page under the admin routes (behind `instanceAdminGuard`), linked from the Admin page
beside System health. Self-contained (`features/admin/logs/`), so it ports to the redesign as one
folder.

1. **Filters**, in one row on a desktop and stacked on a phone: _Time_ (Last hour, Last 24 hours,
   Last 14 days — the default — Last 30 days, Last 90 days), _Level_ (Everything, Debug and above,
   Info and above, Warnings and errors, Errors only), _Area_ (All, then rule 4's labels), and a
   _Search_ box. A "Showing one request" chip with Clear when a correlation id is applied.
2. **Entries**: time, a level tag, the area, and the message on one line, newest first, 50 a page
   with Newer/Older ("Entries: N", hidden at none). The window is fixed when the filters change, so
   paging never shifts rows. Empty: "Nothing logged in this time." Clicking an entry opens it.
3. **An entry**: the full message, the exception summary when there is one, then the facts (time,
   level, area, logger, thread, correlation id) and **Show everything from this request**, which
   applies that correlation id alone over Last 90 days ending now, clearing level, area and search:
   a job's run can last minutes, and a narrower window could cut part of it off. Web and phone
   behave the same.
4. **Download**: Text file or JSON file, of what the filters show.
5. **Log settings** card: _Detail_ — the app overall and each area, each with its level and, for
   Debug and Trace, how long ("Debug until 14:30, then back to Info"), and _Back to normal_;
   _Keep logs for_ N days with Save; and _Storage_ — entries, oldest entry, space used, the cap, and
   dropped events when there are any.

### Phone

Admin → **Logs** opens the list with the same filters in a sheet, an entry screen with the same
facts and "Show everything from this request", Download (shares the file through the system share
sheet), and **Log settings** with the same three blocks.

## Security considerations

- **Administrator only** (rule 1), in the service, both transports, tested with a second `OWNER`.
- **Nothing leaves the instance.** No shipping, no service to send to; the export is a file the
  administrator downloads (ADR-0016).
- **Bounded queries:** a 90-day range, `size` ≤ 200, `q` ≤ 100 characters escaped for `LIKE`, an
  export ≤ 5,000 rows, and indexes on time, level, area and correlation id. Nothing from the request
  reaches SQL but bound parameters.
- **Bounded storage:** per-field caps, a row cap, time retention, a queue and a rate cap.
- **Raising a level cannot leak a secret:** only `com.budgetowl` loggers, a hard-coded deny-list, and
  every turbo filter and pin still in front. `DEBUG` expires.
- **Redaction at write time** (rule 6), so a secret that reaches a log statement is not stored.
- **The page shows only what the log holds.** It has no figure of money, by construction: none is
  logged.

## Edge cases

- An instance upgraded from 0.8.1 starts with 14 days, `INFO` everywhere and an empty log that fills
  from start-up.
- The database down: batches fail, are dropped and counted; requests are untouched.
- A level row whose expiry passed while the server was off is removed at start-up, before anything
  applies it.
- Two administrators' tabs changing retention: the second gets `409 stale-version`.
- An area set to Debug while the app is at Warn: the area wins for its own packages.

## Out of scope

- Shipping logs anywhere (syslog, a SaaS): ADR-0016, and the console log already exists for that.
- Logs from the frontend or the phone.
- Raising third-party loggers from the UI, ever.
- Full-text search indexes (`pg_trgm`): the row cap keeps a scan cheap, and the extension is one
  more thing the database must allow.

## Testing notes

Unit tests:

- `LogRedactorTest` — every pattern, and that ordinary lines (UUIDs, class names, counts) survive.
- `LogAreaTest` — logger name to area (a missing logger is `FRAMEWORK`), the minimum-level filter,
  `q` matched as text and never as a pattern, a stored `DEBUG` level ending at its expiry.
- `DatabaseLogAppenderTest` — batching, every cap, dropping when the queue is full, the rate cap,
  dropping on a failed batch, and no recursion from the writer's own thread.
- `LogLevelControlTest` — area mapping, the deny-list refused, nothing outside `com.budgetowl`.

API integration tests (`com.budgetowl.api`):

- `LogLevelExpiryIT` — a `DEBUG` level ends by itself and falls back to `INFO`, a level still running
  is put back after a restart and one that ended while the server was down is not, the app level
  raises every area and an area can still be quieter.
- `LogPurgeIT` — retention honoured, the row cap honoured, concurrent purges.
- `LogsIT` — the authorisation matrix (unauthenticated, `VIEWER`, `MEMBER`, a second `OWNER`, CSRF,
  bearer), validation, paging, filters, `q` with `%` and `_`, export, the level and retention
  writes, the audit line, and a captured line that is stored redacted.

Persistence:

- `persistence/LogsUpgradeIT` — V100 against the demo fixture data: 14 days, `INFO`, nothing else changed.

Clients (in progress in this same change):

- Web `logs.page.spec.ts` and `logs-data.spec.ts` (exist), phone `logs_test.dart` (exists), and
  `tools/ui/specs/app/logs.spec.ts` in both viewports and both themes (not yet written).
