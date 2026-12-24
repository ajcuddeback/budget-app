-- TEMPORARY STUB for the vehicle-151 branch only. DROP THIS FILE when merging home-150, whose
-- V77 adds the same column and check (plus the INDEX source). It exists so V78 can build on
-- assets.estimate before the home branch merges.
ALTER TABLE assets
    ADD COLUMN estimate varchar(32),
    ADD CONSTRAINT ck_assets_estimate CHECK (estimate IN ('HOUSE_PRICE_INDEX'));
