-- V92 — a card payment counts toward a planned extra (#172, docs/features/debt-plan.md,
-- "A card payment toward a planned extra").
--
--   card_payment_extras  what the household said about one card payment and the month's planned
--                        extra: counted (with how much of it), or "No" (never asked again).
--
-- For a card the debt plan reads from its account (debts.balance_from_account), the card payment is
-- a transfer and no debt payment is written for it (ADR-0058), so a debt payment's planned_extra_id
-- (V50) cannot say it. This row does: it names the money arriving on the card (the card's leg of
-- the transfer), the card's debt, the planned extra and the part. For a manually tracked debt linked
-- to the card, the count stays on the debt payment the card payment logged (V50's columns); a row
-- here for such a payment is only ever a "No".
--
-- Additive. No existing table or column changes, nothing is backfilled, and no planned extra's
-- progress moves on upgrade: until somebody counts a card payment, the table is empty. A release
-- that has not heard of it never reads it.
--
-- Every reference is a composite foreign key on (id, household_id) (ADR-0017). Undoing the card
-- payment deletes its leg, which deletes this row (cascade), so the planned extra's progress falls
-- back by itself. Splitting the transfer back into two rows keeps the leg, so a trigger removes the
-- row then. Deleting the planned extra or the debt removes the row too.
--
-- Migrations are APPEND-ONLY (ADR-0007). Fix a mistake here with a new migration, never an edit.

CREATE TABLE card_payment_extras (
    id               uuid           PRIMARY KEY,
    household_id     uuid           NOT NULL,
    -- The card's leg: the money arriving on the card.
    transaction_id   uuid           NOT NULL,
    -- The card's debt: its ledger debt, or the manually tracked debt the payment was logged on.
    debt_id          uuid           NOT NULL,
    -- Null with part: the household said No.
    planned_extra_id uuid,
    part             numeric(19,4),
    answered_by      uuid,
    created_at       timestamptz    NOT NULL DEFAULT now(),
    updated_at       timestamptz    NOT NULL DEFAULT now(),

    CONSTRAINT fk_card_payment_extras_household
        FOREIGN KEY (household_id) REFERENCES households (id) ON DELETE CASCADE,
    CONSTRAINT fk_card_payment_extras_transaction
        FOREIGN KEY (transaction_id, household_id) REFERENCES transactions (id, household_id)
        ON DELETE CASCADE,
    CONSTRAINT fk_card_payment_extras_debt
        FOREIGN KEY (debt_id, household_id) REFERENCES debts (id, household_id)
        ON DELETE CASCADE,
    CONSTRAINT fk_card_payment_extras_planned_extra
        FOREIGN KEY (planned_extra_id, household_id)
        REFERENCES debt_planned_extras (id, household_id)
        ON DELETE CASCADE,
    CONSTRAINT fk_card_payment_extras_answered_by
        FOREIGN KEY (answered_by) REFERENCES users (id) ON DELETE SET NULL (answered_by),

    -- One answer per card payment.
    CONSTRAINT uq_card_payment_extras_transaction UNIQUE (transaction_id),
    CONSTRAINT ck_card_payment_extras_link_whole
        CHECK ((planned_extra_id IS NULL) = (part IS NULL)),
    CONSTRAINT ck_card_payment_extras_part_positive CHECK (part IS NULL OR part > 0)
);

-- Every read names the household; the progress reads group by the planned extra.
CREATE INDEX ix_card_payment_extras_household_planned_extra
    ON card_payment_extras (household_id, planned_extra_id);

-- Serve the foreign keys.
CREATE INDEX ix_card_payment_extras_planned_extra ON card_payment_extras (planned_extra_id);
CREATE INDEX ix_card_payment_extras_debt ON card_payment_extras (debt_id);
CREATE INDEX ix_card_payment_extras_answered_by ON card_payment_extras (answered_by);

COMMENT ON TABLE card_payment_extras IS
    'Whether a card payment counts toward the month''s planned extra (#172): counted with a part, '
    'or answered No. The card leg''s delete removes it; so does splitting the transfer.';

-- A transfer split back into two ordinary rows is no longer a card payment: what it counted goes.
-- The service has usually removed it first; this is the backstop, and finds nothing then.
CREATE FUNCTION card_payment_extras_follow_split() RETURNS trigger
    LANGUAGE plpgsql AS $$
BEGIN
    DELETE FROM card_payment_extras
     WHERE household_id = OLD.household_id
       AND transaction_id = OLD.id;
    RETURN NULL;
END;
$$;

CREATE TRIGGER trg_transactions_card_payment_extras_split
    AFTER UPDATE OF transfer_group_id ON transactions
    FOR EACH ROW
    WHEN (OLD.transfer_group_id IS NOT NULL AND NEW.transfer_group_id IS NULL)
    EXECUTE FUNCTION card_payment_extras_follow_split();

-- A card leg whose amount falls below what it counts, or whose date leaves the planned extra's
-- month, no longer fits the count. Every service path refuses those edits first
-- (card-payment-has-effects); a path that skips the service stops counting instead of leaving a
-- part the payment cannot carry.
CREATE FUNCTION card_payment_extras_follow_leg() RETURNS trigger
    LANGUAGE plpgsql AS $$
BEGIN
    UPDATE card_payment_extras e
       SET planned_extra_id = NULL,
           part = NULL,
           updated_at = now()
      FROM debt_planned_extras p
     WHERE e.household_id = NEW.household_id
       AND e.transaction_id = NEW.id
       AND p.id = e.planned_extra_id
       AND p.household_id = e.household_id
       AND (NEW.amount < e.part
            OR date_trunc('month', NEW.date)::date <> p.month);
    RETURN NULL;
END;
$$;

CREATE TRIGGER trg_transactions_card_payment_extras_leg
    AFTER UPDATE OF amount, date ON transactions
    FOR EACH ROW
    WHEN (NEW.transfer_group_id IS NOT NULL
          AND (OLD.amount IS DISTINCT FROM NEW.amount OR OLD.date IS DISTINCT FROM NEW.date))
    EXECUTE FUNCTION card_payment_extras_follow_leg();
