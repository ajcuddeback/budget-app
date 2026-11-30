-- V43 — an envelope can repeat every month (ADR-0051, docs/features/envelopes.md).
--
-- A repeat is a series: what each month copies (name, category, amount), its first month, an
-- optional last month, and `filled_through`, the latest month it has been copied into. Each month's
-- copy is an ordinary `envelopes` row pointing at its series, with its own entries and remaining.
--
-- Additive and data-preserving. No series is created and no existing envelope is linked to one:
-- every existing envelope stays a single-month envelope and means exactly what it meant. Nothing is
-- guessed from names or amounts.
--
-- Migrations are APPEND-ONLY (ADR-0007). Fix a mistake here with a new migration, never an edit.

CREATE TABLE envelope_series (
    id              uuid           PRIMARY KEY,
    household_id    uuid           NOT NULL,
    name            text           NOT NULL,
    category_id     uuid,
    amount          numeric(19,4)  NOT NULL,
    -- Month labels, the first of the month, as `envelopes.period` is (ADR-0031).
    first_period    date           NOT NULL,
    -- The last month it repeats into; null while it goes on. May fall before first_period when a
    -- repeat is stopped before it began, which is a series that covers no month.
    last_period     date,
    -- The latest month copies have been written up to. A month at or before it that has no copy
    -- had one deleted on purpose, and is never refilled.
    filled_through  date           NOT NULL,
    created_at      timestamptz    NOT NULL DEFAULT now(),
    updated_at      timestamptz    NOT NULL DEFAULT now(),
    version         bigint         NOT NULL DEFAULT 0,

    CONSTRAINT fk_envelope_series_household
        FOREIGN KEY (household_id) REFERENCES households (id) ON DELETE CASCADE,

    CONSTRAINT fk_envelope_series_category
        FOREIGN KEY (category_id, household_id) REFERENCES categories (id, household_id)
        ON DELETE SET NULL (category_id),

    CONSTRAINT ck_envelope_series_name_length
        CHECK (length(btrim(name)) BETWEEN 1 AND 60 AND length(name) <= 60),

    CONSTRAINT ck_envelope_series_amount_not_negative
        CHECK (amount >= 0),

    CONSTRAINT ck_envelope_series_periods_first_of_month
        CHECK (date_part('day', first_period) = 1
               AND date_part('day', filled_through) = 1
               AND (last_period IS NULL OR date_part('day', last_period) = 1)),

    CONSTRAINT uq_envelope_series_id_household
        UNIQUE (id, household_id)
);

-- One repeat of a name at a time. Two repeating "Groceries" would fight over the same months.
CREATE UNIQUE INDEX ux_envelope_series_household_name_repeating
    ON envelope_series (household_id, lower(name))
    WHERE last_period IS NULL;

CREATE INDEX ix_envelope_series_household
    ON envelope_series (household_id, first_period);

CREATE INDEX ix_envelope_series_category_id
    ON envelope_series (category_id);

ALTER TABLE envelopes
    ADD COLUMN series_id uuid;

-- Deleting a series (only ever by deleting its household) leaves its copies as single envelopes.
ALTER TABLE envelopes
    ADD CONSTRAINT fk_envelopes_series
        FOREIGN KEY (series_id, household_id) REFERENCES envelope_series (id, household_id)
        ON DELETE SET NULL (series_id);

-- One copy of a series per month, whatever races. Also the series foreign key's own index.
CREATE UNIQUE INDEX ux_envelopes_series_period
    ON envelopes (series_id, period)
    WHERE series_id IS NOT NULL;

COMMENT ON TABLE envelope_series IS
    'A repeating envelope (ADR-0051): what each month copies. Months are copied in when looked at '
    'or planned, up to 24 months ahead, and never into a month at or before filled_through.';

COMMENT ON COLUMN envelopes.series_id IS
    'The repeat this envelope is one month of, or null for a single-month envelope.';
