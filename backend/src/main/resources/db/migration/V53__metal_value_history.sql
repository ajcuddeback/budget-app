-- V53: the value history of precious metals (#80, docs/features/assets.md, "Value history").
--
-- Two additive tables and one relaxed CHECK:
--
--   metal_price_readings  every spot price the server fetched, in full detail. metal_prices stays
--                         the one-row-a-day table the rest of the app reads; a reading older than
--                         a year is compressed into that day's row and deleted (scheduled job).
--   metal_entries         the dated Bought / Sold entries of a metal holding. A holding's quantity
--                         on a date is the sum of its entries up to then. assets.quantity stays,
--                         as the current total, kept in step by the application, so the previous
--                         release and every existing reader still work.
--
-- Upgrade: every existing metal holding gets ONE Bought entry of its current quantity, dated the
-- day it was created (read in the instance time zone, ADR-0053). Existing metal_prices rows are
-- the history before the upgrade; nothing is invented for metal_price_readings, which starts empty.
--
-- Migrations are APPEND-ONLY (ADR-0007). Fix a mistake here with a new migration, never an edit.

CREATE TABLE metal_price_readings (
    metal      text           NOT NULL,
    -- When the provider says the price was true. A second fetch of the same moment is one reading.
    taken_at   timestamptz    NOT NULL,
    -- Per troy ounce, in currency.
    price      numeric(19,4)  NOT NULL,
    currency   text           NOT NULL,
    -- When this server received it.
    fetched_at timestamptz    NOT NULL,
    CONSTRAINT pk_metal_price_readings
        PRIMARY KEY (metal, taken_at),
    CONSTRAINT ck_metal_price_readings_metal
        CHECK (metal IN ('GOLD', 'SILVER', 'PLATINUM', 'PALLADIUM')),
    CONSTRAINT ck_metal_price_readings_price
        CHECK (price > 0 AND price < 1000000),
    CONSTRAINT ck_metal_price_readings_currency
        CHECK (currency = 'USD')
);

-- The history reads "everything since", and the compression job reads "everything before".
CREATE INDEX ix_metal_price_readings_taken_at
    ON metal_price_readings (taken_at);

COMMENT ON TABLE metal_price_readings IS
    'Every accepted spot price, kept in full detail for one year and then compressed into the '
    'day''s last reading in metal_prices. Public market data, not household data: no household_id.';

CREATE TABLE metal_entries (
    id           uuid           PRIMARY KEY,
    household_id uuid           NOT NULL,
    asset_id     uuid           NOT NULL,
    kind         text           NOT NULL,
    entry_date   date           NOT NULL,
    -- In the holding's unit, like assets.quantity: the same six decimals.
    quantity     numeric(19,6)  NOT NULL,
    created_at   timestamptz    NOT NULL DEFAULT now(),
    updated_at   timestamptz    NOT NULL DEFAULT now(),
    CONSTRAINT fk_metal_entries_household
        FOREIGN KEY (household_id) REFERENCES households (id) ON DELETE CASCADE,
    CONSTRAINT fk_metal_entries_asset
        FOREIGN KEY (asset_id, household_id) REFERENCES assets (id, household_id)
        ON DELETE CASCADE,
    CONSTRAINT ck_metal_entries_kind
        CHECK (kind IN ('BOUGHT', 'SOLD')),
    CONSTRAINT ck_metal_entries_quantity
        CHECK (quantity > 0 AND quantity < 1000000000),
    CONSTRAINT ck_metal_entries_date
        CHECK (entry_date >= DATE '1900-01-01')
);

CREATE INDEX ix_metal_entries_household_asset_date
    ON metal_entries (household_id, asset_id, entry_date);

-- The composite foreign key leads with asset_id, and the cascade on deleting an asset looks entries
-- up by it.
CREATE INDEX ix_metal_entries_asset
    ON metal_entries (asset_id, household_id);

COMMENT ON TABLE metal_entries IS
    'Dated Bought and Sold entries of a metal holding, with no price. A holding''s quantity on a '
    'date is the sum of its entries up to then (Bought adds, Sold subtracts) and never goes below '
    'zero. assets.quantity is the current total, kept in step by the application.';

-- A holding may now be sold down to nothing, and keep its history. This only RELAXES the check
-- (> 0 becomes >= 0): every row that satisfied the old one satisfies the new one, and the previous
-- release, which never writes a zero, is unaffected.
ALTER TABLE assets
    DROP CONSTRAINT ck_assets_quantity,
    ADD CONSTRAINT ck_assets_quantity
        CHECK (quantity IS NULL OR (quantity >= 0 AND quantity < 1000000000));

-- The backfill: one Bought entry of today's quantity, dated the day the holding was created in
-- the instance's time zone (NULL, or a name PostgreSQL does not know, reads as UTC).
INSERT INTO metal_entries (id, household_id, asset_id, kind, entry_date, quantity)
SELECT gen_random_uuid(), a.household_id, a.id, 'BOUGHT',
       (a.created_at AT TIME ZONE z.name)::date, a.quantity
  FROM assets a
 CROSS JOIN (SELECT COALESCE((SELECT n.name
                                FROM instance_settings s
                                JOIN pg_timezone_names n ON n.name = s.time_zone
                               WHERE s.id = 1), 'UTC') AS name) z
 WHERE a.kind = 'PRECIOUS_METAL'
   AND a.quantity > 0;
