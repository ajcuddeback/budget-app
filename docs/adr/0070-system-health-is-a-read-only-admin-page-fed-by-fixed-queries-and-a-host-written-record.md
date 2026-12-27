# ADR-0070: System health is a read-only admin page, fed by fixed queries and a host-written record

- **Status:** Accepted
- **Date:** 2026-12-23
- **Deciders:** Repository owner (issue #70)
- **Amends:** `docs/features/admin-console.md`, "Out of scope: backups, upgrades, logs, metrics",
  and its rule "The console holds no financial data … not a count of them"
- **Amended by:** [ADR-0090](0090-logs-are-stored-in-the-instances-own-database-redacted-at-write-time.md) —
  logs are no longer out of scope: Admin → Logs ([logs.md](../features/logs.md)). Upgrades stay out.

## Context

The admin console was kept small on purpose. Its out-of-scope list says backups, upgrades, logs
and metrics belong at the machine, "which already does these better than a web page would", and
its first rule says the console shows no financial data: "not a balance, not a transaction, not
a count of them".

Issue #70 asks for an administrator-only page that answers "is my server alright" without a
shell: how big the database is and which tables are growing, when the last backup ran and how
big it was, whether the background jobs are working, which migration is applied, how long the
server has been up, and what time and time zone it thinks it is.

Three facts shape how that can be done honestly:

1. **The runtime role cannot read Flyway's history.** V10 revokes every privilege on
   `flyway_schema_history` from the application role (ADR-0030), so the process being validated
   cannot make the history lie. Granting it back, even `SELECT` only, would be a migration and a
   change to that posture for a convenience.
2. **The api cannot see the database's disk.** In the shipped Compose stack the database volume is
   mounted only into the `db` container. Anything the api reported about free space would be a
   guess, or a figure about its own container's filesystem presented as the database's.
3. **Backups happen on the host**, by `deploy/backup.sh` (run by hand, by `upgrade.sh`, or by the
   nightly timer). The api has no way to know one happened unless something tells it, and it must
   not reach out to find out (ADR-0016).

## Decision

**We add `GET /api/admin/health` and an Admin → System health page on the web and the phone.
It is read-only, administrator-only, and assembled from sources that cannot be steered by a
request.**

- **Administrator-only** on the existing check (`AdministratorAccess`, ADR-0029): a household
  `OWNER` who is not the administrator gets `403 not-instance-admin`, like a `MEMBER` or a
  `VIEWER`; nobody signed in gets `401`.
- **Fixed statements, no input.** The route takes no parameter. The database figures come from
  `pg_database_size(current_database())`, `pg_total_relation_size` over the `public` schema's
  tables, `SHOW server_version`, and `count(*)` over a fixed list of tables whose statements are
  literals in an enum (`CountedTable`). It runs in a read-only transaction with a five-second
  `statement_timeout`. All of it works as the runtime role with V10's grants and nothing more,
  and `ApplicationRoleRestrictionsIT` proves that as that role.
- **The schema version is recorded at start-up.** A `FlywayMigrationStrategy` runs Boot's own
  `migrate()` and then writes down `info().current()` while Flyway is connected as the owner.
  Migrations only run at start-up, so what Flyway said then is what is true now. No new grant.
- **The last backup is a small record the host writes and the api only reads.** After each good
  backup, `deploy/backup.sh` writes `deploy/status/last-backup` — format, finish time, size,
  whether it is encrypted, its label, and `df`'s free and total bytes for the database volume
  (read inside the `db` container) and for the backup folder. `docker-compose.yml` mounts
  `deploy/status/` into the api **read-only**. The api reads it defensively (a regular file, not
  a link, at most 4 KB, every value held to its exact shape) and otherwise reports `UNREADABLE`.
  No file is "No backup record", never an error.
- **Disk free is reported only as the backup record saw it**, with its time, and the response says
  `databaseDiskVisible: false`. The api does not guess.
- **Background jobs register themselves.** A job's own class calls `BackgroundJobs.register(key,
  interval)` in its constructor and wraps its scheduled entry point in `JobRecorder.run`. The
  record — start, finish, a result (`SUCCEEDED`, `PARTLY_FAILED`, `FAILED`, `SKIPPED`) and a count
  of failures in a row — lives in memory for the life of the process. Never an exception's message
  or type, never an amount or a household id. A job added later (bank sync) appears by being
  written. Clients name the keys they know and give any other a generic name.
- **The cues are the server's.** Backup older than 48 hours, a disk under 10% free, a job whose
  last run failed or partly failed, a job that has not finished in twice its interval plus 15
  minutes, no record, an unreadable record. Each is a warning code the clients word gently. The
  thresholds are configuration (`budgetowl.health.*`), not admin settings.
- **Nothing that names the machine.** No connection string, host, port, user, environment value
  or path — including the record's own path and the backup folder's — is in the response.
  `SystemHealthIT` asserts that against the response text.

**What this amends in the admin console.** The console still holds no financial data: no amount,
no name, no account, no household. It now shows **row counts of six tables** (transactions, debt
payments, net worth history points, metal price readings, browser sessions, phone sign-ins).
Those are storage figures — how fast the database is growing — and not a view of anybody's money;
the owner asked for them in the issue. "Backups" and "metrics" move from out of scope to "shown,
read-only": the page reports on them and never runs, schedules or configures one. Upgrades and
logs stay out of scope.

## Alternatives considered

| Option | Why not |
|---|---|
| Grant the runtime `SELECT` on `flyway_schema_history` (a V70 migration) | Reverses part of ADR-0030 for a convenience. The start-up record gives the same answer with no grant and no migration. |
| Have the api call `flyway.info()` on each request | Opens a connection with the **owner's** credentials from a request path. The owner's role is meant to be used by Flyway at start-up and nothing else. |
| Report the api container's own disk as "disk free" | A number about the wrong filesystem, presented as the database's. The issue says "otherwise say so rather than guess". |
| Mount the database volume into the api read-only | Puts the whole database's files inside the container that serves HTTP, readable by it. Far more access than a free-space figure is worth. |
| Persist job runs in a table | A write on every tick of every job, and a migration, to survive a restart the page already shows. The jobs that matter run within minutes of start-up. |
| Let the api run the backup, or poll the backup folder | The api would need write access to, or sight of, the folder that holds every backup. The host writes a tiny record instead. |
| A banner on the main Admin page when something is worth a look | Every console load would run the size and count queries; on the phone every admin fixture state would need a health read. The cues are on the health page; Admin links to it. Can be revisited. |

## Consequences

**Good:** an operator sees "is my server alright" without a shell, on both clients. Nothing new
is granted to the runtime role. No migration. A job added later reports itself.

**Bad / costs:** the job record resets on restart. Disk figures are only as fresh as the last
backup. An install that backs up some other way (its own `pg_dump`, a VM snapshot) shows "No
backup record" until it writes the record itself — the format is documented in
`docs/features/system-health.md`. The console now shows six row counts, which is a deliberate
widening of "not a count of them".

**Follow-ups:** the bank sync job (#99/#16) registers itself with a key and the clients add its
name. Done in 0.7.0: `BANK_SYNC`, and the investment price check (ADR-0071) as `INVESTMENT_PRICES`,
Off without its switch or key, failed only for what the provider failed.

**Amendment, same release (owner's request and the security review):** a backup that does not
finish writes `deploy/status/last-backup-failure` (time and the stage reached, one fixed word,
never a message), from an `EXIT` trap that keeps the script's exit code; a good backup deletes it.
The page shows `BACKUP_FAILED` first, at once, rather than waiting 48 hours. Both notes are read
before the database transaction opens, on a bounded executor with a 1-second timeout, and their
times must be exactly `YYYY-MM-DDThh:mm:ssZ` and no more than 5 minutes ahead of the server's
clock; numbers are capped at 15 digits.
