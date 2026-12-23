-- Rule 30 of docs/features/bank-connections.md, ADR-0045: undo leaves the bank's row as it was.
--
-- A transfer leg may have no payee and no category (V15), so a synced row that becomes a leg loses
-- both. They are kept here while it is a leg and put back when it is unpaired.
--
-- Additive (non-negotiable 11): two nullable columns, null on every existing row, which changes
-- what no row means. The foreign keys are V12's: deleting the payee or category meanwhile forgets
-- it and keeps the row.

ALTER TABLE transactions
    ADD COLUMN unpaired_payee_id    uuid,
    ADD COLUMN unpaired_category_id uuid;

ALTER TABLE transactions
    ADD CONSTRAINT fk_transactions_unpaired_payee
        FOREIGN KEY (unpaired_payee_id, household_id) REFERENCES payees (id, household_id)
        ON DELETE SET NULL (unpaired_payee_id),
    ADD CONSTRAINT fk_transactions_unpaired_category
        FOREIGN KEY (unpaired_category_id, household_id) REFERENCES categories (id, household_id)
        ON DELETE SET NULL (unpaired_category_id);

CREATE INDEX ix_transactions_unpaired_payee_id
    ON transactions (unpaired_payee_id) WHERE unpaired_payee_id IS NOT NULL;

CREATE INDEX ix_transactions_unpaired_category_id
    ON transactions (unpaired_category_id) WHERE unpaired_category_id IS NOT NULL;

COMMENT ON COLUMN transactions.unpaired_payee_id IS
    'The payee a bank row had before it became a transfer leg; restored when it is unpaired.';
COMMENT ON COLUMN transactions.unpaired_category_id IS
    'The category a bank row had before it became a transfer leg; restored when it is unpaired.';
