# Feature: Logs (Admin → Logs)

- **Status:** In progress for 0.8.2 — backend, web, phone and user guide built; revised after a
  security review (Info is the floor, a separate audit trail, a third-party floor, redaction off the
  request thread, a streamed download). Screenshots to be recaptured.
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
- As the administrator, I see who changed logging and who downloaded it, and nobody — me included
  — can quieten or clear that record.

## Rules and behaviour

### 1. Who

Every route is the **instance administrator's** (ADR-0029), checked by
`AdministratorAccess.requireAdministrator` in the service on every request, like the rest of
`/api/admin/**`. A household `OWNER` who is not the administrator, a `MEMBER` and a `VIEWER` get
`403 not-instance-admin`. Nobody else sees the link.

### 2. What is stored

The server's own log events, as they happen, at the levels the loggers are set to: Nightjar's own
at every level they log at, **anyone else's from `INFO` up only**, and Hibernate's SQL and bind
loggers (`org.hibernate.SQL`, `org.hibernate.orm.jdbc.bind`, `org.hibernate.type`) never, whatever
they are set to. Root at `TRACE` stores no SQL and no bound value. One row per event:

| Field | Bound | Notes |
| --- | --- | --- |
| `loggedAt` | | The event's instant, UTC |
| `level` | `ERROR` `WARN` `INFO` `DEBUG` `TRACE` | |
| `area` | see rule 4 | Worked out from the logger name when stored |
| `logger` | 200 chars | Full logger name, kept for the detail view |
| `thread` | 100 chars | |
| `message` | 2,000 chars | After redaction (rule 6), then cut with `…` |
| `exception` | 4,000 chars | A summary (`ExceptionSummary`): up to 5 causes, each its class and redacted message (500 chars at most, one line), and up to 12 frames from our own code in all. Never the whole trace; no message at all when any cause is the database's (rule 6) |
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
and returns. The thread that logged only copies (the message cut at a word, and an exception's class
names, messages cut at a word and our own frames): **redaction and the caps run on the writer's
thread**, so no pattern runs on a request's. One background thread writes batches of up to 500 rows
every second. If the queue is full, or more than 200 events a second arrive in a budget (one below
Warn, one for Warn and above, one for the audit trail of rule 10), the event is **dropped and
counted**: a flood of refused requests cannot crowd out who signed in or who changed a level, and
the audit trail, which a failed sign-in adds to, is bounded too. If the database refuses a batch,
the batch is dropped and counted. The count since start is shown on the page. A log line is never
worth a request waiting. A third-party event below `INFO` (rule 2) is not stored and not counted.

### 4. Areas

Raw logger names are not the interface. The page and the level settings speak in areas:

| Area | Label | Nightjar Budget packages |
| --- | --- | --- |
| `BANK_SYNC` | Bank sync | `com.budgetowl.bank`, `.bankmatch`, `.bankpair` |
| `IMPORTS` | Imports | `com.budgetowl.imports` |
| `AUTH` | Sign-in and accounts | `com.budgetowl.auth`, `.household` |
| `DEBT` | Debt | `com.budgetowl.debt` |
| `PLANNER` | Planner | `com.budgetowl.planner` |
| `WEB_REQUESTS` | Web requests | `com.budgetowl.common.web` |
| `OTHER` | Other Nightjar Budget | Any other `com.budgetowl` logger |
| `FRAMEWORK` | Server software | Everything else (Spring, the database pool, Flyway) |

`OTHER` and `FRAMEWORK` are filters only; levels are set for the app overall (`APP`, every
`com.budgetowl` logger) and the six named areas.

### 5. Changing the level

- Levels: **`INFO` (normal), `DEBUG` or `TRACE`**, for `APP` or one area. **Nothing is ever set
  quieter than `INFO`**: `WARN` and `ERROR` are refused `400 validation-failed` naming `level`, the
  CHECK on `log_levels` allows only `DEBUG` and `TRACE`, and `LogLevelControl` puts any other level
  back to start-up. Otherwise the person the log records could quieten it, act, and put it back.
