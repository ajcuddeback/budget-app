-- V95 — a bill date the bank's row marked paid, whose pay-down was held back for a payment logged
-- by hand (#176, the review of 84ae9df9, M2 and M3; docs/features/debt-plan.md, "An early payment
-- is asked about, never paid down twice").
--
--   bill_occurrences.debt_payment_held  true when an automatic mark (a statement name or a charge
--                                       rule) marked this date paid with its row and would have
--                                       paid the debt behind the bill down, but did not, because
--                                       a payment logged by hand claims the date or may. While it
--                                       stays so and no payment answers the date:
--                                         * Needs you asks about it, however long ago it was (M3);
--                                         * deleting or un-claiming that hand payment records the
--                                           bank's payment on the debt, when that is certain, or
--                                           leaves the question (M2).
--                                       Cleared by anything that clears the paid fields.
--
-- Additive. Every existing row reads false, which is what each one means: before #176 an automatic
-- mark never paid a debt down, so it never held one back, and a date marked by an older release is
-- never asked about or paid down on upgrade. Nothing is backfilled; no balance, bill or payment an
-- existing install shows moves. A release that has not heard of the column never reads it.
--
-- Migrations are APPEND-ONLY (ADR-0007). Fix a mistake here with a new migration, never an edit.

ALTER TABLE bill_occurrences
    ADD COLUMN debt_payment_held boolean NOT NULL DEFAULT false;

-- Needs you reads the held dates of a household with no period: few rows, found by an index.
CREATE INDEX ix_bill_occurrences_debt_payment_held
    ON bill_occurrences (household_id)
    WHERE debt_payment_held;
