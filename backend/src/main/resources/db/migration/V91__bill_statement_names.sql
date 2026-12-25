-- V91 — a bill is matched by how it shows on the statement (#163, ADR-0083,
-- docs/features/bills-and-income.md, "How it shows on your statement").
--
--   * bill_statement_names — text a row's payee must contain / start with / be, per bill, with an
--                            optional account. Backfilled from every charge rule, so the payee and
--                            account links the check-in and "Looks like a bill" (#98) made are
--                            kept and start matching bank rows too.
--   * bill_match_outcomes  — what was decided about one row, once: marked paid, asked about, or
--                            never again. Unique per row, so repeated or concurrent syncs decide a
--                            row once.
--
-- Additive. No existing column is changed or dropped and no existing row changes meaning: charge
-- rules stay and are read as before. Nothing in the ledger is touched, and no row written before
-- the upgrade is decided (there are no outcomes to backfill). A release that has not heard of these
-- tables never reads them.
--
-- Scoping is declarative: every reference is a composite foreign key on (id, household_id)
-- (ADR-0017). User references are ON DELETE SET NULL in the column-list form
-- (docs/guides/database-style.md, Deletes).
--
-- Migrations are APPEND-ONLY (ADR-0007). Fix a mistake here with a new migration, never an edit.

-- So a statement name can name the charge rule it was copied from, in the household.
ALTER TABLE charge_rules
    ADD CONSTRAINT uq_charge_rules_id_household UNIQUE (id, household_id);

-- ------------------------------------------------------------------------ bill_statement_names

CREATE TABLE bill_statement_names (
    id             uuid        PRIMARY KEY,
    household_id   uuid        NOT NULL,
    bill_id        uuid        NOT NULL,
    match_kind     text        NOT NULL,
    match_text     text        NOT NULL,
    -- Only rows in this account. A name for a deleted account goes rather than widening.
    account_id     uuid,
    -- Set when copied from a charge rule: removing the rule removes the copy.
    charge_rule_id uuid,
    created_by     uuid,
    created_at     timestamptz NOT NULL DEFAULT now(),
    updated_at     timestamptz NOT NULL DEFAULT now(),
    version        bigint      NOT NULL DEFAULT 0,
    CONSTRAINT fk_bill_statement_names_household
        FOREIGN KEY (household_id) REFERENCES households (id) ON DELETE CASCADE,
    CONSTRAINT fk_bill_statement_names_bill
        FOREIGN KEY (bill_id, household_id) REFERENCES bills (id, household_id)
        ON DELETE CASCADE,
    CONSTRAINT fk_bill_statement_names_account
        FOREIGN KEY (account_id, household_id) REFERENCES accounts (id, household_id)
        ON DELETE CASCADE,
    CONSTRAINT fk_bill_statement_names_charge_rule
        FOREIGN KEY (charge_rule_id, household_id) REFERENCES charge_rules (id, household_id)
        ON DELETE CASCADE,
    CONSTRAINT fk_bill_statement_names_created_by
        FOREIGN KEY (created_by) REFERENCES users (id) ON DELETE SET NULL (created_by),
    CONSTRAINT ck_bill_statement_names_kind
        CHECK (match_kind IN ('CONTAINS', 'STARTS_WITH', 'EXACT')),
    -- 1-80 characters after trimming, as a rule's text; the raw bound stops an absurd value.
    CONSTRAINT ck_bill_statement_names_text
        CHECK (match_text = btrim(match_text)
               AND char_length(match_text) BETWEEN 1 AND 80)
);

-- One copy per charge rule.
CREATE UNIQUE INDEX uq_bill_statement_names_charge_rule
    ON bill_statement_names (charge_rule_id) WHERE charge_rule_id IS NOT NULL;
CREATE INDEX ix_bill_statement_names_household ON bill_statement_names (household_id);
CREATE INDEX ix_bill_statement_names_bill ON bill_statement_names (bill_id);
CREATE INDEX ix_bill_statement_names_account ON bill_statement_names (account_id);
CREATE INDEX ix_bill_statement_names_created_by ON bill_statement_names (created_by);

-- Every charge rule, as "is exactly" its payee's current name, in its account. Payee names are
-- 1-80 characters already (V12), so they fit. Nothing else changes.
INSERT INTO bill_statement_names
    (id, household_id, bill_id, match_kind, match_text, account_id, charge_rule_id, created_by,
     created_at)
SELECT gen_random_uuid(), r.household_id, r.bill_id, 'EXACT', btrim(p.name), r.account_id, r.id,
       r.created_by, r.created_at
FROM charge_rules r
JOIN payees p ON p.id = r.payee_id AND p.household_id = r.household_id
WHERE char_length(btrim(p.name)) BETWEEN 1 AND 80;

COMMENT ON TABLE bill_statement_names IS
    'How a bill shows on the statement: text a row''s payee contains, starts with or is (ignoring '
    'case), optionally in one account. Matched only to decide which bill; the amount decides '
    'whether to mark it paid or ask (ADR-0083).';

-- ------------------------------------------------------------------------- bill_match_outcomes

CREATE TABLE bill_match_outcomes (
    id               uuid          PRIMARY KEY,
    household_id     uuid          NOT NULL,
    transaction_id   uuid          NOT NULL,
    -- MARKED: linked as a bill's payment on its own. ASKED: a question in Needs you.
    -- SETTLED: answered with Mark paid. REFUSED: Not this bill, or an Undo; never again.
    kind             text          NOT NULL,
    -- ASKED only: OUT_OF_RANGE, TWO_DATES, NO_DATE, SEVERAL_BILLS.
    reason           text,
    -- The bill it was marked as, or asked about (for SEVERAL_BILLS, the first of them).
    bill_id          uuid,
    due_date         date,
    -- MARKED only: the occurrence was Paid, no transaction, and the row filled it in. Undo puts
    -- it back as it was, paid at this amount (its paid date is never changed by a fill).
    paid_before_fill numeric(19,4),
    -- MARKED only: when someone dismissed Home's "marked N bills paid" line.
    reviewed_at      timestamptz,
    -- The member who wrote or asked about the row; NULL for Budget Owl itself (a bank sync).
    decided_by       uuid,
    created_at       timestamptz   NOT NULL DEFAULT now(),
    updated_at       timestamptz   NOT NULL DEFAULT now(),
    version          bigint        NOT NULL DEFAULT 0,
    CONSTRAINT fk_bill_match_outcomes_household
        FOREIGN KEY (household_id) REFERENCES households (id) ON DELETE CASCADE,
    CONSTRAINT fk_bill_match_outcomes_transaction
        FOREIGN KEY (transaction_id, household_id) REFERENCES transactions (id, household_id)
        ON DELETE CASCADE,
    CONSTRAINT fk_bill_match_outcomes_bill
        FOREIGN KEY (bill_id, household_id) REFERENCES bills (id, household_id)
        ON DELETE CASCADE,
    CONSTRAINT fk_bill_match_outcomes_decided_by
        FOREIGN KEY (decided_by) REFERENCES users (id) ON DELETE SET NULL (decided_by),
    CONSTRAINT ck_bill_match_outcomes_kind
        CHECK (kind IN ('MARKED', 'ASKED', 'SETTLED', 'REFUSED')),
    CONSTRAINT ck_bill_match_outcomes_reason
        CHECK ((kind = 'ASKED') = (reason IS NOT NULL)
               AND (reason IS NULL
                    OR reason IN ('OUT_OF_RANGE', 'TWO_DATES', 'NO_DATE', 'SEVERAL_BILLS'))),
    CONSTRAINT ck_bill_match_outcomes_marked
        CHECK (kind <> 'MARKED' OR (bill_id IS NOT NULL AND due_date IS NOT NULL)),
    CONSTRAINT ck_bill_match_outcomes_fill
        CHECK (paid_before_fill IS NULL OR (kind = 'MARKED' AND paid_before_fill >= 0)),
    -- A row is decided once.
    CONSTRAINT uq_bill_match_outcomes_transaction UNIQUE (household_id, transaction_id)
);

CREATE INDEX ix_bill_match_outcomes_transaction ON bill_match_outcomes (transaction_id);
CREATE INDEX ix_bill_match_outcomes_bill ON bill_match_outcomes (bill_id);
CREATE INDEX ix_bill_match_outcomes_decided_by ON bill_match_outcomes (decided_by);
CREATE INDEX ix_bill_match_outcomes_open
    ON bill_match_outcomes (household_id, kind) WHERE kind IN ('MARKED', 'ASKED');

COMMENT ON TABLE bill_match_outcomes IS
    'What was decided about one row by its statement name, once (ADR-0083). Ids, dates and an '
    'amount only.';
