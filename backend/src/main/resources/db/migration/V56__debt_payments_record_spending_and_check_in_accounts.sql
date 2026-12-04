-- V56 — a debt payment can record its own spending, and a check-in's surplus can name an account
-- (ADR-0045, issues #88 and #89).
--
-- 1. "Paid from" on a manual debt payment (and Pay extra) writes the money-out transaction in the
--    same save, linked through the transaction_id debt_payments already has, as a bill's "Paid from"
--    does (V22) and a paycheck's "Received" does (V54). recorded_transaction says which links were
--    made that way, because the two kinds are undone differently: deleting the payment removes a
--    transaction it recorded and never one it was merely linked to.
--
-- 2. The weekly check-in's surplus answer ("alloc") may name the account the money comes from, so
--    that completing the check-in records it the same way. Nullable; no existing answer has one.
--
-- Additive and data-preserving. Every existing payment gets false, which is what every existing
-- link is: nothing recorded a transaction before this. No row changes meaning and nothing is
-- backfilled (a charge may already have been imported). A release that has not heard of either
-- column never reads it. Goal withdrawals (#89) reuse goal_contributions.recorded_transaction (V44)
-- and need no column.
--
-- Migrations are APPEND-ONLY (ADR-0007). Fix a mistake here with a new migration, never an edit.

-- ------------------------------------------------------------------------------ debt payments

ALTER TABLE debt_payments
    ADD COLUMN recorded_transaction boolean NOT NULL DEFAULT false;

-- A payment that recorded its spending is backed by one.
ALTER TABLE debt_payments
    ADD CONSTRAINT ck_debt_payments_recorded_has_transaction
        CHECK (NOT recorded_transaction OR transaction_id IS NOT NULL);

-- fk_debt_payments_transaction is ON DELETE SET NULL (transaction_id): the household's record of
-- the payment, and the debt's balance, stand when the ledger row is deleted, its account is, or an
-- import is undone. That nulling would trip the check above on a recorded payment, so the payment
-- stops claiming a transaction in the same breath as it loses it (V54 does the same for paychecks).
CREATE FUNCTION debt_payments_release_transaction() RETURNS trigger
    LANGUAGE plpgsql AS $$
BEGIN
    IF NEW.transaction_id IS NULL THEN
        NEW.recorded_transaction := false;
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER trg_debt_payments_release_transaction
    BEFORE UPDATE OF transaction_id ON debt_payments
    FOR EACH ROW EXECUTE FUNCTION debt_payments_release_transaction();

COMMENT ON COLUMN debt_payments.recorded_transaction IS
    'True when logging this payment wrote its spending transaction ("Paid from", with Record the '
    'payment). Deleting the payment deletes that transaction; one merely linked to it is left alone.';

-- ----------------------------------------------------------------------------- check-in answers

ALTER TABLE check_in_answers
    ADD COLUMN account_id uuid;

-- CASCADE like every other reference an answer carries: an answer naming an account that no longer
-- exists means nothing, and the basis tells the draft. SET NULL would quietly turn "record it from
-- Checking" into "record nothing" at completion.
ALTER TABLE check_in_answers
    ADD CONSTRAINT fk_check_in_answers_account
        FOREIGN KEY (account_id, household_id) REFERENCES accounts (id, household_id)
        ON DELETE CASCADE;

-- Only the surplus answer takes one, and only when it goes to a debt or a goal.
ALTER TABLE check_in_answers
    ADD CONSTRAINT ck_check_in_answers_account
        CHECK (account_id IS NULL OR (item_kind = 'ALLOCATION' AND choice IN ('DEBT', 'GOAL')));

CREATE INDEX ix_check_in_answers_account ON check_in_answers (account_id);

COMMENT ON COLUMN check_in_answers.account_id IS
    'For the surplus answer only: the account the surplus is recorded as leaving when the check-in '
    'completes. NULL records the debt payment or goal contribution alone, as before.';
