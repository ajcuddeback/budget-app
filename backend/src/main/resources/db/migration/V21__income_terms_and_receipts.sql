-- V21 — income: effective-dated pay terms, received paychecks, and a source's start and end.
--
-- ADR-0044. A paycheck is projected from the schedule like a bill occurrence (ADR-0032) and a row
-- is written only when somebody marks it received. Each paycheck uses the terms in effect on its
-- pay date, so changing pay does not rewrite the months before the change.
--
-- Additive and data-preserving. Every existing source gets one terms row equal to its current
-- amount, effective from the beginning of time, so every period reads exactly as before. An
-- existing retired source has no end date and therefore counts in no period, which is what
-- retiring meant when it was retired.
--
-- Migrations are APPEND-ONLY (ADR-0007). Fix a mistake here with a new migration, never an edit.

ALTER TABLE income_sources
    -- Paychecks before it are not projected. Null: it has always been paid.
    ADD COLUMN start_date date,
    -- Set when the source is retired: paychecks on or before it still count. Null on a retired
    -- source means it counts in no period.
    ADD COLUMN end_date date;

ALTER TABLE income_sources
    ADD CONSTRAINT ck_income_sources_end_after_start
        CHECK (start_date IS NULL OR end_date IS NULL OR end_date >= start_date),

    -- An end date belongs to a retired source. Restoring clears it.
    ADD CONSTRAINT ck_income_sources_end_date_is_retired
        CHECK (end_date IS NULL OR NOT active);

COMMENT ON COLUMN income_sources.amount IS
    'The plan paycheck under the latest terms (the low end for hourly pay), kept for an older '
    'client. income_terms is what every period is computed from.';

-- ---------------------------------------------------------------------------------------------
-- Terms.
-- ---------------------------------------------------------------------------------------------

CREATE TABLE income_terms (
    id               uuid           PRIMARY KEY,
    household_id     uuid           NOT NULL,
    income_source_id uuid           NOT NULL,
    -- The first pay date these terms apply to. Null for a source's first terms: they have always
    -- applied, so no paycheck is ever without terms.
    effective_from   date,

    pay_kind         text           NOT NULL,
    -- FIXED: ADR-0006, take-home per paycheck.
    amount           numeric(19,4),
    -- HOURLY: take-home per hour, and usual hours per week as a range. The plan counts min_hours.
    hourly_rate      numeric(19,4),
    min_hours        numeric(5,2),
    max_hours        numeric(5,2),

    created_at       timestamptz    NOT NULL DEFAULT now(),
    updated_at       timestamptz    NOT NULL DEFAULT now(),

    CONSTRAINT fk_income_terms_household
        FOREIGN KEY (household_id) REFERENCES households (id) ON DELETE CASCADE,

    -- Composite, so terms cannot belong to another household's source.
    CONSTRAINT fk_income_terms_source
        FOREIGN KEY (income_source_id, household_id)
        REFERENCES income_sources (id, household_id)
        ON DELETE CASCADE,

    CONSTRAINT ck_income_terms_pay_kind
        CHECK (pay_kind IN ('FIXED', 'HOURLY')),

    -- Each kind carries exactly its own figures, for the reason ck_bills_schedule_parameters gives.
    CONSTRAINT ck_income_terms_figures
        CHECK (
            CASE pay_kind
                WHEN 'FIXED' THEN
                    amount IS NOT NULL AND amount >= 0
                    AND hourly_rate IS NULL AND min_hours IS NULL AND max_hours IS NULL
                WHEN 'HOURLY' THEN
                    amount IS NULL
                    AND hourly_rate IS NOT NULL AND hourly_rate >= 0
                    AND min_hours IS NOT NULL AND max_hours IS NOT NULL
                    AND min_hours >= 0 AND max_hours > 0
                    AND min_hours <= max_hours AND max_hours <= 168
                ELSE false
            END
        )
);

-- One set of terms per source per start date, the undated first one included.
CREATE UNIQUE INDEX ux_income_terms_source_effective_from
    ON income_terms (income_source_id, effective_from) NULLS NOT DISTINCT;

CREATE INDEX ix_income_terms_household
    ON income_terms (household_id);

INSERT INTO income_terms (id, household_id, income_source_id, effective_from, pay_kind, amount)
SELECT gen_random_uuid(), household_id, id, NULL, 'FIXED', amount
FROM income_sources;

-- ---------------------------------------------------------------------------------------------
-- Received paychecks.
--
-- One row per paycheck somebody marked received. A paycheck with no row counts its plan figure.
-- ---------------------------------------------------------------------------------------------

CREATE TABLE income_receipts (
    id               uuid           PRIMARY KEY,
    household_id     uuid           NOT NULL,
    income_source_id uuid           NOT NULL,
    pay_date         date           NOT NULL,
    -- What really arrived. It replaces the plan figure for this paycheck.
    received_amount  numeric(19,4)  NOT NULL,
    transaction_id   uuid,

    created_at       timestamptz    NOT NULL DEFAULT now(),
    updated_at       timestamptz    NOT NULL DEFAULT now(),
    version          bigint         NOT NULL DEFAULT 0,

    CONSTRAINT fk_income_receipts_household
        FOREIGN KEY (household_id) REFERENCES households (id) ON DELETE CASCADE,

    CONSTRAINT fk_income_receipts_source
        FOREIGN KEY (income_source_id, household_id)
        REFERENCES income_sources (id, household_id)
        ON DELETE CASCADE,

    -- Deleting the deposit keeps what the household recorded, as for a bill occurrence.
    CONSTRAINT fk_income_receipts_transaction
        FOREIGN KEY (transaction_id, household_id) REFERENCES transactions (id, household_id)
        ON DELETE SET NULL (transaction_id),

    CONSTRAINT ck_income_receipts_amount_not_negative
        CHECK (received_amount >= 0)
);

-- A paycheck's identity is its source and pay date, as an occurrence's is (ADR-0032).
CREATE UNIQUE INDEX ux_income_receipts_source_pay_date
    ON income_receipts (income_source_id, pay_date);

CREATE INDEX ix_income_receipts_household_pay_date
    ON income_receipts (household_id, pay_date);

-- One deposit records at most one paycheck.
CREATE UNIQUE INDEX ux_income_receipts_transaction_id
    ON income_receipts (transaction_id)
    WHERE transaction_id IS NOT NULL;
