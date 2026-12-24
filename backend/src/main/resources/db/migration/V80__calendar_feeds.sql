-- V80: calendar feeds (#153, docs/features/calendar-feed.md, ADR-0075).
--
-- A member's private calendar link: a public, read-only route, GET /cal/{token}.ics, that calendar
-- apps subscribe to. This table holds one row per member who has made a link, and the token only
-- as its SHA-256. instance_settings gains the administrator's switch, off.
--
-- Upgrade: ADDITIVE ONLY. A new, empty table and a new column defaulting to false: an upgraded
-- instance has no links and the switch off, so the route answers 404 to everything and nothing
-- reads differently. The previous release never reads either.
--
-- No GRANT block: V10's ALTER DEFAULT PRIVILEGES covers new tables for the application role.
--
-- Migrations are APPEND-ONLY (ADR-0007). Fix a mistake here with a new migration, never an edit.

ALTER TABLE instance_settings
    ADD COLUMN calendar_feeds_enabled boolean NOT NULL DEFAULT false;

COMMENT ON COLUMN instance_settings.calendar_feeds_enabled IS
    'Whether members may make calendar links and /cal/{token}.ics answers (ADR-0075). Off by '
    'default. Turning it off deletes every calendar_feeds row in the same transaction.';

CREATE TABLE calendar_feeds (
    id               uuid         PRIMARY KEY,
    household_id     uuid         NOT NULL,
    user_id          uuid         NOT NULL,
    -- SHA-256 of the token, lowercase hex, as auth_tokens and household_invitations store theirs.
    -- The token is shown to its member once and never stored; the CHECK makes a plaintext token
    -- unwritable.
    token_hash       text         NOT NULL,
    include_amounts  boolean      NOT NULL DEFAULT false,
    created_at       timestamptz  NOT NULL DEFAULT now(),
    last_used_at     timestamptz,

    -- The link is its member's, in their household. Removing the member (or deleting their user,
    -- or the household, both of which cascade through household_members) deletes the link itself:
    -- a removed member's calendar stops on its next fetch without any code remembering to do it.
    CONSTRAINT fk_calendar_feeds_member
        FOREIGN KEY (household_id, user_id)
        REFERENCES household_members (household_id, user_id) ON DELETE CASCADE,

    CONSTRAINT uq_calendar_feeds_token_hash UNIQUE (token_hash),
    -- One link per member per household: a new one replaces the old.
    CONSTRAINT uq_calendar_feeds_member UNIQUE (household_id, user_id),
    CONSTRAINT ck_calendar_feeds_token_hash_sha256 CHECK (token_hash ~ '^[0-9a-f]{64}$')
);

COMMENT ON TABLE calendar_feeds IS
    'A member''s private calendar link (ADR-0075). The token is never stored, only its SHA-256.';
