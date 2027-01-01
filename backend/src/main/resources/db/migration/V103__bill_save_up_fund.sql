-- V103 -- a bill can save up for itself through a fund on the goal engine (#212, ADR-0093,
-- docs/features/save-up-bills.md, "Data model").
--
-- A fund is a goals row with bill_id set: the bill that owns it, and the months it was active in
-- (saving_from, inclusive, to saving_until, exclusive; both the first of a month). A goal the
-- household sees has all three NULL. The composite foreign key keeps a fund in its bill's
-- household, and deleting the bill deletes its fund and, by the existing cascade, its
-- contributions; the transfers they recorded stay in the ledger.
--
-- On bill_occurrences, what the fund paid of a payment (fund_covered, stored at payment) and the
-- move back from savings that payment recorded or linked (fund_move_transaction_id, the leg
-- arriving in the paid-from account; fund_move_recorded false when it is the bank's transfer,
-- linked rather than recorded).
--
-- Additive and data-preserving. Every new column is NULL (or false) on every existing row, so no
-- goal becomes a fund, no payment gains a fund figure and every figure is unchanged to the cent.
-- The goal-name index is re-created with one more condition, bill_id IS NULL, which every existing
-- row meets, so it keeps exactly the same rows unique.
--
-- Migrations are APPEND-ONLY (ADR-0007). Fix a mistake here with a new migration, never an edit.

ALTER TABLE goals
    ADD COLUMN bill_id      uuid,
    ADD COLUMN saving_from  date,
    ADD COLUMN saving_until date,
    ADD CONSTRAINT fk_goals_bill FOREIGN KEY (bill_id, household_id)
        REFERENCES bills (id, household_id) ON DELETE CASCADE,
    ADD CONSTRAINT ck_goals_bill_fund CHECK ((bill_id IS NULL) = (saving_from IS NULL)),
    ADD CONSTRAINT ck_goals_saving_until CHECK (saving_until IS NULL
        OR (bill_id IS NOT NULL AND saving_until > saving_from)),
    ADD CONSTRAINT ck_goals_saving_months CHECK (extract(day FROM saving_from) = 1
        AND extract(day FROM saving_until) = 1);

-- One open fund per bill: switching on again in the same month reopens it (D12).
CREATE UNIQUE INDEX ux_goals_open_fund ON goals (bill_id)
    WHERE bill_id IS NOT NULL AND saving_until IS NULL;

-- Backs the foreign key and BillFundRepository.findForBill.
CREATE INDEX ix_goals_bill_id ON goals (bill_id) WHERE bill_id IS NOT NULL;

-- A fund takes its bill's name and is never in Goals, so it never takes a goal's name.
DROP INDEX ux_goals_household_name_unarchived;
CREATE UNIQUE INDEX ux_goals_household_name_unarchived
    ON goals (household_id, lower(name)) WHERE NOT archived AND bill_id IS NULL;

ALTER TABLE bill_occurrences
    ADD COLUMN fund_covered numeric(19,4),
    ADD COLUMN fund_move_transaction_id uuid,
    ADD COLUMN fund_move_recorded boolean NOT NULL DEFAULT false,
    ADD CONSTRAINT ck_bill_occurrences_fund_covered CHECK (fund_covered IS NULL OR fund_covered >= 0),
    ADD CONSTRAINT fk_bill_occurrences_fund_move FOREIGN KEY (fund_move_transaction_id, household_id)
        REFERENCES transactions (id, household_id) ON DELETE SET NULL (fund_move_transaction_id);

CREATE UNIQUE INDEX ux_bill_occurrences_fund_move ON bill_occurrences (fund_move_transaction_id)
    WHERE fund_move_transaction_id IS NOT NULL;

COMMENT ON COLUMN goals.bill_id IS
    'Set only on a bill''s fund (Save up for it, ADR-0093). A fund is reached only through its bill.';
COMMENT ON COLUMN bill_occurrences.fund_covered IS
    'What the bill''s fund paid of this payment, stored at payment and never more than it held.';
