-- V102 -- a bill or an income source that repeats every few months (#210,
-- docs/features/bills-and-income.md, "Every few months").
--
-- A new schedule value, EVERY_N_MONTHS, on both tables: every 2-11 months, counted from its first due
-- date. The first due date is stored in the existing anchor_date column, as ONE_TIME's date is; the
-- month count is a new nullable column, every_months, which is NULL on every other kind.
--
-- Additive and data-preserving. The new column is NULL on every existing row. The two CHECK
-- constraints on each table are widened by one case; the six existing cases are written out exactly
-- as V58 wrote them, so every row that satisfied the old constraints satisfies the new ones and
-- re-adding them cannot fail. A separate CHECK ties every_months to the new kind and holds it to
-- 2-11; every existing row has neither, so it holds too. No row is updated.
--
-- A release that has not heard of the column never reads it, and never writes the new kind.
--
-- Migrations are APPEND-ONLY (ADR-0007). Fix a mistake here with a new migration, never an edit.

ALTER TABLE bills ADD COLUMN every_months smallint;

ALTER TABLE bills DROP CONSTRAINT ck_bills_schedule;
ALTER TABLE bills DROP CONSTRAINT ck_bills_schedule_parameters;

ALTER TABLE bills
    ADD CONSTRAINT ck_bills_schedule
        CHECK (schedule IN
               ('MONTHLY', 'YEARLY', 'WEEKLY', 'FORTNIGHTLY', 'IRREGULAR', 'ONE_TIME',
                'EVERY_N_MONTHS')),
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
                WHEN 'ONE_TIME' THEN
                    anchor_date IS NOT NULL AND day_of_month IS NULL
                    AND schedule_month IS NULL AND day_of_week IS NULL
                -- The first due date, and the month count below; nothing else.
                WHEN 'EVERY_N_MONTHS' THEN
                    anchor_date IS NOT NULL AND day_of_month IS NULL
                    AND schedule_month IS NULL AND day_of_week IS NULL
                ELSE false
            END
        ),
    -- The count belongs to the new kind and only to it. 1 is monthly and 12 yearly.
    ADD CONSTRAINT ck_bills_every_months
        CHECK (
            (schedule = 'EVERY_N_MONTHS') = (every_months IS NOT NULL)
            AND (every_months IS NULL OR every_months BETWEEN 2 AND 11)
        );

ALTER TABLE income_sources ADD COLUMN every_months smallint;

ALTER TABLE income_sources DROP CONSTRAINT ck_income_sources_schedule;
ALTER TABLE income_sources DROP CONSTRAINT ck_income_sources_schedule_parameters;

ALTER TABLE income_sources
    ADD CONSTRAINT ck_income_sources_schedule
        CHECK (schedule IN
               ('MONTHLY', 'YEARLY', 'WEEKLY', 'FORTNIGHTLY', 'IRREGULAR', 'ONE_TIME',
                'EVERY_N_MONTHS')),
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
                WHEN 'EVERY_N_MONTHS' THEN
                    anchor_date IS NOT NULL AND day_of_month IS NULL
                    AND schedule_month IS NULL AND day_of_week IS NULL
                ELSE false
            END
        ),
    ADD CONSTRAINT ck_income_sources_every_months
        CHECK (
            (schedule = 'EVERY_N_MONTHS') = (every_months IS NOT NULL)
            AND (every_months IS NULL OR every_months BETWEEN 2 AND 11)
        );
