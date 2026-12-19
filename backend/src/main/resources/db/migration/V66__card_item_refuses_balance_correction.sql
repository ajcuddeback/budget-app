-- V66 - a balance correction can never be allocated as a card item (#133, ADR-0065).
--
-- A correction on a card is a plain negative row with no transfer group, so the V25 trigger could
-- not tell it from a purchase. The service now refuses to tick one on Pay a card; this is the
-- backstop under it, so no code path can write an allocation against a correction. An allocation
-- would skew the card's unpaid figure and make deleting the correction fail as already paid.
--
-- Additive and safe on a live install: the function is replaced in place with every V25 rule kept
-- verbatim, plus one. No existing row is read or changed. A correction cannot already carry an
-- allocation, because the previous release has no balance_correction column to set.
--
-- Migrations are APPEND-ONLY (ADR-0007). Fix a mistake here with a new migration, never an edit.

CREATE OR REPLACE FUNCTION card_item_payments_enforce() RETURNS trigger
    LANGUAGE plpgsql AS $$
DECLARE
    item        transactions%ROWTYPE;
    payment     transactions%ROWTYPE;
    item_found  boolean;
    card_type   text;
    item_paid   numeric;
    paid_by_it  numeric;
BEGIN
    SELECT * INTO item FROM transactions WHERE id = NEW.item_id FOR UPDATE;
    item_found := FOUND;
    SELECT * INTO payment FROM transactions WHERE id = NEW.payment_id FOR UPDATE;
    IF NOT item_found OR NOT FOUND THEN
        RAISE EXCEPTION 'card item payment % names a row that is not there', NEW.id
            USING ERRCODE = '23514', CONSTRAINT = 'ck_card_item_payments_same_card';
    END IF;
    SELECT type INTO card_type FROM accounts WHERE id = item.account_id;

    IF item.household_id <> NEW.household_id OR payment.household_id <> NEW.household_id
       OR item.account_id <> payment.account_id OR card_type <> 'CREDIT_CARD'
       OR item.amount >= 0 OR item.transfer_group_id IS NOT NULL
       OR item.balance_correction
       OR payment.amount <= 0 OR payment.transfer_group_id IS NULL THEN
        RAISE EXCEPTION 'card item payment % does not pay a card item from a payment into its card',
            NEW.id
            USING ERRCODE = '23514', CONSTRAINT = 'ck_card_item_payments_same_card';
    END IF;

    SELECT COALESCE(SUM(amount), 0) INTO item_paid
      FROM card_item_payments WHERE item_id = NEW.item_id AND id <> NEW.id;
    SELECT COALESCE(SUM(amount), 0) INTO paid_by_it
      FROM card_item_payments WHERE payment_id = NEW.payment_id AND id <> NEW.id;

    IF item_paid + NEW.amount > -item.amount OR paid_by_it + NEW.amount > payment.amount THEN
        RAISE EXCEPTION 'card item payment % pays more than is owed or more than was paid', NEW.id
            USING ERRCODE = '23514', CONSTRAINT = 'ck_card_item_payments_not_over';
    END IF;

    RETURN NEW;
END;
$$;
