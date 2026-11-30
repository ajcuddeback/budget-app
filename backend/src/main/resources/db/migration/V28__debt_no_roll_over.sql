-- V28 — a debt the household does not roll money onto (docs/features/debt-plan.md, Rolling over,
-- and a debt that takes none).
--
-- Additive: false for every existing debt, which takes roll-over as before, so every plan reads
-- exactly as it did.
--
-- Migrations are APPEND-ONLY (ADR-0007). Fix a mistake here with a new migration, never an edit.

ALTER TABLE debts ADD COLUMN no_roll_over boolean NOT NULL DEFAULT false;
