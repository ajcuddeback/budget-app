-- V32 — where a bill or a debt is paid: an optional web address (docs/features/bills-and-income.md,
-- "Where to pay").
--
-- The application accepts only https, or http to a local or private host, parsed as a URI rather
-- than matched by prefix, and never fetches it. The CHECK is the length cap the edge already
-- applies, so a row written any other way cannot hold more.
--
-- Additive and data-preserving: two nullable columns, empty on every existing row.
--
-- Migrations are APPEND-ONLY (ADR-0007). Fix a mistake here with a new migration, never an edit.

ALTER TABLE bills
    ADD COLUMN pay_url text,
    ADD CONSTRAINT ck_bills_pay_url_length CHECK (pay_url IS NULL OR length(pay_url) <= 2048);

ALTER TABLE debts
    ADD COLUMN pay_url text,
    ADD CONSTRAINT ck_debts_pay_url_length CHECK (pay_url IS NULL OR length(pay_url) <= 2048);
