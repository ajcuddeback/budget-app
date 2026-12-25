-- V90 — card payments and transfers between bank-linked accounts are matched after a sync (#162,
-- ADR-0082, docs/features/bank-connections.md rule 28c).
--
-- A sync now pairs two synced rows into a transfer when the match is unambiguous, and asks with
-- one tap when it is not. Two things have to be remembered for that to be safe:
--
--   bank_auto_pairs              every pair the matcher made, or the person chose from a question.
--                                It is what the notice and its Undo act on, and it is the refusal
--                                memory: two rows that were ever paired this way are never paired
--                                automatically again, however the pair was later undone.
--   bank_auto_pair_allocations   the card item allocations such a pair made on a card, so Undo
--                                takes back these and only these (as import_pair_allocations does
--                                for an import's pair, V52).
--   bank_row_answers             a row the person answered about: "None of these" (stop asking)
--                                or "Paid from an account Budget Owl doesn't track".
--
-- Additive. No existing table or column changes, nothing is backfilled, and a release that has not
-- heard of these tables never reads them. Every table keeps a direct household_id and composite
-- foreign keys on (id, household_id) (ADR-0017). Migrations are APPEND-ONLY (ADR-0007).

CREATE TABLE bank_auto_pairs (
    id                 uuid         PRIMARY KEY,
    household_id       uuid         NOT NULL,
    -- The transfer the two rows became. Not a foreign key: it names a group of two rows, and a
    -- transfer someone has since split or deleted leaves the record as the refusal memory.
    transfer_group_id  uuid         NOT NULL,
    -- The row money left and the row it arrived in. Deleting either row forgets the record.
    out_transaction_id uuid         NOT NULL,
    in_transaction_id  uuid         NOT NULL,
    -- true when the person chose it from "Which account paid this?"; false when the matcher did.
    chosen             boolean      NOT NULL DEFAULT false,
    dismissed_at       timestamptz,
    undone_at          timestamptz,
    created_at         timestamptz  NOT NULL DEFAULT now(),

    CONSTRAINT fk_bank_auto_pairs_household
        FOREIGN KEY (household_id) REFERENCES households (id) ON DELETE CASCADE,
    CONSTRAINT fk_bank_auto_pairs_out
        FOREIGN KEY (out_transaction_id, household_id) REFERENCES transactions (id, household_id)
        ON DELETE CASCADE,
    CONSTRAINT fk_bank_auto_pairs_in
        FOREIGN KEY (in_transaction_id, household_id) REFERENCES transactions (id, household_id)
        ON DELETE CASCADE,
    CONSTRAINT ck_bank_auto_pairs_two_rows CHECK (out_transaction_id <> in_transaction_id),
    CONSTRAINT uq_bank_auto_pairs_id_household UNIQUE (id, household_id),
    CONSTRAINT uq_bank_auto_pairs_rows UNIQUE (household_id, out_transaction_id, in_transaction_id)
);

CREATE INDEX ix_bank_auto_pairs_household_created ON bank_auto_pairs (household_id, created_at);
CREATE INDEX ix_bank_auto_pairs_in ON bank_auto_pairs (in_transaction_id);
CREATE INDEX ix_bank_auto_pairs_out ON bank_auto_pairs (out_transaction_id);

COMMENT ON TABLE bank_auto_pairs IS
    'Two synced rows the matcher paired into a transfer (or the person chose). Never paired '
    'automatically again once undone (ADR-0082).';

CREATE TABLE bank_auto_pair_allocations (
    id            uuid         PRIMARY KEY,
    household_id  uuid         NOT NULL,
    auto_pair_id  uuid         NOT NULL,
    allocation_id uuid         NOT NULL,
    created_at    timestamptz  NOT NULL DEFAULT now(),

    CONSTRAINT fk_bank_auto_pair_allocations_household
        FOREIGN KEY (household_id) REFERENCES households (id) ON DELETE CASCADE,
    CONSTRAINT fk_bank_auto_pair_allocations_pair
        FOREIGN KEY (auto_pair_id, household_id) REFERENCES bank_auto_pairs (id, household_id)
        ON DELETE CASCADE,
    -- Deleting the allocation (its payment's transfer was undone) forgets the record.
    CONSTRAINT fk_bank_auto_pair_allocations_allocation
        FOREIGN KEY (allocation_id, household_id) REFERENCES card_item_payments (id, household_id)
        ON DELETE CASCADE,
    CONSTRAINT uq_bank_auto_pair_allocations UNIQUE (auto_pair_id, allocation_id)
);

CREATE INDEX ix_bank_auto_pair_allocations_household ON bank_auto_pair_allocations (household_id);
CREATE INDEX ix_bank_auto_pair_allocations_allocation
    ON bank_auto_pair_allocations (allocation_id);

CREATE TABLE bank_row_answers (
    id             uuid         PRIMARY KEY,
    household_id   uuid         NOT NULL,
    transaction_id uuid         NOT NULL,
    -- NONE: "None of these", never asked or paired automatically again.
    -- OUTSIDE: a card payment from an account Budget Owl doesn't track.
    answer         text         NOT NULL,
    created_at     timestamptz  NOT NULL DEFAULT now(),

    CONSTRAINT fk_bank_row_answers_household
        FOREIGN KEY (household_id) REFERENCES households (id) ON DELETE CASCADE,
    CONSTRAINT fk_bank_row_answers_transaction
        FOREIGN KEY (transaction_id, household_id) REFERENCES transactions (id, household_id)
        ON DELETE CASCADE,
    CONSTRAINT ck_bank_row_answers_answer CHECK (answer IN ('NONE', 'OUTSIDE')),
    CONSTRAINT uq_bank_row_answers_transaction UNIQUE (household_id, transaction_id)
);

CREATE INDEX ix_bank_row_answers_transaction ON bank_row_answers (transaction_id);

COMMENT ON TABLE bank_row_answers IS
    'A synced row the person answered about: NONE stops matching it, OUTSIDE marks a card payment '
    'from an account the household does not track (ADR-0082).';
