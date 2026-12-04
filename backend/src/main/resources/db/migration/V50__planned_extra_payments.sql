-- V50 — planned extra payments (ADR-0057, docs/features/debt-plan.md, "Planned extra payments and
-- Pay extra", issue #68).
--
-- One NEW table, two NULLABLE columns on debt_payments and one defaulted column on
-- payoff_plan_snapshots. Nothing existing is rewritten and nothing is backfilled: with no row in
-- debt_planned_extras no plan, date, schedule or What's left moves, and a release that has not
-- heard of any of this keeps working against it.
--
--   debt_planned_extras  an amount for one MONTH, for one debt or (debt_id NULL) for "Let the plan
--                        decide". It sits on top of the minimums and the regular extra, for that
--                        month only. The target of a "Let the plan decide" row is derived on read
--                        and is never stored, so a change of strategy retargets it.
--   debt_payments        planned_extra_id / planned_extra_part: which planned extra a logged payment
--                        fulfils and how much of the payment counts toward it. The link is the one
--                        thing that stops a planned extra and a payment both counting (ADR-0057).
--   payoff_plan_snapshots.cause  why a snapshot was written. A planned extra writes one too, but it
--                        is not a change of the plan's strategy or total, so the plan's history
--                        starts from, and marks changes at, the 'PLAN' ones only.
--
-- Every table has a direct household_id (ADR-0017) and composite foreign keys on
-- (id, household_id), so a row cannot point at another household's debt, planned extra or payment.
-- Money is NUMERIC(19,4).
--
-- Migrations are APPEND-ONLY (ADR-0007). Fix a mistake here with a new migration, never an edit.

CREATE TABLE debt_planned_extras (
    id            uuid           PRIMARY KEY,
    household_id  uuid           NOT NULL,
    -- NULL is "Let the plan decide". A composite foreign key whose column is NULL is not checked
    -- (MATCH SIMPLE), which is the behaviour wanted here.
    debt_id       uuid,
    -- The first day of the month, a YearMonth in a date column as debt_terms.effective_month is.
    month         date           NOT NULL,
    -- In the debt's currency; in the base currency when the plan decides.
    amount        numeric(19,4)  NOT NULL,
    note          text,
    version       bigint         NOT NULL DEFAULT 0,
    created_at    timestamptz    NOT NULL DEFAULT now(),
    updated_at    timestamptz    NOT NULL DEFAULT now(),

    CONSTRAINT fk_debt_planned_extras_household
        FOREIGN KEY (household_id) REFERENCES households (id) ON DELETE CASCADE,

    -- Composite, so a planned extra cannot name another household's debt. Deleting a debt deletes
    -- its planned extras; archiving it keeps them (they stop counting, in the service).
    CONSTRAINT fk_debt_planned_extras_debt
        FOREIGN KEY (debt_id, household_id) REFERENCES debts (id, household_id)
        ON DELETE CASCADE,

    -- The target of fk_debt_payments_planned_extra below.
    CONSTRAINT uq_debt_planned_extras_id_household UNIQUE (id, household_id),

    CONSTRAINT ck_debt_planned_extras_amount_positive CHECK (amount > 0),

    -- The first of a month, in the years a request may name (common.CalendarRange).
    CONSTRAINT ck_debt_planned_extras_month_is_first_of_month
        CHECK (date_part('day', month) = 1
               AND month >= DATE '1900-01-01' AND month <= DATE '9999-12-01'),

    CONSTRAINT ck_debt_planned_extras_note
        CHECK (note IS NULL OR (length(btrim(note)) BETWEEN 1 AND 500 AND length(note) <= 500))
);

-- A month's rows, for the projection and the budget; and a debt's rows, for its page.
CREATE INDEX ix_debt_planned_extras_household_month
    ON debt_planned_extras (household_id, month);
CREATE INDEX ix_debt_planned_extras_household_debt
    ON debt_planned_extras (household_id, debt_id);
-- Leads with the foreign key's own column, so deleting a debt finds its rows without a scan.
CREATE INDEX ix_debt_planned_extras_debt
    ON debt_planned_extras (debt_id)
    WHERE debt_id IS NOT NULL;

COMMENT ON TABLE debt_planned_extras IS
    'A one-off extra payment planned for a month (ADR-0057): for one debt, or for whichever debt '
    'the plan would pay next when debt_id is NULL. The current month counts what is left of it '
    'after linked payments; future months count all of it; past months nothing. The row cap per '
    'household is enforced in the service.';

-- ---------------------------------------------------------------------------------------------
-- Which planned extra a payment fulfils.
-- ---------------------------------------------------------------------------------------------

ALTER TABLE debt_payments
    ADD COLUMN planned_extra_id   uuid,
    ADD COLUMN planned_extra_part numeric(19,4);

-- The column-list form, as fk_debt_payments_transaction: a bare SET NULL would try to null
-- household_id too, which is NOT NULL, and the delete would fail. The both-or-neither check below
-- would refuse a payment left with a part and no link, so a BEFORE DELETE trigger releases the
-- part first; the action here is then the backstop that finds nothing left to do.
ALTER TABLE debt_payments
    ADD CONSTRAINT fk_debt_payments_planned_extra
        FOREIGN KEY (planned_extra_id, household_id)
        REFERENCES debt_planned_extras (id, household_id)
        ON DELETE SET NULL (planned_extra_id);

-- The part is a share of the payment: positive, and never more than the payment.
ALTER TABLE debt_payments
    ADD CONSTRAINT ck_debt_payments_planned_extra_part
        CHECK (planned_extra_part IS NULL
               OR (planned_extra_part > 0 AND planned_extra_part <= amount));

-- Both or neither.
ALTER TABLE debt_payments
    ADD CONSTRAINT ck_debt_payments_planned_extra_link
        CHECK ((planned_extra_id IS NULL) = (planned_extra_part IS NULL));

CREATE INDEX ix_debt_payments_planned_extra
    ON debt_payments (planned_extra_id, household_id)
    WHERE planned_extra_id IS NOT NULL;

-- Deleting a planned extra (or its debt, which cascades to it) keeps the payments and clears the
-- link. The version moves, so a client holding the payment is told it changed.
CREATE FUNCTION release_payments_of_planned_extra() RETURNS trigger AS $body$
BEGIN
    UPDATE debt_payments
       SET planned_extra_id = NULL,
           planned_extra_part = NULL,
           version = version + 1,
           updated_at = now()
     WHERE planned_extra_id = OLD.id
       AND household_id = OLD.household_id;
    RETURN OLD;
END;
$body$ LANGUAGE plpgsql;

CREATE TRIGGER trg_debt_planned_extras_release_payments
    BEFORE DELETE ON debt_planned_extras
    FOR EACH ROW EXECUTE FUNCTION release_payments_of_planned_extra();

-- ---------------------------------------------------------------------------------------------
-- Why a plan snapshot was written.
-- ---------------------------------------------------------------------------------------------

-- Existing rows are plan changes, which is what they have always been.
ALTER TABLE payoff_plan_snapshots
    ADD COLUMN cause text NOT NULL DEFAULT 'PLAN';

ALTER TABLE payoff_plan_snapshots
    ADD CONSTRAINT ck_payoff_plan_snapshots_cause
        CHECK (cause IN ('PLAN', 'PLANNED_EXTRA'));
