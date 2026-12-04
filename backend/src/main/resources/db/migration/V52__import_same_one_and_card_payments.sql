-- V52 — "Same one?" and card payments in an import (ADR-0059, docs/features/file-import.md rule 13,
-- issues #57 and #65).
--
-- Four NEW tables, one constraint and ONE NULLABLE column. Nothing existing is rewritten and nothing is
-- backfilled: until somebody answers a question in an import review through the new code, none of
-- these has a row, every import already recorded reads exactly as it did, and a release that has
-- not heard of any of this keeps working against the schema (it never reads them).
--
--   import_card_rules                 "this payee text is paid to that card": only ever a
--                                     pre-selection. Capped at 500 per household by the service.
--   import_adoptions                  a recorded row an import adopted a bank line into, with what
--                                     it was before, so undoing the import restores it exactly.
--   import_pair_allocations           the card item allocations a pair made, for undo.
--   import_pairs                      a pair of rows an import turned into a transfer, so undoing
--                                     the import splits it back.
--   card_payment_groups.external_id   the bank line a lump sum over several cards paid, so
--                                     re-importing the statement finds it (tier 1).
--
-- The transfers an import writes carry the batch in the EXISTING transactions.import_batch_id; no
-- column is added for it.
--
-- Every table keeps a direct household_id and composite foreign keys on (id, household_id)
-- (ADR-0017). Migrations are APPEND-ONLY (ADR-0007). Fix a mistake here with a new migration.

CREATE TABLE import_card_rules (
    id              uuid         PRIMARY KEY,
    household_id    uuid         NOT NULL,
    -- The payee text with digit runs of five or more and punctuation removed, upper-cased.
    pattern         text         NOT NULL,
    card_account_id uuid         NOT NULL,
    created_at      timestamptz  NOT NULL DEFAULT now(),

    CONSTRAINT fk_import_card_rules_household
        FOREIGN KEY (household_id) REFERENCES households (id) ON DELETE CASCADE,
    -- Deleting the card takes its rules with it.
    CONSTRAINT fk_import_card_rules_card
        FOREIGN KEY (card_account_id, household_id) REFERENCES accounts (id, household_id)
        ON DELETE CASCADE,
    CONSTRAINT uq_import_card_rules_household_pattern UNIQUE (household_id, pattern),
    CONSTRAINT ck_import_card_rules_pattern CHECK (length(pattern) BETWEEN 1 AND 200)
);

-- Serves fk_import_card_rules_card and the card page's list.
CREATE INDEX ix_import_card_rules_card_account_id
    ON import_card_rules (card_account_id);

COMMENT ON TABLE import_card_rules IS
    'A remembered choice: this normalised payee text was paid to this card. Only ever a '
    'pre-selection in an import review, never applied unseen.';

CREATE TABLE import_adoptions (
    id                uuid         PRIMARY KEY,
    household_id      uuid         NOT NULL,
    batch_id          uuid         NOT NULL,
    transaction_id    uuid         NOT NULL,
    -- What the row was before the import took the bank's line into it.
    previous_date     date         NOT NULL,
    previous_payee_id uuid,
    previous_status   text         NOT NULL,
    -- What the import set, so an undo restores only what it set and never a later edit.
    adopted_date      date         NOT NULL,
    adopted_payee_id  uuid,
    adopted_status    text         NOT NULL,
    created_at        timestamptz  NOT NULL DEFAULT now(),

    CONSTRAINT fk_import_adoptions_household
        FOREIGN KEY (household_id) REFERENCES households (id) ON DELETE CASCADE,
    CONSTRAINT fk_import_adoptions_batch
        FOREIGN KEY (batch_id, household_id) REFERENCES import_batches (id, household_id)
        ON DELETE CASCADE,
    CONSTRAINT fk_import_adoptions_transaction
        FOREIGN KEY (transaction_id, household_id) REFERENCES transactions (id, household_id)
        ON DELETE CASCADE,
    CONSTRAINT uq_import_adoptions_batch_transaction UNIQUE (batch_id, transaction_id),
    CONSTRAINT ck_import_adoptions_status
        CHECK (previous_status IN ('PENDING', 'CLEARED', 'RECONCILED')
               AND adopted_status IN ('PENDING', 'CLEARED', 'RECONCILED'))
);

CREATE INDEX ix_import_adoptions_transaction_id ON import_adoptions (transaction_id);
CREATE INDEX ix_import_adoptions_household_id ON import_adoptions (household_id);

COMMENT ON TABLE import_adoptions IS
    'A recorded row an import adopted a bank line into (it took the external_id, and sometimes the '
    'date, the payee and CLEARED). Undoing the import restores it from here.';

CREATE TABLE import_pairs (
    id                uuid         PRIMARY KEY,
    household_id      uuid         NOT NULL,
    batch_id          uuid         NOT NULL,
    -- The transfer the two rows became. Not a foreign key: it names a group of two rows, and a
    -- transfer someone has since deleted or split leaves nothing for an undo to do.
    transfer_group_id uuid         NOT NULL,
    created_at        timestamptz  NOT NULL DEFAULT now(),

    CONSTRAINT fk_import_pairs_household
        FOREIGN KEY (household_id) REFERENCES households (id) ON DELETE CASCADE,
    CONSTRAINT fk_import_pairs_batch
        FOREIGN KEY (batch_id, household_id) REFERENCES import_batches (id, household_id)
        ON DELETE CASCADE,
    CONSTRAINT uq_import_pairs_batch_group UNIQUE (batch_id, transfer_group_id)
);

CREATE INDEX ix_import_pairs_household_id ON import_pairs (household_id);

COMMENT ON TABLE import_pairs IS
    'Two rows an import turned into one transfer (rule 12''s pairing). Undoing the import splits it.';

-- Which card item allocations an import made for a pair it created (the card leg then paid the
-- card's unpaid items oldest first). Undo deletes only these; any other allocation on the payment
-- was added by a person since, and undo refuses (409 import-undo-blocked) rather than take it back.
ALTER TABLE card_item_payments
    ADD CONSTRAINT uq_card_item_payments_id_household UNIQUE (id, household_id);

CREATE TABLE import_pair_allocations (
    id            uuid         PRIMARY KEY,
    household_id  uuid         NOT NULL,
    pair_id       uuid         NOT NULL,
    allocation_id uuid         NOT NULL,
    created_at    timestamptz  NOT NULL DEFAULT now(),

    CONSTRAINT fk_import_pair_allocations_household
        FOREIGN KEY (household_id) REFERENCES households (id) ON DELETE CASCADE,
    CONSTRAINT fk_import_pair_allocations_pair
        FOREIGN KEY (pair_id) REFERENCES import_pairs (id) ON DELETE CASCADE,
    -- Deleting the allocation (its payment's transfer was undone) forgets the record.
    CONSTRAINT fk_import_pair_allocations_allocation
        FOREIGN KEY (allocation_id, household_id) REFERENCES card_item_payments (id, household_id)
        ON DELETE CASCADE,
    CONSTRAINT uq_import_pair_allocations_allocation UNIQUE (allocation_id)
);

CREATE INDEX ix_import_pair_allocations_pair_id ON import_pair_allocations (pair_id);
CREATE INDEX ix_import_pair_allocations_household_id ON import_pair_allocations (household_id);

COMMENT ON TABLE import_pair_allocations IS
    'The card item allocations an import made when it paired a line with a card''s own row.';

ALTER TABLE card_payment_groups
    ADD COLUMN external_id text,
    ADD CONSTRAINT ck_card_payment_groups_external_id
        CHECK (external_id IS NULL OR length(external_id) BETWEEN 1 AND 200);

-- One bank line pays one lump sum, per household and per account it left. Partial: the groups made
-- by hand have none.
CREATE UNIQUE INDEX ux_card_payment_groups_household_account_external_id
    ON card_payment_groups (household_id, from_account_id, external_id)
    WHERE external_id IS NOT NULL;

COMMENT ON COLUMN card_payment_groups.external_id IS
    'The bank line (an import row''s external_id) that paid this lump sum, so re-importing the '
    'statement finds it. Null for a lump sum made by hand.';
