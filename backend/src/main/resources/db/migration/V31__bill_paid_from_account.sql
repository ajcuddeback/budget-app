-- V31 — a bill says which account it is paid from (docs/features/bills-and-income.md, "A bill says
-- which account it is paid from").
--
-- Optional, and any of the household's accounts, a card included. Mark paid preselects it; a paid
-- occurrence keeps the account its transaction is really in, which is not this column.
--
-- Additive and data-preserving: every existing bill gets none, so nothing changes until a household
-- sets one. Composite on (id, household_id), so a bill cannot name another household's account
-- (ADR-0017). Deleting the account clears the link rather than the bill, in the column-list form,
-- because a bare SET NULL would try to null household_id too.
--
-- Migrations are APPEND-ONLY (ADR-0007). Fix a mistake here with a new migration, never an edit.

ALTER TABLE bills
    ADD COLUMN paid_from_account_id uuid,
    ADD CONSTRAINT fk_bills_paid_from_account
        FOREIGN KEY (paid_from_account_id, household_id) REFERENCES accounts (id, household_id)
        ON DELETE SET NULL (paid_from_account_id);

CREATE INDEX ix_bills_paid_from_account_id
    ON bills (paid_from_account_id)
    WHERE paid_from_account_id IS NOT NULL;
