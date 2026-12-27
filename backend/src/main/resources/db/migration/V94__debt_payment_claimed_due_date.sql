-- V94 — the bill date a payment logged by hand says it pays (#176, the phase-2 review's
-- follow-ups; docs/features/debt-plan.md, "Keyed on the bill date, never the month").
--
--   * debt_payments.claimed_due_date — set when the person says which bill date the payment is:
--     "Is this the 19 August payment? Yes" on Log a payment, or "Yes, that was it" in Needs you.
--     NULL for every other payment, which claims its date by the window rule (BillClaims), as
--     every payment did before this migration.
--
-- Additive. Nothing is backfilled: NULL means exactly what every existing payment meant (the date
-- is derived), so no payment, balance or bill moves at upgrade. A release that has not heard of the
-- column never reads it, and an older phone that sends no date leaves it NULL.
--
-- Migrations are APPEND-ONLY (ADR-0007). Fix a mistake here with a new migration, never an edit.

ALTER TABLE debt_payments ADD COLUMN claimed_due_date date;

COMMENT ON COLUMN debt_payments.claimed_due_date IS
    'The bill date a payment logged by hand pays, when the person said so; NULL: derived.';