- Applied at once through Spring's `LoggingSystem`, to the area's Nightjar Budget packages and nothing
  else, and stored (`log_levels`) so it survives a restart. Every instance reapplies the stored
  levels every minute, so a second instance follows within a minute.
- **`DEBUG` and `TRACE` expire by themselves**: the request names a duration of 1 to 72 hours
  (the clients offer 1 hour, 4 hours and 24 hours; 24 is the default). When it passes, the setting
  is removed and the area falls back to the app's level, and the app to `INFO`.
- Setting an area to `INFO` (Back to normal) removes its stored row.
- **Never raised, whatever is asked:** any logger outside `com.budgetowl`. On top of that, the
  deny-list `LogLevelControl.DENIED` is hard-coded and tested: Apache HttpClient (`org.apache.hc`,
  `org.apache.http` — wire and headers), Hibernate's SQL and bind parameters (`org.hibernate`),
  Spring Security's and Spring Web's filter debug (`org.springframework.security`,
  `org.springframework.web`), `org.springframework.jdbc`, Tomcat's request plumbing
  (`org.apache.coyote`, `org.apache.tomcat`, `org.apache.catalina`), the JDBC driver and pool
  (`org.postgresql`, `com.zaxxer`), Flyway (`org.flywaydb`), the JDK's HTTP and security event
  loggers (`sun.net.www.protocol.http`, `jdk.internal.httpclient`, `jdk.event.security`), the audit
  trail (`com.budgetowl.audit`, rule 10), and the root logger. A name that is not under
  `com.budgetowl`, or is on the list, is refused before `LoggingSystem` sees it. The pins in
  `application.yml` and the turbo filters (`HttpClientLogSilencer`, `CredentialPathLogFilter`) stay
  in front regardless.
- Every change, and every expiry, is on the audit trail (rule 10).

### 6. Redaction, at write time

Before a message or exception text is stored it is scrubbed (`LogRedactor`), on the writer's thread,
and each pattern has a unit test:

- a URL's user-info (`https://user:pass@host` → `https://[redacted]@host`), and one with a space in
  it that no longer parses (`https://user:pass with space@host`) — a SimpleFIN access URL carries
  its credential there;
- `Authorization`, `Proxy-Authorization`, `Cookie`, `Set-Cookie`, `X-XSRF-TOKEN` and `X-CSRF-TOKEN`
  values;
- `Bearer …` tokens, `Basic` credentials outside a header (`Basic%20dXNl…`), and `bo_` tokens of 16
  or more characters;
- anything shaped like a JWT (`eyJ….….…`);
- Bean Validation's `rejected value […]` (a password, the last four of a card) and Hibernate's
  bound parameters (`<- […]`, `as [VARCHAR] - […]`);
- `key=value` / `key: value` / `"key":"value"` / `'key': value` / escaped `\"key\":\"value\"`
  where the key names a secret, anywhere in it: password, passwd, passphrase, pwd, secret (so
  `clientSecret`), token (so `setupTokenHash`), api key, access key, private key, credential,
  session (so `BUDGETOWL_SESSION`), code verifier, remember-me, xsrf, csrf. A quoted value goes to
  its closing quote (a passphrase with spaces goes whole), an unquoted one to the next delimiter or
  the next `key=`;
- the same shapes where the key names a person, an account or money: amount (so `amountMinor`),
  balance, payee (so `payeeName`), description, memo, email, name (so `firstName`, `accountName`),
  IBAN, account number, routing number, last four; and `pin`, `otp`, `cvv`, `cvc` and `pass` as
  whole words, alone or after `_ . -` (`db_pass`, never `bypass`);
- long opaque runs: 40 or more characters of a base64/hex alphabet with a digit and a letter in
  them (a SimpleFIN setup token is base64 of a URL);
- email addresses;
- an amount with a currency symbol on either side or a code before it (`$12.34`, `45.00 €`,
  `USD 12.34`);
