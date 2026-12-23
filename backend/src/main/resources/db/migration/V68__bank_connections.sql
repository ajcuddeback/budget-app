-- V68 -- Bank connections, the engine (docs/features/bank-connections.md, ADR-0066, slice 16).
--
-- ADDITIVE ONLY: new tables, nothing existing is altered, rewritten or backfilled. An install that
-- upgrades has no connection until an owner makes one, so no balance, row or screen changes, and a
-- release that has not heard of any of this keeps working against the schema.
--
-- There is deliberately NO new column on transactions: a synced row is the one whose external_id
-- starts 'sfin1:' (the same column, index and length check file import uses).
--
-- Every table carries household_id, and links to accounts and connections are composite
-- (household_id, id), so a row cannot point into another household (ADR-0017, control C2).
-- Grants are not needed: V10's default privileges cover tables the owner creates.
-- Migrations are APPEND-ONLY (ADR-0007). Fix a mistake here with a new migration.

CREATE TABLE bank_connections (
    id                  uuid        PRIMARY KEY,
    household_id        uuid        NOT NULL,
    provider            text        NOT NULL,
    -- The SimpleFIN access URL, sealed (AES-256-GCM). The key is in the environment only.
    secret              bytea       NOT NULL,
    nonce               bytea       NOT NULL,
    key_id              text        NOT NULL,
    status              text        NOT NULL,
    suspend_reason      text,
    -- The instance_restore_marker an owner last confirmed this connection under (rule 4b).
    confirmed_marker    uuid        NOT NULL,
    lease_token         uuid,
    lease_expires_at    timestamptz,
    last_sync_at        timestamptz,
    last_success_at     timestamptz,
    rate_limited_until  timestamptz,
    -- The class and status of the last failure. Never a message, a URL or a body.
    last_error          text,
    -- The provider's own error texts, capped and cleaned: shown to the household, never logged.
    provider_messages   text[]      NOT NULL DEFAULT '{}',
    accounts_listed_at  timestamptz,
    -- Whose bank access this is. No foreign key: the engine treats an unknown user as not an owner.
    created_by          uuid        NOT NULL,
    created_at          timestamptz NOT NULL DEFAULT now(),
    updated_at          timestamptz NOT NULL DEFAULT now(),

    CONSTRAINT fk_bank_connections_household
        FOREIGN KEY (household_id) REFERENCES households (id) ON DELETE CASCADE,
    CONSTRAINT uq_bank_connections_id_household UNIQUE (id, household_id),
    CONSTRAINT ck_bank_connections_provider CHECK (provider IN ('SIMPLEFIN')),
    CONSTRAINT ck_bank_connections_status CHECK (status IN
        ('OK', 'PARTIAL', 'SUSPENDED', 'KEY_UNAVAILABLE', 'NEEDS_RECONNECT', 'PROVIDER_DOWN',
         'RATE_LIMITED')),
    CONSTRAINT ck_bank_connections_suspend_reason CHECK (
        (status = 'SUSPENDED') = (suspend_reason IS NOT NULL)
        AND (suspend_reason IS NULL OR suspend_reason IN ('OWNER_LOST_ROLE', 'RESTORED'))),
    CONSTRAINT ck_bank_connections_nonce CHECK (octet_length(nonce) = 12),
    CONSTRAINT ck_bank_connections_lease CHECK ((lease_token IS NULL) = (lease_expires_at IS NULL))
);

CREATE INDEX ix_bank_connections_household_id ON bank_connections (household_id);

