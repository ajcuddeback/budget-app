-- V42 — stored spot prices for the four metals (docs/features/assets.md, ADR-0049).
--
-- Instance data, not household data: a spot price is public market information, and like
-- instance_settings it has no household_id. One row per metal per day, holding the day's latest
-- accepted price, so the table grows by at most four rows a day and is the history the assets
-- trend reads.
--
-- Additive: a new table. It stays empty while live metal prices are switched off.
--
-- Migrations are APPEND-ONLY (ADR-0007). Fix a mistake here with a new migration, never an edit.

CREATE TABLE metal_prices (
    metal      text           NOT NULL,
    price_day  date           NOT NULL,
    -- Per troy ounce, in currency.
    price      numeric(19,4)  NOT NULL,
    currency   text           NOT NULL,
    -- When the provider says the price was true.
    taken_at   timestamptz    NOT NULL,
    -- When this server received it.
    fetched_at timestamptz    NOT NULL,
    CONSTRAINT pk_metal_prices
        PRIMARY KEY (metal, price_day),
    CONSTRAINT ck_metal_prices_metal
        CHECK (metal IN ('GOLD', 'SILVER', 'PLATINUM', 'PALLADIUM')),
    CONSTRAINT ck_metal_prices_price
        CHECK (price > 0 AND price < 1000000),
    CONSTRAINT ck_metal_prices_currency
        CHECK (currency = 'USD')
);

COMMENT ON TABLE metal_prices IS
    'Spot prices per troy ounce, one row per metal per day. Public market data, not household '
    'data. Written only while instance_settings.metal_prices_enabled is on.';