- an IBAN, with or without its spaces; a card number in groups of four; and a run of 8 or more
  digits on its own (an account or routing number). Not inside a word or beside a dash, so UUIDs,
  ids, counts, ports and timestamps survive;
- PostgreSQL's `Failing row contains (…)`, anything after `Detail:`, and its `Key (column)=(value)`:
  each quotes the row a constraint refused.

**In linear time.** Input is cut to 8,000 characters before any pattern; every pattern is anchored,
starts only at a run's beginning, or takes a run possessively; and `key=value` is a single scan that
reads each key back from its `=` or `:`. Two dozen hostile 8,000-character lines redact in under
20 ms each once warm (`LogRedactorTest`); the review had measured 50 to 120 ms before.

**A database exception keeps no message, anywhere in its chain.** If any cause is an
`SQLException`, a Spring `DataAccessException` (`JpaSystemException`, `CannotAcquireLockException`
…), a JPA `PersistenceException` or a Hibernate `JDBCException` — tested by `instanceof`, or by name
for a proxy with no throwable — every cause keeps only its class, and a constraint's name. The JDBC
URL sets `logServerErrorDetail=false` so the driver leaves the row out to begin with. Any cut made
before redaction goes back to the last whitespace, so no half-token escapes a rule; each cause's
message is redacted before it is cut, and its line breaks become spaces.

A short bare number is not redacted (ids, counts and statuses look the same), so a handled
exception's message such as `For input string: "1234.56"` can be stored, and so can free text with
no key and no shape; ADR-0090 records these as the known residual gaps.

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

- "Delete logs after N days": default **14**, from 1 to 90, stored in `log_settings` (V98).
- `LOG_PURGE`, every 5 minutes, deletes rows older than that, then the oldest rows past the row cap
  (`BUDGETOWL_LOGS_MAX_ROWS`, default 200,000, clamped to 10,000–2,000,000), in batches of 1,000 with
  `FOR UPDATE SKIP LOCKED`, so two instances purging at once neither block nor double-count. It
  registers with System health ("Log clean-up").
- **The row cap never evicts a line of the audit trail** (rule 10): it counts and deletes only the
  other rows. Audit lines go with the days only.
- The same job deletes `admin_audit_events` rows once they are **365 days** old: a fixed rule, not a
  setting.
- The settings show the storage now: rows, the oldest entry, the space the table takes, the row
  cap and the events dropped since the server started.

### 10. The audit trail: not silenced or erased by the person it records

The administrator tunes the stored log; the record of what they did is kept where they cannot.

- **Its own logger, `com.budgetowl.audit`** (`AuditLog`): sign-in succeeded and failed (with the
  source IP), phone token issued, device signed out, log level changed and expired, retention
  changed, logs downloaded (format, row count, cut short or not; never the filters). Pinned at
  `INFO` in `application.yml`, so no level set on `com.budgetowl` reaches it; in no `LevelScope`;
  refused by `LogLevelControl`. Its lines are stored like any other (area "Other Nightjar Budget") and
  the row cap never evicts them.
- **Its own table, `admin_audit_events`** (V99): a row for every level change, retention change and
  download, in the same transaction as the change — id, when, the actor's user id, the action, and a
  small detail (an area and a level, a number of days, a format and a row count). Append-only, by
  trigger, for any role but the owner: no update, no delete before 365 days, and `created_at` set
  by the database on insert so no row can be backdated. The log's retention never
  touches it.
- **On the page: "Changes to logging"**, the newest ten, newest first: what (_Bank sync set to
  Debug_, _Logs kept for 30 days_, _Downloaded as a text file_), who (_You_, a name, or _A removed
  account_) and when.

## Data model

V98 and V99, numbered after release 0.8.2's V97, which merges first (no gap: gotchas.md), additive
only:

- `app_logs` (V98) — the rows above, `id uuid` primary key, `created_at`. Indexes on
  `(logged_at DESC)`, `(level, logged_at DESC)`, `(area, logged_at DESC)` and `(correlation_id)`
  where not null. No foreign key to `households`: a log row outlives what it mentions, and deleting
  a household must not be held up by its log.
