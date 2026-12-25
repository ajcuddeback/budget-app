# ADR-0077: The server keeps the connections key in its own key file, and bank connections have an Admin switch

- **Status:** Accepted
- **Date:** 2026-12-25
- **Deciders:** Repository owner (#158)
- **Amends:** [ADR-0066](0066-bank-connections-simplefin-first-credentials-sealed-with-an-instance-key.md)
  decision 2 (where the key lives, and what turns the feature on), and
  [ADR-0074](0074-notifications-go-to-a-member-chosen-ntfy-or-webhook-sealed-and-address-checked.md)
  decision 2 by implication (notifications use the same key)

## Context

In 0.7.0 bank connections were on exactly when `BUDGETOWL_CONNECTIONS_KEY` was in the server's
environment. Every other optional integration (metal and investment prices, the house price index,
VIN lookup, notifications, calendar links) is an on/off switch in Admin → This instance, on the web
and the phone. Bank connections were the one an administrator could not see there, and turning them
on meant editing `.env` (or running `deploy/upgrade.sh --no-pull`) and restarting (#158).

The key stays out of the database on purpose (ADR-0066): a stolen backup must not be able to read
anyone's bank access or notification addresses. Moving it into the database, or into anything
`deploy/backup.sh` archives, is not an option. What can change is who makes it, and where it sits.

## Decision

1. **The server finds its key in this order**, once, at start-up (`ConnectionsKeyFile`):
   1. `BUDGETOWL_CONNECTIONS_KEY`, when set and not empty. An install that has one keeps it, and it
      wins. A malformed value still stops start-up.
   2. Otherwise `connections.key` in the key folder, `BUDGETOWL_KEY_DIR` (default
      `/var/lib/budgetowl/keys`; empty or blank means the default too, so an empty line in `.env`
      never leaves the server without a key).
   3. Otherwise a new key: 32 bytes from `SecureRandom`, written as base64 to a temporary file
      created new with mode `0600`, forced to disk, then **hard-linked** into place, which fails if a
      key file appeared meanwhile, and read back through the same checks as an existing one. Only
      where links are refused (EPERM, EXDEV, or unsupported) does it fall back to a move, and then
      the bytes in place must be exactly the ones written, or none is used.
   4. **Fail closed: a key is made only on an instance that has sealed nothing.** If any bank
      credential or notification address is stored, the key is missing, not unneeded: a new one
      would leave those rows unreadable and seal everything saved afterwards under a key the old
      one cannot open, so when the old key came back, what was saved in between would be lost.
      The server stays unavailable instead and logs one line: restore `BUDGETOWL_CONNECTIONS_KEY`
      or the key file. If the stored rows cannot be read, no key is made either. Reading the
      rows, making the key and writing it happen under one Postgres advisory lock
      (`pg_advisory_xact_lock`, a fixed key), so two servers starting at once on one database
      never both find nothing sealed and each make a key; if the lock cannot be taken, the rows
      count as unreadable.
   5. **A key that opens none of the stored rows is refused too**, whatever its source: the server
      starts with no key. The check value is the key id each row already stores beside its
      ciphertext (ADR-0066: the first 8 bytes of SHA-256 over a purpose label and the key), so no
      new value is stored. A key that opens some rows, or whose previous key does, is kept, with
      one log line saying some stored connections need another key (no ids, no counts). If the
      rows cannot be read to compare, the key is refused (fails closed), and System health and
      Admin show `STORED_UNREADABLE`: a check that cannot tell warns rather than says nothing.
      The test suite alone replaces the stored rows with none, through a bean on its own
      classpath; no setting can turn the check off in production.
2. **The folder and the file are held to the backup scripts' rules** (`deploy/lib.sh`): the folder
   is a real folder, the server's own or root's, writable by nobody else, and so is every folder
   above it unless root's and sticky. The file is a regular file (not a link), the server's own, with
   no group or other permission bits. Anything else, or any error, leaves bank connections and
   notifications **unavailable** and the server **running**, with one log line saying why. An
   existing key file is never overwritten, changed or deleted.
3. **In Docker the folder is a named volume of its own**, `budgetowl-keys`, mounted only into the
   api. The image creates the folder owned by the app user, mode `0700`, which a new volume copies.
   `deploy/backup.sh` dumps the database only, so no backup contains it.
   System health and Admin's Bank connections section each say in one line when a stored row
   needs a key the server lacks (`STORED_UNREADABLE`), and when the variable and a key file both
   exist, so the file is unused (`FILE_UNUSED`).
4. **Only where the key comes from is ever shown**: `ENVIRONMENT` ("the server's settings file"),
   `MANAGED` ("kept by this server") or `UNAVAILABLE`, as one line on System health. Admin says
   only whether the switch can be turned on. Never the key, its id, or the file's path. The key is
   never logged.
5. **An Admin switch turns bank connections on and off** (`instance_settings.bank_connections_enabled`,
   V84), like the others. New installs start off (ADR-0016). V84 sets it on where any bank
   connection exists, so an install that links banks keeps syncing exactly as before. Turning it on
   needs a usable key (`422 bank-connections-no-key`). Off, nothing talks to the bank: connect,
   reconnect, the notice, listing the bank's accounts, saving links, resume, Sync now and the
   schedule are refused (`409 bank-connections-off`) or skipped (System health shows the job as
   Off). Everything stored stays and stays usable: the list, questions, unlinking and disconnecting.
6. **`BUDGETOWL_CONNECTIONS_KEY_PREVIOUS` stays environment-only**, for rotation.
7. **`deploy/upgrade.sh` no longer adds a key to `.env`**, and never removes one. Once the server may
   have made its own key, a key added to `.env` would replace it, and every connection sealed under
   the file's key would read `KEY_UNAVAILABLE` until the line was removed. The Proxmox bootstrap no
   longer writes one either.

## Alternatives considered

| Option | Why not |
|---|---|
| Keep the key in `.env` and only add the switch | The owner's complaint was the `.env` step too; a fresh install would still need it |
| Store the key in the database | A database backup alone would then open every credential (ADR-0066) |
| Derive the key from the database password | Same: the password sits beside the database in `.env` and in a vzdump, and changing it would lose every connection |
| Keep adding a key to `.env` in `upgrade.sh` | Safe only before the server makes its own; after, it silently replaces it |
| Use the key file only, ignore the variable | Breaks every 0.7.0 install that has a key in `.env` |
| Write the key in place (`CREATE_NEW` on the final name) | A crash mid-write leaves a truncated key the next start must refuse; the link leaves only a stray temporary file |
| Overwrite a key file that is not a key | It may be the only copy of the key a backup's connections were sealed with |
| Make a new key whenever none is found | An install whose variable goes missing (line deleted, old `.env` restored) would seal new rows under a second key, and lose them when the first came back |
| Store a new key check value | Each row already stores its key id, which is that check; a second copy could disagree with the rows |
| Turn the switch on for every upgraded install | An install that never linked a bank would get an integration it never chose |

## Consequences

**Good:** bank connections and notifications work on a fresh install with nothing typed into a file.
Admin shows all its integrations the same way, on both clients. A backup still cannot open a bank
credential. An install with a key in `.env` sees nothing change.

**Bad / costs:** the key now lives in a Docker volume, so `docker compose down -v` deletes it with
the database, and moving to a new machine needs the key copied (into `.env` as
`BUDGETOWL_CONNECTIONS_KEY` on the new machine) or every bank reconnected and every notification
destination saved again. A server whose key folder is unusable starts without the feature, so the
cause is in the log rather than in a refusal to start. The managed key needs a filesystem that can
say who owns a file (`/proc/self` and the `unix` attribute view): a Linux container, not Windows.

**Follow-ups:** none planned.
