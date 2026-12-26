-- V84: the administrator's switch for bank connections (#158, docs/features/bank-connections.md,
-- ADR-0077).
--
-- Until now bank connections were on exactly when the server had a connections key. They now have
-- an on/off switch in Admin, like every other integration, and the server keeps its own key.
--
-- Upgrade: ADDITIVE ONLY, and nothing reads differently. The backfill is the point: an instance
-- where any household has linked a bank gets the switch ON, so it keeps syncing exactly as it did;
-- every other instance gets it OFF, as integrations are opt-in and off by default (ADR-0016). The
-- column default is false, so a new instance starts off. The previous release never reads it.
--
-- Migrations are APPEND-ONLY (ADR-0007). Fix a mistake here with a new migration, never an edit.

ALTER TABLE instance_settings
    ADD COLUMN bank_connections_enabled boolean NOT NULL DEFAULT false;

UPDATE instance_settings
   SET bank_connections_enabled = EXISTS (SELECT 1 FROM bank_connections);

COMMENT ON COLUMN instance_settings.bank_connections_enabled IS
    'Whether bank connections may talk to the bank: link, reconnect, list accounts, Sync now and '
    'the scheduled sync (ADR-0077). Off by default; V84 turned it on where a connection existed. '
    'Off keeps every connection, link and synced row.';