- `log_settings` (V98) — one row forever (`id = 1`), `retention_days` (CHECK 1–90, default 14),
  `version`, `created_at`, `updated_at`, `updated_by`. V98 inserts it, so an existing install starts
  at 14 days.
- `log_levels` (V98) — `area` primary key (CHECK the seven names), `level` (CHECK `DEBUG` or
  `TRACE` only), `expires_at` (required, by CHECK), `created_at`, `updated_at`, `updated_by`. Empty
  after V98, which is "everything at `INFO`".
- `admin_audit_events` (V99) — `id uuid`, `occurred_at`, `actor_user_id` (a plain uuid, no foreign
  key), `action` (CHECK `LOG_LEVEL_CHANGED`, `LOG_RETENTION_CHANGED`, `LOGS_DOWNLOADED`), `detail`
  (`jsonb` object, at most 1,000 characters, built by PostgreSQL from bound values), `created_at`.
  No `updated_at`: the trigger `trg_admin_audit_events_append_only` refuses any update, and any
  delete of a row written less than 365 days ago. Index on `(occurred_at DESC)`. Empty after V99.

`updated_by` and `actor_user_id` are plain uuids, not foreign keys, like the log rows.

## API

All under `/api/admin/logs`, all the administrator's (rule 1), CSRF on the writes, both transports.
The download is one of the writes: it records itself and takes the one pass, so it is a `POST`.

| Method | Path | Purpose |
| --- | --- | --- |
| `GET` | `/api/admin/logs` | The page of entries |
| `GET` | `/api/admin/logs/{id}` | One entry in full |
| `POST` | `/api/admin/logs/export` | The filtered set as a file. No body; the filters are query parameters |
| `GET` | `/api/admin/logs/settings` | Levels, retention and storage |
| `PATCH` | `/api/admin/logs/settings` | Retention |
| `PUT` | `/api/admin/logs/levels/{area}` | One level |

**Filters** (`GET /api/admin/logs` and `POST /api/admin/logs/export`), every one optional:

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

