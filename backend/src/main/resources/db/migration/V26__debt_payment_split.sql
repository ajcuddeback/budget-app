-- V26 — what of a linked bill's payment goes to the loan, and a debt's own regular extra
-- (docs/features/debt-plan.md, What a debt pays each month; ADR-0047).
--
-- Additive and data-preserving. Every column is nullable or defaults to false, so every existing
-- debt has no escrow, no insurance, no fees and no extra of its own, and its split is
-- unconfirmed. An unconfirmed split projects a bill above the minimum at the minimum, so no
-- existing debt's payoff month moves because its bill carries escrow until the household says so.
--
-- Migrations are APPEND-ONLY (ADR-0007). Fix a mistake here with a new migration, never an edit.

ALTER TABLE debts
    ADD COLUMN escrow_per_payment numeric(19, 4),
    ADD COLUMN insurance_per_payment numeric(19, 4),
    ADD COLUMN fees_per_payment numeric(19, 4),
    ADD COLUMN extra_per_month numeric(19, 4),
    ADD COLUMN bill_split_confirmed boolean NOT NULL DEFAULT false,
    ADD CONSTRAINT ck_debts_escrow_per_payment
        CHECK (escrow_per_payment IS NULL OR escrow_per_payment >= 0),
    ADD CONSTRAINT ck_debts_insurance_per_payment
        CHECK (insurance_per_payment IS NULL OR insurance_per_payment >= 0),
    ADD CONSTRAINT ck_debts_fees_per_payment
        CHECK (fees_per_payment IS NULL OR fees_per_payment >= 0),
    ADD CONSTRAINT ck_debts_extra_per_month
        CHECK (extra_per_month IS NULL OR extra_per_month >= 0);
