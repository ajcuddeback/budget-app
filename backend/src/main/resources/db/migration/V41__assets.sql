-- V41 — assets a household owns, and the history of the values typed for them
-- (docs/features/assets.md).
--
-- Two tables:
--
--   * assets       — a home, a vehicle, a metal holding or anything else. No value column: the
--                    current manual value is the latest asset_values row, so it cannot disagree
--                    with its own history. A LIVE_PRICE holding is valued on read from
--                    metal_prices (V42).
--   * asset_values — every value the household typed, one per asset per day.
--
-- Scoping is declarative, as everywhere: every foreign key is composite on (id, household_id), so
-- an asset cannot name another household's debt (ADR-0017). `debts` carries
-- uq_debts_id_household from V17.
--
-- Additive: new tables only. An existing install has no assets.
--
-- Migrations are APPEND-ONLY (ADR-0007). Fix a mistake here with a new migration, never an edit.

CREATE TABLE assets (
    id           uuid           PRIMARY KEY,
    household_id uuid           NOT NULL,
    name         text           NOT NULL,
    kind         text           NOT NULL,
    currency     text           NOT NULL,
    valuation    text           NOT NULL,
    metal        text,
    -- Up to six decimals, so a gram weight to the milligram fits.
    quantity     numeric(19,6),
    unit         text,
    -- A fraction: 0.9999, 0.925.
    purity       numeric(5,4),
    -- The one debt this asset secures (a mortgage, a car loan). Set by the household, never
    -- inferred. Deleting the debt leaves the asset standing, unlinked.
    debt_id      uuid,
    note         text,
    created_at   timestamptz    NOT NULL DEFAULT now(),
    updated_at   timestamptz    NOT NULL DEFAULT now(),
    version      bigint         NOT NULL DEFAULT 0,
    CONSTRAINT fk_assets_household
        FOREIGN KEY (household_id) REFERENCES households (id) ON DELETE CASCADE,
    -- The column-list form: a bare SET NULL would null household_id as well.
    CONSTRAINT fk_assets_debt
        FOREIGN KEY (debt_id, household_id) REFERENCES debts (id, household_id)
        ON DELETE SET NULL (debt_id),
    CONSTRAINT ck_assets_name_length
        CHECK (length(btrim(name)) BETWEEN 1 AND 60 AND length(name) <= 60),
    CONSTRAINT ck_assets_note_length
        CHECK (note IS NULL OR (length(btrim(note)) BETWEEN 1 AND 500 AND length(note) <= 500)),
    CONSTRAINT ck_assets_kind
        CHECK (kind IN ('PROPERTY', 'VEHICLE', 'PRECIOUS_METAL', 'OTHER')),
    CONSTRAINT ck_assets_currency
        CHECK (currency ~ '^[A-Z]{3}$'),
    CONSTRAINT ck_assets_valuation
        CHECK (valuation IN ('MANUAL', 'LIVE_PRICE')),
    CONSTRAINT ck_assets_metal
        CHECK (metal IS NULL OR metal IN ('GOLD', 'SILVER', 'PLATINUM', 'PALLADIUM')),
    CONSTRAINT ck_assets_unit
        CHECK (unit IS NULL OR unit IN ('TROY_OUNCE', 'GRAM')),
    CONSTRAINT ck_assets_quantity
        CHECK (quantity IS NULL OR (quantity > 0 AND quantity < 1000000000)),
    CONSTRAINT ck_assets_purity
        CHECK (purity IS NULL OR (purity > 0 AND purity <= 1)),
    -- A metal holding has all four facts and nothing else has any of them.
    CONSTRAINT ck_assets_metal_facts
        CHECK (CASE WHEN kind = 'PRECIOUS_METAL'
                    THEN metal IS NOT NULL AND quantity IS NOT NULL AND unit IS NOT NULL
                         AND purity IS NOT NULL
                    ELSE metal IS NULL AND quantity IS NULL AND unit IS NULL AND purity IS NULL
               END),
    -- A live price exists only for a metal, and only in the provider's currency (ADR-0050).
    CONSTRAINT ck_assets_live_price
        CHECK (valuation = 'MANUAL' OR (kind = 'PRECIOUS_METAL' AND currency = 'USD')),
    CONSTRAINT uq_assets_id_household
        UNIQUE (id, household_id)
);

-- One asset per debt: a loan secured by two homes would count its balance against both.
CREATE UNIQUE INDEX ux_assets_debt_id
    ON assets (debt_id)
    WHERE debt_id IS NOT NULL;

CREATE INDEX ix_assets_household
    ON assets (household_id, kind, lower(name), id);

COMMENT ON TABLE assets IS
    'What a household owns that is not an account. The manual value is the latest asset_values '
    'row; a LIVE_PRICE holding is valued on read from metal_prices.';

CREATE TABLE asset_values (
    id           uuid           PRIMARY KEY,
    household_id uuid           NOT NULL,
    asset_id     uuid           NOT NULL,
    value        numeric(19,4)  NOT NULL,
    value_as_of  date           NOT NULL,
    created_at   timestamptz    NOT NULL DEFAULT now(),
    CONSTRAINT fk_asset_values_household
        FOREIGN KEY (household_id) REFERENCES households (id) ON DELETE CASCADE,
    CONSTRAINT fk_asset_values_asset
        FOREIGN KEY (asset_id, household_id) REFERENCES assets (id, household_id)
        ON DELETE CASCADE,
    CONSTRAINT ck_asset_values_value
        CHECK (value >= 0 AND scale(value) <= 4),
    -- A second value for the same day replaces the first.
    CONSTRAINT uq_asset_values_asset_day
        UNIQUE (asset_id, value_as_of)
);

CREATE INDEX ix_asset_values_household_asset
    ON asset_values (household_id, asset_id, value_as_of DESC);

COMMENT ON TABLE asset_values IS
    'Every value a household typed for an asset, one per day. The latest is the asset''s value.';
