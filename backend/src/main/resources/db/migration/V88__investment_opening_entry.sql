-- V88: mark the entry an investment position was created with (#90, docs/features/assets.md
-- "Investments"), as V59 did for a metal holding. Clients show it as "Owned before {date}", not as a
-- purchase: the shares were held by that day, and nothing says when they were bought.
--
-- Upgrade: ADDITIVE ONLY. One column, defaulting to false, and one backfill that only labels an
-- entry the household already has: each position's first entry, when it is a Bought written with
-- the position itself. A typed position is saved with its first Bought in one request, and a
-- position a sync adds with the bank's first figure, so that entry's created_at is within moments
-- of the position's. An entry created later is never labelled: if the household deleted the
-- original one before upgrading, nothing becomes the opening entry, as the application does. The
-- one case it leaves unlabelled that the application would mark is a bank position whose first
-- figure arrived on a later sync; that entry keeps reading as the bank's Bought. No quantity, date
-- or value changes. The previous release never reads the column.
--
-- Migrations are APPEND-ONLY (ADR-0007). Fix a mistake here with a new migration, never an edit.

ALTER TABLE investment_entries
    ADD COLUMN opening boolean NOT NULL DEFAULT false;

-- Both timestamps are set by the application as each row is saved (position first), so a minute
-- either side is far wider than one request and far narrower than a person deleting an entry and
-- typing another.
UPDATE investment_entries e
   SET opening = true
  FROM (SELECT DISTINCT ON (position_id) id, position_id, kind, created_at
          FROM investment_entries
         ORDER BY position_id, created_at, id) first_entry
  JOIN investment_positions p ON p.id = first_entry.position_id
 WHERE e.id = first_entry.id
   AND first_entry.kind = 'BOUGHT'
   AND first_entry.created_at BETWEEN p.created_at - interval '1 minute'
                                  AND p.created_at + interval '1 minute';

ALTER TABLE investment_entries
    ADD CONSTRAINT ck_investment_entries_opening_is_bought
        CHECK (NOT opening OR kind = 'BOUGHT');

CREATE UNIQUE INDEX ux_investment_entries_opening
    ON investment_entries (position_id)
    WHERE opening;

COMMENT ON COLUMN investment_entries.opening IS
    'True for the first entry of a position: shown as Owned before, not as a purchase.';
