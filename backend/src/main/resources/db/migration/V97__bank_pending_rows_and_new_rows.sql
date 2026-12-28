-- V97 — what the bank has that the ledger has not yet (#184; docs/features/bank-connections.md
-- rules 18, 18d, 33d and 33e; ADR-0087).
--
--   bank_pending_rows               each link's CURRENT pending charges at the bank, outside the
--                                   ledger. Replaced wholesale by every successful sync of that link;
--                                   a row goes once it posts (then it syncs as usual) or the bank
--                                   drops it. Never a balance, budget, bill, debt or What's left
--                                   figure: nothing reads it but the "Pending at the bank" views.
--                                   Deleted with its link (unlink, disconnect).
--   bank_account_links.left_out_rows rows the last sync of the link returned dated before its
--                                   sync-from, and not already in the ledger: a count only.
--   household_members.bank_rows_seen_at
--                                   when this member last looked at the rows a sync wrote; later
--                                   ones show "New". Null: since they joined.
--   ck_bank_rejected_rows_reason    widened to BAD_PENDING. The parser has listed a row whose
--                                   pending flag is neither true nor false since V68, and the old
--                                   check refused the insert, rolling the whole sync back.
--
-- Additive. Upgrading: the pending table starts empty and the next sync of each link fills it; every
-- link counts no left-out rows until its next sync; every existing member has looked at everything
-- already written (the backfill below), so nothing that is in the ledger today is marked New. No
-- balance, row or screen figure changes on upgrade. A release that has not heard of these never
-- reads them.
--
-- Migrations are APPEND-ONLY (ADR-0007). Fix a mistake here with a new migration, never an edit.

CREATE TABLE bank_pending_rows (
    id                 uuid           PRIMARY KEY,
    household_id       uuid           NOT NULL,
    link_id            uuid           NOT NULL,
    -- SHA-256 of the provider's transaction id, as bank_seen_transactions. Never the id itself.
    provider_txn_hash  text           NOT NULL,
    date               date           NOT NULL,
    amount             numeric(19, 4) NOT NULL,
    -- Cleaned and cut as a synced row's payee and note are; null when the bank sent none.
    payee              text,
    description        text,
    created_at         timestamptz    NOT NULL DEFAULT now(),
    updated_at         timestamptz    NOT NULL DEFAULT now(),

    CONSTRAINT fk_bank_pending_rows_household
        FOREIGN KEY (household_id) REFERENCES households (id) ON DELETE CASCADE,
    -- Composite: a pending row cannot point at another household's link. Unlink and disconnect
    -- delete the link, and its pending rows with it.
    CONSTRAINT fk_bank_pending_rows_link
        FOREIGN KEY (link_id, household_id) REFERENCES bank_account_links (id, household_id)
        ON DELETE CASCADE,
    CONSTRAINT uq_bank_pending_rows_link_txn UNIQUE (link_id, provider_txn_hash),
    CONSTRAINT ck_bank_pending_rows_hash CHECK (provider_txn_hash ~ '^[0-9a-f]{64}$'),
    CONSTRAINT ck_bank_pending_rows_amount CHECK (amount <> 0 AND scale(amount) <= 4),
    CONSTRAINT ck_bank_pending_rows_payee CHECK (payee IS NULL OR length(payee) <= 500),
    CONSTRAINT ck_bank_pending_rows_description
        CHECK (description IS NULL OR length(description) <= 500)
);

CREATE INDEX ix_bank_pending_rows_household_id_link_id ON bank_pending_rows (household_id, link_id);

ALTER TABLE bank_account_links
    ADD COLUMN left_out_rows integer NOT NULL DEFAULT 0,
    ADD CONSTRAINT ck_bank_account_links_left_out_rows CHECK (left_out_rows >= 0);

ALTER TABLE household_members
    ADD COLUMN bank_rows_seen_at timestamptz;

-- Everyone who is a member today has seen what is in the ledger today: nothing existing is New.
UPDATE household_members SET bank_rows_seen_at = now();

ALTER TABLE bank_rejected_rows
    DROP CONSTRAINT ck_bank_rejected_rows_reason,
    ADD CONSTRAINT ck_bank_rejected_rows_reason CHECK (reason IN
        ('BAD_ID', 'BAD_AMOUNT', 'ZERO_AMOUNT', 'BAD_DATE', 'FUTURE_DATE', 'NOT_A_ROW', 'BAD_PENDING'));
