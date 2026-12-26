-- V89 — Money moved between an account and an investment, both ways (#161, ADR-0079,
-- docs/features/assets.md "Money in and out").
--
-- A ledger row that took money out of an account and into an investment (a contribution), or
-- brought money out of an investment into an account (a withdrawal), is filed by one new row in
-- investment_moves. Filed, it is neither spending nor income: every total that sums the ledger
-- leaves it out, as it leaves out a transfer leg, and it needs no category.
--
--   investment_moves          one row per filed ledger row: the investment, the row, which way the
--                             money went, whether the move wrote the row (undo deletes it, ADR-0045)
--                             or filed one already there (undo leaves it), and what it did to the
--                             investment's value (below).
--   asset_values.source       gains CONTRIBUTION and WITHDRAWAL: the value entry a move adds to an
--                             investment typed by hand, its previous value plus or minus the money.
--   payee_rules               gains investment_asset_id: a rule may file a matching row as a move.
--
-- What a move does to the value, by the investment (ADR-0079):
--   * valued by a bank link:          nothing. The bank's figure is the value; the move only files.
--   * typed by hand (MANUAL):         one value entry, value_entry_id, owned by the move.
--   * from its holdings (HOLDINGS):   one cash Added or Taken out entry, cash_entry_id.
-- Either reference is SET NULL if a person deletes that entry by hand: the move then only files,
-- so nothing is counted twice and nothing is left pointing at nothing.
--
-- Upgrade: ADDITIVE ONLY. One new table, three nullable columns, two widened checks and two unique
-- constraints that every existing row already satisfies (they are over primary keys). Nothing is
-- backfilled and no existing row changes meaning: no row is filed, every total is what it was, and
-- every rule does what it did. A release that has not heard of this keeps working: it never reads
-- the new table, every new column is nullable, and the rows it writes pass every new check.
--
-- Migrations are APPEND-ONLY (ADR-0007). Fix a mistake here with a new migration, never an edit.

-- ---------------------------------------------------------------------------------------------
-- Targets for the composite foreign keys below (ADR-0017): a move can only name its own
-- household's value entry and cash entry.
-- ---------------------------------------------------------------------------------------------

ALTER TABLE asset_values
    ADD CONSTRAINT uq_asset_values_id_household UNIQUE (id, household_id);

ALTER TABLE investment_entries
    ADD CONSTRAINT uq_investment_entries_id_household UNIQUE (id, household_id);

-- V78's list, plus the two a move writes.
ALTER TABLE asset_values
    DROP CONSTRAINT ck_asset_values_source,
    ADD CONSTRAINT ck_asset_values_source
        CHECK (source IN ('MANUAL', 'BANK', 'INDEX', 'ESTIMATE', 'CONTRIBUTION', 'WITHDRAWAL'));

COMMENT ON COLUMN asset_values.source IS
    'Where the entry came from: MANUAL, typed; BANK, a bank sync (#99); INDEX, the house price index '
    '(#150); ESTIMATE, a vehicle''s curve (#151); CONTRIBUTION or WITHDRAWAL, money moved into or out '
    'of an investment typed by hand (#161), owned by its investment_moves row. A valuation, never a '
    'ledger row.';

-- ---------------------------------------------------------------------------------------------
-- investment_moves
-- ---------------------------------------------------------------------------------------------

