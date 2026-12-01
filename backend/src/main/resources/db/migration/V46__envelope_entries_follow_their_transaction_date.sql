-- V46 — an envelope entry follows its transaction's date (docs/features/money-flow.md, "Linked
-- pairs").
--
-- Until now an entry put in an envelope from a transaction that already existed kept the date it
-- was filed with when the transaction's date was later changed, and stayed in the old month's
-- envelope. The application now moves the entry with the transaction. This brings the entries
-- that were left behind into step, and only those it can tell were left behind:
--
--   * the entry's date is not its transaction's, and the transaction has been edited since the
--     entry was last touched (so a date somebody set on the entry itself is never overwritten);
--   * the transaction is spending, so it is a purchase the entry can mirror.
--
-- Such an entry takes its transaction's date. When that date falls outside its envelope's month,
-- it moves to the same envelope in the transaction's month: the same repeat, else the unarchived
-- envelope of the same name and category. Where there is no such envelope, the entry is left as it
-- is and counted in the migration's log. Amounts are never changed here: an entry's amount may
-- have been set apart from its transaction on purpose, and a migration cannot tell.
--
-- Additive and data-preserving: no column or table changes, no row is deleted, and every row it
-- touches has its version bumped. Migrations are APPEND-ONLY (ADR-0007). Fix a mistake here with a
-- new migration, never an edit.

DO $$
DECLARE
    brought_in_step integer;
    left_as_found   integer;
BEGIN
    WITH behind AS (
        SELECT n.id AS entry_id,
               t.date AS transaction_date,
               CASE
                   WHEN e.period = date_trunc('month', t.date)::date THEN e.id
                   ELSE (
                       SELECT x.id
                       FROM envelopes x
                       WHERE x.household_id = e.household_id
                         AND x.period = date_trunc('month', t.date)::date
                         AND NOT x.archived
                         AND ((e.series_id IS NOT NULL AND x.series_id = e.series_id)
                              OR (lower(btrim(x.name)) = lower(btrim(e.name))
                                  AND x.category_id IS NOT DISTINCT FROM e.category_id))
                       ORDER BY (x.series_id IS NOT DISTINCT FROM e.series_id
                                 AND e.series_id IS NOT NULL) DESC, x.id
                       LIMIT 1)
               END AS target_id
        FROM envelope_entries n
        JOIN transactions t
          ON t.id = n.transaction_id AND t.household_id = n.household_id
        JOIN envelopes e
          ON e.id = n.envelope_id AND e.household_id = n.household_id
        WHERE n.date <> t.date
          AND t.amount < 0
          AND n.updated_at < t.updated_at
    ),
    moved AS (
        UPDATE envelope_entries n
        SET date = b.transaction_date,
            envelope_id = b.target_id,
            version = n.version + 1,
            updated_at = now()
        FROM behind b
        WHERE n.id = b.entry_id
          AND b.target_id IS NOT NULL
        RETURNING 1
    )
    SELECT (SELECT count(*) FROM moved),
           (SELECT count(*) FROM behind WHERE target_id IS NULL)
    INTO brought_in_step, left_as_found;

    RAISE NOTICE 'V46: % envelope entries brought in step with their transaction, % left as found'
                 ' (no envelope to follow into)', brought_in_step, left_as_found;
END
$$;
