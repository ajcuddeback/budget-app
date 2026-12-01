-- V46 — an envelope entry follows its transaction's date (docs/features/money-flow.md, "Linked
-- pairs").
--
-- Until now an entry put in an envelope from a transaction that already existed kept the date it
-- was filed with when the transaction's date was later changed. The application now moves the
-- entry with the transaction from here on.
--
-- This migration rewrites NOTHING. An entry's own date may have been chosen on purpose when it was
-- put in the envelope, and nothing stored tells that apart from a date left behind by a later
-- edit: `updated_at` moves on any edit of the transaction (clearing, reconciling, a note), and
-- `created_at` is set by the application on each row, so the two rows of one save are not
-- provably the same save. Guessing would change what a household recorded. It only counts the
-- entries whose date differs from their transaction's, so the figure is in the start-up log.
--
-- No column or table changes. Migrations are APPEND-ONLY (ADR-0007). Fix a mistake here with a new
-- migration, never an edit.

DO $$
DECLARE
    differing integer;
BEGIN
    SELECT count(*) INTO differing
    FROM envelope_entries n
    JOIN transactions t ON t.id = n.transaction_id AND t.household_id = n.household_id
    WHERE n.date <> t.date;

    RAISE NOTICE 'V46: % envelope entries are dated differently from their transaction; none changed',
                 differing;
END
$$;
