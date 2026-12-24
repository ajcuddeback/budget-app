-- V71 — a bill ends on a date (#85, docs/features/bills-and-income.md, "A bill ends on a date").
--
-- A bill projects no occurrence after its end date: "the gym stops in June". Unlike retiring, which
-- stops the bill at once and hides every occurrence nobody recorded, an end date keeps every
-- occurrence on or before it, the past included, and the bill reads as ended once the day has gone.
-- "Ended" is derived from the date on every read, never stored, because a stored flag would need a
-- job to become true (ADR-0032).
--
-- Additive and data-preserving:
--
--   * every existing bill gets no end date and projects exactly as before;
--   * no occurrence row is touched. One recorded after an end date (paid, skipped or linked) is
--     still listed and counted, and the application marks it as recorded after the end.
--
-- No range CHECK: the API keeps the date within 1900–9999 (CalendarRange), as for the start date.
-- The ordering CHECK is a backstop: the service refuses an end before the start with a 400 first.
--
-- Migrations are APPEND-ONLY (ADR-0007). Fix a mistake here with a new migration, never an edit.

ALTER TABLE bills ADD COLUMN end_date date;

ALTER TABLE bills
    ADD CONSTRAINT ck_bills_end_after_start
        CHECK (start_date IS NULL OR end_date IS NULL OR end_date >= start_date);

COMMENT ON COLUMN bills.end_date IS
    'The last day an occurrence can fall on; null when the bill goes on. Not retiring: the bill '
    'stays active and keeps its occurrences up to and including this day.';
