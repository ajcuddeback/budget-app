-- V100 — a payment logged by hand has its bill date decided once, as it is written (ADR-0086,
-- decision 14; docs/features/debt-plan.md, "Which bill date a payment pays").
--
--   * debt_payments.claim_decided — true when the bill date the payment pays was decided as it was
--     logged: claimed_due_date is then the whole answer, and NULL there means it claims no date
--     (none of the bill's dates near it was still open). Nothing reads the date again later.
--
-- Additive. Nothing is backfilled: every existing row reads false, meaning its bill date was never
-- decided. Such a row with no claimed_due_date is asked about in Needs you when a bank row may be
-- the same money, never paid down silently and never skipped silently, and no payment, balance or
-- bill moves at upgrade. A release that has not heard of the column never reads it, and an older
-- server writes false, which reads the same way.
--
-- Migrations are APPEND-ONLY (ADR-0007). Fix a mistake here with a new migration, never an edit.

ALTER TABLE debt_payments
    ADD COLUMN claim_decided boolean NOT NULL DEFAULT false;

COMMENT ON COLUMN debt_payments.claim_decided IS
    'True when the bill date was decided as the payment was logged; false: undecided, asked about.';
