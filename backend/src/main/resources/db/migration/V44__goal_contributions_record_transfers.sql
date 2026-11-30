-- V44 — a goal contribution can record its own transfer (docs/features/money-flow.md, step 3).
--
-- "Set money aside, From an account" and a transfer marked "Counts toward a goal" write the
-- transfer and the contribution in one save, the contribution linked to the arriving leg through
-- the transaction_id it already has. This column says which links were made that way, because the
-- two kinds are undone differently: removing the contribution removes a transfer it recorded, and
-- never one it was merely linked to. V22 did the same for envelope entries and bill payments.
--
-- Additive and data-preserving. Every existing row gets false, which is what every existing link
-- is: nothing recorded a transfer before this. No row changes meaning.
--
-- Migrations are APPEND-ONLY (ADR-0007). Fix a mistake here with a new migration, never an edit.

ALTER TABLE goal_contributions
    ADD COLUMN recorded_transaction boolean NOT NULL DEFAULT false;

COMMENT ON COLUMN goal_contributions.recorded_transaction IS
    'True when this contribution and its transfer were recorded together (From an account, or a '
    'transfer that Counts toward a goal). Deleting either deletes both; a transaction merely linked '
    'is left alone.';
