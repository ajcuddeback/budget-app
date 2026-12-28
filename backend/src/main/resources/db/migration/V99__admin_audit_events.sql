-- V99: who changed logging, and who downloaded the log (docs/features/logs.md rule 10, ADR-0090).
--
-- The stored log (V98) is the administrator's own to tune: they set its levels and how long it is
-- kept. A record of those acts cannot live only there, or the person it records could quieten or
-- age it away. So each level change, retention change and download is also written here, a table
-- the log's retention never purges and its row cap never evicts. It is kept 365 days, by a fixed
-- rule in the log purge job that no setting changes.
--
-- APPEND-ONLY, enforced below: no row is ever updated, and none is deleted before it is 365 days
-- old, by any role but the owner, the application's included. created_at is the database's clock,
-- set on insert whatever the insert says, so a row cannot be backdated past the rule. Only the
-- table's owner could drop or switch off the triggers, and the application never connects as the
-- owner (ADR-0030); nor can it TRUNCATE, which skips row triggers.
--
-- No updated_at, unlike every other table: a row is never updated, and the trigger refuses it.
--
-- detail holds what moved (an area and a level, a number of days, a file format and a row count):
-- never a secret, a name, an email, a search term or a filter. It is bounded by a CHECK.
--
-- actor_user_id is a plain uuid, not a foreign key, like app_logs.household_id: the record outlives
-- the account it names, and deleting a user must never wait on, or be refused by, its audit trail.
--
-- Upgrade: ADDITIVE ONLY. One new table, empty after this migration; nothing existing is touched.
-- The previous release reads none of it.
--
-- Migrations are APPEND-ONLY (ADR-0007). Fix a mistake here with a new migration, never an edit.

CREATE TABLE admin_audit_events (
    id            uuid         PRIMARY KEY,
    occurred_at   timestamptz  NOT NULL,
    actor_user_id uuid         NOT NULL,
    action        varchar(32)  NOT NULL,
    detail        jsonb        NOT NULL DEFAULT '{}'::jsonb,
    created_at    timestamptz  NOT NULL DEFAULT now(),
    CONSTRAINT ck_admin_audit_events_action
        CHECK (action IN ('LOG_LEVEL_CHANGED', 'LOG_RETENTION_CHANGED', 'LOGS_DOWNLOADED')),
    CONSTRAINT ck_admin_audit_events_detail
        CHECK (jsonb_typeof(detail) = 'object' AND length(detail::text) <= 1000)
);

-- The page lists the newest few; the purge deletes the oldest. Both read by time.
CREATE INDEX ix_admin_audit_events_occurred_at ON admin_audit_events (occurred_at DESC);

CREATE FUNCTION admin_audit_events_append_only() RETURNS trigger
    LANGUAGE plpgsql AS $$
BEGIN
    IF TG_OP = 'UPDATE' THEN
        RAISE EXCEPTION 'admin_audit_events is append-only: a row is never updated'
            USING ERRCODE = 'check_violation';
    END IF;
    -- created_at, which the database sets, not occurred_at, which the application does: a row is
    -- kept a year from when it was written whatever time it claims.
    IF OLD.created_at > now() - interval '365 days' THEN
        RAISE EXCEPTION 'admin_audit_events keeps a row for 365 days'
            USING ERRCODE = 'check_violation';
    END IF;
    RETURN OLD;
END;
$$;

CREATE TRIGGER trg_admin_audit_events_append_only
    BEFORE UPDATE OR DELETE ON admin_audit_events
    FOR EACH ROW EXECUTE FUNCTION admin_audit_events_append_only();

-- The 365 days run from when the database wrote the row, never from a time the insert supplied.
CREATE FUNCTION admin_audit_events_stamp() RETURNS trigger
    LANGUAGE plpgsql AS $$
BEGIN
    NEW.created_at := now();
    RETURN NEW;
END;
$$;

CREATE TRIGGER trg_admin_audit_events_stamp
    BEFORE INSERT ON admin_audit_events
    FOR EACH ROW EXECUTE FUNCTION admin_audit_events_stamp();

COMMENT ON TABLE admin_audit_events IS
    'Who changed a log level or the log retention, and who downloaded the log. Append-only, kept '
    '365 days whatever the log settings say (ADR-0090). Never a secret, a name or a filter.';
