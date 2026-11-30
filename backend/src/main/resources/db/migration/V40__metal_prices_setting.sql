-- V40 — the instance administrator's switch for live metal prices (docs/features/assets.md,
-- ADR-0049).
--
-- Off for every existing instance and every new one: with it off the server makes no outbound
-- request at all, which is what ADR-0016 requires of anything optional.
--
-- Migrations are APPEND-ONLY (ADR-0007). Fix a mistake here with a new migration, never an edit.

ALTER TABLE instance_settings
    ADD COLUMN metal_prices_enabled boolean NOT NULL DEFAULT false;

COMMENT ON COLUMN instance_settings.metal_prices_enabled IS
    'Whether the server fetches spot prices for XAU, XAG, XPT and XPD. Off by default (ADR-0049).';
