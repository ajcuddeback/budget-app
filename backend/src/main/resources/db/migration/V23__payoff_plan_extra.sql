-- V23 — the payoff plan stores the extra the household puts towards debt on top of its minimums.
--
-- The plan's monthly total is the minimums of the debts in the plan plus this extra, worked out on
-- every read, so a minimum that changes moves the total with it and the extra stays what the
-- household chose. Minimums are always planned, so no total is below them.
--
-- Additive and data-preserving. Each existing plan keeps the plan it had:
--
--   * a monthly amount at or above today's minimums becomes extra = amount - minimums, so the
--     total, every date and every allocation read exactly as before;
--   * a monthly amount below today's minimums is kept whole as the extra: a total below the
--     minimums plans nothing, so the figure is the household's extra entered as a total.
--
-- "Today's minimums" are the ones the plan ranks: unarchived, not paid off, in the household's
-- base currency, and still owing on the anchored balance (the anchor less the principal paid on
-- or after its date, leaving out the statement correction that explains the anchor, as
-- DebtPaymentRepository.principalPaidSinceAnchor does). The application also rolls a balance
-- forward over months with no payment, which SQL cannot; a debt that estimate alone has cleared
-- is the only one this counts and the plan does not.
--
-- monthly_amount stays, written with the total at every save, so a release that reads it still
-- reads a whole plan. Nothing in this release reads it back.
--
-- Migrations are APPEND-ONLY (ADR-0007). Fix a mistake here with a new migration, never an edit.

-- The default is for a writer that does not know the column: a release that predates it, if an
-- instance ever runs one again, inserts a plan that plans its minimums.
ALTER TABLE payoff_plans
    ADD COLUMN extra_amount numeric(19,4) NOT NULL DEFAULT 0,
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
)
UPDATE payoff_plans plan
   SET extra_amount =
           CASE
               WHEN plan.monthly_amount >= COALESCE(minimums.total, 0)
                   THEN plan.monthly_amount - COALESCE(minimums.total, 0)
               ELSE plan.monthly_amount
           END
  FROM payoff_plans own
  LEFT JOIN minimums ON minimums.household_id = own.household_id
 WHERE own.id = plan.id;

COMMENT ON COLUMN payoff_plans.extra_amount IS
    'What the household puts towards debt each month on top of the minimums, in its base currency. '
    'The plan''s total is the minimums of the debts it ranks plus this, derived on every read.';

COMMENT ON COLUMN payoff_plans.monthly_amount IS
    'The plan''s total (minimums plus extra_amount) when the row was last written, kept for a '
    'release that reads it. Derived on read from extra_amount; never read back.';
