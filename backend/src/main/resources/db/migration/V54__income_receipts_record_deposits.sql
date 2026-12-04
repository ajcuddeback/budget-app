-- V54 — receiving a paycheck can record its own deposit (ADR-0045, issue #87).
--
-- "Received" on an income source's paycheck writes the money-in transaction into the source's
-- account in the same save, linked through the transaction_id income_receipts already has, as
-- "Paid from" does for a bill payment (V22). This column says which links were made that way,
-- because the two kinds are undone differently: undoing the receipt removes a deposit it recorded
-- and never one it was merely linked to (a transaction picked from the ledger, or an import's row).
--
-- Additive and data-preserving. Every existing row gets false, which is what every existing link
-- is: nothing recorded a transaction before this. No row changes meaning, and nothing is backfilled
-- (a deposit may already have been imported). A release that has not heard of the column never
-- reads it.
--
-- Migrations are APPEND-ONLY (ADR-0007). Fix a mistake here with a new migration, never an edit.

ALTER TABLE income_receipts
    ADD COLUMN recorded_transaction boolean NOT NULL DEFAULT false;

-- A receipt that recorded its deposit is backed by one.
ALTER TABLE income_receipts
    ADD CONSTRAINT ck_income_receipts_recorded_has_transaction
        CHECK (NOT recorded_transaction OR transaction_id IS NOT NULL);

-- fk_income_receipts_transaction is ON DELETE SET NULL (the household's record of the paycheck
-- stands when its deposit is deleted, deleting an account, or undoing an import). That nulling
-- would trip the check above on a recorded receipt, so the receipt stops claiming a deposit in the
-- same breath as it loses it.
CREATE FUNCTION income_receipts_release_deposit() RETURNS trigger
    LANGUAGE plpgsql AS $$
BEGIN
    IF NEW.transaction_id IS NULL THEN
        NEW.recorded_transaction := false;
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER trg_income_receipts_release_deposit
    BEFORE UPDATE OF transaction_id ON income_receipts
    FOR EACH ROW EXECUTE FUNCTION income_receipts_release_deposit();

COMMENT ON COLUMN income_receipts.recorded_transaction IS
    'True when marking this paycheck received wrote its deposit ("Record the deposit"). Undoing '
    'the receipt deletes that transaction; one merely linked to the receipt is left alone.';
