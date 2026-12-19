-- V67 - a scenario can change a goal's monthly set-aside (#136, docs/features/planner.md).
--
-- A scenario change may now target a GOAL: an EDIT that sets the goal's monthly amount from a month
-- (zero pauses it). The one thing standing in the way is the V55 CHECK on target_type, which lists
-- the four targets the planner had. It is dropped and re-created with 'GOAL' added.
--
-- Additive and safe on a live install: no row is read, changed or moved, and every value the old
-- CHECK allowed is still allowed, so every existing change keeps meaning what it meant. The other
-- V55 CHECKs already hold for a goal and are left alone: a goal has a target_id (only DEBT_PLAN has
-- none), and an EDIT of it carries a target_version (only an ADD and the debt plan may not). The
-- partial unique index on (scenario_id, target_type, target_id) gives it one change per goal. That
-- an ADD or REMOVE of a goal is not offered is the service's rule, as for the debt plan.
--
-- Migrations are APPEND-ONLY (ADR-0007). Fix a mistake here with a new migration, never an edit.

ALTER TABLE scenario_changes DROP CONSTRAINT ck_scenario_changes_target_type;

ALTER TABLE scenario_changes
    ADD CONSTRAINT ck_scenario_changes_target_type
        CHECK (target_type IN ('BILL', 'INCOME', 'ENVELOPE', 'DEBT_PLAN', 'GOAL'));
