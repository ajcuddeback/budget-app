-- V78: a vehicle's estimated value, and its details from an optional VIN decode (#151, #63;
-- docs/features/assets.md "Vehicle value", ADR-0073).
--
--   assets            gains what a VEHICLE is (model year, make, model, trim, VIN), what was paid
--                     for it and when, and the depreciation estimate's settings: the yearly rate
--                     and the point the curve starts from. The estimate itself is switched on in
--                     assets.estimate (V77's column, shared with the home value index), which
--                     gains DEPRECIATION. NULL for every existing row and for every other kind.
--   asset_values      gains source ESTIMATE: a point of the depreciation curve, written by the
--                     server, one per asset per day. A valuation, never a ledger row.
--   instance_settings gains vin_lookup_enabled: whether a member may ask NHTSA's vPIC service to
--                     decode a VIN. Off by default (ADR-0016).
--
-- Upgrade: ADDITIVE ONLY. Nothing is backfilled. Every new column is NULL or false, so every
-- existing asset keeps its kind, valuation, value and history, and every existing value entry
-- keeps its source. The valuation check is not touched: an estimated vehicle stays MANUAL, so a
-- client a release behind keeps reading and editing it as before (a rename sends no valuation).
--
-- ck_asset_values_source is recreated with every source the chain allows: MANUAL (V57), BANK (V74),
-- INDEX (V77, the home value index) and ESTIMATE (here). Flyway runs V77 first; listing all four
-- explicitly keeps the check reviewable and is asserted by VehicleEstimateUpgradeIT.
--
-- Migrations are APPEND-ONLY (ADR-0007). Fix a mistake here with a new migration, never an edit.

-- ------------------------------------------------------------------------------------- assets

-- V77 added assets.estimate for the home value index; a vehicle's curve is the second estimate.
ALTER TABLE assets
    DROP CONSTRAINT ck_assets_estimate,
    ADD CONSTRAINT ck_assets_estimate
        CHECK (estimate IN ('HOUSE_PRICE_INDEX', 'DEPRECIATION'));

ALTER TABLE assets
    ADD COLUMN model_year            integer,
    ADD COLUMN vehicle_make          text,
    ADD COLUMN vehicle_model         text,
    ADD COLUMN vehicle_trim          text,
    -- Household data, stored only when a member saves it; shown masked to its last 6 characters.
    ADD COLUMN vehicle_vin           text,
    ADD COLUMN purchase_price        numeric(19,4),
    ADD COLUMN purchase_date         date,
    -- NULL: not said, and then inferred from the model year (ADR-0073).
    ADD COLUMN bought_new            boolean,
    -- A percentage a year: 15.0 is 15 %.
    ADD COLUMN estimate_rate         numeric(4,1),
    -- Where the curve starts: the purchase, or a value the household typed.
    ADD COLUMN estimate_from         text,
    ADD COLUMN estimate_start_value  numeric(19,4),
    ADD COLUMN estimate_start_date   date,
    ADD CONSTRAINT ck_assets_model_year
        CHECK (model_year IS NULL OR model_year BETWEEN 1900 AND 2100),
    ADD CONSTRAINT ck_assets_vehicle_text
        CHECK ((vehicle_make IS NULL OR length(btrim(vehicle_make)) BETWEEN 1 AND 60)
           AND (vehicle_model IS NULL OR length(btrim(vehicle_model)) BETWEEN 1 AND 60)
           AND (vehicle_trim IS NULL OR length(btrim(vehicle_trim)) BETWEEN 1 AND 60)),
    -- 17 characters, digits and capitals without I, O or Q (ISO 3779).
    ADD CONSTRAINT ck_assets_vehicle_vin
        CHECK (vehicle_vin IS NULL OR vehicle_vin ~ '^[A-HJ-NPR-Z0-9]{17}$'),
    ADD CONSTRAINT ck_assets_purchase_price
        CHECK (purchase_price IS NULL OR purchase_price >= 0),
    ADD CONSTRAINT ck_assets_estimate_rate
        CHECK (estimate_rate IS NULL OR estimate_rate BETWEEN 5 AND 40),
    ADD CONSTRAINT ck_assets_estimate_from
        CHECK (estimate_from IS NULL OR estimate_from IN ('PURCHASE', 'VALUE')),
    ADD CONSTRAINT ck_assets_estimate_start_value
        CHECK (estimate_start_value IS NULL OR estimate_start_value > 0),
    -- A depreciation estimate is a manually valued vehicle's, bought at a known price on a known
    -- day, and knows its whole curve. ck_assets_house_price_index (V77) is the home's twin.
    ADD CONSTRAINT ck_assets_depreciation
        CHECK (estimate IS DISTINCT FROM 'DEPRECIATION'
               OR (kind = 'VEHICLE' AND valuation = 'MANUAL'
                   AND purchase_price IS NOT NULL AND purchase_date IS NOT NULL
                   AND estimate_rate IS NOT NULL AND estimate_from IS NOT NULL
                   AND estimate_start_value IS NOT NULL AND estimate_start_date IS NOT NULL)),
    -- Only a vehicle has any of it.
    ADD CONSTRAINT ck_assets_vehicle_facts
        CHECK (kind = 'VEHICLE'
               OR (model_year IS NULL AND vehicle_make IS NULL AND vehicle_model IS NULL
                   AND vehicle_trim IS NULL AND vehicle_vin IS NULL AND purchase_price IS NULL
                   AND purchase_date IS NULL AND bought_new IS NULL
                   AND estimate IS DISTINCT FROM 'DEPRECIATION'
                   AND estimate_rate IS NULL AND estimate_from IS NULL
                   AND estimate_start_value IS NULL AND estimate_start_date IS NULL));

-- The estimate job reads only the vehicles that are estimated, across every household.
CREATE INDEX ix_assets_estimate_depreciation ON assets (id) WHERE estimate = 'DEPRECIATION';

COMMENT ON COLUMN assets.estimate IS
    'Which estimate keeps this asset''s value, or NULL for none: HOUSE_PRICE_INDEX (#150) or '
    'DEPRECIATION, a vehicle''s curve (#151). Typing a value that differs from the current one '
    'turns it off until a member turns it back on (#63).';
COMMENT ON COLUMN assets.vehicle_vin IS
    'The VIN, if a member saved it. Household data: never logged, returned only as its last 6 '
    'characters, and sent to NHTSA only when a member taps Look up with the lookup switched on.';

-- ------------------------------------------------------------------------------ value entries

ALTER TABLE asset_values
    DROP CONSTRAINT ck_asset_values_source,
    ADD CONSTRAINT ck_asset_values_source
        CHECK (source IN ('MANUAL', 'BANK', 'INDEX', 'ESTIMATE'));

-- One curve point per asset per day. A typed value keeps its own ux_asset_values_manual_day (V57);
-- the server never writes a point on a day that has one, so a typed value always wins its day.
CREATE UNIQUE INDEX ux_asset_values_estimate_day
    ON asset_values (asset_id, value_as_of)
    WHERE source = 'ESTIMATE';

COMMENT ON COLUMN asset_values.source IS
    'Where the entry came from: MANUAL, typed by the household; BANK, an investment''s market value '
    'recorded by a bank sync (#99); INDEX, a home value index (#150); ESTIMATE, a point of a '
    'vehicle''s depreciation curve (#151). A valuation, never a ledger row.';

-- ------------------------------------------------------------------------- instance settings

ALTER TABLE instance_settings
    ADD COLUMN vin_lookup_enabled boolean NOT NULL DEFAULT false;

COMMENT ON COLUMN instance_settings.vin_lookup_enabled IS
    'Whether a member may ask NHTSA''s vPIC service to decode a VIN (#151). Off by default; only '
    'the VIN is sent, and only when a member taps Look up (ADR-0073).';
