-- V98: the server keeps its own log, for Admin → Logs (docs/features/logs.md, ADR-0090).
--
-- Numbered after release 0.8.2's V97, which merges first. No gap is left: a live instance that has
-- run a higher version refuses a lower one it has not seen (gotchas.md).
--
-- Upgrade: ADDITIVE ONLY. Three new tables, nothing existing is touched or read differently. An
-- existing install starts with an empty log, logs kept for 14 days (the row below) and every level
-- at INFO (no row in log_levels), which is exactly what it logged before. The previous release
-- reads none of these.
--
-- No foreign keys from here to users or households, deliberately: a log row and a settings row
-- outlive what they mention, and deleting a household or a user must never wait on, or be refused
-- by, its log. The ids are what the code had in hand; nothing joins on them.
--
-- Migrations are APPEND-ONLY (ADR-0007). Fix a mistake here with a new migration, never an edit.

CREATE TABLE app_logs (
    id             uuid         PRIMARY KEY,
    logged_at      timestamptz  NOT NULL,
    level          varchar(5)   NOT NULL,
    area           varchar(16)  NOT NULL,
    logger         varchar(200) NOT NULL,
    thread         varchar(100) NOT NULL,
    message        varchar(2000) NOT NULL,
    exception      varchar(4000),
    correlation_id varchar(64),
    household_id   uuid,
    created_at     timestamptz  NOT NULL DEFAULT now(),
    CONSTRAINT ck_app_logs_level
        CHECK (level IN ('ERROR', 'WARN', 'INFO', 'DEBUG', 'TRACE')),
    CONSTRAINT ck_app_logs_area
        CHECK (area IN ('BANK_SYNC', 'IMPORTS', 'AUTH', 'DEBT', 'PLANNER', 'WEB_REQUESTS',
                        'OTHER', 'FRAMEWORK')),
    CONSTRAINT ck_app_logs_correlation_id
        CHECK (correlation_id IS NULL OR correlation_id ~ '^[A-Za-z0-9-]{1,64}$')
);

-- The viewer always filters by time and orders by it; level and area narrow it; a correlation id
-- finds one request. Each index matches one of those, and nothing else is filtered on.
CREATE INDEX ix_app_logs_logged_at ON app_logs (logged_at DESC);
CREATE INDEX ix_app_logs_level_logged_at ON app_logs (level, logged_at DESC);
CREATE INDEX ix_app_logs_area_logged_at ON app_logs (area, logged_at DESC);
CREATE INDEX ix_app_logs_correlation_id ON app_logs (correlation_id)
    WHERE correlation_id IS NOT NULL;

COMMENT ON TABLE app_logs IS
    'The server''s own log events, redacted when written, kept for log_settings.retention_days and '
    'under a row cap (ADR-0090). Never names, emails, amounts, payees or secrets.';

CREATE TABLE log_settings (
    id             smallint    PRIMARY KEY,
    retention_days integer     NOT NULL DEFAULT 14,
    version        bigint      NOT NULL DEFAULT 0,
    created_at     timestamptz NOT NULL DEFAULT now(),
    updated_at     timestamptz NOT NULL DEFAULT now(),
    updated_by     uuid,
    CONSTRAINT ck_log_settings_single_row CHECK (id = 1),
    CONSTRAINT ck_log_settings_retention_days CHECK (retention_days BETWEEN 1 AND 90)
);

INSERT INTO log_settings (id) VALUES (1);

COMMENT ON TABLE log_settings IS
    'One row forever: how many days Admin → Logs keeps (1 to 90, 14 by default).';

CREATE TABLE log_levels (
    area       varchar(16) PRIMARY KEY,
    level      varchar(5)  NOT NULL,
    expires_at timestamptz,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    updated_by uuid,
    CONSTRAINT ck_log_levels_area
        CHECK (area IN ('APP', 'BANK_SYNC', 'IMPORTS', 'AUTH', 'DEBT', 'PLANNER', 'WEB_REQUESTS')),
    -- Only louder than the default. INFO is the floor: a level is never set quieter, so nobody
    -- can silence the lines that record what they did (ADR-0090). INFO is the default and is
    -- never stored.
    CONSTRAINT ck_log_levels_level
        CHECK (level IN ('DEBUG', 'TRACE')),
    -- Debug and Trace always end by themselves, so nobody fills the disk by forgetting.
    CONSTRAINT ck_log_levels_expiry
        CHECK (expires_at IS NOT NULL)
);

COMMENT ON TABLE log_levels IS
    'Levels the administrator raised for the app or one area: Debug or Trace only, never quieter '
    'than INFO. Each carries an expiry and falls back to INFO when it passes (ADR-0090).';
