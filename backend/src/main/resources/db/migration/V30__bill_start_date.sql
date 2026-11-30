-- V30 — a bill starts on a date (docs/features/bills-and-income.md, "A bill starts on a date").
--
-- A bill projects no occurrence before its start date. A fortnightly bill's anchor is its first
-- payment, but the projection read the anchor as a phase only, so a fortnightly bill set up in
-- November to count from 24 December also fell due in November and on 10 December.
--
-- Additive and data-preserving:
--
--   * every existing bill gets no start date and projects exactly as before, except
--   * a fortnightly bill whose anchor is still in the future, which takes the anchor as its start:
--     its occurrences before the anchor are the ones it was never due on;
--   * no occurrence row is touched. One recorded before a start date (paid, skipped or linked) is
--     still listed and counted, and the application marks it as recorded before the start.
--
-- No range CHECK: the API keeps the date within 1900–9999 (CalendarRange), as for income.
--
-- Migrations are APPEND-ONLY (ADR-0007). Fix a mistake here with a new migration, never an edit.

ALTER TABLE bills ADD COLUMN start_date date;

UPDATE bills
   SET start_date = anchor_date
 WHERE schedule = 'FORTNIGHTLY'
   AND anchor_date > CURRENT_DATE;

COMMENT ON COLUMN bills.start_date IS
    'The first day an occurrence can fall on; null when the bill has always applied. A fortnightly '
    'bill''s is never before its anchor once its schedule is written.';
