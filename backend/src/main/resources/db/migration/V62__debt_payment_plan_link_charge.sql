-- V62: which charge logged a debt payment (#112, ADR-0045). Supersedes V61's yes/no flag.
--
-- V61 marked a debt payment as "logged by a link". That outlives the link: a payment the weekly check-in
-- logged when it marked a bill paid, un-paid by hand and re-attached to a different charge, was still
-- marked, and detaching the new charge deleted the old payment. The payment now records the EXACT charge
-- whose linking logged it, and unlinking that charge removes only a payment that names it.
--
--   plan_link_transaction_id  the transaction an attach (by hand, with recordDebtPayment) or a check-in
--                             ATTACH answer (with recordDebtPayment) was linking when it logged this
--                             payment; NULL for every other payment, including one a check-in's MARK_PAID
--                             logged (there is no charge) and one a person logged by hand.
--
-- The foreign key is composite on (id, household_id) like every other, and its action nulls only this
-- column (SET NULL (column), as fk_debt_payments_transaction does): deleting the charge leaves the
-- payment standing and no longer anyone's to unlink.
--
-- logged_by_plan_link is dropped. V61 was never in a release: no install ran it before this
-- migration, and no release reads it, so no row meant anything by it. Nothing is backfilled, because
-- nothing before this migration recorded which charge a payment came from.
--
-- Additive for an upgrade from the last release: one nullable column, an index on it, and the drop of a
-- column that release never had.

ALTER TABLE debt_payments
    ADD COLUMN plan_link_transaction_id uuid;

ALTER TABLE debt_payments
    ADD CONSTRAINT fk_debt_payments_plan_link_transaction
        FOREIGN KEY (plan_link_transaction_id, household_id)
        REFERENCES transactions (id, household_id)
        ON DELETE SET NULL (plan_link_transaction_id);

CREATE INDEX ix_debt_payments_plan_link_transaction
    ON debt_payments (plan_link_transaction_id)
    WHERE plan_link_transaction_id IS NOT NULL;

ALTER TABLE debt_payments
    DROP COLUMN logged_by_plan_link;

COMMENT ON COLUMN debt_payments.plan_link_transaction_id IS
    'The charge whose linking to a bill logged this payment; unlinking exactly that charge removes it (#112).';