CREATE TABLE investment_moves (
    id                    uuid         PRIMARY KEY,
    household_id          uuid         NOT NULL,
    -- The investment. Deleting it deletes its moves; the ledger rows stay, unfiled again, because
    -- the money did move (as deleting an envelope deletes no transaction).
    asset_id              uuid         NOT NULL,
    -- The money: a row in one of the household's accounts. Deleting it deletes the move: there is
    -- no move without the money.
    transaction_id        uuid         NOT NULL,
    -- CONTRIBUTION: money left the account for the investment (the row is negative).
    -- WITHDRAWAL: money came from the investment into the account (the row is positive).
    kind                  text         NOT NULL,
    -- True: this move wrote the row (Add money / Take money out), and undoing it deletes the row
    -- (ADR-0045). False: it filed a row already there, typed or from the bank, and undo leaves it.
    recorded_transaction  boolean      NOT NULL,
    -- PERSON: a member filed it or recorded it. RULE: a rule filed it, on import, on sync or by
    -- Apply to past rows.
    filed_by              text         NOT NULL,
    -- The Apply to past rows run that filed it, so that run's undo takes back exactly these.
    rule_run_id           uuid,
    -- What it did to the value: at most one of the two, and neither for an investment the bank
    -- values (ADR-0079).
    value_entry_id        uuid,
    cash_entry_id         uuid,
    created_by            uuid,
    created_at            timestamptz  NOT NULL DEFAULT now(),
    updated_at            timestamptz  NOT NULL DEFAULT now(),
    version               bigint       NOT NULL DEFAULT 0,

    CONSTRAINT uq_investment_moves_id_household UNIQUE (id, household_id),
    -- One move per ledger row: the same money is never moved twice.
    CONSTRAINT uq_investment_moves_transaction UNIQUE (transaction_id),

    CONSTRAINT fk_investment_moves_household
        FOREIGN KEY (household_id) REFERENCES households (id) ON DELETE CASCADE,
    CONSTRAINT fk_investment_moves_asset
        FOREIGN KEY (asset_id, household_id) REFERENCES assets (id, household_id)
        ON DELETE CASCADE,
    CONSTRAINT fk_investment_moves_transaction
        FOREIGN KEY (transaction_id, household_id) REFERENCES transactions (id, household_id)
        ON DELETE CASCADE,
    -- Column-list SET NULL: a bare SET NULL would null household_id too (database-style.md).
    CONSTRAINT fk_investment_moves_rule_run
        FOREIGN KEY (rule_run_id, household_id) REFERENCES rule_runs (id, household_id)
        ON DELETE SET NULL (rule_run_id),
    CONSTRAINT fk_investment_moves_value_entry
        FOREIGN KEY (value_entry_id, household_id) REFERENCES asset_values (id, household_id)
        ON DELETE SET NULL (value_entry_id),
    CONSTRAINT fk_investment_moves_cash_entry
        FOREIGN KEY (cash_entry_id, household_id) REFERENCES investment_entries (id, household_id)
        ON DELETE SET NULL (cash_entry_id),
    CONSTRAINT fk_investment_moves_created_by
        FOREIGN KEY (created_by) REFERENCES users (id) ON DELETE SET NULL (created_by),

    CONSTRAINT ck_investment_moves_kind
        CHECK (kind IN ('CONTRIBUTION', 'WITHDRAWAL')),
    CONSTRAINT ck_investment_moves_filed_by
        CHECK (filed_by IN ('PERSON', 'RULE')),
    -- Only a person's Add money / Take money out writes a row; a rule only files.
    CONSTRAINT ck_investment_moves_recorded_by_a_person
        CHECK (NOT recorded_transaction OR filed_by = 'PERSON'),
    CONSTRAINT ck_investment_moves_run_is_a_rule
        CHECK (rule_run_id IS NULL OR filed_by = 'RULE'),
    CONSTRAINT ck_investment_moves_one_effect
        CHECK (value_entry_id IS NULL OR cash_entry_id IS NULL)
);

CREATE INDEX ix_investment_moves_household_asset ON investment_moves (household_id, asset_id);
CREATE INDEX ix_investment_moves_asset ON investment_moves (asset_id, household_id);
CREATE INDEX ix_investment_moves_rule_run ON investment_moves (rule_run_id);
CREATE UNIQUE INDEX ux_investment_moves_value_entry
    ON investment_moves (value_entry_id) WHERE value_entry_id IS NOT NULL;
CREATE UNIQUE INDEX ux_investment_moves_cash_entry
    ON investment_moves (cash_entry_id) WHERE cash_entry_id IS NOT NULL;
CREATE INDEX ix_investment_moves_created_by ON investment_moves (created_by);

COMMENT ON TABLE investment_moves IS
    'Money moved between an account and an investment (#161): the ledger row that is the money, '
    'filed as a contribution or a withdrawal. A filed row is neither spending nor income and needs '
    'no category. Amount and date are the row''s own, never copied.';

