-- V23 — the payoff plan stores the extra the household puts towards debt on top of its minimums.
--
-- The plan's monthly total is worked out on every read: the minimums of the debts it ranks, plus
-- the minimums its paid-off debts freed, plus this extra (ADR-0046). A debt that is paid off keeps
-- its minimum in the plan, rolling down to the next rung; one archived or deleted takes it out.
--
-- Additive and data-preserving. Each existing plan keeps the total it had:
--
--   * a monthly amount at or above today's minimums becomes extra = amount - minimums, so the
--     total, every date and every allocation read exactly as before;
--   * a monthly amount below today's minimums is kept whole as the extra: a total below the
--     minimums planned nothing, so the figure is the household's extra entered as a total.
--
-- Either way the stored total already allowed for every debt paid off so far, so freed_since is
-- now for existing plans: only a payoff from here on frees a minimum into them. A plan inserted
-- later starts from its own insert, so it never frees a payoff that came before it.
--
-- "Today's minimums" are the ones the plan ranks: unarchived, not paid off, in the household's
-- base currency, and still owing on the anchored balance (the anchor less the principal paid on
-- or after its date, leaving out the statement correction that explains the anchor, as
-- DebtPaymentRepository.principalPaidSinceAnchor does). The application also rolls a balance
-- forward over months with no payment, which SQL cannot; a debt that estimate alone had cleared
-- before the upgrade is counted here as a minimum, and by the plan as neither ranked nor freed, so
-- such a plan's total falls by that debt's minimum.
--
-- monthly_amount stays, rewritten here and at every save with the total, so a release that reads
-- it reads the whole plan. Nothing in this release reads it back.
--
-- Migrations are APPEND-ONLY (ADR-0007). Fix a mistake here with a new migration, never an edit.

-- The defaults are for a writer that does not know the columns: a release that predates them, if
-- an instance ever runs one again, inserts a plan that plans its minimums and frees only payoffs
-- after its insert. now() is stable, so existing rows all take this migration's instant.
ALTER TABLE payoff_plans
    ADD COLUMN extra_amount numeric(19,4) NOT NULL DEFAULT 0,
    ADD COLUMN freed_since timestamptz NOT NULL DEFAULT now(),
    ADD CONSTRAINT ck_payoff_plans_extra_amount_not_negative
        CHECK (extra_amount >= 0);

WITH principal AS (
    SELECT p.debt_id, SUM(p.principal) AS paid
      FROM debt_payments p
      JOIN debts d ON d.id = p.debt_id
     WHERE p.paid_date >= d.anchor_date
       AND NOT (p.paid_date = d.anchor_date AND p.provenance = 'STATEMENT_CORRECTION')
     GROUP BY p.debt_id
),
minimums AS (
    SELECT d.household_id, SUM(d.minimum_payment) AS total
      FROM debts d
      JOIN households h ON h.id = d.household_id
      LEFT JOIN principal ON principal.debt_id = d.id
     WHERE NOT d.archived
       AND d.paid_off_at IS NULL
       AND d.currency = h.base_currency
       AND d.anchor_balance - COALESCE(principal.paid, 0) > 0
     GROUP BY d.household_id
),
backfill AS (
    SELECT plan.id,
           COALESCE(minimums.total, 0) AS minimums,
           CASE
               WHEN plan.monthly_amount >= COALESCE(minimums.total, 0)
                   THEN plan.monthly_amount - COALESCE(minimums.total, 0)
               ELSE plan.monthly_amount
           END AS extra
      FROM payoff_plans plan
      LEFT JOIN minimums ON minimums.household_id = plan.household_id
)
UPDATE payoff_plans plan
   SET extra_amount = backfill.extra,
       monthly_amount = backfill.minimums + backfill.extra
  FROM backfill
 WHERE backfill.id = plan.id;

COMMENT ON COLUMN payoff_plans.extra_amount IS
    'What the household puts towards debt each month on top of the minimums, in its base currency. '
    'The plan''s total is the minimums of the debts it ranks, plus the minimums its paid-off debts '
    'freed, plus this, derived on every read.';

COMMENT ON COLUMN payoff_plans.freed_since IS
    'A debt paid off at or after this instant frees its minimum into the plan; one paid off before '
    'it frees nothing, because extra_amount was set with it already gone. When the row was '
    'created, or V23 ran for a plan that existed before it.';

COMMENT ON COLUMN payoff_plans.monthly_amount IS
    'The plan''s total (minimums, freed minimums and extra_amount) when the row was last written, '
    'kept for a release that reads it. Derived on read from extra_amount; never read back.';
