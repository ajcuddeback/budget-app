-- V59: sell a holding into an account, and say what you paid (#103, ADR-0045, docs/features/assets.md,
-- "Sell and Add more").
--
-- 1. metal_entries gain what was paid or received (amount), the ledger transaction the entry
--    recorded (transaction_id), and a flag for the entry a holding was created with (opening).
-- 2. assets gain a sold state for a whole sale: when, for how much, and the transaction it recorded.
--    A metal holding sold in parts keeps each sale on its entry; only the sale that takes it to
--    nothing also sets sold_on.
--
-- Additive and data-preserving. Every existing entry gets no amount and no transaction, which is
-- what it always meant: no price was recorded and no money moved. Every existing asset gets no sold
-- state. A release that has not heard of these columns never reads them, and the quantity, value and
-- version of every asset are untouched. The one backfill is the opening flag, below, which only
-- labels an entry the household already has.
--
-- Migrations are APPEND-ONLY (ADR-0007). Fix a mistake here with a new migration, never an edit.

-- ----------------------------------------------------------------------------- metal entries

ALTER TABLE metal_entries
    ADD COLUMN amount         numeric(19,4),
    ADD COLUMN transaction_id uuid,
    ADD COLUMN opening        boolean NOT NULL DEFAULT false;

ALTER TABLE metal_entries
    ADD CONSTRAINT ck_metal_entries_amount
        CHECK (amount IS NULL OR (amount >= 0 AND amount < 1000000000000)),
    -- An entry that recorded a transaction says what the transaction was for.
    ADD CONSTRAINT ck_metal_entries_transaction_has_amount
        CHECK (transaction_id IS NULL OR amount IS NOT NULL),
    -- The opening entry is a Bought that moved no money: a price may be said afterwards, but there
    -- is never a transaction, because the money left long ago.
    ADD CONSTRAINT ck_metal_entries_opening_moves_no_money
        CHECK (NOT opening OR (kind = 'BOUGHT' AND transaction_id IS NULL));

-- The composite form, as fk_goal_contributions_transaction: a bare SET NULL would try to null
-- household_id too, which is NOT NULL. Deleting the ledger row, its account, or undoing an import
-- leaves the entry standing with no link: the holding's history stays, and says no money moved.
ALTER TABLE metal_entries
    ADD CONSTRAINT fk_metal_entries_transaction
        FOREIGN KEY (transaction_id, household_id) REFERENCES transactions (id, household_id)
        ON DELETE SET NULL (transaction_id);

-- A transaction is recorded by at most one entry, and the foreign key is looked up on delete.
CREATE UNIQUE INDEX ux_metal_entries_transaction
    ON metal_entries (transaction_id) WHERE transaction_id IS NOT NULL;

-- The backfill. The entry a holding was created with is its earliest-created one: for a holding
-- that existed at V53 it is the Bought that migration wrote; for a later one, the entry the create
-- wrote. Only a Bought can be one. It changes nothing a client already reads.
UPDATE metal_entries e
   SET opening = true
  FROM (SELECT DISTINCT ON (asset_id) id, kind
          FROM metal_entries
         ORDER BY asset_id, created_at, id) first_entry
 WHERE e.id = first_entry.id
   AND first_entry.kind = 'BOUGHT';

COMMENT ON COLUMN metal_entries.amount IS
    'What was paid (Bought) or received (Sold) in the holding''s currency, for the whole entry. '
    'NULL for an entry with no price, which is every entry before V59.';
COMMENT ON COLUMN metal_entries.transaction_id IS
    'The ledger transaction this entry recorded in the same save (From / Into). The entry owns '
    'it: undoing the entry deletes it unless the bank has settled it. NULL: no money moved.';
COMMENT ON COLUMN metal_entries.opening IS
    'True for the entry a holding was created with: shown as Owned before, not as a purchase.';

-- ------------------------------------------------------------------------------------ assets

ALTER TABLE assets
    ADD COLUMN sold_on             date,
    ADD COLUMN sold_amount         numeric(19,4),
    ADD COLUMN sold_transaction_id uuid;

ALTER TABLE assets
    ADD CONSTRAINT ck_assets_sold_amount
        CHECK (sold_amount IS NULL OR (sold_amount >= 0 AND sold_amount < 1000000000000)),
    ADD CONSTRAINT ck_assets_sold_date
        CHECK (sold_on IS NULL OR sold_on >= DATE '1900-01-01'),
    -- A price or a transaction belongs to a sale.
    ADD CONSTRAINT ck_assets_sold_parts
        CHECK ((sold_amount IS NULL AND sold_transaction_id IS NULL) OR sold_on IS NOT NULL),
    ADD CONSTRAINT ck_assets_sold_transaction_has_amount
        CHECK (sold_transaction_id IS NULL OR sold_amount IS NOT NULL);

ALTER TABLE assets
    ADD CONSTRAINT fk_assets_sold_transaction
        FOREIGN KEY (sold_transaction_id, household_id) REFERENCES transactions (id, household_id)
        ON DELETE SET NULL (sold_transaction_id);

CREATE UNIQUE INDEX ux_assets_sold_transaction
    ON assets (sold_transaction_id) WHERE sold_transaction_id IS NOT NULL;

COMMENT ON COLUMN assets.sold_on IS
    'The day the asset was sold: a whole sale of a home, vehicle or other asset, or the sale that '
    'took a metal holding to nothing. It stops counting from that day and keeps its history.';
COMMENT ON COLUMN assets.sold_amount IS
    'What a whole sale of a non-metal asset was for. A metal sale keeps its price on its entry.';
COMMENT ON COLUMN assets.sold_transaction_id IS
    'The money-in transaction a whole sale recorded. The sale owns it.';
