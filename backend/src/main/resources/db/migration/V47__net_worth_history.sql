-- V47 — net worth history (docs/features/net-worth-history.md, ADR-0055, issue #69).
--
-- Four NEW tables and one dirty row per existing household. Nothing existing changes meaning and
-- no existing column is touched, so a release that has not heard of these tables keeps working
-- against them.
--
--   net_worth_points        one row per household per day: the four totals. A CACHE (ADR-0055):
--                           every row can be rebuilt from accounts, transactions, debts, payments,
--                           assets, asset values and metal prices, and is rebuilt when any of them
--                           changes in the past.
--   net_worth_point_parts   the same day broken down by type: asset kind, account type, debt type.
--   debt_anchors            every anchor a debt has had, append-only. debts keeps one (today's) and
--                           stays the source of truth for today; this is what lets a past day be read
--                           from the anchor in force THEN, so confirming a statement does not
--                           erase the history before it.
--   net_worth_dirty         which households' caches are stale, and from which day. A NULL from_day
--                           means "rebuild everything".
--
-- Money is NUMERIC(19,4). Every table has a direct household_id (ADR-0017); the parts reference
-- their point through the composite key, so a part can never belong to another household's day.
--
CREATE TABLE debt_anchors (
    id           uuid          PRIMARY KEY DEFAULT gen_random_uuid(),
    household_id uuid          NOT NULL,
    debt_id      uuid          NOT NULL,
    anchor_date  date          NOT NULL,
    balance      numeric(19,4) NOT NULL,
    source       text          NOT NULL,
    -- clock_timestamp(), not now(): two anchors set in one transaction must still be ordered.
    created_at   timestamptz   NOT NULL DEFAULT clock_timestamp(),
    CONSTRAINT fk_debt_anchors_household
        FOREIGN KEY (household_id) REFERENCES households (id) ON DELETE CASCADE,
    CONSTRAINT fk_debt_anchors_debt
        FOREIGN KEY (debt_id, household_id) REFERENCES debts (id, household_id)
        ON DELETE CASCADE,
    CONSTRAINT ck_debt_anchors_scale CHECK (scale(balance) <= 4),
    CONSTRAINT ck_debt_anchors_source CHECK (length(btrim(source)) BETWEEN 1 AND 40)
);

CREATE INDEX ix_debt_anchors_debt
    ON debt_anchors (debt_id, household_id, anchor_date, created_at);

CREATE INDEX ix_debt_anchors_household
    ON debt_anchors (household_id);

COMMENT ON TABLE debt_anchors IS
    'Append-only: one row each time a debt''s anchor (balance, date, source) is set. Read by the net '
    'worth history only; debts.anchor_* stays what today''s balance is derived from.';

-- One row per existing debt, from its current anchor: an installed instance's history starts at
-- today's anchor and reaches further back as statements are confirmed.
INSERT INTO debt_anchors (household_id, debt_id, anchor_date, balance, source, created_at)
SELECT household_id, id, anchor_date, anchor_balance, balance_source, created_at FROM debts;

-- The last statement marks every household dirty with no from_day: the first run of the job IS
-- the backfill, so no financial arithmetic happens in SQL. Existing rows keep their meaning.
--
-- Migrations are APPEND-ONLY (ADR-0007). Fix a mistake here with a new migration, never an edit.

CREATE TABLE net_worth_points (
    household_id uuid          NOT NULL,
    day          date          NOT NULL,
    net_worth    numeric(19,4) NOT NULL,
    assets       numeric(19,4) NOT NULL,
    accounts     numeric(19,4) NOT NULL,
    debts        numeric(19,4) NOT NULL,
    computed_at  timestamptz   NOT NULL DEFAULT now(),
    CONSTRAINT pk_net_worth_points PRIMARY KEY (household_id, day),
    CONSTRAINT fk_net_worth_points_household
        FOREIGN KEY (household_id) REFERENCES households (id) ON DELETE CASCADE,
    CONSTRAINT ck_net_worth_points_scale
        CHECK (scale(net_worth) <= 4 AND scale(assets) <= 4
               AND scale(accounts) <= 4 AND scale(debts) <= 4)
);

COMMENT ON TABLE net_worth_points IS
    'A cache of one household''s net worth on one day, rebuilt from the data (ADR-0055). Never the '
    'source of truth, and never today: today is computed live.';

CREATE TABLE net_worth_point_parts (
    household_id uuid          NOT NULL,
    day          date          NOT NULL,
    part         text          NOT NULL,
    type         text          NOT NULL,
    amount       numeric(19,4) NOT NULL,
    CONSTRAINT pk_net_worth_point_parts PRIMARY KEY (household_id, day, part, type),
    CONSTRAINT fk_net_worth_point_parts_point
        FOREIGN KEY (household_id, day) REFERENCES net_worth_points (household_id, day)
        ON DELETE CASCADE,
    CONSTRAINT ck_net_worth_point_parts_part
        CHECK (part IN ('ASSET', 'ACCOUNT', 'DEBT')),
    CONSTRAINT ck_net_worth_point_parts_type
        CHECK (length(btrim(type)) BETWEEN 1 AND 40),
    CONSTRAINT ck_net_worth_point_parts_scale
        CHECK (scale(amount) <= 4)
);

COMMENT ON TABLE net_worth_point_parts IS
    'The breakdown of a cached day by type: asset kind, account type or debt type.';

CREATE TABLE net_worth_starts (
    household_id uuid        PRIMARY KEY,
    -- Where history starts, as the last rebuild found it; NULL when no day can be rebuilt.
    starts_on    date,
    -- The item that sets it: part is ASSET, ACCOUNT or DEBT, and item_id is its id. The name is read
    -- from the item when asked for, so a rename shows at once and no name is copied here.
    part         text,
    item_id      uuid,
    computed_at  timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT fk_net_worth_starts_household
        FOREIGN KEY (household_id) REFERENCES households (id) ON DELETE CASCADE,
    CONSTRAINT ck_net_worth_starts_part
        CHECK (part IS NULL OR part IN ('ASSET', 'ACCOUNT', 'DEBT')),
    CONSTRAINT ck_net_worth_starts_item
        CHECK ((part IS NULL) = (item_id IS NULL))
);

COMMENT ON TABLE net_worth_starts IS
    'Where each household''s net worth history starts, written by the rebuild beside the points, so '
    'reading the history does not load the household''s data.';

CREATE TABLE net_worth_dirty (
    household_id uuid        PRIMARY KEY,
    -- The earliest day a change touched; NULL means rebuild everything.
    from_day     date,
    -- Moves on every mark, so a job that read the row can tell a newer change arrived meanwhile.
    marked_at    timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT fk_net_worth_dirty_household
        FOREIGN KEY (household_id) REFERENCES households (id) ON DELETE CASCADE
);

COMMENT ON TABLE net_worth_dirty IS
    'Households whose net worth history must be rebuilt, and from which day (NULL: all of it).';

-- The first run of the job is the backfill.
INSERT INTO net_worth_dirty (household_id, from_day, marked_at)
SELECT id, NULL, now() FROM households;
