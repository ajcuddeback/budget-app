-- V85 — Splitting one transaction across categories, and tags (#96, docs/features/transactions.md,
-- "Splits and tags").
--
-- Four NEW tables and one NEW view. Nothing existing is read, rewritten or backfilled: an install
-- upgrading has no split and no tag, every balance and every report figure is what it was, and a
-- release that has not heard of any of this keeps working against the schema. It never reads the
-- new tables, and the only check it can trip is on a row that has lines, which it cannot create.
--
--   transaction_splits         the lines of a split transaction: a category (or none) and an
--                              amount each. The balance is the transaction's amount, never these.
--   tags, transaction_tags     a household's free-form labels, and which transactions carry them.
--   transaction_category_lines the view every category read uses: an unsplit row is one line, a
--                              split row is its lines.
--
-- Every table keeps a direct household_id and composite foreign keys on (id, household_id)
-- (ADR-0017), so a line or a tag cannot reference another household's row.
--
-- Migrations are APPEND-ONLY (ADR-0007). Fix a mistake here with a new migration, never an edit.

-- ---------------------------------------------------------------------------------------------
-- Split lines.
-- ---------------------------------------------------------------------------------------------

CREATE TABLE transaction_splits (
    id              uuid           PRIMARY KEY,
    household_id    uuid           NOT NULL,
    transaction_id  uuid           NOT NULL,
    -- The order the person entered them in, from 0.
    position        smallint       NOT NULL,
    -- Optional, as a transaction's is: null is "Needs a category". Deleting the category leaves
    -- the line here with none, the rule fk_transactions_category keeps for whole rows.
    category_id     uuid,
    amount          numeric(19,4)  NOT NULL,
    created_at      timestamptz    NOT NULL DEFAULT now(),
    updated_at      timestamptz    NOT NULL DEFAULT now(),

    CONSTRAINT fk_transaction_splits_household
        FOREIGN KEY (household_id) REFERENCES households (id) ON DELETE CASCADE,

    CONSTRAINT fk_transaction_splits_transaction
        FOREIGN KEY (transaction_id, household_id) REFERENCES transactions (id, household_id)
        ON DELETE CASCADE,

    CONSTRAINT fk_transaction_splits_category
        FOREIGN KEY (category_id, household_id) REFERENCES categories (id, household_id)
        ON DELETE SET NULL (category_id),

    CONSTRAINT uq_transaction_splits_position UNIQUE (transaction_id, position),

    CONSTRAINT ck_transaction_splits_position CHECK (position BETWEEN 0 AND 19),
    CONSTRAINT ck_transaction_splits_amount_nonzero CHECK (amount <> 0),
    CONSTRAINT ck_transaction_splits_amount_scale CHECK (scale(amount) <= 4)
);

-- fk_transaction_splits_transaction is served by uq_transaction_splits_position's leading column.
CREATE INDEX ix_transaction_splits_category_id
    ON transaction_splits (category_id, household_id) WHERE category_id IS NOT NULL;

CREATE INDEX ix_transaction_splits_household_id
    ON transaction_splits (household_id);

COMMENT ON TABLE transaction_splits IS
    'The lines of a split transaction (#96): 2 to 20, each with the transaction''s sign, adding up '
    'exactly to its amount. Categories only: the account moves once, by the transaction.';

-- ---------------------------------------------------------------------------------------------
-- Backstop. The service refuses each of these first, with a code; this is what holds if a path
-- forgets. Deferred to commit, because replacing the lines deletes and inserts in steps that do
-- not add up on the way.
--
-- A split transaction has 2 to 20 lines, adding up to its amount, each with its sign; it has no
-- category of its own; and it is no transfer leg, no balance correction, not in an envelope and
-- not a card's cash back, each of which owns or labels the whole amount.
-- ---------------------------------------------------------------------------------------------

CREATE FUNCTION transaction_split_check(txn uuid) RETURNS void
    LANGUAGE plpgsql AS $$
DECLARE
    money       transactions%ROWTYPE;
    line_count  integer;
    line_sum    numeric;
    wrong_sign  integer;
BEGIN
    SELECT count(*), coalesce(sum(s.amount), 0)
      INTO line_count, line_sum
      FROM transaction_splits s WHERE s.transaction_id = txn;
    IF line_count = 0 THEN
        RETURN;
    END IF;
    SELECT * INTO money FROM transactions WHERE id = txn;
    IF NOT FOUND THEN
        -- Deleted with its lines (the cascade): nothing is left to disagree.
        RETURN;
    END IF;
    SELECT count(*) INTO wrong_sign FROM transaction_splits s
     WHERE s.transaction_id = txn AND sign(s.amount) <> sign(money.amount);
    IF line_count < 2 OR line_count > 20 OR line_sum <> money.amount OR wrong_sign > 0
       OR money.category_id IS NOT NULL OR money.transfer_group_id IS NOT NULL
       OR money.balance_correction
       OR EXISTS (SELECT 1 FROM envelope_entries e WHERE e.transaction_id = txn)
       OR EXISTS (SELECT 1 FROM card_cash_backs k WHERE k.transaction_id = txn) THEN
        RAISE EXCEPTION 'transaction % is not a valid split', txn
            USING ERRCODE = '23514', CONSTRAINT = 'ck_transaction_splits_add_up';
    END IF;
END;
$$;

CREATE FUNCTION transaction_splits_check_lines() RETURNS trigger
    LANGUAGE plpgsql AS $$
BEGIN
    IF TG_OP IN ('UPDATE', 'DELETE') THEN
        PERFORM transaction_split_check(OLD.transaction_id);
    END IF;
    IF TG_OP IN ('INSERT', 'UPDATE') THEN
        PERFORM transaction_split_check(NEW.transaction_id);
    END IF;
    RETURN NULL;
