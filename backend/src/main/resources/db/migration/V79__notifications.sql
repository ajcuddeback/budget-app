-- V79: notifications to a self-hosted ntfy server or a webhook (#152, ADR-0074,
-- docs/features/notifications.md).
--
-- Additive. Two instance switches, both off, so an upgraded install behaves exactly as before; two
-- new tables, empty on every existing install. Nothing existing changes meaning.
--
--   instance_settings.notifications_enabled      the administrator's switch (rule 1)
--   instance_settings.notifications_lan_hosts    the home-network hosts the administrator lists (rule 3)
--   notification_settings                        one member's alert choices and destination
--   notification_deliveries                      one row per alert claimed, so nothing is sent twice
--
-- A member's rows hang off their membership: leaving the household (or the user being deleted)
-- deletes their destination and their delivery record with it.
--
-- Migrations are APPEND-ONLY (ADR-0007). Fix a mistake here with a new migration, never an edit.

ALTER TABLE instance_settings
    ADD COLUMN notifications_enabled boolean NOT NULL DEFAULT false,
    ADD COLUMN notifications_lan_hosts text[] NOT NULL DEFAULT '{}',
    ADD CONSTRAINT ck_instance_settings_notifications_lan_hosts
        CHECK (cardinality(notifications_lan_hosts) <= 10
               AND array_position(notifications_lan_hosts, NULL) IS NULL);

COMMENT ON COLUMN instance_settings.notifications_enabled IS
    'Whether members may send notifications to their own ntfy topic or webhook (ADR-0074). Off '
    'until the administrator turns it on.';
COMMENT ON COLUMN instance_settings.notifications_lan_hosts IS
    'At most 10 exact host or host:port entries on the home network that a notification may be '
    'sent to, and only then over http (ADR-0074). Loopback, link-local, metadata, the server''s own '
    'and the Docker gateway addresses are refused even when listed.';

CREATE TABLE notification_settings (
    user_id               uuid         PRIMARY KEY,
    household_id          uuid         NOT NULL,
    bills_due             boolean      NOT NULL DEFAULT false,
    debt_payments_due     boolean      NOT NULL DEFAULT false,
    bank_sync             boolean      NOT NULL DEFAULT false,
    system_health         boolean      NOT NULL DEFAULT false,
    lead_days             smallint     NOT NULL DEFAULT 1,
    include_details       boolean      NOT NULL DEFAULT false,
    -- The destination. The URL (with the topic) and the token are sealed with AES-256-GCM under
    -- the instance key (ADR-0066), which lives in the environment only; the host is what the
    -- member is shown. All null when there is no destination.
    destination_kind      text,
    destination_host      text,
    target_secret         bytea,
    target_nonce          bytea,
    target_key_id         text,
    token_secret          bytea,
    token_nonce           bytea,
    token_key_id          text,
    -- Delivery state, shown on the member's settings screen.
    last_success_at       timestamptz,
    last_failure_at       timestamptz,
    last_failure          text,
    last_failure_status   integer,
    consecutive_failures  integer      NOT NULL DEFAULT 0,
    retry_after           timestamptz,
    created_at            timestamptz  NOT NULL DEFAULT now(),
    updated_at            timestamptz  NOT NULL DEFAULT now(),
    version               bigint       NOT NULL DEFAULT 0,

    CONSTRAINT fk_notification_settings_member
        FOREIGN KEY (household_id, user_id)
        REFERENCES household_members (household_id, user_id) ON DELETE CASCADE,
    CONSTRAINT ck_notification_settings_lead_days CHECK (lead_days IN (1, 3)),
    CONSTRAINT ck_notification_settings_kind
        CHECK (destination_kind IS NULL OR destination_kind IN ('NTFY', 'WEBHOOK')),
    CONSTRAINT ck_notification_settings_destination CHECK (
        (destination_kind IS NULL AND destination_host IS NULL AND target_secret IS NULL
            AND target_nonce IS NULL AND target_key_id IS NULL AND token_secret IS NULL)
        OR (destination_kind IS NOT NULL AND destination_host IS NOT NULL
            AND target_secret IS NOT NULL AND target_nonce IS NOT NULL
            AND target_key_id IS NOT NULL)),
    CONSTRAINT ck_notification_settings_token CHECK (
        (token_secret IS NULL) = (token_nonce IS NULL)
        AND (token_secret IS NULL) = (token_key_id IS NULL)),
    -- Only ntfy has a token.
    CONSTRAINT ck_notification_settings_token_kind
        CHECK (token_secret IS NULL OR destination_kind = 'NTFY'),
    CONSTRAINT ck_notification_settings_nonce CHECK (
        (target_nonce IS NULL OR octet_length(target_nonce) = 12)
        AND (token_nonce IS NULL OR octet_length(token_nonce) = 12)),
    CONSTRAINT ck_notification_settings_host CHECK (
        destination_host IS NULL OR char_length(destination_host) BETWEEN 1 AND 300),
    CONSTRAINT ck_notification_settings_failure CHECK (last_failure IS NULL OR last_failure IN
        ('ADDRESS_REFUSED', 'UNREACHABLE', 'REJECTED', 'KEY_UNAVAILABLE')),
    CONSTRAINT ck_notification_settings_failures CHECK (consecutive_failures >= 0)
);

CREATE INDEX ix_notification_settings_household_id ON notification_settings (household_id);

COMMENT ON TABLE notification_settings IS
    'One member''s notification choices and sealed destination (ADR-0074). The destination URL, '
    'topic and token are never returned by the API.';

CREATE TABLE notification_deliveries (
    id               uuid         PRIMARY KEY,
    user_id          uuid         NOT NULL,
    household_id     uuid         NOT NULL,
    kind             text         NOT NULL,
    -- What the alert is about, e.g. the bill and its due date. Unique per member: claiming it is
    -- what stops a second run, a second process or a restart from sending it again.
    alert_key        text         NOT NULL,
    status           text         NOT NULL,
    attempts         integer      NOT NULL DEFAULT 0,
    next_attempt_at  timestamptz,
    created_at       timestamptz  NOT NULL DEFAULT now(),
    updated_at       timestamptz  NOT NULL DEFAULT now(),

    CONSTRAINT fk_notification_deliveries_member
        FOREIGN KEY (household_id, user_id)
        REFERENCES household_members (household_id, user_id) ON DELETE CASCADE,
    CONSTRAINT uq_notification_deliveries_user_id_alert_key UNIQUE (user_id, alert_key),
    CONSTRAINT ck_notification_deliveries_kind CHECK (kind IN
        ('BILL_DUE', 'DEBT_PAYMENT_DUE', 'BANK_SYNC', 'SYSTEM_HEALTH')),
    CONSTRAINT ck_notification_deliveries_status CHECK (status IN
        ('SENDING', 'SENT', 'FAILED', 'GAVE_UP')),
    CONSTRAINT ck_notification_deliveries_alert_key CHECK (char_length(alert_key) BETWEEN 1 AND 200),
    CONSTRAINT ck_notification_deliveries_attempts CHECK (attempts BETWEEN 0 AND 100)
);

CREATE INDEX ix_notification_deliveries_household_id ON notification_deliveries (household_id);
CREATE INDEX ix_notification_deliveries_created_at ON notification_deliveries (created_at);

COMMENT ON TABLE notification_deliveries IS
    'Each alert claimed for a member, committed before it is sent, so it is sent at most once '
    '(ADR-0074). Kept 90 days.';
