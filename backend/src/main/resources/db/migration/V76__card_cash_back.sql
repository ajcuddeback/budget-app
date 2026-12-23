-- V76 — Cash back on a credit card (#148, docs/features/money-flow.md, "Cash back").
--
-- One NEW table and one NULLABLE column. Nothing existing is read, rewritten or backfilled: an
-- install upgrading has no cash back recorded and no reward rate on any card, every balance and
-- every report figure is what it was, and a release that has not heard of any of this keeps working
-- against the schema (it never reads the new table, and no constraint it can trip is added to the
-- rows it writes, except on rows a cash back holds, which it cannot create).
--
--   card_cash_backs        one row per cash back recorded: the card that earned it and the ledger
--                          row that is the money (a credit on the card, or a deposit elsewhere).
--                          recorded_transaction says whether the cash back wrote that row (undo
--                          deletes it) or used a row the bank brought in (undo leaves it, rule 30).
--   accounts.cash_back_rate an optional reward rate on a card, in percent (1.5 is 1.5%), for an
--                          estimate that moves no money.
--
-- Every table keeps a direct household_id and composite foreign keys on (id, household_id)
-- (ADR-0017). The amount and the date are the ledger row's own, never copied, so an edit of the
-- row is an edit of the cash back.
--
-- Migrations are APPEND-ONLY (ADR-0007). Fix a mistake here with a new migration, never an edit.

-- ---------------------------------------------------------------------------------------------
-- A card's reward rate. Only on a card, as its other terms (V25); the application clears it when
-- the type changes away.
-- ---------------------------------------------------------------------------------------------

ALTER TABLE accounts
    ADD COLUMN cash_back_rate numeric(6,3),
    ADD CONSTRAINT ck_accounts_cash_back_rate_range
        CHECK (cash_back_rate IS NULL OR (cash_back_rate > 0 AND cash_back_rate <= 100)),
    ADD CONSTRAINT ck_accounts_cash_back_rate_on_cards
        CHECK (type = 'CREDIT_CARD' OR cash_back_rate IS NULL);

COMMENT ON COLUMN accounts.cash_back_rate IS
    'A card''s cash back rate in percent (1.500 is 1.5%), for an estimate of this month''s cash '
    'back. Null: none given. Moves no money.';

-- ---------------------------------------------------------------------------------------------
-- Cash back recorded.
-- ---------------------------------------------------------------------------------------------

CREATE TABLE card_cash_backs (
    id                    uuid         PRIMARY KEY,
    household_id          uuid         NOT NULL,
    -- The card that earned it. Its cash back goes with it if the card is ever deleted; the ledger
    -- row of a deposit elsewhere stays, as an ordinary row.
    card_account_id       uuid         NOT NULL,
    -- The money: a positive, non-transfer row on the card (a statement credit) or on the account
    -- it was paid into. Deleting the row from the ledger deletes the cash back with it: there is
    -- no cash back without the money.
    transaction_id        uuid         NOT NULL,
    -- True: this cash back wrote the row, and undoing it deletes the row (ADR-0045). False: it used
    -- a row the bank brought in (rule 30), and undoing it leaves the row.
    recorded_transaction  boolean      NOT NULL,
    -- True when using the bank's row filed it under Cash back (it had no category): undoing it
    -- clears that again while the row is still filed there.
    filed_bank_row        boolean      NOT NULL DEFAULT false,
    created_at            timestamptz  NOT NULL DEFAULT now(),
    updated_at            timestamptz  NOT NULL DEFAULT now(),

    CONSTRAINT fk_card_cash_backs_household
        FOREIGN KEY (household_id) REFERENCES households (id) ON DELETE CASCADE,

    CONSTRAINT fk_card_cash_backs_card
        FOREIGN KEY (card_account_id, household_id) REFERENCES accounts (id, household_id)
        ON DELETE CASCADE,

    CONSTRAINT fk_card_cash_backs_transaction
        FOREIGN KEY (transaction_id, household_id) REFERENCES transactions (id, household_id)
        ON DELETE CASCADE,

    -- One cash back per ledger row: the same money is never earned twice.
    CONSTRAINT uq_card_cash_backs_transaction UNIQUE (transaction_id),

    CONSTRAINT ck_card_cash_backs_filed_only_bank_rows
        CHECK (NOT (filed_bank_row AND recorded_transaction))
);

-- Serves fk_card_cash_backs_card and the card page's list. fk_card_cash_backs_transaction is
-- served by uq_card_cash_backs_transaction, and the household's by the leading column of neither,
-- so it has its own.
CREATE INDEX ix_card_cash_backs_card_account_id
    ON card_cash_backs (card_account_id, household_id);

CREATE INDEX ix_card_cash_backs_household_id
    ON card_cash_backs (household_id);

COMMENT ON TABLE card_cash_backs IS
    'Cash back a card earned: the ledger row that is the money, a credit on the card or a deposit '
    'into another account. Amount and date are the row''s own. Money in, never income from work and '
    'never spending reversed (docs/features/money-flow.md, "Cash back").';

-- ---------------------------------------------------------------------------------------------
-- Backstop. The service refuses each of these first, with a message; this is what holds if a path
-- forgets. A cash back's row is money arriving: it is positive, never half of a transfer, never a
-- balance correction, on the card or in the card's household, and it never changes account.
-- ---------------------------------------------------------------------------------------------

CREATE FUNCTION card_cash_backs_enforce() RETURNS trigger
    LANGUAGE plpgsql AS $$
DECLARE
    row_found   boolean;
    money       transactions%ROWTYPE;
    card_type   text;
BEGIN
    SELECT * INTO money FROM transactions WHERE id = NEW.transaction_id FOR UPDATE;
    row_found := FOUND;
    SELECT type INTO card_type FROM accounts
     WHERE id = NEW.card_account_id AND household_id = NEW.household_id;
    IF NOT row_found OR card_type IS DISTINCT FROM 'CREDIT_CARD'
       OR money.household_id <> NEW.household_id
       OR money.amount <= 0 OR money.transfer_group_id IS NOT NULL
       OR money.balance_correction THEN
        RAISE EXCEPTION 'cash back % is not money arriving from a card', NEW.id
            USING ERRCODE = '23514', CONSTRAINT = 'ck_card_cash_backs_money_in';
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER trg_card_cash_backs_enforce
    BEFORE INSERT OR UPDATE OF transaction_id, card_account_id ON card_cash_backs
    FOR EACH ROW EXECUTE FUNCTION card_cash_backs_enforce();

CREATE FUNCTION transactions_keep_cash_back() RETURNS trigger
    LANGUAGE plpgsql AS $$
BEGIN
    IF (NEW.amount <= 0 OR NEW.transfer_group_id IS NOT NULL OR NEW.balance_correction
        OR NEW.account_id <> OLD.account_id)
       AND EXISTS (SELECT 1 FROM card_cash_backs c
                    WHERE c.household_id = OLD.household_id AND c.transaction_id = OLD.id) THEN
        RAISE EXCEPTION 'transaction % is cash back: it stays money arriving in its account', OLD.id
            USING ERRCODE = '23514', CONSTRAINT = 'ck_card_cash_backs_money_in';
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER trg_transactions_keep_cash_back
    BEFORE UPDATE OF amount, transfer_group_id, balance_correction, account_id ON transactions
    FOR EACH ROW EXECUTE FUNCTION transactions_keep_cash_back();
