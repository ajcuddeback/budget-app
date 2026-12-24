-- V88: mark the entry an investment position was created with (#90, docs/features/assets.md
-- "Investments"), as V59 did for a metal holding. Clients show it as "Owned before {date}", not as a
-- purchase: the shares were held by that day, and nothing says when they were bought.
--
-- Upgrade: ADDITIVE ONLY. One column, defaulting to false, and one backfill that only labels an
-- entry the household already has: each position's first entry, when it is a Bought (a typed
-- position's is always the Bought it was added with; a bank position's is the bank's first
-- figure). No quantity, date or value changes. The previous release never reads the column.
--
-- Migrations are APPEND-ONLY (ADR-0007). Fix a mistake here with a new migration, never an edit.

ALTER TABLE investment_entries
    ADD COLUMN opening boolean NOT NULL DEFAULT false;

UPDATE investment_entries e
   SET opening = true
  FROM (SELECT DISTINCT ON (position_id) id, kind
          FROM investment_entries
         ORDER BY position_id, created_at, id) first_entry
 WHERE e.id = first_entry.id
   AND first_entry.kind = 'BOUGHT';

ALTER TABLE investment_entries
    ADD CONSTRAINT ck_investment_entries_opening_is_bought
        CHECK (NOT opening OR kind = 'BOUGHT');

CREATE UNIQUE INDEX ux_investment_entries_opening
    ON investment_entries (position_id)
    WHERE opening;

COMMENT ON COLUMN investment_entries.opening IS
    'True for the first entry of a position: shown as Owned before, not as a purchase.';
