-- V87: a loan at the bank, linked through a bank connection, is tracked as a debt (#165, ADR-0078,
-- docs/features/bank-connections.md rule 32b).
--
-- A bank account is linked to a Budget Owl account (bank_account_links, V68), whose posted rows
-- are synced into the ledger; to an investment (bank_investment_links, V75), valued by the bank;
-- or, here, to a debt. A loan link syncs NO rows: the payment already leaves the account it was paid
-- from, so writing the loan's side too would count it twice (ADR-0045). Each sync records the
-- bank's balance as the debt's balance for the bank's day, through the debt's own anchor (source
-- LINKED_STATEMENT, legal in debts.balance_source since V20 and kept in debt_anchors). The link
-- service keeps a bank account in at most one of the three tables, under the connection's lock.
--
-- Additive: a new table, empty on every existing install, so nothing an installed release reads
-- changes. Scoped as every bank table is: composite foreign keys on (id, household_id), so a link
-- cannot point into another household. Disconnecting (deleting the connection) or deleting the
-- debt deletes the link and nothing else; the debt and its recorded balances stay.
--
-- Migrations are APPEND-ONLY (ADR-0007). Fix a mistake here with a new migration, never an edit.

CREATE TABLE bank_loan_links (
    id                    uuid           PRIMARY KEY,
    household_id          uuid           NOT NULL,
    connection_id         uuid           NOT NULL,
    debt_id               uuid           NOT NULL,
    -- SHA-256 of the provider's account id, as bank_account_links.
    provider_account_hash text           NOT NULL,
    bank_name             text           NOT NULL,
    account_name          text           NOT NULL,
    -- What the bank last said is owed (never negative), and the bank's time for it.
    bank_balance          numeric(19, 4),
    balance_at            timestamptz,
    flag                  text,
    -- True when this link created its debt.
    created_debt          boolean        NOT NULL DEFAULT false,
    created_at            timestamptz    NOT NULL DEFAULT now(),
    updated_at            timestamptz    NOT NULL DEFAULT now(),

    CONSTRAINT fk_bank_loan_links_household
        FOREIGN KEY (household_id) REFERENCES households (id) ON DELETE CASCADE,
    CONSTRAINT fk_bank_loan_links_connection
        FOREIGN KEY (connection_id, household_id) REFERENCES bank_connections (id, household_id)
        ON DELETE CASCADE,
    CONSTRAINT fk_bank_loan_links_debt
        FOREIGN KEY (debt_id, household_id) REFERENCES debts (id, household_id)
        ON DELETE CASCADE,
    CONSTRAINT uq_bank_loan_links_id_household UNIQUE (id, household_id),
    CONSTRAINT uq_bank_loan_links_debt UNIQUE (debt_id),
    CONSTRAINT uq_bank_loan_links_provider_account UNIQUE (household_id, provider_account_hash),
    CONSTRAINT ck_bank_loan_links_hash CHECK (provider_account_hash ~ '^[0-9a-f]{64}$'),
    CONSTRAINT ck_bank_loan_links_flag CHECK (flag IS NULL OR flag IN
        ('MISSING', 'CURRENCY_MISMATCH', 'NOT_RECORDED')),
    CONSTRAINT ck_bank_loan_links_balance CHECK ((bank_balance IS NULL) = (balance_at IS NULL)),
    CONSTRAINT ck_bank_loan_links_not_negative CHECK (bank_balance IS NULL OR bank_balance >= 0)
);

CREATE INDEX ix_bank_loan_links_connection_id ON bank_loan_links (connection_id);

COMMENT ON TABLE bank_loan_links IS
    'A loan at the bank tracked as a debt: each sync records what the bank says is owed as the '
    'debt''s balance for its day. It never writes a ledger row (rule 32b).';
