-- V81 — Rules that file and rename new rows (#97, docs/features/transaction-rules.md, ADR-0076).
--
-- The payee rules ARE the rules: payee_rules is extended in place rather than copied, so every
-- existing rule carries over unchanged (issue #97, "Upgrade") and the check-in keeps reading the
-- same rows. Two new tables record "Apply to past rows" so that it can be undone.
--
-- What an existing install sees after upgrading: every payee rule it had is a rule, "is exactly
-- <that payee>", filing under the same category, in the order the categories page listed them
-- (payee name). No row in the ledger changes. From now on those rules also file NEW imported and
-- synced rows (ADR-0076). A release that has not heard of this keeps working against the schema:
-- every new column is nullable or defaulted, and the rows it writes (payee and category set) pass
-- every new check.
--
-- Scoping is declarative, as everywhere: the new reference (account_id) is a composite foreign key
-- on (id, household_id), so a rule cannot name another household's account (ADR-0017).
--
-- Migrations are APPEND-ONLY (ADR-0007). Fix a mistake here with a new migration, never an edit.

-- ---------------------------------------------------------------------------------------------
-- payee_rules: a match on payee text, an optional account and amount range, a rename, an order.
-- ---------------------------------------------------------------------------------------------

ALTER TABLE payee_rules
    -- A rule from the check-in names a payee and matches that payee's current name exactly. A
    -- rule written on the Rules screen matches text instead, so it has none.
    ALTER COLUMN payee_id DROP NOT NULL,
    -- A rule may only rename.
    ALTER COLUMN category_id DROP NOT NULL,
    ADD COLUMN match_kind text,
    ADD COLUMN match_text text,
    ADD COLUMN account_id uuid,
    ADD COLUMN amount_min numeric(19,4),
    ADD COLUMN amount_max numeric(19,4),
    ADD COLUMN rename_to text,
    ADD COLUMN position integer NOT NULL DEFAULT 0,
    ADD CONSTRAINT ck_payee_rules_match_kind
        CHECK (match_kind IS NULL OR match_kind IN ('CONTAINS', 'STARTS_WITH', 'EXACT')),
    ADD CONSTRAINT ck_payee_rules_match_text_length
        CHECK (match_text IS NULL
               OR (length(btrim(match_text)) BETWEEN 1 AND 80 AND length(match_text) <= 80)),
    -- Something to match: the payee, or a kind and its text together.
    ADD CONSTRAINT ck_payee_rules_has_match
        CHECK ((match_kind IS NULL) = (match_text IS NULL)
               AND (payee_id IS NOT NULL OR match_kind IS NOT NULL)),
    -- Something to do.
    ADD CONSTRAINT ck_payee_rules_has_action
        CHECK (category_id IS NOT NULL OR rename_to IS NOT NULL),
    ADD CONSTRAINT ck_payee_rules_rename_length
        CHECK (rename_to IS NULL
               OR (length(btrim(rename_to)) BETWEEN 1 AND 80 AND length(rename_to) <= 80)),
    -- A size, never a sign: a $12 charge and its $12 refund are both 12.
    ADD CONSTRAINT ck_payee_rules_amount_range
        CHECK ((amount_min IS NULL OR (amount_min >= 0 AND scale(amount_min) <= 4))
               AND (amount_max IS NULL OR (amount_max >= 0 AND scale(amount_max) <= 4))
               AND (amount_min IS NULL OR amount_max IS NULL OR amount_min <= amount_max)),
    -- A rule for a deleted account goes with it rather than widening to every account.
    -- A composite foreign key target for rule_runs, as every household-owned table has.
    ADD CONSTRAINT uq_payee_rules_id_household UNIQUE (id, household_id),
    ADD CONSTRAINT fk_payee_rules_account
        FOREIGN KEY (account_id, household_id) REFERENCES accounts (id, household_id)
        ON DELETE CASCADE;

CREATE INDEX ix_payee_rules_account ON payee_rules (account_id);
CREATE INDEX ix_payee_rules_household_position ON payee_rules (household_id, position, id);

-- The order the categories page listed them in. Exact rules on distinct payees can never both
-- match one row, so this order changes what no rule does; it only makes the list read the same.
UPDATE payee_rules r
   SET position = ordered.n
  FROM (SELECT r2.id,
               (row_number() OVER (PARTITION BY r2.household_id
                                   ORDER BY lower(p.name), r2.id) - 1)::integer AS n
          FROM payee_rules r2
          JOIN payees p ON p.id = r2.payee_id AND p.household_id = r2.household_id) ordered
 WHERE ordered.id = r.id;

COMMENT ON TABLE payee_rules IS
    'Rules (#97): match on payee text (or a payee), optional account and amount range; set a '
    'category and/or rename the payee. Tried in position order, first match wins, on NEW rows from '
    'a file import or a bank sync only, and on past rows that still need a category only when a '
    'person asks (ADR-0076). Never moves money.';

-- ---------------------------------------------------------------------------------------------
-- rule_runs / rule_run_rows: "Apply to past rows", and what its undo puts back.
-- ---------------------------------------------------------------------------------------------

CREATE TABLE rule_runs (
    id            uuid        PRIMARY KEY,
    household_id  uuid        NOT NULL,
    rule_id       uuid        NOT NULL,
    filed         integer     NOT NULL,
    created_by    uuid,
    undone_at     timestamptz,
    created_at    timestamptz NOT NULL DEFAULT now(),
    updated_at    timestamptz NOT NULL DEFAULT now(),
    version       bigint      NOT NULL DEFAULT 0,
    CONSTRAINT uq_rule_runs_id_household UNIQUE (id, household_id),
    CONSTRAINT fk_rule_runs_household
        FOREIGN KEY (household_id) REFERENCES households (id) ON DELETE CASCADE,
    CONSTRAINT fk_rule_runs_rule
        FOREIGN KEY (rule_id, household_id) REFERENCES payee_rules (id, household_id)
        ON DELETE CASCADE,
    CONSTRAINT fk_rule_runs_created_by
        FOREIGN KEY (created_by) REFERENCES users (id) ON DELETE SET NULL (created_by),
    CONSTRAINT ck_rule_runs_filed CHECK (filed >= 0)
);

CREATE INDEX ix_rule_runs_rule ON rule_runs (rule_id, created_at);
CREATE INDEX ix_rule_runs_household ON rule_runs (household_id);
CREATE INDEX ix_rule_runs_created_by ON rule_runs (created_by);

CREATE TABLE rule_run_rows (
    run_id            uuid NOT NULL,
    household_id      uuid NOT NULL,
    transaction_id    uuid NOT NULL,
    -- What the row had, and what the run set: undo puts back only a row still as the run left it.
    previous_payee_id uuid,
    set_category_id   uuid,
    set_payee_id      uuid,
    PRIMARY KEY (run_id, transaction_id),
    CONSTRAINT fk_rule_run_rows_run
        FOREIGN KEY (run_id, household_id) REFERENCES rule_runs (id, household_id)
        ON DELETE CASCADE,
    CONSTRAINT fk_rule_run_rows_transaction
        FOREIGN KEY (transaction_id, household_id) REFERENCES transactions (id, household_id)
        ON DELETE CASCADE,
    -- Column-list SET NULL: a bare SET NULL would null household_id too (database-style.md).
    CONSTRAINT fk_rule_run_rows_previous_payee
        FOREIGN KEY (previous_payee_id, household_id) REFERENCES payees (id, household_id)
        ON DELETE SET NULL (previous_payee_id),
    CONSTRAINT fk_rule_run_rows_set_payee
        FOREIGN KEY (set_payee_id, household_id) REFERENCES payees (id, household_id)
        ON DELETE SET NULL (set_payee_id),
    CONSTRAINT fk_rule_run_rows_set_category
        FOREIGN KEY (set_category_id, household_id) REFERENCES categories (id, household_id)
        ON DELETE SET NULL (set_category_id)
);

CREATE INDEX ix_rule_run_rows_transaction ON rule_run_rows (transaction_id);
CREATE INDEX ix_rule_run_rows_previous_payee ON rule_run_rows (previous_payee_id);
CREATE INDEX ix_rule_run_rows_set_payee ON rule_run_rows (set_payee_id);
CREATE INDEX ix_rule_run_rows_set_category ON rule_run_rows (set_category_id);

COMMENT ON TABLE rule_run_rows IS
    'Ids only: which rows an Apply to past rows changed, the payee each had, and what it set.';
