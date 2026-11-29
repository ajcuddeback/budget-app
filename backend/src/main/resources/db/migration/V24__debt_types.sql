-- V24 — a debt has a type: what the household calls it (docs/features/debt-plan.md, Types).
--
-- The type is a label and changes no arithmetic. It decides `kind`: CREDIT_CARD and
-- LINE_OF_CREDIT are the revolving kind (CREDIT_CARD) and every other type is an INSTALLMENT,
-- which ck_debts_type_kind holds. `kind` stays, and keeps meaning what it meant, because a client
-- a release behind reads and writes it.
--
-- Additive and data-preserving. Every existing debt keeps its kind, and its type is filled from
-- it: a revolving debt is CREDIT_CARD, and an installment loan is OTHER, because nothing stored
-- says which card or loan it is.
--
-- No default after the backfill: the application always writes the type, and a default could
-- only be right for one of the two kinds.
--
-- Migrations are APPEND-ONLY (ADR-0007). Fix a mistake here with a new migration, never an edit.

ALTER TABLE debts ADD COLUMN type text;

UPDATE debts SET type = CASE kind WHEN 'CREDIT_CARD' THEN 'CREDIT_CARD' ELSE 'OTHER' END;

ALTER TABLE debts
    ALTER COLUMN type SET NOT NULL,
    ADD CONSTRAINT ck_debts_type
        CHECK (type IN ('CREDIT_CARD', 'LINE_OF_CREDIT', 'CAR_LOAN', 'STUDENT_LOAN', 'MORTGAGE',
                        'PERSONAL_LOAN', 'MEDICAL', 'OTHER')),
    ADD CONSTRAINT ck_debts_type_kind
        CHECK ((type IN ('CREDIT_CARD', 'LINE_OF_CREDIT')) = (kind = 'CREDIT_CARD'));
