-- V94 — paychecks and loans recognised by how they show on the statement (#176, AG1 and AG3;
-- docs/features/bills-and-income.md, "A paycheck by its statement name"; docs/features/
-- debt-plan.md, "A loan with no bill, by its statement name").
--
--   * income_statement_names   — text a deposit's payee must contain / start with / be, per income
--                                source, with an optional account: bill_statement_names' shape.
--   * debt_statement_names     — the same per debt, for a loan with no bill (a servicer's pull).
--   * statement_match_outcomes — what was decided about one row by those names, once: linked
--                                (MARKED), asked about (ASKED), answered (SETTLED) or never again
--                                (REFUSED). Unique per row, so repeated or concurrent syncs decide a
--                                row once. A row is either a paycheck's or a debt's question.
--
-- Additive. No existing column is changed or dropped and no existing row changes meaning. Every new
-- table starts empty: no paycheck is linked and no loan is paid down at upgrade, and no row written
-- before the upgrade is decided. A release that has not heard of these tables never reads them.
--
-- Scoping is declarative: every reference is a composite foreign key on (id, household_id)
-- (ADR-0017). User references are ON DELETE SET NULL in the column-list form.
--
-- Migrations are APPEND-ONLY (ADR-0007). Fix a mistake here with a new migration, never an edit.

-- So an outcome can name a debt payment in its household (income_sources and debts have theirs).
ALTER TABLE debt_payments
    ADD CONSTRAINT uq_debt_payments_id_household UNIQUE (id, household_id);

-- ---------------------------------------------------------------------- income_statement_names

CREATE TABLE income_statement_names (
    id               uuid        PRIMARY KEY,
    household_id     uuid        NOT NULL,
    income_source_id uuid        NOT NULL,
    match_kind       text        NOT NULL,
    match_text       text        NOT NULL,
    -- Only rows in this account. A name for a deleted account goes rather than widening.
    account_id       uuid,
    created_by       uuid,
    created_at       timestamptz NOT NULL DEFAULT now(),
    updated_at       timestamptz NOT NULL DEFAULT now(),
    version          bigint      NOT NULL DEFAULT 0,
    CONSTRAINT fk_income_statement_names_household
        FOREIGN KEY (household_id) REFERENCES households (id) ON DELETE CASCADE,
    CONSTRAINT fk_income_statement_names_source
        FOREIGN KEY (income_source_id, household_id) REFERENCES income_sources (id, household_id)
        ON DELETE CASCADE,
    CONSTRAINT fk_income_statement_names_account
        FOREIGN KEY (account_id, household_id) REFERENCES accounts (id, household_id)
        ON DELETE CASCADE,
    CONSTRAINT fk_income_statement_names_created_by
        FOREIGN KEY (created_by) REFERENCES users (id) ON DELETE SET NULL (created_by),
    CONSTRAINT ck_income_statement_names_kind
        CHECK (match_kind IN ('CONTAINS', 'STARTS_WITH', 'EXACT')),
    CONSTRAINT ck_income_statement_names_text
        CHECK (match_text = btrim(match_text) AND char_length(match_text) BETWEEN 1 AND 80)
);

CREATE INDEX ix_income_statement_names_household ON income_statement_names (household_id);
CREATE INDEX ix_income_statement_names_source ON income_statement_names (income_source_id);
CREATE INDEX ix_income_statement_names_account ON income_statement_names (account_id);
CREATE INDEX ix_income_statement_names_created_by ON income_statement_names (created_by);

COMMENT ON TABLE income_statement_names IS
    'How a paycheck shows on the statement: text a deposit''s payee contains, starts with or is '
    '(ignoring case), optionally in one account. Decides which source; the amount and the pay '
    'date decide whether to link it or ask.';

-- ------------------------------------------------------------------------ debt_statement_names

CREATE TABLE debt_statement_names (
    id           uuid        PRIMARY KEY,
    household_id uuid        NOT NULL,
    debt_id      uuid        NOT NULL,
    match_kind   text        NOT NULL,
    match_text   text        NOT NULL,
    account_id   uuid,
    created_by   uuid,
    created_at   timestamptz NOT NULL DEFAULT now(),
    updated_at   timestamptz NOT NULL DEFAULT now(),
    version      bigint      NOT NULL DEFAULT 0,
    CONSTRAINT fk_debt_statement_names_household
        FOREIGN KEY (household_id) REFERENCES households (id) ON DELETE CASCADE,
    CONSTRAINT fk_debt_statement_names_debt
        FOREIGN KEY (debt_id, household_id) REFERENCES debts (id, household_id)
        ON DELETE CASCADE,
    CONSTRAINT fk_debt_statement_names_account
        FOREIGN KEY (account_id, household_id) REFERENCES accounts (id, household_id)
        ON DELETE CASCADE,
    CONSTRAINT fk_debt_statement_names_created_by
        FOREIGN KEY (created_by) REFERENCES users (id) ON DELETE SET NULL (created_by),
    CONSTRAINT ck_debt_statement_names_kind
        CHECK (match_kind IN ('CONTAINS', 'STARTS_WITH', 'EXACT')),
    CONSTRAINT ck_debt_statement_names_text
        CHECK (match_text = btrim(match_text) AND char_length(match_text) BETWEEN 1 AND 80)
);

CREATE INDEX ix_debt_statement_names_household ON debt_statement_names (household_id);
CREATE INDEX ix_debt_statement_names_debt ON debt_statement_names (debt_id);
CREATE INDEX ix_debt_statement_names_account ON debt_statement_names (account_id);
CREATE INDEX ix_debt_statement_names_created_by ON debt_statement_names (created_by);

COMMENT ON TABLE debt_statement_names IS
    'How a loan with no bill shows on the statement: a servicer''s pull is recognised as its '
    'payment. Decides which debt; the amount decides whether to record it or ask.';

-- -------------------------------------------------------------------- statement_match_outcomes

CREATE TABLE statement_match_outcomes (
    id               uuid        PRIMARY KEY,
    household_id     uuid        NOT NULL,
    transaction_id   uuid        NOT NULL,
    -- Whose question the row is: a paycheck's (money in) or a debt's (money out).
    subject          text        NOT NULL,
    -- MARKED: linked on its own. ASKED: a question in Needs you. SETTLED: answered with Yes.
    -- REFUSED: No, or an Undo; never again.
    kind             text        NOT NULL,
    -- ASKED only: OUT_OF_RANGE, TWO_DATES, SEVERAL, ALREADY_PAID.
    reason           text,
    -- PAYCHECK: the source and pay date it was linked as, or asked about (the first of several).
    income_source_id uuid,
    pay_date         date,
    -- MARKED only, PAYCHECK: the paycheck was received with no deposit and the row filled it in.
    filled           boolean     NOT NULL DEFAULT false,
    -- DEBT: the debt it was recorded on, or asked about (the first of several).
    debt_id          uuid,
    -- MARKED or SETTLED, DEBT: the payment it recorded, naming the row. Deleting the payment
    -- takes the outcome with it.
    debt_payment_id  uuid,
    -- MARKED only: when someone dismissed it from Needs you.
    reviewed_at      timestamptz,
    -- The member who wrote the row or answered; NULL for Budget Owl itself (a bank sync).
    decided_by       uuid,
    created_at       timestamptz NOT NULL DEFAULT now(),
    updated_at       timestamptz NOT NULL DEFAULT now(),
    version          bigint      NOT NULL DEFAULT 0,
    CONSTRAINT fk_statement_match_outcomes_household
        FOREIGN KEY (household_id) REFERENCES households (id) ON DELETE CASCADE,
    CONSTRAINT fk_statement_match_outcomes_transaction
        FOREIGN KEY (transaction_id, household_id) REFERENCES transactions (id, household_id)
        ON DELETE CASCADE,
    CONSTRAINT fk_statement_match_outcomes_source
        FOREIGN KEY (income_source_id, household_id) REFERENCES income_sources (id, household_id)
        ON DELETE CASCADE,
    CONSTRAINT fk_statement_match_outcomes_debt
        FOREIGN KEY (debt_id, household_id) REFERENCES debts (id, household_id)
        ON DELETE CASCADE,
    CONSTRAINT fk_statement_match_outcomes_debt_payment
        FOREIGN KEY (debt_payment_id, household_id) REFERENCES debt_payments (id, household_id)
        ON DELETE CASCADE,
    CONSTRAINT fk_statement_match_outcomes_decided_by
        FOREIGN KEY (decided_by) REFERENCES users (id) ON DELETE SET NULL (decided_by),
    CONSTRAINT ck_statement_match_outcomes_subject CHECK (subject IN ('PAYCHECK', 'DEBT')),
    CONSTRAINT ck_statement_match_outcomes_kind
        CHECK (kind IN ('MARKED', 'ASKED', 'SETTLED', 'REFUSED')),
    CONSTRAINT ck_statement_match_outcomes_reason
        CHECK ((kind = 'ASKED') = (reason IS NOT NULL)
               AND (reason IS NULL
                    OR reason IN ('OUT_OF_RANGE', 'TWO_DATES', 'SEVERAL', 'ALREADY_PAID'))),
    CONSTRAINT ck_statement_match_outcomes_names
        CHECK ((subject = 'PAYCHECK' AND debt_id IS NULL AND debt_payment_id IS NULL)
               OR (subject = 'DEBT' AND income_source_id IS NULL AND pay_date IS NULL
                   AND filled = false)),
    CONSTRAINT ck_statement_match_outcomes_marked
        CHECK (kind <> 'MARKED'
               OR (subject = 'PAYCHECK' AND income_source_id IS NOT NULL AND pay_date IS NOT NULL)
               OR (subject = 'DEBT' AND debt_id IS NOT NULL AND debt_payment_id IS NOT NULL)),
    -- A row is decided once.
    CONSTRAINT uq_statement_match_outcomes_transaction UNIQUE (household_id, transaction_id)
);

CREATE INDEX ix_statement_match_outcomes_transaction ON statement_match_outcomes (transaction_id);
CREATE INDEX ix_statement_match_outcomes_source ON statement_match_outcomes (income_source_id);
CREATE INDEX ix_statement_match_outcomes_debt ON statement_match_outcomes (debt_id);
CREATE INDEX ix_statement_match_outcomes_debt_payment ON statement_match_outcomes (debt_payment_id);
CREATE INDEX ix_statement_match_outcomes_decided_by ON statement_match_outcomes (decided_by);
CREATE INDEX ix_statement_match_outcomes_open
    ON statement_match_outcomes (household_id, kind) WHERE kind IN ('MARKED', 'ASKED');

COMMENT ON TABLE statement_match_outcomes IS
    'What was decided about one row by a paycheck''s or a loan''s statement name, once. Ids, '
    'dates and flags only.';
