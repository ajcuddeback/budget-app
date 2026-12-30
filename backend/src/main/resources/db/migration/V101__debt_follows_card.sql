-- V101 — a debt kept by hand can follow the bank-linked card it is (ADR-0092;
-- docs/features/debt-plan.md, "Follow the linked card").
--
--   * debts.replaces_debt_id — set on the card-backed debt "Follow the linked card" creates, naming
--     the hand-kept debt it took over from. That debt is archived in the same transaction and keeps
--     every row it had (payments, balances, terms, planned extras already paid), so its history
--     reads exactly as before. The link is what refuses putting the old debt back while the new one
--     is in the plan, which would count the card twice.
--
--   * debts.archived_at — when the debt was removed from the plan (archived). Net worth's history and
--     the plan's history count an archived debt on the days before it, so removing a debt never
--     rewrites the past. NULL on a debt archived before this column existed, which keeps exactly the
--     behaviour it had; cleared when the debt is put back.
--
-- Additive. Nothing is backfilled: every existing debt reads NULL in both columns, meaning it replaced
-- nothing and keeps today's archive behaviour, and
-- no balance, payment, plan or net-worth figure moves at upgrade. A release that has not heard of
-- the column never reads it. Composite on (id, household_id) as every debt reference is (ADR-0017),
-- so a debt can only name one of its own household's. Deleting the old debt clears the link and
-- nothing else, in the column-list form, so household_id is never nulled.
--
-- Migrations are APPEND-ONLY (ADR-0007). Fix a mistake here with a new migration, never an edit.

ALTER TABLE debts
    ADD COLUMN archived_at timestamptz,
    ADD COLUMN replaces_debt_id uuid,
    ADD CONSTRAINT fk_debts_replaces_debt
        FOREIGN KEY (replaces_debt_id, household_id) REFERENCES debts (id, household_id)
        ON DELETE SET NULL (replaces_debt_id),
    ADD CONSTRAINT ck_debts_replaces_not_itself
        CHECK (replaces_debt_id IS NULL OR replaces_debt_id <> id);

-- One card-backed debt in the plan per hand-kept debt; an archived follower does not hold the place,
-- so a debt put back can follow another card.
CREATE UNIQUE INDEX ux_debts_replaces_debt
    ON debts (replaces_debt_id)
    WHERE replaces_debt_id IS NOT NULL AND NOT archived;

COMMENT ON COLUMN debts.archived_at IS
    'When the debt was removed from the plan; histories count it on the days before. NULL: never '
    'archived, or archived before this column existed.';

COMMENT ON COLUMN debts.replaces_debt_id IS
    'The hand-kept debt this card-backed debt took over from (Follow the linked card). That debt is '
    'archived and keeps its history; NULL for every other debt.';