`POST /api/admin/logs/export?format=TEXT|JSON` (default `TEXT`), with no body → `text/plain` or
`application/json`, `Content-Disposition: attachment`, newest first, at most 5,000 entries;
`X-Log-Export-Truncated: true` when there were more. JSON is the `content` array's shape with
`exception` added. **Streamed**: written as the database returns the rows. **One at a time per
instance**: a second while one runs is `409 log-export-busy`. Recorded before the first byte
(rule 10). **A `POST`, though it reads**, because it writes the audit row and takes the pass: as a
`GET`, the `SameSite=Lax` session cookie rode a cross-site navigation, and a hostile page could
make an administrator's browser record downloads, save a file and hold the pass so their own
download was `409`. A session without the CSRF token is now `403 csrf-token-required` before
either happens (`LogsIT`, and `AuthorizationBrowserSweepIT`'s sweep of every non-`GET` route); the
bearer transport is exempt as on every write. A `GET` of the path is no
download. In the text file, every field has its line breaks, tabs and backslashes escaped
(`\n`, `\t`, `\\`), so each entry is exactly one line; its exception follows, one line per cause
or frame, each starting with a tab and `| `, which no escaped field can contain — a message cannot
forge an entry.

`GET /api/admin/logs/settings` →

```json
{ "retentionDays": 14, "minRetentionDays": 1, "maxRetentionDays": 90,
  "levels": [ { "area": "APP", "level": "INFO", "defaultLevel": "INFO", "expiresAt": null,
                "changedAt": null } ],
  "debugDurationsHours": [1, 4, 24], "defaultDebugDurationHours": 24, "maxDebugDurationHours": 72,
  "storage": { "rows": 1200, "oldestAt": "2026-12-13T09:00:00Z", "bytes": 532480,
               "maxRows": 200000, "droppedSinceStart": 0 },
  "version": 0,
  "changes": [ { "occurredAt": "2026-12-27T09:30:00Z", "action": "LOG_LEVEL_CHANGED",
                 "actorName": "Ada", "byYou": true, "area": "BANK_SYNC", "level": "DEBUG",
                 "expiresAt": "2026-12-27T13:30:00Z", "retentionDays": null, "format": null } ] }
```

`levels` always lists `APP` then the six areas, in that order. `changes` is the newest ten of rule
10, newest first; each action fills its own fields and leaves the rest null; `actorName` is null
once the account is gone. A client reads a missing `changes` as none.

`PATCH /api/admin/logs/settings` `{ "retentionDays": 30, "version": 0 }` → the settings.
`retentionDays` outside 1–90 is `400`; a `version` that is not the stored one is
`409 stale-version`.

`PUT /api/admin/logs/levels/{area}` `{ "level": "DEBUG", "durationHours": 4 }` → the settings.
`area` is `APP` or one of the six; `level` is `INFO`, `DEBUG` or `TRACE` — `WARN` and `ERROR` are
`400 validation-failed` naming `level`; `durationHours` (1–72) applies to `DEBUG`/`TRACE` only and
is ignored for `INFO`; omitted, it is 24. Anything else is `400`.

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
5. **Log settings** card: _Detail_ — the app overall and each area, each with its level (a choice
   of Info, Debug and Trace; nothing quieter) and, for Debug and Trace, how long ("Debug until
   14:30, then back to normal"), and _Back to normal_; _Keep logs for_ N days with Save; _Storage_ —
   entries, oldest entry, space used, the cap, and dropped events when there are any; and _Changes
   to logging_ — rule 10's list, a plain list with no colour, what on one line and who and when
   under it, or "No changes yet." A download reads the settings again afterwards, so it joins the
   list; one refused as busy says "Another download is still running. Try again in a moment."

### Phone

Admin → **Logs** opens the list with the same filters in a sheet, an entry screen with the same
facts and "Show everything from this request", Download (shares the file through the system share
sheet; a busy one says so), and **Log settings** with the same four blocks, Changes to logging
last.

## Security considerations

- **Administrator only** (rule 1), in the service, both transports, tested with a second `OWNER`.
- **Nothing leaves the instance.** No shipping, no service to send to; the export is a file the
  administrator downloads (ADR-0016).
- **Bounded queries:** a 90-day range, `size` ≤ 200, `q` ≤ 100 characters escaped for `LIKE`, an
  export ≤ 5,000 rows, and indexes on time, level, area and correlation id. Nothing from the request
  reaches SQL but bound parameters.
- **Bounded storage:** per-field caps, a row cap, time retention, a queue and a rate cap.
- **Raising a level cannot leak a secret:** only `com.budgetowl` loggers, a hard-coded deny-list, and
  every turbo filter and pin still in front, and nothing below `INFO` from anyone else's code is
  stored. `DEBUG` expires.
- **Nothing can be set quieter than `INFO`**, and the audit trail (rule 10) has its own logger and
  its own append-only table, so the person it records can neither silence nor erase it.
- **Redaction at write time** (rule 6), off the request thread and in linear time, so a secret that
  reaches a log statement is not stored and a hostile line cannot hold the writer.
- **The download**: a `POST` so that CSRF covers its audit row and its pass, streamed, one at a
  time per instance, escaped so no line can be forged. A phone's streamed download is authenticated
  on every dispatch, its `ASYNC` continuation included.
- **The page shows only what the log holds.** It has no figure of money, by construction: none is
  logged.

## Edge cases

- An instance upgraded from 0.8.1 starts with 14 days, `INFO` everywhere, an empty log that fills
  from start-up, and no changes to logging.
- The database down: batches fail, are dropped and counted; requests are untouched.
- A level row whose expiry passed while the server was off is removed at start-up, before anything
  applies it.
- Two administrators' tabs changing retention: the second gets `409 stale-version`.
- An area set to Debug while the app is at Trace: the area wins for its own packages, and is
  quieter than the rest.
- A download whose body never ran (the client gone first): its pass lapses after five minutes, so
  downloads are not blocked until a restart.

## Out of scope

- Shipping logs anywhere (syslog, a SaaS): ADR-0016, and the console log already exists for that.
- Logs from the frontend or the phone.
- Raising third-party loggers from the UI, ever.
- Full-text search indexes (`pg_trgm`): the row cap keeps a scan cheap, and the extension is one
  more thing the database must allow.

## Testing notes

Unit tests:

- `LogRedactorTest` — every pattern; each hole the security review found (`rejected value`, bound
  parameters, `'key':`, IBANs, digit runs, `pass`/`pwd`, `bo_` tokens, and the reviewer's other
  probes); that ordinary ids, counts, ports and timestamps survive; and two dozen hostile
  8,000-character lines, each under 20 ms once warm.
- `ExceptionSummaryTest` — the snapshot only copies, the render redacts; a `JpaSystemException` and a
  `CannotAcquireLockException` keep no message at any depth; a cause stays on one line.
- `LogAreaTest` — logger name to area (a missing logger is `FRAMEWORK`), the minimum-level filter,
  `q` matched as text and never as a pattern, a stored `DEBUG` level ending at its expiry, only
  Debug and Trace storable, and no scope covering the audit trail.
- `DatabaseLogAppenderTest` — batching, every cap, dropping when the queue is full, the rate cap,
  the audit trail's own bounded budget, nothing below `INFO` from anyone else's code (Hibernate's
  SQL and bind at any level), a database exception anywhere in the chain, dropping on a failed
  batch, and no recursion from the writer's own thread.
- `LogLevelControlTest` — area mapping, the deny-list refused (the audit trail too), nothing outside
  `com.budgetowl`, nothing applied quieter than `INFO`.
- `LogTextTest` — a message that reads like an entry stays in its line, every field's line breaks
  escaped, every exception line behind the marker, and no field able to produce it.
- `LogExportGateTest` — one download at a time, and a lost pass lapsing.

API integration tests (`com.budgetowl.api`):

- `LogLevelExpiryIT` — a `DEBUG` level ends by itself and falls back to `INFO`, a level still running
  is put back after a restart and one that ended while the server was down is not, the app level
  raises every area and an area can still be quieter, `WARN` and `ERROR` refused, and the audit
  trail at `INFO` whatever the app is raised to and after it ends.
- `LogPurgeIT` — retention honoured, the row cap honoured and never evicting the audit trail's
  lines, concurrent purges, `admin_audit_events` kept a year whatever the retention, and refusing
  an update or a young delete.
- `LogAuditTrailIT` — with the app raised to Debug and then ended, and a flood past the cap, the
  sign-in, download, level-change and expiry lines are all still stored, and a failed sign-in is
  on the audit trail.
- `LogsIT` — the authorisation matrix (unauthenticated, `VIEWER`, `MEMBER`, a second `OWNER`, CSRF,
  bearer; a download from a session without the token, with the wrong one, or with a made-up
  bearer header beside the cookie records nothing and takes no pass, and a `GET` is `400`, no
  download), validation, `WARN`/`ERROR` refused naming `level`, paging, filters, `q` with `%` and
  `_`, export (streamed, whole, by a phone; one at a time; no forged line), the level and
  retention writes and their `admin_audit_events` rows and Changes to logging, the audit lines, a
  captured line that is stored redacted, and root at `TRACE` storing no SQL and no bound value.

Persistence:

- `persistence/LogsUpgradeIT` — V98 and V99 against the demo fixture data: 14 days, `INFO`, no
  changes to logging, the append-only trigger in place, nothing else changed.

Clients:

- Web `logs.page.spec.ts` (only Info, Debug and Trace offered; the changes list; a busy download)
  and `logs-data.spec.ts`; phone `logs_test.dart` (the same, and the wording of each change); and
  `tools/ui/specs/app/logs.spec.ts` in both viewports and both themes.
