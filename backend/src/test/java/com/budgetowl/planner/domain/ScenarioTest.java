package com.budgetowl.planner.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.UUID;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class ScenarioTest {

    private static final UUID HOUSEHOLD = UUID.randomUUID();

    @Test
    void a_name_is_trimmed_and_kept() {
        Scenario scenario = Scenario.of(HOUSEHOLD, "  New job in March  ", null);

        assertThat(scenario.name()).isEqualTo("New job in March");
        assertThat(scenario.householdId()).isEqualTo(HOUSEHOLD);
        assertThat(scenario.createdBy()).isNull();
    }

    @Test
    void a_name_of_eighty_characters_is_the_longest_and_eighty_one_is_refused() {
        assertThat(Scenario.of(HOUSEHOLD, "x".repeat(80), null).name()).hasSize(80);

        assertThatThrownBy(() -> Scenario.of(HOUSEHOLD, "x".repeat(81), null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void a_blank_name_is_refused_on_creation_and_on_rename() {
        Scenario scenario = Scenario.of(HOUSEHOLD, "Before", UUID.randomUUID());

        assertThatThrownBy(() -> Scenario.of(HOUSEHOLD, "   ", null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> scenario.rename("")).isInstanceOf(IllegalArgumentException.class);
        scenario.rename(" After ");
        assertThat(scenario.name()).isEqualTo("After");
    }

    @Test
    void a_scenario_never_prints_its_name() {
        Scenario scenario = Scenario.of(HOUSEHOLD, "Zylophant Sabbatical", null);

        assertThat(scenario.toString()).doesNotContain("Zylophant");
    }

    @Test
    void only_the_debt_plan_has_no_id_of_its_own() {
        assertThat(TargetType.BILL.hasId()).isTrue();
        assertThat(TargetType.INCOME.hasId()).isTrue();
        assertThat(TargetType.ENVELOPE.hasId()).isTrue();
        assertThat(TargetType.GOAL.hasId()).isTrue();
        assertThat(TargetType.DEBT_PLAN.hasId()).isFalse();
    }

    @Test
    void a_change_keeps_what_it_was_made_with_and_never_prints_it() {
        UUID target = UUID.randomUUID();
        ScenarioChange change =
                ScenarioChange.of(
                        HOUSEHOLD,
                        UUID.randomUUID(),
                        3,
                        ChangeKind.EDIT,
                        TargetType.BILL,
                        target,
                        7L,
                        "Quennellby Rent",
                        "{\"expectedAmount\":\"7391.62\"}");

        assertThat(change.seq()).isEqualTo(3);
        assertThat(change.targetId()).isEqualTo(target);
        assertThat(change.targetVersion()).isEqualTo(7L);
        assertThat(change.toString()).doesNotContain("Quennellby").doesNotContain("7391");
    }

    @Test
    void a_payload_over_eight_kilobytes_is_refused_and_one_at_the_limit_is_kept() {
        ScenarioChange change = aChange("{}", "Rent");

        change.replacePayload("x".repeat(ScenarioChange.MAXIMUM_PAYLOAD_LENGTH));

        assertThat(change.payload()).hasSize(ScenarioChange.MAXIMUM_PAYLOAD_LENGTH);
        assertThatThrownBy(
                        () ->
                                change.replacePayload(
                                        "x".repeat(ScenarioChange.MAXIMUM_PAYLOAD_LENGTH + 1)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void a_target_name_is_clipped_to_what_the_column_holds() {
        ScenarioChange change = aChange("{}", "n".repeat(ScenarioChange.NAME_MAX_LENGTH + 30));

        assertThat(change.targetName()).hasSize(ScenarioChange.NAME_MAX_LENGTH);
        change.retarget(9L, "Short");
        assertThat(change.targetName()).isEqualTo("Short");
        assertThat(change.targetVersion()).isEqualTo(9L);
    }

    private static ScenarioChange aChange(String payload, String name) {
        return ScenarioChange.of(
                HOUSEHOLD,
                UUID.randomUUID(),
                1,
                ChangeKind.EDIT,
                TargetType.BILL,
                UUID.randomUUID(),
                1L,
                name,
                payload);
    }

    @Test
    void the_payload_limit_is_in_utf8_bytes_as_the_database_measures_it() {
        ScenarioChange change = aChange("{}", "Rent");

        // 4096 two-byte characters are exactly 8192 bytes; one more is over, at half the length.
        change.replacePayload("\u00e9".repeat(4096));
        assertThatThrownBy(() -> change.replacePayload("\u00e9".repeat(4097)))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
