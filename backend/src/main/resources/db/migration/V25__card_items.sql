-- V25 — card items, card payments, card terms, and a debt whose balance is its card's ledger.
--
-- docs/features/money-flow.md, "Card items" and "Cards and the debt plan". A spending transaction
-- on a CREDIT_CARD account is a card item, unpaid until payments into the card cover it. "Pay
-- from" records one transfer into the card and says which items its card leg paid, and how much
-- of each, in card_item_payments. Whether an item is paid is derived from those rows, never stored.
--
-- Additive and data-preserving:
--
--   * every existing account gets card_items_since = the moment this runs, so spending recorded
--     before the upgrade is not a card item at all — neither unpaid nor paid. An existing card
--     shows no unpaid items on day one rather than a year of them, and its balance is unchanged;
--   * every card term starts empty, no existing transaction is a charge, and every existing debt
--     keeps the balance it had (balance_from_account false);
--   * nothing is linked by guessing: no allocation is written here.
--
-- Migrations are APPEND-ONLY (ADR-0007). Fix a mistake here with a new migration, never an edit.

-- ---------------------------------------------------------------------------------------------
-- A card's terms. Optional, and only on a card: a credit limit on a savings account is not a
-- thing this product models, and the application clears them when a card's type changes away.
-- ---------------------------------------------------------------------------------------------

ALTER TABLE accounts
    ADD COLUMN credit_limit     numeric(19,4),
    ADD COLUMN statement_day    smallint,
    ADD COLUMN due_day          smallint,
    ADD COLUMN apr              numeric(6,3),
    ADD COLUMN card_items_since timestamptz,
    ADD CONSTRAINT ck_accounts_credit_limit_positive
        CHECK (credit_limit IS NULL OR credit_limit > 0),
    ADD CONSTRAINT ck_accounts_statement_day
        CHECK (statement_day IS NULL OR statement_day BETWEEN 1 AND 31),
    ADD CONSTRAINT ck_accounts_due_day
        CHECK (due_day IS NULL OR due_day BETWEEN 1 AND 31),
    -- The debt plan's own bound (V17's ck_debts_apr_range): zero is a real promotional rate.
    ADD CONSTRAINT ck_accounts_apr_range
        CHECK (apr IS NULL OR (apr >= 0 AND apr < 1000)),
    ADD CONSTRAINT ck_accounts_card_terms_on_cards
        CHECK (type = 'CREDIT_CARD'
               OR (credit_limit IS NULL AND statement_day IS NULL AND due_day IS NULL
                   AND apr IS NULL));

-- now() is the transaction's start, so every existing account takes this migration's instant.
UPDATE accounts SET card_items_since = now();

COMMENT ON COLUMN accounts.card_items_since IS
    'Spending on this card recorded (created_at) before this instant is not a card item: neither '
    'unpaid nor paid. Set by V25 on every account that existed then; null, for an account created '
    'later, means every spending transaction on it is a card item.';

COMMENT ON COLUMN accounts.statement_day IS
    'Day of the month the card''s statement closes, 1-31; a day past a month''s end is its last day.';

COMMENT ON COLUMN accounts.due_day IS
    'Day of the month the card''s payment is due, 1-31; a day past a month''s end is its last day.';

-- ---------------------------------------------------------------------------------------------
-- Interest and the annual fee, logged on a card, say which they are. Money leaving, never a
-- transfer leg.
-- ---------------------------------------------------------------------------------------------

ALTER TABLE transactions
    ADD COLUMN card_charge text,
    ADD CONSTRAINT ck_transactions_card_charge
        CHECK (card_charge IS NULL
               OR (card_charge IN ('INTEREST', 'ANNUAL_FEE')
                   AND amount < 0
                   AND transfer_group_id IS NULL));

-- ---------------------------------------------------------------------------------------------
-- Which card items a payment paid, and how much of each.
-- ---------------------------------------------------------------------------------------------

CREATE TABLE card_item_payments (
    id            uuid           PRIMARY KEY,
    household_id  uuid           NOT NULL,
    -- The card item: a spending transaction on the card.
    item_id       uuid           NOT NULL,
    -- The card's leg of the payment transfer: money arriving on the same card.
    payment_id    uuid           NOT NULL,
    -- Positive, in the card's currency. ADR-0006.
    amount        numeric(19,4)  NOT NULL,
    created_at    timestamptz    NOT NULL DEFAULT now(),
    updated_at    timestamptz    NOT NULL DEFAULT now(),

    CONSTRAINT fk_card_item_payments_household
        FOREIGN KEY (household_id) REFERENCES households (id) ON DELETE CASCADE,

    -- NO ACTION, not RESTRICT: a paid item cannot be deleted while it is paid, but deleting the
    -- household deletes both in one statement, and NO ACTION is judged at the statement's end,
    -- after the cascade has removed these rows. RESTRICT would refuse it.
    CONSTRAINT fk_card_item_payments_item
        FOREIGN KEY (item_id, household_id) REFERENCES transactions (id, household_id),

    -- Deleting the payment's transfer is how a payment is undone; its items return to unpaid.
    CONSTRAINT fk_card_item_payments_payment
        FOREIGN KEY (payment_id, household_id) REFERENCES transactions (id, household_id)
        ON DELETE CASCADE,

    CONSTRAINT ck_card_item_payments_amount_positive
        CHECK (amount > 0),

    CONSTRAINT uq_card_item_payments_item_payment
        UNIQUE (item_id, payment_id)
);

