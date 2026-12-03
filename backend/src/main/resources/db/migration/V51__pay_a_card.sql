-- V51 — Pay a card (ADR-0058, docs/features/money-flow.md, "Pay a card", issue #66).
--
-- One NEW table and three NULLABLE columns. Nothing existing is rewritten and nothing is
-- backfilled: until somebody pays a card through the new code, no group, no linked debt payment
-- and no auto-matched bill exists, and a release that has not heard of any of this keeps working
-- against the schema.
--
--   card_payment_groups                one row per lump sum over 2+ cards (one bank payment, #65).
--   transactions.card_payment_group_id both legs of each transfer in the group point at it.
--   debt_payments.card_payment_transfer_group_id
--                                      the debt payment a card payment logged for a manually
--                                      tracked debt linked to the card: the card payment's
--                                      transfer_group_id. Unique, so one payment logs one.
--   bill_occurrences.card_payment_transfer_group_id
--                                      the card payment that auto-matched this occurrence paid.
--
-- A trigger on the transfer's rows is the backstop for undo: deleting a card payment's transfer
-- (or splitting it back into two ordinary rows) removes the debt payment it logged and returns the
-- bill it auto-marked to unpaid, whichever path did it. The service does the same first, and in the
-- same database transaction, because it also keeps the debt's paid-off flag in step.
--
-- Every table keeps a direct household_id and composite foreign keys on (id, household_id)
-- (ADR-0017). Money is NUMERIC(19,4).
--
-- Migrations are APPEND-ONLY (ADR-0007). Fix a mistake here with a new migration, never an edit.

CREATE TABLE card_payment_groups (
    id              uuid           PRIMARY KEY,
    household_id    uuid           NOT NULL,
    -- The one account the lump sum was paid from. Nulled, not cascaded, if that account is ever
    -- deleted: the payments it made stand.
    from_account_id uuid,
    date            date           NOT NULL,
    -- What the transfers still in the group add up to; it follows an undo.
    total           numeric(19,4)  NOT NULL,
    currency        text           NOT NULL,
    created_at      timestamptz    NOT NULL DEFAULT now(),
    updated_at      timestamptz    NOT NULL DEFAULT now(),

    CONSTRAINT fk_card_payment_groups_household
        FOREIGN KEY (household_id) REFERENCES households (id) ON DELETE CASCADE,

    CONSTRAINT fk_card_payment_groups_from_account
        FOREIGN KEY (from_account_id, household_id) REFERENCES accounts (id, household_id)
        ON DELETE SET NULL (from_account_id),

    -- The target of fk_transactions_card_payment_group below.
    CONSTRAINT uq_card_payment_groups_id_household UNIQUE (id, household_id),

    CONSTRAINT ck_card_payment_groups_total_positive CHECK (total > 0),

    CONSTRAINT ck_card_payment_groups_currency CHECK (currency ~ '^[A-Z]{3}$')
);

CREATE INDEX ix_card_payment_groups_household_id
    ON card_payment_groups (household_id);

-- Serves fk_card_payment_groups_from_account.
CREATE INDEX ix_card_payment_groups_from_account_id
    ON card_payment_groups (from_account_id);

COMMENT ON TABLE card_payment_groups IS
    'One lump sum paid over two or more cards from one account on one date: a transfer per card, '
    'each leg pointing here. A single-card payment has no group. The row goes when its last '
    'transfer is undone.';

ALTER TABLE transactions
    ADD COLUMN card_payment_group_id uuid,
    -- Composite, so a leg cannot point at another household's group. Deleting the group keeps the
    -- transfers: only the pointer is cleared.
    ADD CONSTRAINT fk_transactions_card_payment_group
        FOREIGN KEY (card_payment_group_id, household_id)
        REFERENCES card_payment_groups (id, household_id)
        ON DELETE SET NULL (card_payment_group_id),
    -- Only a transfer leg belongs to a group; splitting a transfer clears it in the same update.
    ADD CONSTRAINT ck_transactions_card_payment_group_is_transfer
        CHECK (card_payment_group_id IS NULL OR transfer_group_id IS NOT NULL);

CREATE INDEX ix_transactions_card_payment_group_id
    ON transactions (card_payment_group_id)
    WHERE card_payment_group_id IS NOT NULL;

ALTER TABLE debt_payments
    ADD COLUMN card_payment_transfer_group_id uuid;

CREATE UNIQUE INDEX ux_debt_payments_card_payment_transfer_group_id
    ON debt_payments (card_payment_transfer_group_id)
    WHERE card_payment_transfer_group_id IS NOT NULL;

COMMENT ON COLUMN debt_payments.card_payment_transfer_group_id IS
    'The transfer_group_id of the card payment that logged this payment for a manually tracked '
    'debt linked to the card. Such a payment is changed only by undoing the card payment.';

ALTER TABLE bill_occurrences
    ADD COLUMN card_payment_transfer_group_id uuid,
    -- Only an auto-matched PAID occurrence carries it; a hand-marked one never does, so undoing
    -- the card payment can never touch what a person said.
    ADD CONSTRAINT ck_bill_occurrences_card_payment_is_auto_matched
        CHECK (card_payment_transfer_group_id IS NULL
               OR (status = 'PAID' AND status_source = 'AUTO_MATCHED'));

CREATE UNIQUE INDEX ux_bill_occurrences_card_payment_transfer_group_id
    ON bill_occurrences (card_payment_transfer_group_id)
    WHERE card_payment_transfer_group_id IS NOT NULL;

COMMENT ON COLUMN bill_occurrences.card_payment_transfer_group_id IS
    'The card payment (transfer_group_id) that marked this occurrence paid automatically '
    '(status_source AUTO_MATCHED). Cleared when anyone sets the status by hand.';

-- Backstop for undo. Whatever deletes a transfer's row, or turns the transfer back into two
-- ordinary rows, the debt payment it logged goes and the bill it auto-marked returns to unpaid
-- (only while the status is still that auto match). Idempotent: the service has usually done both
-- already, and then finds nothing to do.
CREATE FUNCTION transactions_undo_card_payment_effects() RETURNS trigger
    LANGUAGE plpgsql AS $$
BEGIN
    DELETE FROM debt_payments
     WHERE household_id = OLD.household_id
       AND card_payment_transfer_group_id = OLD.transfer_group_id;

    UPDATE bill_occurrences
       SET status = 'DUE',
           actual_amount = NULL,
           paid_date = NULL,
           transaction_id = NULL,
           recorded_transaction = false,
           status_source = 'MANUAL',
           card_payment_transfer_group_id = NULL,
           version = version + 1,
           updated_at = now()
     WHERE household_id = OLD.household_id
       AND card_payment_transfer_group_id = OLD.transfer_group_id
       AND status = 'PAID'
       AND status_source = 'AUTO_MATCHED';

    RETURN NULL;
END;
$$;

CREATE TRIGGER trg_transactions_undo_card_payment_effects_delete
    AFTER DELETE ON transactions
    FOR EACH ROW
    WHEN (OLD.transfer_group_id IS NOT NULL)
    EXECUTE FUNCTION transactions_undo_card_payment_effects();

CREATE TRIGGER trg_transactions_undo_card_payment_effects_split
    AFTER UPDATE OF transfer_group_id ON transactions
    FOR EACH ROW
    WHEN (OLD.transfer_group_id IS NOT NULL AND NEW.transfer_group_id IS NULL)
    EXECUTE FUNCTION transactions_undo_card_payment_effects();
