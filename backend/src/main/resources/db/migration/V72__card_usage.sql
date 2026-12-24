-- V72 — how much of a credit limit is used, and when to say so (#64, #31 parts 1-2).
--
-- docs/features/money-flow.md, "Credit limits and usage". A card's limit already lives on its
-- account (V25). This adds the two things that were missing:
--
--   * a limit for a revolving debt that has no card account behind it — a line of credit or an
--     overdraft tracked only in the debt plan. A debt held at a card uses the card's limit, so a
--     limit is entered once;
--   * the household's usage thresholds: a gentle note above 30% of the limit, a warning above 50%
--     and above 90%, which the household may move or switch off.
--
-- Additive and data-preserving:
--
--   * every existing debt gets credit_limit NULL, so no debt shows anything new until somebody
--     enters a limit;
--   * no settings row is written for any household: a household without one uses the defaults
--     (on, 30, 50, 90), which the application supplies. An existing card with a limit therefore
--     shows its usage and the default thresholds straight after the upgrade, and a card without a
--     limit shows nothing new.
--
-- The previous release reads neither.
--
-- Migrations are APPEND-ONLY (ADR-0007). Fix a mistake here with a new migration, never an edit.

-- ---------------------------------------------------------------------------------------------
-- A revolving debt's own limit. Only on the revolving kind (CREDIT_CARD, which LINE_OF_CREDIT
-- shares); the application clears it when the debt's type changes to an installment one.
-- ---------------------------------------------------------------------------------------------

ALTER TABLE debts
    ADD COLUMN credit_limit numeric(19,4),
    ADD CONSTRAINT ck_debts_credit_limit
        CHECK (credit_limit IS NULL OR (credit_limit > 0 AND kind = 'CREDIT_CARD'));

COMMENT ON COLUMN debts.credit_limit IS
    'The limit of a revolving debt (a card or a line of credit) entered on the debt, in its '
    'currency. Ignored while the debt is held at a CREDIT_CARD account: that card''s own '
    'accounts.credit_limit is the one limit, entered once.';

-- ---------------------------------------------------------------------------------------------
-- When the app says a card is getting full. One row per household at most; none means the
-- defaults.
-- ---------------------------------------------------------------------------------------------

CREATE TABLE card_usage_settings (
    household_id    uuid        PRIMARY KEY,
    warnings_on     boolean     NOT NULL DEFAULT true,
    note_percent    smallint    NOT NULL DEFAULT 30,
    warning_percent smallint    NOT NULL DEFAULT 50,
    high_percent    smallint    NOT NULL DEFAULT 90,
    created_at      timestamptz NOT NULL DEFAULT now(),
    updated_at      timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT fk_card_usage_settings_household
        FOREIGN KEY (household_id) REFERENCES households (id) ON DELETE CASCADE,
    -- Three distinct steps, in order, each a whole percentage of the limit.
    CONSTRAINT ck_card_usage_settings_order
        CHECK (note_percent >= 1
               AND note_percent < warning_percent
               AND warning_percent < high_percent
               AND high_percent <= 100)
);

COMMENT ON TABLE card_usage_settings IS
    'Per household: whether card usage notes are shown, and the three percentages of a credit '
    'limit above which a note (gentle), a warning and a high warning appear. No row: on, 30, 50, 90.';
