# Feature: System health

- **Status:** Shipped — API, web, phone, deploy script and user guide (#70, 0.7.0)
- **Owner:** Repository owner
- **Last updated:** 2026-12-27 (the `LOG_PURGE` job, ADR-0090)
- **Related:** ADR-0070 (this page), ADR-0029 (one administrator), ADR-0030 (the runtime cannot
  change the schema), ADR-0016 (no service we operate), [admin-console.md](admin-console.md),
  [deployment.md](deployment.md)
- **Designs:** None, like the rest of the console. The page follows the console's own language: a
  `.page-title`, then one `.card` per block, facts as a `<dl>`, lists as `.rows`.

## Purpose

The person who runs Nightjar Budget wants to know whether their server is alright without opening a
shell: whether last night's backup ran, whether the disk is filling up, whether the background
jobs are working, and which version and migration they are on. System health answers that,
read-only, for the administrator only.

## User stories

- As the administrator, I want to see when the last backup finished and how big it was, so I know
  my data is safe before I change anything.
- As the administrator, I want a gentle note when a backup is old or a disk is nearly full, so I
  find out before it matters.
- As the administrator, I want to see whether the background jobs ran and how it went, so a silent
  failure does not stay silent.

## Rules and behaviour

1. **Administrator only.** `AdministratorAccess.requireAdministrator`, checked before any statement
   runs. A household `OWNER` who is not the administrator, a `MEMBER` and a `VIEWER` get
   `403 not-instance-admin`; nobody signed in gets `401`. The web route sits under `/admin` and its
   guard; the phone lists it only inside Admin.
2. **Read-only, and takes nothing from the request.** One `GET`, no parameters (a query string is
   ignored). The page's only control reads it again. It runs in a read-only transaction with a
   five-second `statement_timeout` (`DatabaseHealthReader`, which checks `SHOW statement_timeout`
   took before it counts anything, and refuses to run otherwise).
3. **Fixed statements.** `pg_database_size(current_database())`; `pg_total_relation_size` over the
   `public` schema's tables, largest five; `SHOW server_version`; and `count(*)` over six tables,
   each a literal statement in `CountedTable`: `transactions`, `debt_payments`, `net_worth_points`,
   `metal_price_readings`, `spring_session` (browser sign-ins), `auth_tokens` (phone sign-ins).
   **All of it runs as the runtime role with V10's grants** — `CONNECT` for the database size, no
   privilege for a relation's size, `SELECT` for a count. Proved as that role in
   `ApplicationRoleRestrictionsIT`.
4. **The schema's last migration is recorded at start-up.** The runtime cannot read
   `flyway_schema_history` (V10, ADR-0030), so `HealthConfig`'s `FlywayMigrationStrategy` runs
   `migrate()` and writes down `info().current()` — version, description, when it was applied, and
   how many migrations this start applied — while Flyway is connected as the owner.
5. **Version, uptime, server time and zone.** `budgetowl.version`; `startedAt` is when the service
   was built at start-up, and `uptimeSeconds` is never negative; `checkedAt` is the clock's
   instant; `timeZone` is the instance's zone (ADR-0053), `UTC` until one is chosen, with
   `timeZoneChosen` saying which.
   **Where the connections key comes from** (ADR-0077), `connectionsKeySource`: `MANAGED` ("Kept by
   this server"), `ENVIRONMENT` ("From the server's settings file") or `UNAVAILABLE` ("Unavailable.
   The server's log says why"): one line, and the only place either client says where the key
   comes from. Under it, `connectionsKeyWarnings`, each one short line: `STORED_UNREADABLE` (a
   stored connection or address needs a key this server lacks) and `FILE_UNUSED` (the variable
   wins over an existing key file). Never the key, its id or the key file's path. A server older than
   0.8.0 sends none, and a value a client does not know shows nothing; both clients.
6. **The last backup is a record the host writes** (see *Backup record*, below). No file:
   `state: NONE`, shown as **No backup record**. A file that is not a record: `UNREADABLE`, and none
   of its content is repeated.
7. **Disk free is only what the backup saw.** The api cannot see the database volume — it is
   mounted only into the `db` container — so `databaseDiskVisible` is `false` and the figures come
   from the backup record, labelled "as the last backup saw it". With no record, the page says the
   app cannot see the disk and that disk space shows after a backup. It never guesses.
8. **Background jobs register themselves** (`BackgroundJobs`, `common.jobs`). Each job's class
   registers a key and its interval in its constructor and wraps its scheduled entry point in
   `JobRecorder.run`. Today: `METAL_PRICES` (every 5 minutes), `METAL_PRICE_COMPRESSION` (6
   hours), `NET_WORTH_HISTORY` (3 minutes), `IDEMPOTENCY_PURGE` (1 hour), `BANK_SYNC` (looks every
   10 minutes; each connection is due every six hours), `INVESTMENT_PRICES` (every 15 minutes;
   each ticker is asked at most every 12 hours, ADR-0071), `HOUSE_PRICE_INDEX` (looks every 10
   minutes; the file is downloaded monthly, ADR-0072), `LOG_PURGE` ("Log clean-up", every 5
   minutes; deletes stored log rows past the retention days and the row cap, [logs.md](logs.md)
   rule 9). Each reports `lastStartedAt`,
   `lastFinishedAt`, `lastResult`, `lastSucceededAt`, `consecutiveFailures`, `running`,
   `everySeconds`. The record is **in memory**: after a restart a job reads "Not run
   yet", and the page says the list starts with the server.
   - `SUCCEEDED` — it did its work or found none. `SKIPPED` — it is switched off (metal prices
     until the administrator turns them on; bank sync while its Admin switch is off or the server
     has no connections key (ADR-0077);
     investment prices until the switch is on and the server has its Tiingo key), shown
     as **Off**, and an Off job is never overdue because it still runs on time. `PARTLY_FAILED` — some of the work failed (one metal refused or unreachable; one
     household's history not rebuilt; one bank connection the provider failed, or that threw; one ticker the
     investment price provider failed, or that threw). A
     bank sync refused for its own reasons (already syncing, paused) is not a failure of the job,
     and neither is an investment price the plausibility check refuses: the provider answered.
     `FAILED` — none of it worked, or it threw. A metal price the plausibility check refuses
     counts as a failure; a household waiting out its backoff after a failed rebuild counts as
     still failing.
   - An exception is recorded as `FAILED` and **thrown on unchanged**, so the scheduler and the
     log see exactly what they did before. Only the result is kept — never a message or a type.
   - A job this client does not know (one a newer server adds) is named "A background job",
     never by its raw key.
9. **Cues ("Worth a look") are worked out by the server**, so the web and the phone agree:

   | Code | When | Threshold (config) |
   | --- | --- | --- |
   | `BACKUP_FAILED` (with `at`) | the latest attempt failed: there is a failure note, and it is not older than the last good backup. Listed first, from the moment it happens | — |
   | `NO_BACKUP_RECORD` | no record file (and no failure to explain it) | — |
   | `BACKUP_UNREADABLE` | a record or a failure note that is not readable (said once for either) | — |
   | `BACKUP_OLD` | the last backup finished more than this long ago | `budgetowl.health.backup-stale-after`, **48h** |
   | `DATABASE_DISK_LOW` | the database volume had less than this share free at the last backup | `budgetowl.health.disk-free-warning-percent`, **10** |
   | `BACKUP_DISK_LOW` | the backup folder's disk, likewise | the same |
   | `JOB_FAILED` (with `job`) | the job's last run ended `FAILED` or `PARTLY_FAILED` | — |
   | `JOB_OVERDUE` (with `job`) | no run has finished for twice its interval plus 15 minutes (from start-up for a job that never ran) | — |

   **Why these numbers.** Two days, because a nightly backup that failed once is not worth a word
   and two in a row is. Ten percent, because it is the point at which a home server still has room
   to act (prune old backups, grow a disk) before PostgreSQL stops writing. Both are gentle: they
   add a sentence to the page and change nothing else. They are configuration rather than admin
   settings because nobody has asked to change them.
10. **Nothing that names the machine.** No connection string, host, port, user, environment value
    or path — including the backup folder and the record's own path — and no money: no amount, no
    account, no name, no household. Table names are the schema's own and are shown.

## Backup record

`deploy/backup.sh` writes `deploy/status/last-backup` after each good backup (nightly, labelled,
and the pre-upgrade one), before rotation. Best effort: a failure to write it is a warning, never a
failed backup. Written to `.last-backup.partial`, mode `0644`, then renamed, so the api never reads
half of one. `docker-compose.yml` mounts `./deploy/status` at `/var/lib/budgetowl/status`
**read-only** — the folder, not the file, so the rename reaches the container. `deploy/status/` is
tracked (it holds only a `.gitignore` that ignores everything else), so a checkout has it before
Compose mounts it and it is owned by the checkout's user, not created by Docker as `root`.

```
# Written by deploy/backup.sh after each good backup. Read by Admin -> System health.
format=1
finished_at=2026-12-23T03:00:12Z
size_bytes=48213504
encrypted=yes
label=
database_disk_free_bytes=41200000000
database_disk_total_bytes=103000000000
backup_disk_free_bytes=612000000000
backup_disk_total_bytes=2000000000000
```

- `database_disk_*` is `df -Pk "$PGDATA"` **inside the db container**: the volume the data is on,
  whatever the host calls it. `backup_disk_*` is `df -Pk` on the backup folder.
- The api reads it as untrusted (`BackupRecordReader`): a regular file, never a link, at most
  4 KB; `format=1`; a time in **exactly** `YYYY-MM-DDThh:mm:ssZ` (what `date -u` writes —
  `Instant.parse` alone takes years like `+1000000000`, which then overflow the arithmetic that
  ages a backup), and **no later than the server's clock plus 5 minutes**; whole numbers of up to
  **15 digits** (a petabyte is 16; nothing real is turned away and no product overflows); `encrypted`
  `yes`/`no`; a label of up to 64 lower-case letters, digits and dashes (`backup.sh --label` refuses
  anything else, so it never writes a record the api would refuse). Unknown keys are ignored, for
  a later format to add some. A disk pair that does not add up (zero total, free above total) is
  left out rather than believed. Anything else is `UNREADABLE`.
- **Read outside any transaction, with a 1-second timeout.** Both notes are read before the
  database half opens its transaction (`DatabaseHealthReader`), on a two-thread executor with a
  short queue. A read that takes longer than a second — a pipe swapped in between the check and
  the `open`, which blocks — is `UNREADABLE`, and never holds a pooled connection; once both
  threads are stuck, further reads are refused at once rather than queued.
- The free share is worked in `BigInteger`, rounded down, 0 to 100.
### Failure note

A backup that does not finish leaves `deploy/status/last-backup-failure` (mode `0644`, written
then renamed), from an `EXIT` trap that re-exits with the script's own code:

```
# Written by deploy/backup.sh when a backup fails. Read by Admin -> System health.
format=1
failed_at=2026-12-23T03:00:40Z
reason=dump
```

- `reason` is the **stage** the script had reached, one fixed word: `settings` (a setting or the
  backup folder was refused before anything was read), `database` (Docker or the database
  container was not there), `dump` (`pg_dump` failed or wrote nothing), `check` (the dump could not
  be read back), `sign` (signing, the checksum or the `.meta`), `rotation` (the backup is good, but
  removing old ones failed). **Never the error message, a path or a key**: what went wrong is in
  the script's output. The api accepts `[a-z][a-z-]{0,31}` and the clients word any word they do
  not know as "It stopped before it finished."
- A mistyped option (before the trap is set) is not an attempt and records nothing. Validation of
  settings and `--label` comes after it, so a nightly timer with a bad setting is reported.
- **A good backup deletes the note.** The cue also requires the note not to be older than the
  last good backup, so a stale note left behind is never news; a failure in the same second as a
  good backup (a rotation that failed after it, in one run) still is.
- The api reads it by the same rules as the record, beside it
  (`resolveSibling("last-backup-failure")`). It answers `backup.lastFailure {failedAt, reason}`
  only while the failure is the latest news, and the cue `BACKUP_FAILED` with `at`.

- Someone who backs up another way can write the same file. Its path inside the api is
  `budgetowl.health.backup-status-file` (default `/var/lib/budgetowl/status/last-backup`).

## Data model

**None.** No table, no migration. The job record is in memory; the schema record is taken at
start-up; the backup record is a file on the host.

## API

| Method | Path | Purpose | Auth |
| --- | --- | --- | --- |
| `GET` | `/api/admin/health` | Server, schema, database, last backup, jobs, cues | instance administrator |

`HealthResponses.SystemHealthResponse`: `checkedAt`, `version`, `timeZone`, `timeZoneChosen`,
`startedAt`, `uptimeSeconds`, `schema {version, description, appliedAt, appliedThisStart}` (or
`null`), `database {sizeBytes, postgresVersion, largestTables[{name, sizeBytes}], rowCounts[{table,
rows}]}`, `databaseDiskVisible`, `backup {state, finishedAt, sizeBytes, encrypted, label,
databaseDisk, backupDisk}` where a disk is `{freeBytes, totalBytes, freePercent}`, `jobs[…]`,
`warnings[{code, job}]`, `thresholds {backupStaleAfterHours, diskFreeWarningPercent}`. Sizes and
counts are JSON numbers: they are storage, not money (ADR-0006 is about amounts).

## UI

- **Web:** Admin has a **System health** card with an **Open System health** link (it does not
  read the page itself, so opening the console costs nothing). `/admin/health`
  (`SystemHealthPage`): a back link, the time it was checked and **Refresh**, then a "Worth a look"
  note listing the cues (or "Nothing needs a look right now."), and four cards — **Server**,
  **Backups** (a failed latest attempt first, as **Last attempt** "Failed {time}" with why it
  stopped, then the last good backup and **Disk space**), **Database** (size, PostgreSQL, largest tables, rows) and
  **Background jobs** (name, how often, last run, a result tag; a failed run's tag is drawn in the
  accent text colour, as a destructive button is — the palette has no red). On this page a row's
  figure or tag never wraps under its label.
- **Phone:** Admin has a **System health** row that opens `/more/admin/health`
  (`SystemHealthScreen`): the same blocks in the same order, pull to refresh, read through the
  encrypted cache like the rest of the console so it can be read offline with its stale label.
- Sizes use decimal units ("18.9 MB"), counts are grouped, spans are the largest whole unit
  ("2 days"), all in the reader's locale. Times are absolute, never "3 hours ago", so a screenshot
  means the same tomorrow.

## Security considerations

- Admin-only on the existing chain, enforced in the service; in `AuthorizationEndpoints`' enumerated
  list and `AdminIT`'s refusal matrix. `SystemHealthIT` proves the second `OWNER`, the member, the
  viewer and the anonymous caller are refused.
- Read-only, no parameters, fixed statements, bounded in time. Nothing outside the server is
  called (ADR-0016).
- No new privilege for the runtime role and no migration (ADR-0030 holds).
- The record file is mounted read-only; `tools/deploy-check.sh` proves the api cannot write it.
- Nothing that names the machine: `SystemHealthIT` asserts the response text has no JDBC URL, no
  host:port, no database user or password, no OIDC client credential, no record path, no
  `/var/lib`, no `DB_` name, no account name, no email.
- The job record keeps a result, never an exception's message or type.

## Edge cases

- **An install that never ran `deploy/backup.sh`** (or backs up another way): "No backup record",
  a cue, and no disk figures — until it writes the record.
- **An upgrade from 0.6.x:** `git pull` creates `deploy/status/`; Compose mounts it; the page says
  "No backup record" until the next backup. `upgrade.sh`'s pre-upgrade backup runs the *old*
  `backup.sh`, so the first record is written by the first backup after the upgrade.
- **A host clock ahead of the server's:** up to 5 minutes is believed (and not old); beyond that
  the note is `UNREADABLE`.
- **A restart:** every job reads "Not run yet" until its first run (one to ten minutes).
- **Metal prices off:** that job is **Off**, not failed.
- **Phone a release behind:** never asks for the route. **Server a release behind:** the phone's
  and the web's health page show the server's refusal (`404`) through the usual error rendering.

## Out of scope

- Running, scheduling or configuring a backup from the app, and restoring one. Those stay at the
  machine (`deploy/`).
- Logs, upgrades, and metrics beyond these figures. No history of the figures over time.
- A banner on the main Admin page. Since the redesign (0.9.0) Admin shows small *Health* and *Last
  backup* tiles instead (`admin-console.md`, *Redesign (A)*): every console load now reads
  `GET /api/admin/health` once, beside the console's other reads and never in their way. A failed
  read shows *"Couldn't check"* on the tiles; the rest of the console is unaffected.
- Keeping a history of failures. Only the latest attempt matters, and a good backup clears it.
- A backup killed outright (`SIGKILL`, a power cut) cannot run its trap; it shows as the record
  ageing past 48 hours instead.

## Testing notes

- `SystemHealthIT` — authz (administrator, second `OWNER`, member, viewer, anonymous; by browser
  session and by phone bearer token); the figures; a chosen time zone; no record, a recent
  record, an old record and full disks, an unreadable record; a failed attempt (cue first, with
  its time and stage), cleared by a later good backup; a year beyond 9999 in either note is
  `UNREADABLE`, never a 500; `SHOW statement_timeout` is `5s` inside the transaction and not after
  it; jobs listed with their last run; nothing that names the machine. `AdminIT` also refuses a
  phone token for anybody but the administrator on every admin route.
- `ApplicationRoleRestrictionsIT` — every statement as the restricted role; the schema record
  matches Flyway's history read as the owner, which the runtime cannot read.
- `BackupRecordReaderTest` (both notes: shapes, links, size, the strict time and the 5-minute
  skew, 15 digits, the overflow-proof share, a pipe that would block, the 1-second timeout),
  `BackgroundJobsTest`, `SystemHealthWarningsTest` (each threshold, at and just past it; a failed
  attempt first and at once, cleared by a later good backup, kept in the same second, an
  unreadable note named once), and job results in `NetWorthHistoryJobTest` and `MetalPriceRefreshIT`.
- `MobileHouseholdFixtureIT` records `household`, `health-attention` and `health-none` from the
  real stack, with the machine's figures pinned so the file holds still.
- `tools/deploy-check.sh` — the record's mode, its fields, no path or key in it, the api reading
  it through the mount, and the api unable to write it.
- Web: `system-health.page.spec.ts`, `health.models.spec.ts`, `tools/ui/specs/app/system-health.spec.ts`.
  Phone: `test/features/admin/system_health_test.dart` and its goldens.
