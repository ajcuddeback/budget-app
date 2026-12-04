-- V49 — bill amounts and debt terms are effective-dated (ADR-0056, docs/features/bills-and-income.md,
-- "Bill and debt terms change from a date", issue #61).
--
-- The twin of V21's income_terms (ADR-0044). Two NEW tables and a backfill; nothing existing is
-- altered, so a release that has not heard of these tables keeps working against them.
--
--   bill_terms   a bill's expected amount, whether it varies, and its tolerance, from a DATE. An
--                occurrence uses the row in force on its due date.
--   debt_terms   a debt's rate, minimum, payment, horizon, per-payment parts and extra, from a
--                MONTH (interest is charged once a month, ADR-0043). Month m uses the row in force
--                in m.
--
-- Each parent's first row has no date and has always applied. The backfill below writes it from
-- today's columns, so every existing figure is unchanged until somebody changes something. The
-- bills and debts columns STAY and are written as a mirror of the row in force on the day of a
-- write, for a release that reads them; this release never reads them back as terms.
--
-- Every table has a direct household_id (ADR-0017) and composite foreign keys on
-- (id, household_id), so terms cannot belong to another household's bill or debt. Deletes cascade
-- from the bill or debt. Money is NUMERIC(19,4).
--
-- Migrations are APPEND-ONLY (ADR-0007). Fix a mistake here with a new migration, never an edit.

-- ---------------------------------------------------------------------------------------------
-- Bills, by day.
-- ---------------------------------------------------------------------------------------------

CREATE TABLE bill_terms (
    id              uuid           PRIMARY KEY,
    household_id    uuid           NOT NULL,
    bill_id         uuid           NOT NULL,
    -- The first due date these terms apply to. Null for a bill's first row: it has always applied,
    -- so no occurrence is ever without terms.
    effective_from  date,

    expected_amount numeric(19,4)  NOT NULL,
    amount_varies   boolean        NOT NULL,
    tolerance       numeric(19,4),

    created_at      timestamptz    NOT NULL DEFAULT now(),
    updated_at      timestamptz    NOT NULL DEFAULT now(),

    CONSTRAINT fk_bill_terms_household
        FOREIGN KEY (household_id) REFERENCES households (id) ON DELETE CASCADE,

    -- Composite, so terms cannot belong to another household's bill.
    CONSTRAINT fk_bill_terms_bill
        FOREIGN KEY (bill_id, household_id) REFERENCES bills (id, household_id)
        ON DELETE CASCADE,

    -- ck_bills_amount_not_negative, per row.
    CONSTRAINT ck_bill_terms_amount_not_negative
        CHECK (expected_amount >= 0),

    -- ck_bills_tolerance, per row: a tolerance belongs to an amount that varies and a varying
    -- amount needs one to mean anything.
    CONSTRAINT ck_bill_terms_tolerance
        CHECK (
            (amount_varies AND tolerance IS NOT NULL AND tolerance >= 0)
            OR (NOT amount_varies AND tolerance IS NULL)
        ),

    -- The years a request may name (common.CalendarRange), stated here as the backstop.
    CONSTRAINT ck_bill_terms_effective_from_range
        CHECK (effective_from IS NULL
               OR (effective_from >= DATE '1900-01-01' AND effective_from <= DATE '9999-12-31'))
);

-- One row per bill per start date, the undated first one included.
CREATE UNIQUE INDEX ux_bill_terms_bill_effective_from
    ON bill_terms (bill_id, effective_from) NULLS NOT DISTINCT;

CREATE INDEX ix_bill_terms_household
    ON bill_terms (household_id);

INSERT INTO bill_terms
    (id, household_id, bill_id, effective_from, expected_amount, amount_varies, tolerance)
SELECT gen_random_uuid(), household_id, id, NULL, expected_amount, amount_varies, tolerance
FROM bills;

COMMENT ON TABLE bill_terms IS
    'What a bill is expected to cost, from a date (ADR-0056). Each occurrence uses the row in force '
    'on its due date. bills.expected_amount, amount_varies and tolerance mirror the row in force on '
    'the day of the last write, for an older release; they are never read back as terms.';

-- ---------------------------------------------------------------------------------------------
-- Debts, by month.
-- ---------------------------------------------------------------------------------------------

CREATE TABLE debt_terms (
    id                     uuid           PRIMARY KEY,
    household_id           uuid           NOT NULL,
    debt_id                uuid           NOT NULL,
    -- The first day of the first month these terms apply to (a YearMonth in a date column, as
    -- debts.payoff_month is). Null for a debt's first row: it has always applied.
    effective_month        date,

    -- A PERCENTAGE, as debts.apr. NULL means solved.
    apr                    numeric(6,3),
    minimum_payment        numeric(19,4)  NOT NULL,
    payment                numeric(19,4),
    months_left            integer,
    payoff_month           date,
    original_term_months   integer,
    escrow_per_payment     numeric(19,4),
    insurance_per_payment  numeric(19,4),
    fees_per_payment       numeric(19,4),
    extra_per_month        numeric(19,4),

    created_at             timestamptz    NOT NULL DEFAULT now(),
    updated_at             timestamptz    NOT NULL DEFAULT now(),

    CONSTRAINT fk_debt_terms_household
        FOREIGN KEY (household_id) REFERENCES households (id) ON DELETE CASCADE,

    -- Composite, so terms cannot belong to another household's debt.
    CONSTRAINT fk_debt_terms_debt
        FOREIGN KEY (debt_id, household_id) REFERENCES debts (id, household_id)
        ON DELETE CASCADE,

    -- THE DEGREES-OF-FREEDOM RULE, per row (ck_debts_degrees_of_freedom, V17): at most two of the
    -- rate, the payment and the horizon are entered, and the horizon's two faces are one unknown.
    CONSTRAINT ck_debt_terms_degrees_of_freedom
        CHECK (
            NOT (months_left IS NOT NULL AND payoff_month IS NOT NULL)
            AND (apr IS NOT NULL)::int
              + (payment IS NOT NULL)::int
              + (months_left IS NOT NULL OR payoff_month IS NOT NULL)::int <= 2
        ),

    CONSTRAINT ck_debt_terms_apr_range
        CHECK (apr IS NULL OR (apr >= 0 AND apr < 1000)),
    CONSTRAINT ck_debt_terms_minimum_payment_not_negative
        CHECK (minimum_payment >= 0),
    CONSTRAINT ck_debt_terms_payment_positive
        CHECK (payment IS NULL OR payment > 0),
    CONSTRAINT ck_debt_terms_months_left_positive
        CHECK (months_left IS NULL OR months_left > 0),
    CONSTRAINT ck_debt_terms_payoff_month_is_first_of_month
        CHECK (payoff_month IS NULL OR date_part('day', payoff_month) = 1),
    CONSTRAINT ck_debt_terms_original_term_months
        CHECK (original_term_months IS NULL OR original_term_months BETWEEN 1 AND 600),
    CONSTRAINT ck_debt_terms_escrow_per_payment
        CHECK (escrow_per_payment IS NULL OR escrow_per_payment >= 0),
    CONSTRAINT ck_debt_terms_insurance_per_payment
        CHECK (insurance_per_payment IS NULL OR insurance_per_payment >= 0),
    CONSTRAINT ck_debt_terms_fees_per_payment
        CHECK (fees_per_payment IS NULL OR fees_per_payment >= 0),
    CONSTRAINT ck_debt_terms_extra_per_month
        CHECK (extra_per_month IS NULL OR extra_per_month >= 0),

    -- Every row agrees on which day stands for the month, so rows sort and compare as months.
    CONSTRAINT ck_debt_terms_effective_month_is_first_of_month
        CHECK (effective_month IS NULL
               OR (date_part('day', effective_month) = 1
                   AND effective_month >= DATE '1900-01-01'
                   AND effective_month <= DATE '9999-12-31'))
);

-- One row per debt per start month, the undated first one included.
CREATE UNIQUE INDEX ux_debt_terms_debt_effective_month
    ON debt_terms (debt_id, effective_month) NULLS NOT DISTINCT;

CREATE INDEX ix_debt_terms_household
    ON debt_terms (household_id);

INSERT INTO debt_terms
    (id, household_id, debt_id, effective_month, apr, minimum_payment, payment, months_left,
     payoff_month, original_term_months, escrow_per_payment, insurance_per_payment,
     fees_per_payment, extra_per_month)
SELECT gen_random_uuid(), household_id, id, NULL, apr, minimum_payment, payment, months_left,
       payoff_month, original_term_months, escrow_per_payment, insurance_per_payment,
       fees_per_payment, extra_per_month
FROM debts;

COMMENT ON TABLE debt_terms IS
    'A debt''s terms from a month (ADR-0056). Month m uses the row in force in m. The debts columns '
    'of the same names mirror the row in force on the day of the last write, for an older release; '
    'they are never read back as terms.';

-- The histories (ADR-0055) estimate interest from a debt's terms, and a bill's amount feeds a
-- linked debt's split, so they now read these tables. Every household is marked for a full
-- rebuild, which is harmless and proves nothing moved: each backfilled row equals the column it
-- came from. A household already marked keeps its row, with its from_day cleared, because the full
-- rebuild covers anything it said.
INSERT INTO net_worth_dirty (household_id, from_day, marked_at)
SELECT id, NULL, now() FROM households
ON CONFLICT (household_id) DO UPDATE SET from_day = NULL, marked_at = EXCLUDED.marked_at;
