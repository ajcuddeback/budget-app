-- V63: an overdue bill answered MARK_PAID can remember HOW it was paid (#115, ADR-0045).
--
-- The weekly check-in's overdue-bill answer is a draft applied at Finish. MARK_PAID alone marks the
-- occurrence paid. It may now also say either
--
--   paid_from_account_id   "I paid it from this account": Finish records the spending transaction
--                          in that account, as a bill's "Paid from" does (V22).
--   linked_transaction_id  "That charge was it": Finish links the occurrence to an existing
--                          transaction and records nothing new.
--
-- Never both (one answer, one way of having paid), and neither unless the answer is an overdue
-- bill marked paid.
--
-- NAME: the obvious name, transaction_id, is taken. V20 gave every answer a transaction_id, the
-- SUBJECT of an unusual-charge / categorize / bill-charge answer, and ck_check_in_answers_overdue_bill
-- requires it NULL for an overdue bill. This is a different thing (the TARGET of a MARK_PAID), so it
-- gets its own column rather than overloading the subject one and loosening that check.
--
-- ON DELETE
--   paid_from_account_id   CASCADE, as V56's account_id and every other reference an answer carries
--                          (V20): an answer naming an account that is gone means nothing, and the
--                          basis tells the draft. SET NULL would quietly turn "record it from
--                          Checking" into a bare MARK_PAID that records nothing, at Finish. Deleting
--                          an account is already refused while it has transactions
--                          (AccountService.delete), but a draft names accounts that have none yet,
--                          so the foreign key still has to say what happens.
--   linked_transaction_id  CASCADE too, for the same reason: a MARK_PAID that names a charge which is
--                          gone means nothing, and SET NULL would quietly turn "that charge was it"
--                          into a bare MARK_PAID that marks the bill paid with nothing behind it, the
--                          silent fallback #115 removes. Dropping the answer returns the item to
--                          unanswered, the safer failure.
--
-- Additive and data-preserving. Two nullable columns; every existing row gets NULL in both, which is
-- exactly what every existing answer meant (a MARK_PAID recorded no payment detail). Nothing is
-- backfilled. A release that has not heard of the columns never reads them.
--
-- Migrations are APPEND-ONLY (ADR-0007). Fix a mistake here with a new migration, never an edit.

ALTER TABLE check_in_answers
    ADD COLUMN paid_from_account_id uuid,
    ADD COLUMN linked_transaction_id uuid;

ALTER TABLE check_in_answers
    ADD CONSTRAINT fk_check_in_answers_paid_from_account
        FOREIGN KEY (paid_from_account_id, household_id) REFERENCES accounts (id, household_id)
        ON DELETE CASCADE;

ALTER TABLE check_in_answers
    ADD CONSTRAINT fk_check_in_answers_linked_transaction
        FOREIGN KEY (linked_transaction_id, household_id) REFERENCES transactions (id, household_id)
        ON DELETE CASCADE;

-- Only an overdue bill marked paid takes either, and never both.
ALTER TABLE check_in_answers
    ADD CONSTRAINT ck_check_in_answers_paid_how
        CHECK ((paid_from_account_id IS NULL AND linked_transaction_id IS NULL)
               OR (item_kind = 'OVERDUE_BILL' AND choice = 'MARK_PAID'
                   AND (paid_from_account_id IS NULL OR linked_transaction_id IS NULL)));

-- Every foreign key indexed (database-style.md): the account cascade and the transaction cascade
-- would otherwise each scan this table. Partial, because most answers carry neither.
CREATE INDEX ix_check_in_answers_paid_from_account
    ON check_in_answers (paid_from_account_id)
    WHERE paid_from_account_id IS NOT NULL;

CREATE INDEX ix_check_in_answers_linked_transaction
    ON check_in_answers (linked_transaction_id)
    WHERE linked_transaction_id IS NOT NULL;

COMMENT ON COLUMN check_in_answers.paid_from_account_id IS
    'MARK_PAID on an overdue bill only: the account Finish records the payment from. NULL records nothing new (#115).';
COMMENT ON COLUMN check_in_answers.linked_transaction_id IS
    'MARK_PAID on an overdue bill only: the existing transaction Finish links the occurrence to. Never set with paid_from_account_id. Deleting that transaction deletes the answer (#115).';