CREATE TABLE bank_account_links (
    id                     uuid          PRIMARY KEY,
    household_id           uuid          NOT NULL,
    connection_id          uuid          NOT NULL,
    account_id             uuid          NOT NULL,
    -- SHA-256 of the provider's account id.
    provider_account_hash  text          NOT NULL,
    bank_name              text          NOT NULL,
    account_name           text          NOT NULL,
    sync_from              date          NOT NULL,
    -- Set for a link to an account opened with a bank balance: only rows posted after it are synced.
    cutoff_at              timestamptz,
    -- True when this link is the one that created its account.
    created_account        boolean       NOT NULL DEFAULT false,
    watermark              timestamptz,
    flag                   text,
    bank_balance           numeric(19, 4),
    balance_at             timestamptz,
    created_at             timestamptz   NOT NULL DEFAULT now(),
    updated_at             timestamptz   NOT NULL DEFAULT now(),

    CONSTRAINT fk_bank_account_links_household
        FOREIGN KEY (household_id) REFERENCES households (id) ON DELETE CASCADE,
    CONSTRAINT fk_bank_account_links_connection
        FOREIGN KEY (connection_id, household_id) REFERENCES bank_connections (id, household_id)
        ON DELETE CASCADE,
    CONSTRAINT fk_bank_account_links_account
        -- No cascade: deleting a linked account must not remove an owner's link.
        FOREIGN KEY (account_id, household_id) REFERENCES accounts (id, household_id),
    CONSTRAINT uq_bank_account_links_id_household UNIQUE (id, household_id),
    -- One to one (rule 7), in both directions.
    CONSTRAINT uq_bank_account_links_account UNIQUE (account_id),
    CONSTRAINT uq_bank_account_links_provider_account UNIQUE (household_id, provider_account_hash),
    CONSTRAINT ck_bank_account_links_hash CHECK (provider_account_hash ~ '^[0-9a-f]{64}$'),
    CONSTRAINT ck_bank_account_links_flag CHECK (flag IS NULL OR flag IN
        ('MISSING', 'CURRENCY_MISMATCH', 'TOO_MANY_ROWS')),
    CONSTRAINT ck_bank_account_links_balance CHECK ((bank_balance IS NULL) = (balance_at IS NULL))
);

CREATE INDEX ix_bank_account_links_connection_id ON bank_account_links (connection_id);

-- Accounts a link created with the bank's balance as their opening balance. Kept after the link is
-- gone: rows from before that balance are already in it, so none may ever be moved in (rule 6).
CREATE TABLE bank_opened_accounts (
    account_id    uuid        PRIMARY KEY,
    household_id  uuid        NOT NULL,
    -- The instant of the balance the account opened with.
    cutoff_at     timestamptz NOT NULL,
    created_at    timestamptz NOT NULL DEFAULT now(),

    CONSTRAINT fk_bank_opened_accounts_household
        FOREIGN KEY (household_id) REFERENCES households (id) ON DELETE CASCADE,
    CONSTRAINT fk_bank_opened_accounts_account
        FOREIGN KEY (account_id, household_id) REFERENCES accounts (id, household_id)
        ON DELETE CASCADE
);

CREATE INDEX ix_bank_opened_accounts_household_id ON bank_opened_accounts (household_id);

-- The last account-list answer of a connection (rule 7a): a save is checked against it.
CREATE TABLE bank_provider_accounts (
    household_id    uuid           NOT NULL,
    connection_id   uuid           NOT NULL,
    account_hash    text           NOT NULL,
    bank_name       text           NOT NULL,
    account_name    text           NOT NULL,
    last_four       text,
    -- Null for a currency that is not ISO 4217: such an account can only be "Don't sync".
    currency        text,
    balance         numeric(19, 4),
    balance_at      timestamptz,
    position        integer        NOT NULL,

    PRIMARY KEY (connection_id, account_hash),
    CONSTRAINT fk_bank_provider_accounts_connection
        FOREIGN KEY (connection_id, household_id) REFERENCES bank_connections (id, household_id)
        ON DELETE CASCADE,
    CONSTRAINT ck_bank_provider_accounts_hash CHECK (account_hash ~ '^[0-9a-f]{64}$')
);

-- The quota (rules 5 and 15, control C19): one row per outbound request that is counted.
CREATE TABLE bank_provider_calls (
    id             bigint      GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    household_id   uuid        NOT NULL,
    -- Null for a setup-token claim, which is counted per household.
    connection_id  uuid,
    kind           text        NOT NULL,
    called_at      timestamptz NOT NULL,

    CONSTRAINT fk_bank_provider_calls_household
        FOREIGN KEY (household_id) REFERENCES households (id) ON DELETE CASCADE,
    CONSTRAINT fk_bank_provider_calls_connection
        FOREIGN KEY (connection_id, household_id) REFERENCES bank_connections (id, household_id)
        ON DELETE CASCADE,
    CONSTRAINT ck_bank_provider_calls_kind CHECK (kind IN
        ('CLAIM', 'ACCOUNT_LIST', 'SCHEDULE', 'SYNC_NOW', 'LINKS_SAVED'))
);

