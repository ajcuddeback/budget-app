-- V58 -- a one-time bill and a one-time income source (#104, docs/features/bills-and-income.md,
-- "One-time income and bills").
--
-- A new schedule value, ONE_TIME, on both tables. Its date is stored in the existing anchor_date
-- column: no new column, so no row of any release before this one changes or is read differently.
--
-- Additive and data-preserving: the two CHECK constraints on each table are widened by one case.
-- The five existing cases are written out exactly as V14 wrote them, so every row that satisfied
-- the old constraints satisfies the new ones and re-adding them cannot fail. No row is updated.
--
-- Migrations are APPEND-ONLY (ADR-0007). Fix a mistake here with a new migration, never an edit.

ALTER TABLE bills DROP CONSTRAINT ck_bills_schedule;
ALTER TABLE bills DROP CONSTRAINT ck_bills_schedule_parameters;

ALTER TABLE bills
    ADD CONSTRAINT ck_bills_schedule
        CHECK (schedule IN
               ('MONTHLY', 'YEARLY', 'WEEKLY', 'FORTNIGHTLY', 'IRREGULAR', 'ONE_TIME')),
    ADD CONSTRAINT ck_bills_schedule_parameters
        CHECK (
            CASE schedule
                WHEN 'MONTHLY' THEN
                    day_of_month IS NOT NULL AND schedule_month IS NULL
                    AND day_of_week IS NULL AND anchor_date IS NULL
                WHEN 'YEARLY' THEN
                    day_of_month IS NOT NULL AND schedule_month IS NOT NULL
                    AND day_of_week IS NULL AND anchor_date IS NULL
                WHEN 'WEEKLY' THEN
                    day_of_week IS NOT NULL AND day_of_month IS NULL
                    AND schedule_month IS NULL AND anchor_date IS NULL
                WHEN 'FORTNIGHTLY' THEN
                    day_of_week IS NOT NULL AND anchor_date IS NOT NULL
                    AND day_of_month IS NULL AND schedule_month IS NULL
                WHEN 'IRREGULAR' THEN
                    day_of_month IS NULL AND schedule_month IS NULL
                    AND day_of_week IS NULL AND anchor_date IS NULL
                -- The one date it falls on, and nothing else.
                WHEN 'ONE_TIME' THEN
                    anchor_date IS NOT NULL AND day_of_month IS NULL
                    AND schedule_month IS NULL AND day_of_week IS NULL
                ELSE false
            END
        );

ALTER TABLE income_sources DROP CONSTRAINT ck_income_sources_schedule;
ALTER TABLE income_sources DROP CONSTRAINT ck_income_sources_schedule_parameters;

ALTER TABLE income_sources
    ADD CONSTRAINT ck_income_sources_schedule
        CHECK (schedule IN
               ('MONTHLY', 'YEARLY', 'WEEKLY', 'FORTNIGHTLY', 'IRREGULAR', 'ONE_TIME')),
    ADD CONSTRAINT ck_income_sources_schedule_parameters
        CHECK (
            CASE schedule
                WHEN 'MONTHLY' THEN
                    day_of_month IS NOT NULL AND schedule_month IS NULL
                    AND day_of_week IS NULL AND anchor_date IS NULL
                WHEN 'YEARLY' THEN
                    day_of_month IS NOT NULL AND schedule_month IS NOT NULL
                    AND day_of_week IS NULL AND anchor_date IS NULL
                WHEN 'WEEKLY' THEN
                    day_of_week IS NOT NULL AND day_of_month IS NULL
                    AND schedule_month IS NULL AND anchor_date IS NULL
                WHEN 'FORTNIGHTLY' THEN
                    day_of_week IS NOT NULL AND anchor_date IS NOT NULL
                    AND day_of_month IS NULL AND schedule_month IS NULL
                WHEN 'IRREGULAR' THEN
                    day_of_month IS NULL AND schedule_month IS NULL
                    AND day_of_week IS NULL AND anchor_date IS NULL
                WHEN 'ONE_TIME' THEN
                    anchor_date IS NOT NULL AND day_of_month IS NULL
                    AND schedule_month IS NULL AND day_of_week IS NULL
                ELSE false
            END
        );
