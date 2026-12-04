-- V60 — planner scenarios (ADR-0061, docs/features/planner.md, issue #54).
--
-- Two NEW tables and nothing else. No existing table, column or row changes, and nothing is
-- backfilled: an upgraded install gets an empty Planner, and no figure on any existing screen
-- moves. The number leaves a gap after V53 so that branches adding migrations in parallel do not
-- collide; Flyway runs a migration in version order, not file-count order.
--
--   scenarios         a household's named what-if. It stores NO plan data: a scenario follows the
--                     real plan and holds only the changes made to it.
--   scenario_changes  one change to one item: add it, edit some of its fields, or remove it. The
--                     payload is JSON in the shape of the planner's own request records, with
--                     money as a JSON string (ADR-0006), and is read back through BigDecimal.
--
-- Every table has a direct household_id (ADR-0017) and the child has a composite foreign key on
-- (scenario_id, household_id), so a change cannot name another household's scenario.
--
-- target_id has NO foreign key, on purpose. A change can outlive the bill, income source or
-- envelope it edits; the planner shows it as stale rather than silently cascading the household's
-- edit away. Ownership of a target is checked in the service when a change is written and again on
-- every read, where the overlay looks the id up only in the caller's own household.
--
-- Migrations are APPEND-ONLY (ADR-0007). Fix a mistake here with a new migration, never an edit.

CREATE TABLE scenarios (
    id            uuid         PRIMARY KEY,
    household_id  uuid         NOT NULL,
    name          varchar(80)  NOT NULL,
    -- NULL once the member who made it is removed: shown without a "Made by".
    created_by    uuid,
    created_at    timestamptz  NOT NULL DEFAULT now(),
    updated_at    timestamptz  NOT NULL DEFAULT now(),
    version       bigint       NOT NULL DEFAULT 0,

    CONSTRAINT fk_scenarios_household
        FOREIGN KEY (household_id) REFERENCES households (id) ON DELETE CASCADE,
    CONSTRAINT fk_scenarios_created_by
        FOREIGN KEY (created_by) REFERENCES users (id) ON DELETE SET NULL,
    CONSTRAINT uq_scenarios_id_household UNIQUE (id, household_id),
    CONSTRAINT ck_scenarios_name_trimmed
        CHECK (name = btrim(name) AND char_length(name) BETWEEN 1 AND 80)
);

CREATE UNIQUE INDEX ux_scenarios_household_name ON scenarios (household_id, lower(name));
CREATE INDEX ix_scenarios_created_by ON scenarios (created_by);

CREATE TABLE scenario_changes (
    id              uuid         PRIMARY KEY,
    household_id    uuid         NOT NULL,
    scenario_id     uuid         NOT NULL,
    -- The order the changes were made in, and the order they are applied in.
    seq             integer      NOT NULL,
    kind            varchar(10)  NOT NULL,
    target_type     varchar(20)  NOT NULL,
    -- ADD: the id the added item has inside the scenario. EDIT / REMOVE: the live item's id.
    -- NULL only for the debt plan, which a household has one of.
    target_id       uuid,
    -- The live item's version when an edit or remove was made, to tell a later change to it.
    target_version  bigint,
    -- What the item was called when the change was made, so a change whose target is gone can
    -- still say what it was about.
    target_name     varchar(120) NOT NULL,
    payload         jsonb        NOT NULL,
    created_at      timestamptz  NOT NULL DEFAULT now(),
    updated_at      timestamptz  NOT NULL DEFAULT now(),

    CONSTRAINT fk_scenario_changes_household
        FOREIGN KEY (household_id) REFERENCES households (id) ON DELETE CASCADE,
    CONSTRAINT fk_scenario_changes_scenario
        FOREIGN KEY (scenario_id, household_id) REFERENCES scenarios (id, household_id)
        ON DELETE CASCADE,
    CONSTRAINT uq_scenario_changes_scenario_seq UNIQUE (scenario_id, seq),
    CONSTRAINT ck_scenario_changes_kind CHECK (kind IN ('ADD', 'EDIT', 'REMOVE')),
    CONSTRAINT ck_scenario_changes_target_type
        CHECK (target_type IN ('BILL', 'INCOME', 'ENVELOPE', 'DEBT_PLAN')),
    CONSTRAINT ck_scenario_changes_target_id
        CHECK ((target_type = 'DEBT_PLAN') = (target_id IS NULL)),
    CONSTRAINT ck_scenario_changes_target_version
        CHECK (kind = 'ADD' OR target_type = 'DEBT_PLAN' OR target_version IS NOT NULL),
    -- The payload is one JSON object and small: bounded here as well as in the service.
    CONSTRAINT ck_scenario_changes_payload_object CHECK (jsonb_typeof(payload) = 'object'),
    CONSTRAINT ck_scenario_changes_payload_size CHECK (octet_length(payload::text) <= 8192)
);

-- One change per item in a scenario: editing it again updates that change.
CREATE UNIQUE INDEX ux_scenario_changes_target
    ON scenario_changes (scenario_id, target_type, target_id) WHERE target_id IS NOT NULL;
-- And one change to the plan's extra.
CREATE UNIQUE INDEX ux_scenario_changes_debt_plan
    ON scenario_changes (scenario_id) WHERE target_type = 'DEBT_PLAN';
CREATE INDEX ix_scenario_changes_household ON scenario_changes (household_id);
