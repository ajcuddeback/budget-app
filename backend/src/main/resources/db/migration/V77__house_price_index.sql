-- V77: a home can follow the FHFA House Price Index (#150, #63; docs/features/assets.md
-- "Home value from the house price index", ADR-0072).
--
-- A home (a PROPERTY asset) may follow the estimate HOUSE_PRICE_INDEX: its latest typed value,
-- times the index's change since that value's quarter, for the state or metro area picked. The
-- estimates are value entries with source INDEX, dated at the end of each quarter the index covers,
-- so value history, net worth and its history read them as they read any value entry.
--
--   house_price_index_places   each state and metro area the stored index covers, by FHFA's id.
--   house_price_index_values   the index, one row per area, series and quarter.
--   house_price_index_refresh  one row: when the server last tried to download the index, and
--                              when it last stored one.
--
-- The three tables are public statistics, not household data: no household_id, as metal_prices.
-- They stay empty while instance_settings.house_price_index_enabled is off.
--
-- Upgrade: ADDITIVE ONLY. Nothing is backfilled. Every existing asset keeps its valuation, value and
-- history; the new asset columns are null, every existing value entry keeps its source, and the
-- switch starts off. Every check below only widens or adds. The previous release never writes an
-- estimate or an INDEX entry and never reads the new tables or columns; it reads an INDEX entry as
-- a value like any other.
--
-- Migrations are APPEND-ONLY (ADR-0007). Fix a mistake here with a new migration, never an edit.

-- ------------------------------------------------------------------------------------ assets

-- A home stays valued MANUAL: its value is its latest entry, typed or estimated. estimate says
-- which automatic estimate adds entries to it, so a client that knows nothing of estimates, and
-- sends valuation MANUAL as it always has, changes nothing (ADR-0072). V78 widens the check.
ALTER TABLE assets
    ADD COLUMN estimate varchar(32),
    ADD CONSTRAINT ck_assets_estimate
        CHECK (estimate IN ('HOUSE_PRICE_INDEX'));

-- The area a home follows, kept when it stops following so turning it back on offers the same
-- area. index_series is the FHFA series chosen for the home's starting value (ADR-0072).
ALTER TABLE assets
    ADD COLUMN index_area      text,
    ADD COLUMN index_place_id  text,
    ADD COLUMN index_series    text,
    -- The last refresh moved the estimate further than the sanity bound allows, so the estimates
    -- already recorded were kept. Cleared by the next refresh that passes, or by starting again.
    ADD COLUMN index_held_back boolean NOT NULL DEFAULT false,
    ADD CONSTRAINT ck_assets_index_area
        CHECK (index_area IS NULL OR index_area IN ('STATE', 'METRO')),
    ADD CONSTRAINT ck_assets_index_series
        CHECK (index_series IS NULL OR index_series IN ('PURCHASE_ONLY', 'ALL_TRANSACTIONS')),
    ADD CONSTRAINT ck_assets_index_place_id
        CHECK (index_place_id IS NULL
               OR (index_area = 'STATE' AND index_place_id ~ '^[A-Z]{2}$')
               OR (index_area = 'METRO' AND index_place_id ~ '^[0-9]{5}$')),
    -- The three travel together, and only a home has them.
    ADD CONSTRAINT ck_assets_index_facts
        CHECK ((index_area IS NULL AND index_place_id IS NULL AND index_series IS NULL)
               OR (kind = 'PROPERTY'
                   AND index_area IS NOT NULL
                   AND index_place_id IS NOT NULL
                   AND index_series IS NOT NULL)),
    ADD CONSTRAINT ck_assets_house_price_index
        CHECK (estimate IS DISTINCT FROM 'HOUSE_PRICE_INDEX'
               OR (kind = 'PROPERTY' AND valuation = 'MANUAL' AND index_area IS NOT NULL));

COMMENT ON COLUMN assets.index_area IS
    'A home following the house price index: STATE or METRO, with index_place_id (ADR-0072).';

-- The refresh walks the homes that follow the index, across households.
CREATE INDEX ix_assets_house_price_index
    ON assets (household_id)
    WHERE estimate = 'HOUSE_PRICE_INDEX';

-- ------------------------------------------------------------------------------ value entries

