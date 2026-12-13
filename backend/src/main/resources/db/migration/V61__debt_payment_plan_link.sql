-- V61: which debt payment an attach logged (#112, ADR-0045).
--
-- Attaching an existing transaction to a bill can also log the debt's payment, as the weekly check-in's
-- prompt does. Detaching must take back that payment and only that one: not one a person logged by
-- hand against the same occurrence, and not one the check-in's prompt wrote. The row says so itself.
--
-- Additive: one NOT NULL column with a constant default, so every existing payment reads false (none
-- was ever written by an attach, so nothing is backfilled) and a release that has not heard of the
-- column never reads it. No existing column or constraint is touched.

ALTER TABLE debt_payments
    ADD COLUMN logged_by_plan_link boolean NOT NULL DEFAULT false;

COMMENT ON COLUMN debt_payments.logged_by_plan_link IS
    'True only for the payment an attach-with-recordDebtPayment logged; detaching removes exactly these (#112).';
