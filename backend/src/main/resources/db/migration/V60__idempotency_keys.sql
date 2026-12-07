-- V60: retry-safe money writes (#55, ADR-0063, docs/architecture/security-model.md).
--
-- A client may send an Idempotency-Key header on a request that records money. The key is stored
-- with the first response, in the SAME database transaction as the write, so that a retry after a
-- dropped connection is answered with that response and writes nothing a second time.
--
-- Additive: a new table and nothing else. No existing table or column is touched, so an install
-- upgrading across this migration keeps every row meaning what it meant, and a release that has
-- not heard of the table never reads it. A request without the header never touches it.
--
-- The key belongs to a (household, user): another user's identical key never matches, so a key
-- cannot be used to read someone else's stored response. The household is the verified
-- membership's, never one the request named (ADR-0008, ADR-0017).
--
-- response_status and response_body are NULL only inside the transaction that inserted the row; the
-- row becomes visible to anyone else when it commits, and by then it is filled in. The pairing
-- check keeps a half-written row from ever being committed.
--
-- No updated_at (docs/guides/database-style.md asks for one on every table): a row is written once
-- and completed once in the same transaction, then deleted by the purge after 24 hours.
--
-- Migrations are APPEND-ONLY (ADR-0007). Fix a mistake here with a new migration, never an edit.

CREATE TABLE idempotency_keys (
    id                  uuid PRIMARY KEY,
    household_id        uuid         NOT NULL,
    user_id             uuid         NOT NULL,
    idem_key            varchar(128) NOT NULL,
    -- SHA-256, lower-case hex, of the method, route template, path variables, query and canonical
    -- body. Says whether a repeated key is the same request or a different one.
    request_fingerprint char(64)     NOT NULL,
    response_status     integer,
    response_body       text,
    created_at          timestamptz  NOT NULL,
    CONSTRAINT fk_idempotency_keys_household
        FOREIGN KEY (household_id) REFERENCES households (id) ON DELETE CASCADE,
    CONSTRAINT fk_idempotency_keys_user
        FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE,
    CONSTRAINT uq_idempotency_keys_household_user_key
        UNIQUE (household_id, user_id, idem_key),
    CONSTRAINT ck_idempotency_keys_key_shape
        CHECK (idem_key ~ '^[A-Za-z0-9_-]{8,128}$'),
    CONSTRAINT ck_idempotency_keys_fingerprint_shape
        CHECK (request_fingerprint ~ '^[0-9a-f]{64}$'),
    CONSTRAINT ck_idempotency_keys_response_paired
        CHECK ((response_status IS NULL) = (response_body IS NULL)),
    CONSTRAINT ck_idempotency_keys_response_status
        CHECK (response_status IS NULL OR response_status BETWEEN 200 AND 299)
);

-- The purge deletes by age; the unique constraint's index leads with household_id, so it cannot
-- serve that. The user foreign key is indexed too (a user delete would otherwise scan the table).
CREATE INDEX ix_idempotency_keys_created_at ON idempotency_keys (created_at);
CREATE INDEX ix_idempotency_keys_user_id ON idempotency_keys (user_id);
