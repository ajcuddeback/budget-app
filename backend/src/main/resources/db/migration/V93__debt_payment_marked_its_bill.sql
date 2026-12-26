-- V93 — a payment logged on a debt's page that marked its bill paid says so (#176, G8 review M3,
-- docs/features/debt-plan.md "A payment logged on the debt answers its bill").
--
--   debt_payments.marked_its_bill  true when logging this payment, with the row that moved the
--                                  money, also marked the debt's bill date paid. Undoing the
--                                  payment returns that date to due; un-paying the bill never
--                                  deletes the payment, which is the person's.
--
-- Before this, "the payment answers an occurrence and records no transaction" was read as "the
-- occurrence logged it", which is true of a bill's Mark paid and a check-in, but not of a payment a
-- person logged with the bank's row that only then marked the bill. The flag tells the two apart.
--
-- Additive. Every existing row reads false, which is what each one means: the only writer of a true
-- value is the release that adds this column. Nothing is backfilled; no balance, bill or payment an
-- existing install shows moves on upgrade. A release that has not heard of it never reads it.
--
-- Migrations are APPEND-ONLY (ADR-0007). Fix a mistake here with a new migration, never an edit.

ALTER TABLE debt_payments
    ADD COLUMN marked_its_bill boolean NOT NULL DEFAULT false;
