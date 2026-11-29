-- V27 — a loan's original term, so the page can check the minimum against the annuity formula
-- (docs/features/debt-plan.md, A mortgage's original terms).
--
-- Additive: nullable, and nothing reads it but that check, which never replaces the minimum.
--
-- Migrations are APPEND-ONLY (ADR-0007). Fix a mistake here with a new migration, never an edit.

ALTER TABLE debts
    ADD COLUMN original_term_months integer,
    ADD CONSTRAINT ck_debts_original_term_months
        CHECK (original_term_months IS NULL OR original_term_months BETWEEN 1 AND 600);