END;
$$;

CREATE CONSTRAINT TRIGGER tg_transaction_splits_add_up
    AFTER INSERT OR UPDATE OR DELETE ON transaction_splits
    DEFERRABLE INITIALLY DEFERRED
    FOR EACH ROW EXECUTE FUNCTION transaction_splits_check_lines();

CREATE FUNCTION transaction_splits_check_owner() RETURNS trigger
    LANGUAGE plpgsql AS $$
BEGIN
    PERFORM transaction_split_check(NEW.transaction_id);
    RETURN NULL;
END;
$$;

CREATE FUNCTION transaction_splits_check_transaction() RETURNS trigger
    LANGUAGE plpgsql AS $$
BEGIN
    PERFORM transaction_split_check(NEW.id);
    RETURN NULL;
END;
$$;

CREATE CONSTRAINT TRIGGER tg_transactions_split_add_up
    AFTER UPDATE OF amount, category_id, transfer_group_id ON transactions
    DEFERRABLE INITIALLY DEFERRED
    FOR EACH ROW
    -- Hibernate writes every column on every update, so the column list alone would queue a
    -- check for an edit of the note; only a real change of one of the three can break a split.
    WHEN (OLD.amount IS DISTINCT FROM NEW.amount
          OR OLD.category_id IS DISTINCT FROM NEW.category_id
          OR OLD.transfer_group_id IS DISTINCT FROM NEW.transfer_group_id)
    EXECUTE FUNCTION transaction_splits_check_transaction();

CREATE CONSTRAINT TRIGGER tg_envelope_entries_not_split
    AFTER INSERT OR UPDATE OF transaction_id ON envelope_entries
    DEFERRABLE INITIALLY DEFERRED
    FOR EACH ROW WHEN (NEW.transaction_id IS NOT NULL)
    EXECUTE FUNCTION transaction_splits_check_owner();

CREATE CONSTRAINT TRIGGER tg_card_cash_backs_not_split
    AFTER INSERT OR UPDATE OF transaction_id ON card_cash_backs
    DEFERRABLE INITIALLY DEFERRED
    FOR EACH ROW EXECUTE FUNCTION transaction_splits_check_owner();

-- ---------------------------------------------------------------------------------------------
-- What every category read uses. An unsplit row is one line under its own category; a split row
-- is its lines. Transfers and balance corrections are lines too: each query filters them on the
-- transaction, as it did before, so the view decides only how a row divides.
-- ---------------------------------------------------------------------------------------------

CREATE VIEW transaction_category_lines AS
    SELECT t.id            AS id,
           t.household_id  AS household_id,
           t.id            AS transaction_id,
           t.category_id   AS category_id,
           t.amount        AS amount
      FROM transactions t
     WHERE NOT EXISTS (SELECT 1 FROM transaction_splits s WHERE s.transaction_id = t.id)
    UNION ALL
    SELECT s.id, s.household_id, s.transaction_id, s.category_id, s.amount
      FROM transaction_splits s;

COMMENT ON VIEW transaction_category_lines IS
    'Each transaction as the category lines it divides into: itself when unsplit, its '
    'transaction_splits when split (#96). Read-only; reports and the ledger''s category filters '
    'read it.';

-- ---------------------------------------------------------------------------------------------
-- Tags.
-- ---------------------------------------------------------------------------------------------

CREATE TABLE tags (
    id            uuid         PRIMARY KEY,
    household_id  uuid         NOT NULL,
    name          text         NOT NULL,
    created_at    timestamptz  NOT NULL DEFAULT now(),
    updated_at    timestamptz  NOT NULL DEFAULT now(),
    version       bigint       NOT NULL DEFAULT 0,

    CONSTRAINT fk_tags_household
        FOREIGN KEY (household_id) REFERENCES households (id) ON DELETE CASCADE,

    CONSTRAINT uq_tags_id_household UNIQUE (id, household_id),

    -- Trimmed by the application; this refuses padding that slipped past it.
    CONSTRAINT ck_tags_name
        CHECK (char_length(name) BETWEEN 1 AND 40 AND name = btrim(name))
);

-- One tag per name per household, whatever its case: "Vacation" and "vacation" are one tag.
CREATE UNIQUE INDEX uq_tags_household_name ON tags (household_id, lower(name));

COMMENT ON TABLE tags IS
    'A household''s free-form labels for transactions (#96), created on the way past. Set only by '
    'a person, never by an import rule.';

CREATE TABLE transaction_tags (
    transaction_id  uuid         NOT NULL,
    tag_id          uuid         NOT NULL,
    household_id    uuid         NOT NULL,
    created_at      timestamptz  NOT NULL DEFAULT now(),

    CONSTRAINT pk_transaction_tags PRIMARY KEY (transaction_id, tag_id),

    CONSTRAINT fk_transaction_tags_household
        FOREIGN KEY (household_id) REFERENCES households (id) ON DELETE CASCADE,

    CONSTRAINT fk_transaction_tags_transaction
        FOREIGN KEY (transaction_id, household_id) REFERENCES transactions (id, household_id)
        ON DELETE CASCADE,

    CONSTRAINT fk_transaction_tags_tag
        FOREIGN KEY (tag_id, household_id) REFERENCES tags (id, household_id)
        ON DELETE CASCADE
);

-- Serves fk_transaction_tags_tag, the ledger's tag filter and each tag's count.
CREATE INDEX ix_transaction_tags_tag_id ON transaction_tags (tag_id, household_id);

CREATE INDEX ix_transaction_tags_household_id ON transaction_tags (household_id);
