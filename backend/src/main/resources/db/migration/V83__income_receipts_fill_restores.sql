-- V83 — unlinking a deposit from a paycheck it filled puts the paycheck back as it was (#116).
--
-- A paycheck marked received with no deposit behind it can have a deposit linked to it later, which
-- fills it in: the receipt gains the deposit, and its amount becomes the deposit's. Undo removes only
-- what it recorded (ADR-0045), so unlinking that deposit must leave the paycheck received, at the
-- amount it was received at, rather than delete the receipt. This column remembers that amount
-- while the fill stands.
--
-- Additive and data-preserving. Every existing row gets NULL, which means what every row means today:
-- not a fill, so unlinking its deposit deletes the receipt and the paycheck counts its plan again.
-- A release that has not heard of the column never reads or writes it.
--
-- Migrations are APPEND-ONLY (ADR-0007). Fix a mistake here with a new migration, never an edit.

ALTER TABLE income_receipts
    ADD COLUMN received_before_fill numeric(19,4);

-- Only a fill has one: a linked deposit it did not record, and an amount that is not negative.
ALTER TABLE income_receipts
    ADD CONSTRAINT ck_income_receipts_fill_is_a_link
        CHECK (received_before_fill IS NULL
               OR (received_before_fill >= 0
                   AND transaction_id IS NOT NULL
                   AND NOT recorded_transaction));

-- fk_income_receipts_transaction is ON DELETE SET NULL. When a filled paycheck's deposit is deleted
-- from the ledger, the paycheck goes back to the amount it was received at, as an unlink does, and
-- the check above holds. The rest of V54's function is unchanged.
CREATE OR REPLACE FUNCTION income_receipts_release_deposit() RETURNS trigger
    LANGUAGE plpgsql AS $$
BEGIN
    IF NEW.transaction_id IS NULL THEN
        NEW.recorded_transaction := false;
        IF NEW.received_before_fill IS NOT NULL THEN
            NEW.received_amount := NEW.received_before_fill;
            NEW.received_before_fill := NULL;
        END IF;
    END IF;
    RETURN NEW;
END;
$$;

COMMENT ON COLUMN income_receipts.received_before_fill IS
    'Set while a deposit fills a paycheck that was received with none: the amount it was received '
    'at. Unlinking or deleting that deposit puts the paycheck back at it. NULL for every other row.';
