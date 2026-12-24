-- V75: a brokerage linked through a bank connection is tracked as an investment (#99, ADR-0071,
-- docs/features/bank-connections.md rule 32a, docs/features/assets.md "The bank (SimpleFIN)").
--
-- A bank account is linked either to a Budget Owl account (bank_account_links, V68), whose posted
-- rows are synced into the ledger, or to an investment asset (here), which syncs NO rows: each sync
-- records the bank's balance as the investment's value (an asset_values row with source BANK, V74)
-- and fills its positions from the bank's holdings, if any. The link service keeps a bank account
-- in at most one of the two tables, under the connection's row lock.
--
-- Additive: a new table, empty on every existing install. Scoped as every bank table is: composite
-- foreign keys on (id, household_id), so a link cannot point into another household. Disconnecting
-- (deleting the connection) or deleting the investment deletes the link and nothing else.
--
-- Migrations are APPEND-ONLY (ADR-0007). Fix a mistake here with a new migration, never an edit.

CREATE TABLE bank_investment_links (
    id                    uuid           PRIMARY KEY,
    household_id          uuid           NOT NULL,
    connection_id         uuid           NOT NULL,
    asset_id              uuid           NOT NULL,
    -- SHA-256 of the provider's account id, as bank_account_links.
    provider_account_hash text           NOT NULL,
    bank_name             text           NOT NULL,
    account_name          text           NOT NULL,
    -- The bank's last balance and its time: the investment's latest bank value.
    bank_value            numeric(19, 4),
    value_at              timestamptz,
    -- How many holdings the last sync read and how many it could not.
    holdings_read         integer        NOT NULL DEFAULT 0,
    holdings_skipped      integer        NOT NULL DEFAULT 0,
    flag                  text,
    -- True when this link created its investment.
    created_asset         boolean        NOT NULL DEFAULT false,
    created_at            timestamptz    NOT NULL DEFAULT now(),
    updated_at            timestamptz    NOT NULL DEFAULT now(),

    CONSTRAINT fk_bank_investment_links_household
        FOREIGN KEY (household_id) REFERENCES households (id) ON DELETE CASCADE,
    CONSTRAINT fk_bank_investment_links_connection
        FOREIGN KEY (connection_id, household_id) REFERENCES bank_connections (id, household_id)
        ON DELETE CASCADE,
    CONSTRAINT fk_bank_investment_links_asset
        FOREIGN KEY (asset_id, household_id) REFERENCES assets (id, household_id)
        ON DELETE CASCADE,
    CONSTRAINT uq_bank_investment_links_id_household UNIQUE (id, household_id),
    CONSTRAINT uq_bank_investment_links_asset UNIQUE (asset_id),
    CONSTRAINT uq_bank_investment_links_provider_account
        UNIQUE (household_id, provider_account_hash),
    CONSTRAINT ck_bank_investment_links_hash CHECK (provider_account_hash ~ '^[0-9a-f]{64}$'),
    CONSTRAINT ck_bank_investment_links_flag CHECK (flag IS NULL OR flag IN
        ('MISSING', 'CURRENCY_MISMATCH', 'NEGATIVE_BALANCE', 'NOT_RECORDED')),
    CONSTRAINT ck_bank_investment_links_value CHECK ((bank_value IS NULL) = (value_at IS NULL)),
    CONSTRAINT ck_bank_investment_links_holdings
        CHECK (holdings_read BETWEEN 0 AND 1000 AND holdings_skipped BETWEEN 0 AND 1000)
);

CREATE INDEX ix_bank_investment_links_connection_id ON bank_investment_links (connection_id);

COMMENT ON TABLE bank_investment_links IS
    'A bank account tracked as an investment: each sync records its balance as the investment''s '
    'value and its holdings as positions. It never writes a ledger row (rule 32a).';
