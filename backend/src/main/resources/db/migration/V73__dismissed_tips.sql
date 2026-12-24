-- V73 - tips a household has dismissed (#31 part 3, docs/features/money-flow.md, "Over by and tips").
--
-- A tip ("Pay the AMEX $1,240.00 from SoFi Checking before Jan 15 to avoid about $32 of interest")
-- is worked out on every read from the household's own figures and is never stored. The only thing
-- kept is that somebody dismissed one, so it stays hidden for everyone in the household.
--
-- tip_key names one tip for one occasion, as the server builds it: "card-interest:<card id>:<due
-- date>" or "card-spending:<month>". A new due date or a new month is a new key, so a dismissed tip
-- comes back when the occasion is new. The server stores only a key it has just offered the
-- household, never one a client made up; the CHECK below is the backstop on its length and shape.
--
-- Additive and safe on a live install: one new, empty table. No existing row is read, changed or
-- moved, so every account, transaction and plan item keeps meaning what it meant, and an install
-- that upgrades shows every tip until somebody dismisses one.
--
-- The dismissing user is ON DELETE SET NULL in the column-list form, so deleting the user keeps the
-- row (the tip stays dismissed) without nulling household_id (docs/guides/database-style.md).
-- Deleting the household removes its rows.
--
-- Migrations are APPEND-ONLY (ADR-0007). Fix a mistake here with a new migration, never an edit.

CREATE TABLE dismissed_tips (
    id            uuid        PRIMARY KEY,
    household_id  uuid        NOT NULL,
    tip_key       text        NOT NULL,
    dismissed_by  uuid,
    dismissed_at  timestamptz NOT NULL,
    created_at    timestamptz NOT NULL DEFAULT now(),
    updated_at    timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT fk_dismissed_tips_household
        FOREIGN KEY (household_id) REFERENCES households (id) ON DELETE CASCADE,
    CONSTRAINT fk_dismissed_tips_dismissed_by
        FOREIGN KEY (dismissed_by) REFERENCES users (id) ON DELETE SET NULL (dismissed_by),
    CONSTRAINT uq_dismissed_tips_household_id_tip_key
        UNIQUE (household_id, tip_key),
    CONSTRAINT ck_dismissed_tips_tip_key
        CHECK (tip_key ~ '^[a-z-]{1,32}:[0-9a-f:-]{7,80}$')
);

CREATE INDEX ix_dismissed_tips_dismissed_by ON dismissed_tips (dismissed_by);
