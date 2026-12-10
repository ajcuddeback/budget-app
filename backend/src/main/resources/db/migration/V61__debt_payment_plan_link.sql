-- V61: which debt payment linking a charge to a bill logged (#112, ADR-0045).
--
-- Linking a transaction to a bill can also log the debt's payment: by attaching it by hand, or by
-- answering the weekly check-in's debt prompt. Unlinking undoes exactly that payment and no other:
-- not one a person logged by hand against the same occurrence. The row says so itself.
--
-- Additive: one NOT NULL column with a constant default, so every existing payment reads false and a
-- release that has not heard of the column never reads it. No existing column or constraint is
-- touched. NOTHING IS BACKFILLED: a check-in prompt's payment written before this migration cannot be
-- told from a payment a person logged by hand against the same occurrence (both have no transaction
-- and the occurrence's id; the check-in's answer only says a payment was asked for, and none is
-- written when nothing went to the loan), so guessing could delete a hand-logged payment. Those
-- payments stay when their charge is unlinked, as they did before.

ALTER TABLE debt_payments
    ADD COLUMN logged_by_plan_link boolean NOT NULL DEFAULT false;

COMMENT ON COLUMN debt_payments.logged_by_plan_link IS
    'True only for the payment an attach-with-recordDebtPayment logged; detaching removes exactly these (#112).';
