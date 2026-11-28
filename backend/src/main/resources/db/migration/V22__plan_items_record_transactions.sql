-- V22 — an envelope entry or a bill payment can record its own transaction.
--
-- ADR-0045 and docs/features/money-flow.md. "Paid with" on an envelope entry and "Paid from" on a
-- bill payment write the spending transaction in the same save, linked through the transaction_id
-- each table already has. This column says which links were made that way, because the two kinds
-- are undone differently: removing the plan item removes a transaction it recorded, and never one
-- it was merely linked to (an imported row, a charge picked in a check-in).
--
-- Additive and data-preserving. Every existing row gets false, which is what every existing link
-- is: nothing recorded a transaction before this. No row changes meaning.
--
-- Migrations are APPEND-ONLY (ADR-0007). Fix a mistake here with a new migration, never an edit.

ALTER TABLE envelope_entries
    ADD COLUMN recorded_transaction boolean NOT NULL DEFAULT false;

ALTER TABLE bill_occurrences
    ADD COLUMN recorded_transaction boolean NOT NULL DEFAULT false;

-- An entry that recorded its transaction is backed by one, which is what SYNCED means.
ALTER TABLE envelope_entries
    ADD CONSTRAINT ck_envelope_entries_recorded_is_synced
        CHECK (NOT recorded_transaction OR source = 'SYNCED');

-- Only a payment records a transaction. Un-paying removes it and clears this.
ALTER TABLE bill_occurrences
    ADD CONSTRAINT ck_bill_occurrences_recorded_is_paid
        CHECK (NOT recorded_transaction OR status = 'PAID');

COMMENT ON COLUMN envelope_entries.recorded_transaction IS
    'True when logging this entry wrote its transaction ("Paid with"). Deleting the entry deletes '
    'that transaction too; a transaction merely put in the envelope is left alone.';

COMMENT ON COLUMN bill_occurrences.recorded_transaction IS
    'True when marking this paid wrote its transaction ("Paid from"). Un-paying deletes that '
    'transaction; one merely linked to the occurrence is left alone.';