CREATE INDEX ix_bank_provider_calls_connection ON bank_provider_calls (connection_id, called_at);
CREATE INDEX ix_bank_provider_calls_household ON bank_provider_calls (household_id, called_at);

CREATE TABLE bank_sync_runs (
    id             uuid        PRIMARY KEY,
    household_id   uuid        NOT NULL,
    connection_id  uuid        NOT NULL,
    trigger        text        NOT NULL,
    started_at     timestamptz NOT NULL,
    ended_at       timestamptz,
    outcome        text,
    written        integer     NOT NULL DEFAULT 0,
    skipped        integer     NOT NULL DEFAULT 0,
    held           integer     NOT NULL DEFAULT 0,
    rejected       integer     NOT NULL DEFAULT 0,

    CONSTRAINT fk_bank_sync_runs_connection
        FOREIGN KEY (connection_id, household_id) REFERENCES bank_connections (id, household_id)
        ON DELETE CASCADE,
    CONSTRAINT ck_bank_sync_runs_trigger CHECK (trigger IN ('SCHEDULE', 'SYNC_NOW', 'LINKS_SAVED'))
);

CREATE INDEX ix_bank_sync_runs_connection ON bank_sync_runs (connection_id, started_at);

-- A held likely match (rule 22). Nothing here has moved any balance.
CREATE TABLE bank_pending_matches (
    id                       uuid           PRIMARY KEY,
    household_id             uuid           NOT NULL,
    link_id                  uuid           NOT NULL,
    provider_txn_hash        text           NOT NULL,
    external_id              text           NOT NULL,
    date                     date           NOT NULL,
    amount                   numeric(19, 4) NOT NULL,
    payee                    text,
    note                     text,
    -- The recorded row it looked like. No foreign key: a deleted one leaves New and Skip.
    resembles_transaction_id uuid           NOT NULL,
    -- Set only for a question raised the other way round: the bank row is already in the ledger
    -- (written_transaction_id) and somebody then recorded one like it (recorded_transaction_id,
    -- the same row as resembles_transaction_id). Either one going takes the question with it.
    written_transaction_id   uuid,
    recorded_transaction_id  uuid,
    created_at               timestamptz    NOT NULL DEFAULT now(),

    CONSTRAINT fk_bank_pending_matches_link
        FOREIGN KEY (link_id, household_id) REFERENCES bank_account_links (id, household_id)
        ON DELETE CASCADE,
    CONSTRAINT uq_bank_pending_matches_row UNIQUE (link_id, provider_txn_hash),
    CONSTRAINT fk_bank_pending_matches_written
        FOREIGN KEY (written_transaction_id, household_id)
        REFERENCES transactions (id, household_id) ON DELETE CASCADE,
    CONSTRAINT fk_bank_pending_matches_recorded
        FOREIGN KEY (recorded_transaction_id, household_id)
        REFERENCES transactions (id, household_id) ON DELETE CASCADE,
    CONSTRAINT ck_bank_pending_matches_reverse CHECK (
        (written_transaction_id IS NULL) = (recorded_transaction_id IS NULL)),
    CONSTRAINT ck_bank_pending_matches_amount CHECK (amount <> 0),
    CONSTRAINT ck_bank_pending_matches_external_id CHECK (external_id ~ '^sfin1:[0-9a-f]{64}$'),
    CONSTRAINT ck_bank_pending_matches_payee CHECK (payee IS NULL OR length(payee) BETWEEN 1 AND 80),
    CONSTRAINT ck_bank_pending_matches_note CHECK (note IS NULL OR length(note) BETWEEN 1 AND 500)
);

CREATE INDEX ix_bank_pending_matches_household ON bank_pending_matches (household_id, date);
CREATE INDEX ix_bank_pending_matches_written ON bank_pending_matches (written_transaction_id);
CREATE INDEX ix_bank_pending_matches_recorded ON bank_pending_matches (recorded_transaction_id);

