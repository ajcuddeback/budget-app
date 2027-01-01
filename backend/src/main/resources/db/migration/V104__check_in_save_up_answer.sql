-- V104 -- the weekly check-in's saving-up item (#212, ADR-0093, save-up-bills.md, D14).
--
-- Step 3 offers a bill that is saving up and still has part of this month's share to set aside:
-- key save.<billId>.<yyyy-mm>, answered SET_ASIDE (with the account the money comes from) or LEAVE.
-- Its subject is the bill and the month (bill_id, due_date = the first of the month). At
-- completion the remainder is recomputed under the bill's and the fund's locks and written to
-- amount, so the summary can say what was set aside; amount stays NULL when nothing was.
--
-- Additive and data-preserving. Three CHECKs are widened by exactly one case each, written out as
-- V20 and V56 wrote them plus the new one, so every existing row satisfies them; one new CHECK and
-- one partial unique index apply to the new kind only, which no existing row has. No row changes.
--
-- Migrations are APPEND-ONLY (ADR-0007). Fix a mistake here with a new migration, never an edit.

ALTER TABLE check_in_answers DROP CONSTRAINT ck_check_in_answers_item_kind;
ALTER TABLE check_in_answers DROP CONSTRAINT ck_check_in_answers_choice;
ALTER TABLE check_in_answers DROP CONSTRAINT ck_check_in_answers_account;

ALTER TABLE check_in_answers
    ADD CONSTRAINT ck_check_in_answers_item_kind
        CHECK (item_kind IN
               ('OVERDUE_BILL', 'UNUSUAL_CHARGE', 'CATEGORIZE', 'BILL_CHARGE', 'ALLOCATION',
                'SAVE_UP')),
    ADD CONSTRAINT ck_check_in_answers_choice
        CHECK (choice IN ('MARK_PAID', 'SKIP', 'PREPAID', 'CATEGORY', 'ATTACH', 'NOT_A_BILL',
                          'LEAVE', 'DEBT', 'GOAL', 'ROLL_OVER', 'SET_ASIDE')),
    ADD CONSTRAINT ck_check_in_answers_account
        CHECK (account_id IS NULL
               OR (item_kind = 'ALLOCATION' AND choice IN ('DEBT', 'GOAL'))
               OR (item_kind = 'SAVE_UP' AND choice = 'SET_ASIDE')),
    ADD CONSTRAINT ck_check_in_answers_save_up
        CHECK (item_kind <> 'SAVE_UP' OR (
            choice IN ('SET_ASIDE', 'LEAVE')
            AND bill_id IS NOT NULL AND due_date IS NOT NULL
            AND extract(day FROM due_date) = 1
            AND transaction_id IS NULL AND category_id IS NULL
            AND goal_id IS NULL AND debt_id IS NULL
            AND NOT remember AND NOT record_debt_payment AND NOT by_rule
            AND ((choice = 'SET_ASIDE') = (account_id IS NOT NULL))
            AND (amount IS NULL OR (choice = 'SET_ASIDE' AND amount > 0))));

-- One answer per bill and month.
CREATE UNIQUE INDEX ux_check_in_answers_save_up_item
    ON check_in_answers (check_in_id, bill_id, due_date)
    WHERE item_kind = 'SAVE_UP';
