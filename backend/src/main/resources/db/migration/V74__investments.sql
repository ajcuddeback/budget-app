-- V74: investments (#99, docs/features/assets.md "Investments", ADR-0071).
--
-- An investment is an asset of the new kind INVESTMENT. It holds positions (a ticker and a
-- quantity, with dated Bought and Sold entries, as a metal holding has since V53) and one cash
-- line, and is valued either from its value entries (MANUAL, as a home; an entry may now come from
-- a bank sync, source BANK) or from its holdings (HOLDINGS, new): quantity on the day x price on
-- the day.
--
--   investment_positions  one per ticker per investment, plus at most one CASH line. quantity is
--                         the current total of its entries, kept in step by the application, as
--                         assets.quantity is for a metal.
--   investment_entries    dated Bought / Sold entries of a position. No price, no money: an entry
--                         records shares, never a purchase.
--   investment_prices     a price per share a member typed (MANUAL) or the bank reported (BANK),
--                         one per position per day per source.
--   security_prices       the opt-in feed's closing prices, one per ticker per day. Public market
--                         data, not household data: no household_id, like metal_prices.
--
-- Upgrade: ADDITIVE ONLY. Nothing is backfilled. Every check below only widens or adds; every
-- existing row satisfies it and keeps meaning what it meant: every asset keeps its kind, valuation,
-- value and history, every existing value entry is MANUAL, and investment prices start off. The
-- previous release never writes INVESTMENT, HOLDINGS or BANK and never reads the new tables.
--
-- Migrations are APPEND-ONLY (ADR-0007). Fix a mistake here with a new migration, never an edit.

-- ------------------------------------------------------------------------------------ assets

ALTER TABLE assets
    DROP CONSTRAINT ck_assets_kind,
    ADD CONSTRAINT ck_assets_kind
        CHECK (kind IN ('PROPERTY', 'VEHICLE', 'PRECIOUS_METAL', 'INVESTMENT', 'OTHER'));

ALTER TABLE assets
    DROP CONSTRAINT ck_assets_valuation,
    ADD CONSTRAINT ck_assets_valuation
        CHECK (valuation IN ('MANUAL', 'LIVE_PRICE', 'HOLDINGS'));

-- ck_assets_live_price (V41) already keeps LIVE_PRICE to a USD metal; it reads
-- "valuation = 'MANUAL' OR (metal and USD)", which a HOLDINGS investment would fail. It is replaced
-- by the same rule for LIVE_PRICE alone, and HOLDINGS is kept to investments.
ALTER TABLE assets
    DROP CONSTRAINT ck_assets_live_price,
    ADD CONSTRAINT ck_assets_live_price
        CHECK (valuation <> 'LIVE_PRICE' OR (kind = 'PRECIOUS_METAL' AND currency = 'USD')),
    ADD CONSTRAINT ck_assets_holdings
        CHECK (valuation <> 'HOLDINGS' OR kind = 'INVESTMENT');

-- ------------------------------------------------------------------------------ value entries

ALTER TABLE asset_values
    DROP CONSTRAINT ck_asset_values_source,
    ADD CONSTRAINT ck_asset_values_source CHECK (source IN ('MANUAL', 'BANK'));

-- One bank value per asset per day: a later sync that day replaces it. MANUAL keeps its own
-- ux_asset_values_manual_day (V57), so a typed value and the bank's may share a day.
CREATE UNIQUE INDEX ux_asset_values_bank_day
    ON asset_values (asset_id, value_as_of)
    WHERE source = 'BANK';

COMMENT ON COLUMN asset_values.source IS
    'Where the entry came from: MANUAL, typed by the household; BANK, an investment''s market value '
    'recorded by a bank sync (#99). A valuation, never a ledger row.';

-- ------------------------------------------------------------------------- instance settings

ALTER TABLE instance_settings
    ADD COLUMN security_prices_enabled boolean NOT NULL DEFAULT false;

COMMENT ON COLUMN instance_settings.security_prices_enabled IS
    'Whether the server fetches closing prices for the tickers held in USD investments valued from '
    'their holdings. Off by default, and possible only with the self-hoster''s key (ADR-0071).';

-- ------------------------------------------------------------------------------- positions

CREATE TABLE investment_positions (
    id            uuid           PRIMARY KEY,
    household_id  uuid           NOT NULL,
    asset_id      uuid           NOT NULL,
    -- A ticker or fund code, upper case. NULL only for the CASH line.
    symbol        text,
    name          text,
    security_type text           NOT NULL,
    -- MANUAL until a bank sync sets its quantity, then BANK.
    source        text           NOT NULL DEFAULT 'MANUAL',
    -- Up to eight decimals, for fractional shares. Cash is an amount in the investment's currency.
    quantity      numeric(19,8)  NOT NULL DEFAULT 0,
    created_at    timestamptz    NOT NULL DEFAULT now(),
    updated_at    timestamptz    NOT NULL DEFAULT now(),
    version       bigint         NOT NULL DEFAULT 0,
    CONSTRAINT fk_investment_positions_household
        FOREIGN KEY (household_id) REFERENCES households (id) ON DELETE CASCADE,
    CONSTRAINT fk_investment_positions_asset
        FOREIGN KEY (asset_id, household_id) REFERENCES assets (id, household_id)
        ON DELETE CASCADE,
    CONSTRAINT uq_investment_positions_id_household
        UNIQUE (id, household_id),
    CONSTRAINT ck_investment_positions_symbol
        CHECK (symbol IS NULL OR symbol ~ '^[A-Z0-9][A-Z0-9.-]{0,14}$'),
    CONSTRAINT ck_investment_positions_name
        CHECK (name IS NULL OR (length(btrim(name)) BETWEEN 1 AND 100 AND length(name) <= 100)),
    CONSTRAINT ck_investment_positions_type
        CHECK (security_type IN ('STOCK', 'BOND', 'FUND', 'CASH', 'OTHER')),
    -- The cash line has no ticker, and everything else has one.
    CONSTRAINT ck_investment_positions_cash
        CHECK ((security_type = 'CASH') = (symbol IS NULL)),
    CONSTRAINT ck_investment_positions_source
        CHECK (source IN ('MANUAL', 'BANK')),
    CONSTRAINT ck_investment_positions_quantity
        CHECK (quantity >= 0 AND quantity < 1000000000)
);

-- One position per ticker per investment, and one cash line.
CREATE UNIQUE INDEX ux_investment_positions_asset_symbol
    ON investment_positions (asset_id, symbol)
    WHERE symbol IS NOT NULL;

CREATE UNIQUE INDEX ux_investment_positions_asset_cash
    ON investment_positions (asset_id)
    WHERE security_type = 'CASH';

CREATE INDEX ix_investment_positions_household_asset
    ON investment_positions (household_id, asset_id);

-- The feed's question: which tickers are held at all.
CREATE INDEX ix_investment_positions_symbol
    ON investment_positions (symbol)
    WHERE symbol IS NOT NULL AND quantity > 0;

COMMENT ON TABLE investment_positions IS
    'What an investment holds: one row per ticker, and at most one CASH line. quantity is the '
    'current total of its entries, kept in step by the application.';

CREATE TABLE investment_entries (
    id           uuid           PRIMARY KEY,
    household_id uuid           NOT NULL,
    asset_id     uuid           NOT NULL,
    position_id  uuid           NOT NULL,
    kind         text           NOT NULL,
    entry_date   date           NOT NULL,
    quantity     numeric(19,8)  NOT NULL,
    source       text           NOT NULL DEFAULT 'MANUAL',
    created_at   timestamptz    NOT NULL DEFAULT now(),
    CONSTRAINT fk_investment_entries_household
        FOREIGN KEY (household_id) REFERENCES households (id) ON DELETE CASCADE,
    CONSTRAINT fk_investment_entries_position
        FOREIGN KEY (position_id, household_id) REFERENCES investment_positions (id, household_id)
        ON DELETE CASCADE,
    CONSTRAINT fk_investment_entries_asset
        FOREIGN KEY (asset_id, household_id) REFERENCES assets (id, household_id)
        ON DELETE CASCADE,
    CONSTRAINT ck_investment_entries_kind
        CHECK (kind IN ('BOUGHT', 'SOLD')),
    CONSTRAINT ck_investment_entries_quantity
        CHECK (quantity > 0 AND quantity < 1000000000),
    CONSTRAINT ck_investment_entries_date
        CHECK (entry_date >= DATE '1900-01-01'),
    CONSTRAINT ck_investment_entries_source
        CHECK (source IN ('MANUAL', 'BANK'))
);

CREATE INDEX ix_investment_entries_household_asset_date
    ON investment_entries (household_id, asset_id, entry_date);

CREATE INDEX ix_investment_entries_position
    ON investment_entries (position_id, household_id);

-- Leads with asset_id for fk_investment_entries_asset: deleting an asset finds its entries.
CREATE INDEX ix_investment_entries_asset
    ON investment_entries (asset_id, household_id);

COMMENT ON TABLE investment_entries IS
    'Dated Bought and Sold entries of an investment position, with no price. A position''s quantity '
    'on a date is the sum of its entries up to then and never goes below zero.';

CREATE TABLE investment_prices (
    id           uuid           PRIMARY KEY,
    household_id uuid           NOT NULL,
    asset_id     uuid           NOT NULL,
    position_id  uuid           NOT NULL,
    price_date   date           NOT NULL,
    -- Per share (or unit), in the investment's currency.
    price        numeric(19,4)  NOT NULL,
    source       text           NOT NULL,
    created_at   timestamptz    NOT NULL DEFAULT now(),
    CONSTRAINT fk_investment_prices_household
        FOREIGN KEY (household_id) REFERENCES households (id) ON DELETE CASCADE,
    CONSTRAINT fk_investment_prices_position
        FOREIGN KEY (position_id, household_id) REFERENCES investment_positions (id, household_id)
        ON DELETE CASCADE,
    CONSTRAINT fk_investment_prices_asset
        FOREIGN KEY (asset_id, household_id) REFERENCES assets (id, household_id)
        ON DELETE CASCADE,
    CONSTRAINT ck_investment_prices_price
        CHECK (price > 0 AND price < 1000000),
    CONSTRAINT ck_investment_prices_date
        CHECK (price_date >= DATE '1900-01-01'),
    CONSTRAINT ck_investment_prices_source
        CHECK (source IN ('MANUAL', 'BANK')),
    CONSTRAINT uq_investment_prices_position_day_source
        UNIQUE (position_id, price_date, source)
);

CREATE INDEX ix_investment_prices_household_asset
    ON investment_prices (household_id, asset_id, price_date);

-- Leads with asset_id for fk_investment_prices_asset: deleting an asset finds its prices.
CREATE INDEX ix_investment_prices_asset
    ON investment_prices (asset_id, household_id);

COMMENT ON TABLE investment_prices IS
    'A price per share for an investment position, typed by the household (MANUAL) or reported by '
    'the bank (BANK), one per position per day per source.';

CREATE TABLE security_prices (
    symbol     text           NOT NULL,
    price_day  date           NOT NULL,
    price      numeric(19,4)  NOT NULL,
    currency   text           NOT NULL,
    -- The day the provider says the close was for, at midnight UTC as it states it.
    taken_at   timestamptz    NOT NULL,
    -- When this server received it.
    fetched_at timestamptz    NOT NULL,
    CONSTRAINT pk_security_prices
        PRIMARY KEY (symbol, price_day),
    CONSTRAINT ck_security_prices_symbol
        CHECK (symbol ~ '^[A-Z0-9][A-Z0-9.-]{0,14}$'),
    CONSTRAINT ck_security_prices_price
        CHECK (price > 0 AND price < 1000000),
    CONSTRAINT ck_security_prices_currency
        CHECK (currency = 'USD')
);

COMMENT ON TABLE security_prices IS
    'Closing prices per share from the opt-in feed, one row per ticker per day. Public market data, '
    'not household data. Written only while instance_settings.security_prices_enabled is on.';

CREATE TABLE security_price_candidates (
    symbol     text           NOT NULL,
    price_day  date           NOT NULL,
    price      numeric(19,4)  NOT NULL,
    fetched_at timestamptz    NOT NULL,
    CONSTRAINT pk_security_price_candidates
        PRIMARY KEY (symbol, price_day),
    CONSTRAINT ck_security_price_candidates_symbol
        CHECK (symbol ~ '^[A-Z0-9][A-Z0-9.-]{0,14}$'),
    CONSTRAINT ck_security_price_candidates_price
        CHECK (price > 0 AND price < 1000000)
);

COMMENT ON TABLE security_price_candidates IS
    'Closing prices refused against a reference that may be wrong (ADR-0071): a typed or bank price '
    'standing in for a ticker''s first price, or the latest stored one after a gap. Three that agree '
    'on three days override it, so neither can block the feed for ever. Public market data, not '
    'household data; never used to value anything.';