-- V74's list, plus INDEX. V78 (vehicle values) widens it again and keeps INDEX.
ALTER TABLE asset_values
    DROP CONSTRAINT ck_asset_values_source,
    ADD CONSTRAINT ck_asset_values_source CHECK (source IN ('MANUAL', 'BANK', 'INDEX'));

-- One estimate per home per day: each is dated at the end of the quarter it comes from.
CREATE UNIQUE INDEX ux_asset_values_index_day
    ON asset_values (asset_id, value_as_of)
    WHERE source = 'INDEX';

COMMENT ON COLUMN asset_values.source IS
    'Where the entry came from: MANUAL, typed by the household; BANK, an investment''s market value '
    'recorded by a bank sync (#99); INDEX, a home''s estimate from the house price index (#150). '
    'A valuation, never a ledger row.';

-- ------------------------------------------------------------------------- instance settings

ALTER TABLE instance_settings
    ADD COLUMN house_price_index_enabled boolean NOT NULL DEFAULT false;

COMMENT ON COLUMN instance_settings.house_price_index_enabled IS
    'Whether the server downloads the FHFA House Price Index, a public file, once a month. Nothing '
    'about the household is sent. Off by default (ADR-0072).';

-- ------------------------------------------------------------------------------ the index

CREATE TABLE house_price_index_places (
    area        text         NOT NULL,
    -- FHFA's id: a state's postal code, or a metro area's five-digit CBSA code.
    place_id    text         NOT NULL,
    name        text         NOT NULL,
    created_at  timestamptz  NOT NULL DEFAULT now(),
    updated_at  timestamptz  NOT NULL DEFAULT now(),
    CONSTRAINT pk_house_price_index_places
        PRIMARY KEY (area, place_id),
    CONSTRAINT ck_house_price_index_places_area
        CHECK (area IN ('STATE', 'METRO')),
    CONSTRAINT ck_house_price_index_places_place_id
        CHECK ((area = 'STATE' AND place_id ~ '^[A-Z]{2}$')
               OR (area = 'METRO' AND place_id ~ '^[0-9]{5}$')),
    CONSTRAINT ck_house_price_index_places_name
        CHECK (char_length(name) BETWEEN 1 AND 100)
);

CREATE TABLE house_price_index_values (
    area         text           NOT NULL,
    place_id     text           NOT NULL,
    series       text           NOT NULL,
    year         smallint       NOT NULL,
    quarter      smallint       NOT NULL,
    -- Not seasonally adjusted. An index, not money: 100 in the series' base period.
    index_value  numeric(12,4)  NOT NULL,
    created_at   timestamptz    NOT NULL DEFAULT now(),
    updated_at   timestamptz    NOT NULL DEFAULT now(),
    CONSTRAINT pk_house_price_index_values
        PRIMARY KEY (area, place_id, series, year, quarter),
    CONSTRAINT fk_house_price_index_values_place
        FOREIGN KEY (area, place_id)
        REFERENCES house_price_index_places (area, place_id) ON DELETE CASCADE,
    CONSTRAINT ck_house_price_index_values_series
        CHECK (series IN ('PURCHASE_ONLY', 'ALL_TRANSACTIONS')),
    CONSTRAINT ck_house_price_index_values_year
        CHECK (year BETWEEN 1970 AND 2200),
    CONSTRAINT ck_house_price_index_values_quarter
        CHECK (quarter BETWEEN 1 AND 4),
    CONSTRAINT ck_house_price_index_values_index
        CHECK (index_value > 0 AND index_value < 100000)
);

COMMENT ON TABLE house_price_index_values IS
    'The FHFA House Price Index by quarter, for states and metro areas. Public statistics, not '
    'household data. Each download replaces a series only when it passes the checks (ADR-0072).';

CREATE TABLE house_price_index_refresh (
    id          smallint     NOT NULL,
    -- The last download tried, whatever came of it.
    tried_at    timestamptz,
    -- The last download that was stored.
    loaded_at   timestamptz,
    -- Set when the administrator switches the index on, so the first download does not wait a month.
    due_at      timestamptz,
    created_at  timestamptz  NOT NULL DEFAULT now(),
    updated_at  timestamptz  NOT NULL DEFAULT now(),
    CONSTRAINT pk_house_price_index_refresh
        PRIMARY KEY (id),
    CONSTRAINT ck_house_price_index_refresh_single_row
        CHECK (id = 1)
);

INSERT INTO house_price_index_refresh (id) VALUES (1);
