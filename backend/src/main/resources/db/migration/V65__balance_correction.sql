-- V65 - a balance correction is a marked ledger row (#133, docs/features/accounts.md).
--
-- "Correct balance" records one transaction for the difference between what Budget Owl holds and
-- what the bank says. The row needs a marker so that every query meaning real income or spending
-- can leave it out, and so a screen can label it. It is not a new status: a status says whether a
-- row settled, and an older client may read status as a closed list.
--
-- Additive and data-preserving: every existing row takes false, so no balance, report or link
-- changes meaning. The previous release never reads the column.
--
-- Migrations are APPEND-ONLY (ADR-0007). Fix a mistake here with a new migration, never an edit.

ALTER TABLE transactions
    ADD COLUMN balance_correction boolean NOT NULL DEFAULT false,
    -- A correction is not a payee, a category, a transfer leg, a card charge, an imported row or a
    -- statement line. The application refuses to attach one to any plan item; this is the backstop
    -- for the columns that live on this table.
    ADD CONSTRAINT ck_transactions_balance_correction_is_plain
        CHECK (NOT balance_correction
               OR (transfer_group_id IS NULL
                   AND category_id IS NULL
                   AND payee_id IS NULL
                   AND card_charge IS NULL
                   AND card_payment_group_id IS NULL
                   AND import_batch_id IS NULL
                   AND external_id IS NULL));

COMMENT ON COLUMN transactions.balance_correction IS
    'True for the one row Correct balance records: the difference between the balance Budget Owl '
    'held and the one the bank stated. It counts in the account balance and in net worth history '
    'and is left out of income, spending, Needs a category, the check-in, What''s left, card items '
    'and every plan link. Set once, when the row is written.';
