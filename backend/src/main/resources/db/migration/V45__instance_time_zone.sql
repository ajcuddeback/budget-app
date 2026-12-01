-- V45 — the instance's time zone, set by the administrator (docs/features/admin-console.md,
-- ADR-0053).
--
-- NULL means no zone has been chosen yet, and reads as UTC, which is the zone "today" has always
-- been read in: an existing instance changes nothing until the administrator's browser or the
-- administrator picks one. The name is checked by the server against the tz database; the
-- constraint only keeps the column a plain, bounded name.
--
-- Migrations are APPEND-ONLY (ADR-0007). Fix a mistake here with a new migration, never an edit.

ALTER TABLE instance_settings
    ADD COLUMN time_zone text,
    ADD CONSTRAINT ck_instance_settings_time_zone
        CHECK (time_zone IS NULL OR char_length(time_zone) BETWEEN 1 AND 64);

COMMENT ON COLUMN instance_settings.time_zone IS
    'IANA zone name in which "today" and "this month" are read, such as America/New_York; NULL is not chosen yet, read as UTC (ADR-0053).';