-- Every provider row already written, adopted or answered (rule 21). Not tied to a connection or
-- an account: it survives unlink and disconnect.
CREATE TABLE bank_seen_transactions (
    household_id           uuid        NOT NULL,
    provider_account_hash  text        NOT NULL,
    provider_txn_hash      text        NOT NULL,
    -- The ledger row it became or was adopted by, if any and still there.
    transaction_id         uuid,
    -- True when the sync wrote that row, which is what "move this link's synced rows" may move.
    written                boolean     NOT NULL DEFAULT false,
    -- True once somebody answered "Same one?" about it: it is never asked about again.
    answered               boolean     NOT NULL DEFAULT false,
    created_at             timestamptz NOT NULL DEFAULT now(),

    PRIMARY KEY (household_id, provider_account_hash, provider_txn_hash),
    CONSTRAINT fk_bank_seen_transactions_household
        FOREIGN KEY (household_id) REFERENCES households (id) ON DELETE CASCADE,
    CONSTRAINT fk_bank_seen_transactions_transaction
        FOREIGN KEY (transaction_id, household_id) REFERENCES transactions (id, household_id)
        ON DELETE SET NULL (transaction_id)
);

CREATE INDEX ix_bank_seen_transactions_transaction ON bank_seen_transactions (transaction_id);

-- Bank rows that could not be read (rule 17): a hash and a reason, never an amount or a text.
CREATE TABLE bank_rejected_rows (
    household_id       uuid        NOT NULL,
    link_id            uuid        NOT NULL,
    provider_txn_hash  text        NOT NULL,
    reason             text        NOT NULL,
    dismissed          boolean     NOT NULL DEFAULT false,
    created_at         timestamptz NOT NULL DEFAULT now(),

    PRIMARY KEY (link_id, provider_txn_hash),
    CONSTRAINT fk_bank_rejected_rows_link
        FOREIGN KEY (link_id, household_id) REFERENCES bank_account_links (id, household_id)
        ON DELETE CASCADE,
    CONSTRAINT ck_bank_rejected_rows_reason CHECK (reason IN
        ('BAD_ID', 'BAD_AMOUNT', 'ZERO_AMOUNT', 'BAD_DATE', 'FUTURE_DATE', 'NOT_A_ROW'))
);

-- Who did what (control C21). Survives disconnect. Counts only, never amounts or text.
CREATE TABLE bank_connection_events (
    id             bigint      GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    household_id   uuid        NOT NULL,
    connection_id  uuid        NOT NULL,
    -- Null for the schedule.
    actor_user_id  uuid,
    event          text        NOT NULL,
    occurred_at    timestamptz NOT NULL,
    written        integer     NOT NULL DEFAULT 0,
    skipped        integer     NOT NULL DEFAULT 0,
    held           integer     NOT NULL DEFAULT 0,
    rejected       integer     NOT NULL DEFAULT 0,

    CONSTRAINT fk_bank_connection_events_household
        FOREIGN KEY (household_id) REFERENCES households (id) ON DELETE CASCADE,
    CONSTRAINT ck_bank_connection_events_event CHECK (event IN
        ('CONNECTED', 'RECONNECTED', 'RESUMED', 'SUSPENDED', 'LINKED', 'UNLINKED',
         'SYNC_FROM_CHANGED', 'DISCONNECTED', 'SYNCED', 'SYNC_PARTIAL', 'SYNC_FAILED'))
);

CREATE INDEX ix_bank_connection_events_household_id ON bank_connection_events (household_id);
CREATE INDEX ix_bank_connection_events_occurred ON bank_connection_events (occurred_at DESC, id DESC);

CREATE TABLE connection_acknowledgements (
    user_id          uuid        NOT NULL,
    household_id     uuid        NOT NULL,
    text_version     integer     NOT NULL,
    acknowledged_at  timestamptz NOT NULL,

    PRIMARY KEY (user_id, household_id, text_version),
    CONSTRAINT fk_connection_acknowledgements_household
        FOREIGN KEY (household_id) REFERENCES households (id) ON DELETE CASCADE
);

CREATE INDEX ix_connection_acknowledgements_household_id
    ON connection_acknowledgements (household_id);

-- One random id. deploy/backup.sh leaves its DATA out of every dump, so a restored database has
-- none, the server makes a new one, and every connection is suspended until confirmed (rule 4b).
CREATE TABLE instance_restore_marker (
    id      integer PRIMARY KEY,
    marker  uuid    NOT NULL,

    CONSTRAINT ck_instance_restore_marker_singleton CHECK (id = 1)
);