-- uq_card_item_payments_item_payment leads with item_id and serves that foreign key.
CREATE INDEX ix_card_item_payments_payment_id
    ON card_item_payments (payment_id);

CREATE INDEX ix_card_item_payments_household_id
    ON card_item_payments (household_id);

-- Both rows on one card, the item spending and the payment a transfer leg arriving, and neither
-- covered more than once over. The service checks all of this first and locks the card while it
-- pays; this is what stays true when something else writes a row.
--
-- The item and the payment are read FOR UPDATE, item first, and held to the end of the
-- transaction. Without it, an edit of the item committing while an allocation is in flight is
-- invisible to both sides: the edit's guard sees no allocation yet, this sees the old amount, and
-- both commit a 100.00 allocation on what is now a 50.00 item. With it, the edit waits for this
-- transaction and its guard then sees the allocation, or this waits for the edit and judges the
-- amount it left. Two allocations of one item queue the same way, so the sums below are complete.
CREATE FUNCTION card_item_payments_enforce() RETURNS trigger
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

CREATE TRIGGER trg_card_item_payments_enforce
    BEFORE INSERT OR UPDATE ON card_item_payments
    FOR EACH ROW EXECUTE FUNCTION card_item_payments_enforce();

-- A paid item keeps the amount, account and standing it was paid at; a payment keeps covering
-- what it paid. Undo the payment first (delete its transfer), then change either.
CREATE FUNCTION transactions_guard_card_payments() RETURNS trigger
    LANGUAGE plpgsql AS $$
BEGIN
    IF (NEW.amount <> OLD.amount
        OR NEW.account_id <> OLD.account_id
        OR NEW.transfer_group_id IS DISTINCT FROM OLD.transfer_group_id)
       AND EXISTS (SELECT 1 FROM card_item_payments WHERE item_id = OLD.id) THEN
        RAISE EXCEPTION 'transaction % is a paid card item', OLD.id
            USING ERRCODE = '23514', CONSTRAINT = 'ck_card_item_paid';
    END IF;

    IF (NEW.account_id <> OLD.account_id
        OR NEW.transfer_group_id IS DISTINCT FROM OLD.transfer_group_id
        OR NEW.amount < (SELECT COALESCE(SUM(amount), 0)
                           FROM card_item_payments WHERE payment_id = OLD.id))
       AND EXISTS (SELECT 1 FROM card_item_payments WHERE payment_id = OLD.id) THEN
        RAISE EXCEPTION 'transaction % is a card payment that paid card items', OLD.id
            USING ERRCODE = '23514', CONSTRAINT = 'ck_card_payment_allocated';
    END IF;

    RETURN NEW;
END;
$$;

CREATE TRIGGER trg_transactions_guard_card_payments
    BEFORE UPDATE OF amount, account_id, transfer_group_id ON transactions
    FOR EACH ROW EXECUTE FUNCTION transactions_guard_card_payments();

COMMENT ON TABLE card_item_payments IS
    'How much of a card item (a spending transaction on a CREDIT_CARD) a payment into the card '
    'paid. An item is unpaid while these sum to less than it. Deleting the payment''s transfer '
    'deletes these rows; a paid item cannot be deleted.';

-- ---------------------------------------------------------------------------------------------
-- A card added to the debt plan takes its balance from its ledger. Debts linked to an account
-- before this keep their own anchored balance.
-- ---------------------------------------------------------------------------------------------

ALTER TABLE debts
    ADD COLUMN balance_from_account boolean NOT NULL DEFAULT false,
    ADD CONSTRAINT ck_debts_balance_from_account_has_account
        CHECK (NOT balance_from_account OR account_id IS NOT NULL);

CREATE UNIQUE INDEX ux_debts_account_balance_from_account
    ON debts (account_id)
    WHERE balance_from_account;

COMMENT ON COLUMN debts.balance_from_account IS
    'True for a card added to the plan with Add to debt plan: what is owed is what the linked '
    'account''s ledger owes, and payments into the card are its payments. The anchor columns keep '
    'the figure from when it was added, for a release that reads them.';
