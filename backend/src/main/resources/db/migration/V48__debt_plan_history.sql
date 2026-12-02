-- V48 — debt plan actual progress and old statements (docs/features/debt-plan.md, "Actual progress
-- and the Today line", docs/features/net-worth-history.md, ADR-0055, issue #73).
--
-- Two NEW tables and one change of meaning that needs no DDL. Nothing existing is altered, so a
-- release that has not heard of these tables keeps working against them.
--
--   debt_plan_points   one row per household, day and currency: what the payoff plan's headline
--                      total ("Balance to zero") would have shown that day. A CACHE, exactly as
--                      net_worth_points is (ADR-0055): every row is rebuilt from debts, anchors and
--                      payments by the same rebuild, from the same dirty marks, and today is never
--                      stored. No arithmetic happens in SQL.
--   debt_plan_starts   where each household's plan history starts and what set it (the plan's own
--                      first snapshot, or a debt's first known day), so reading it does not load
--                      the household's data. The twin of net_worth_starts.
--
-- debt_anchors.source needs NO change: ck_debt_anchors_source (V47) only bounds its length, so the
-- new value PAST_STATEMENT is already legal. A past statement is an old balance the household adds
-- for an earlier date; it is the one kind of anchor that can be removed again, and it never touches
-- debts.anchor_*, which stays what today's balance is derived from.
--
-- Money is NUMERIC(19,4). Every table has a direct household_id (ADR-0017) with ON DELETE CASCADE.
--
-- Migrations are APPEND-ONLY (ADR-0007). Fix a mistake here with a new migration, never an edit.

CREATE TABLE debt_plan_points (
    household_id uuid          NOT NULL,
    day          date          NOT NULL,
    currency     text          NOT NULL,
    -- Never negative: a debt at or below zero is not ranked by the plan, so it contributes nothing.
    balance      numeric(19,4) NOT NULL,
    computed_at  timestamptz   NOT NULL DEFAULT now(),
    CONSTRAINT pk_debt_plan_points PRIMARY KEY (household_id, day, currency),
    CONSTRAINT fk_debt_plan_points_household
        FOREIGN KEY (household_id) REFERENCES households (id) ON DELETE CASCADE,
    CONSTRAINT ck_debt_plan_points_currency CHECK (currency ~ '^[A-Z]{3}$'),
    CONSTRAINT ck_debt_plan_points_not_negative CHECK (balance >= 0),
    CONSTRAINT ck_debt_plan_points_scale CHECK (scale(balance) <= 4)
);

COMMENT ON TABLE debt_plan_points IS
    'A cache of what the payoff plan''s total owed was on one day, per currency, rebuilt from the '
    'data with the net worth history (ADR-0055). Never the source of truth, and never today.';

CREATE TABLE debt_plan_starts (
    household_id uuid        PRIMARY KEY,
    -- Where the plan's history starts: the later of the plan's first snapshot and the first known
    -- day of the debts it holds. NULL when there is no plan yet, or a held debt has no known day.
    starts_on    date,
    -- What set it: PLAN (the first snapshot) or DEBT (item_id is the debt). The name is read from
    -- the debt when asked for, so a rename shows at once and no name is copied here.
    part         text,
    item_id      uuid,
    computed_at  timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT fk_debt_plan_starts_household
        FOREIGN KEY (household_id) REFERENCES households (id) ON DELETE CASCADE,
    CONSTRAINT ck_debt_plan_starts_part
        CHECK (part IS NULL OR part IN ('PLAN', 'DEBT')),
    CONSTRAINT ck_debt_plan_starts_whole
        CHECK ((part IS NULL AND item_id IS NULL AND starts_on IS NULL)
            OR (part = 'PLAN' AND item_id IS NULL AND starts_on IS NOT NULL)
            OR (part = 'DEBT' AND item_id IS NOT NULL AND starts_on IS NOT NULL))
);

COMMENT ON TABLE debt_plan_starts IS
    'Where each household''s payoff plan history starts and what set it, written by the rebuild '
    'beside debt_plan_points.';

COMMENT ON TABLE debt_anchors IS
    'One row each time a debt''s anchor (balance, date, source) is set, plus the PAST_STATEMENT rows '
    'a household adds for earlier dates, which are the only rows that are ever removed. Read by the '
    'net worth and debt plan histories only; debts.anchor_* stays what today''s balance is derived '
    'from.';

-- The new table backfills on the job's first run, as net_worth_points did: every household is
-- marked for a full rebuild (NULL from_day). A household already marked keeps its row, with its
-- from_day cleared, because the full rebuild covers anything it said.
INSERT INTO net_worth_dirty (household_id, from_day, marked_at)
SELECT id, NULL, now() FROM households
ON CONFLICT (household_id) DO UPDATE SET from_day = NULL, marked_at = EXCLUDED.marked_at;
