-- V96 — a payment logged by hand that the person called extra (#176; docs/features/debt-plan.md,
-- "An early payment is asked about, never paid down twice").
--
--   debt_payments.extra_payment  true when the person answered "No, it's extra" to "Is this the
--                                {date} payment?" on Log a payment. Such a payment is on top of the
--                                regular one: it claims no bill date and may claim none, so the
--                                bank's row for the next date pays the debt down as well and Needs
--                                you never asks about it.
--
-- Additive. Every existing row reads false, which is what each one means: no client could say
-- "extra" before this release, so every payment is matched to a date by the window rule as before.
-- Nothing is backfilled; no payment, balance or bill moves on upgrade. A release that has not heard
-- of the column never reads it, and an older phone that sends nothing leaves it false.
--
-- Migrations are APPEND-ONLY (ADR-0007). Fix a mistake here with a new migration, never an edit.

ALTER TABLE debt_payments
    ADD COLUMN extra_payment boolean NOT NULL DEFAULT false;
