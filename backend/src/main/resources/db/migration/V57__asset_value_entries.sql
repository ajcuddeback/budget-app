-- V57 - every value of a non-metal asset is a dated entry, with where it came from (#102,
-- docs/features/assets.md, "Value history (#102)").
--
-- The entries ARE the asset_values rows V41 has kept since assets shipped: one per value typed, with
-- its date, in NUMERIC(19,4), household-scoped by a composite foreign key through the asset. So the
-- backfill is already done: every existing asset keeps every value it ever had as an entry, with its
-- date. (Copying only the latest value would throw the earlier ones away, and the assets trend and
-- the net worth history read them.) Nothing a household sees changes on upgrade.
--
-- What this adds:
--
--   * source - where an entry came from. Only MANUAL (typed by the household) exists; the check
--     names it, so a later price source (#63) widens it deliberately in a migration of its own.
--     Existing rows read as MANUAL, which is what they are.
--   * the one-value-per-day rule is narrowed to MANUAL entries. A household's own second value for
--     a day still replaces the first, exactly as before; a future price source may add an entry the
--     same day, and the later created wins (reads order by date, then created_at).
--
-- Additive and safe for the previous release: it never writes a source (the default is MANUAL) and
-- only ever finds a manual value by (asset, day), which stays unique. The constraint it drops is
-- replaced by a unique index that covers every row that exists, so no duplicate can appear.
--
-- Migrations are APPEND-ONLY (ADR-0007). Fix a mistake here with a new migration, never an edit.

ALTER TABLE asset_values
    ADD COLUMN source text NOT NULL DEFAULT 'MANUAL';

ALTER TABLE asset_values
    ADD CONSTRAINT ck_asset_values_source CHECK (source IN ('MANUAL'));

ALTER TABLE asset_values
    DROP CONSTRAINT uq_asset_values_asset_day;

CREATE UNIQUE INDEX ux_asset_values_manual_day
    ON asset_values (asset_id, value_as_of)
    WHERE source = 'MANUAL';

COMMENT ON COLUMN asset_values.source IS
    'Where the entry came from: MANUAL, typed by the household. A price source (#63) will add more.';
COMMENT ON TABLE asset_values IS
    'Every value of an asset, as a dated entry. The latest by date, then created_at, is its value.';
