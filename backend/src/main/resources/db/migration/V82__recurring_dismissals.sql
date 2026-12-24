-- V82 — "Not a bill", remembered per payee (#98, docs/features/bills-and-income.md, "Looks like a
-- bill").
--
-- One NEW table. Nothing existing is read, rewritten or backfilled: an install upgrading has
-- dismissed nothing, so every steady charge with no bill is offered once. A release that has not
-- heard of this never reads it.
--
-- The suggestions themselves are not stored: they are worked out from the ledger on read, as the
-- check-in's recurring charges are (ADR-0032: nothing to fall behind while an instance is off).
--
-- Migrations are APPEND-ONLY (ADR-0007). Fix a mistake here with a new migration, never an edit.

CREATE TABLE recurring_dismissals (
    id           uuid        PRIMARY KEY,
    household_id uuid        NOT NULL,
    payee_id     uuid        NOT NULL,
    created_by   uuid,
    created_at   timestamptz NOT NULL DEFAULT now(),
    updated_at   timestamptz NOT NULL DEFAULT now(),
    version      bigint      NOT NULL DEFAULT 0,
    CONSTRAINT fk_recurring_dismissals_household
        FOREIGN KEY (household_id) REFERENCES households (id) ON DELETE CASCADE,
    CONSTRAINT fk_recurring_dismissals_payee
        FOREIGN KEY (payee_id, household_id) REFERENCES payees (id, household_id)
        ON DELETE CASCADE,
    CONSTRAINT fk_recurring_dismissals_created_by
        FOREIGN KEY (created_by) REFERENCES users (id) ON DELETE SET NULL (created_by),
    -- One answer per payee: asked once, never again.
    CONSTRAINT uq_recurring_dismissals_household_payee UNIQUE (household_id, payee_id)
);

CREATE INDEX ix_recurring_dismissals_payee ON recurring_dismissals (payee_id);
CREATE INDEX ix_recurring_dismissals_created_by ON recurring_dismissals (created_by);

COMMENT ON TABLE recurring_dismissals IS
    'Not a bill: a payee whose steady charges are never offered as a bill again. Ids only.';