-- ---------------------------------------------------------------------------------------------
-- Backstop. The service refuses each of these first, with a message; this is what holds if a path
-- forgets. A move's row is in the household, the way its kind says, never half of a transfer or a
-- balance correction, in the investment's currency; and the row keeps all of that while filed.
-- ---------------------------------------------------------------------------------------------

CREATE FUNCTION investment_moves_enforce() RETURNS trigger
    LANGUAGE plpgsql AS $$
DECLARE
    row_found      boolean;
    money          transactions%ROWTYPE;
    asset_kind     text;
    asset_currency text;
    row_currency   text;
BEGIN
    SELECT * INTO money FROM transactions WHERE id = NEW.transaction_id FOR UPDATE;
    row_found := FOUND;
    SELECT kind, currency INTO asset_kind, asset_currency FROM assets
     WHERE id = NEW.asset_id AND household_id = NEW.household_id;
    SELECT currency INTO row_currency FROM accounts
     WHERE id = money.account_id AND household_id = NEW.household_id;
    IF NOT row_found
       OR asset_kind IS DISTINCT FROM 'INVESTMENT'
       OR money.household_id <> NEW.household_id
       OR money.transfer_group_id IS NOT NULL
       OR money.balance_correction
       OR row_currency IS DISTINCT FROM asset_currency
       OR (NEW.kind = 'CONTRIBUTION' AND money.amount >= 0)
       OR (NEW.kind = 'WITHDRAWAL' AND money.amount <= 0) THEN
        RAISE EXCEPTION 'investment move % does not fit its row', NEW.id
            USING ERRCODE = '23514', CONSTRAINT = 'ck_investment_moves_fit';
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER trg_investment_moves_enforce
    BEFORE INSERT OR UPDATE OF transaction_id, asset_id, kind ON investment_moves
    FOR EACH ROW EXECUTE FUNCTION investment_moves_enforce();

CREATE FUNCTION transactions_keep_investment_move() RETURNS trigger
    LANGUAGE plpgsql AS $$
DECLARE
    move_kind text;
BEGIN
    SELECT kind INTO move_kind FROM investment_moves
     WHERE household_id = OLD.household_id AND transaction_id = OLD.id;
    IF FOUND AND (NEW.transfer_group_id IS NOT NULL OR NEW.balance_correction
                  OR NEW.account_id <> OLD.account_id
                  OR (move_kind = 'CONTRIBUTION' AND NEW.amount >= 0)
                  OR (move_kind = 'WITHDRAWAL' AND NEW.amount <= 0)) THEN
        RAISE EXCEPTION 'transaction % moved money to or from an investment: it stays that way', OLD.id
            USING ERRCODE = '23514', CONSTRAINT = 'ck_investment_moves_fit';
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER trg_transactions_keep_investment_move
    BEFORE UPDATE OF amount, transfer_group_id, balance_correction, account_id ON transactions
    FOR EACH ROW EXECUTE FUNCTION transactions_keep_investment_move();

-- ---------------------------------------------------------------------------------------------
-- Rules: "file as money moved to or from <investment>" (#161, transaction-rules.md).
-- ---------------------------------------------------------------------------------------------

ALTER TABLE payee_rules
    ADD COLUMN investment_asset_id uuid,
    -- A rule for a deleted investment goes with it rather than doing something else.
    ADD CONSTRAINT fk_payee_rules_investment
        FOREIGN KEY (investment_asset_id, household_id) REFERENCES assets (id, household_id)
        ON DELETE CASCADE,
    -- V81's "something to do", plus filing as a move.
    DROP CONSTRAINT ck_payee_rules_has_action,
    ADD CONSTRAINT ck_payee_rules_has_action
        CHECK (category_id IS NOT NULL OR rename_to IS NOT NULL OR investment_asset_id IS NOT NULL),
    -- A row moved to an investment is not spending, so it takes no category with it.
    ADD CONSTRAINT ck_payee_rules_investment_or_category
        CHECK (investment_asset_id IS NULL OR category_id IS NULL);

CREATE INDEX ix_payee_rules_investment ON payee_rules (investment_asset_id);

COMMENT ON COLUMN payee_rules.investment_asset_id IS
    'The investment a matching new row is filed to as money moved (#161): a contribution when money '
    'left the account, a withdrawal when it arrived. Never with a category.';
