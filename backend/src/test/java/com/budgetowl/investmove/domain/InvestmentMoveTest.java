package com.budgetowl.investmove.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

class InvestmentMoveTest {

    private static final UUID HOUSEHOLD = UUID.randomUUID();
    private static final UUID ASSET = UUID.randomUUID();
    private static final UUID ROW = UUID.randomUUID();
    private static final UUID MEMBER = UUID.randomUUID();

    @Test
    void a_move_from_the_investment_owns_its_row_and_was_a_persons() {
        InvestmentMove move =
                InvestmentMove.recorded(HOUSEHOLD, ASSET, ROW, MoveKind.CONTRIBUTION, MEMBER);

        assertThat(move.householdId()).isEqualTo(HOUSEHOLD);
        assertThat(move.assetId()).isEqualTo(ASSET);
        assertThat(move.transactionId()).isEqualTo(ROW);
        assertThat(move.kind()).isEqualTo(MoveKind.CONTRIBUTION);
        assertThat(move.recordedTransaction()).isTrue();
        assertThat(move.filedBy()).isEqualTo(FiledBy.PERSON);
        assertThat(move.ruleRunId()).isEmpty();
        assertThat(move.valueEntryId()).isEmpty();
        assertThat(move.cashEntryId()).isEmpty();
    }

    @Test
    void a_filed_row_stays_the_ledgers() {
        InvestmentMove move =
                InvestmentMove.filed(HOUSEHOLD, ASSET, ROW, MoveKind.WITHDRAWAL, MEMBER);

        assertThat(move.recordedTransaction()).isFalse();
        assertThat(move.filedBy()).isEqualTo(FiledBy.PERSON);
        assertThat(move.kind()).isEqualTo(MoveKind.WITHDRAWAL);
        assertThat(move.ruleRunId()).isEmpty();
    }

    @Test
    void a_rule_files_a_row_under_its_run() {
        UUID run = UUID.randomUUID();
        InvestmentMove move =
                InvestmentMove.byRule(HOUSEHOLD, ASSET, ROW, MoveKind.CONTRIBUTION, run);

        assertThat(move.recordedTransaction()).isFalse();
        assertThat(move.filedBy()).isEqualTo(FiledBy.RULE);
        assertThat(move.ruleRunId()).contains(run);
        assertThat(
                        InvestmentMove.byRule(HOUSEHOLD, ASSET, ROW, MoveKind.CONTRIBUTION, null)
                                .ruleRunId())
                .isEmpty();
    }

    @Test
    void every_move_names_its_household_investment_row_and_kind() {
        assertThatThrownBy(
                        () -> InvestmentMove.filed(null, ASSET, ROW, MoveKind.CONTRIBUTION, MEMBER))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(
                        () ->
                                InvestmentMove.filed(
                                        HOUSEHOLD, null, ROW, MoveKind.CONTRIBUTION, MEMBER))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(
                        () ->
                                InvestmentMove.filed(
                                        HOUSEHOLD, ASSET, null, MoveKind.CONTRIBUTION, MEMBER))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> InvestmentMove.filed(HOUSEHOLD, ASSET, ROW, null, MEMBER))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    void a_move_changes_the_value_one_way_at_a_time() {
        InvestmentMove move =
                InvestmentMove.filed(HOUSEHOLD, ASSET, ROW, MoveKind.CONTRIBUTION, MEMBER);
        UUID value = UUID.randomUUID();
        UUID cash = UUID.randomUUID();

        move.ownsValueEntry(value);
        assertThat(move.valueEntryId()).contains(value);
        assertThat(move.cashEntryId()).isEmpty();

        move.ownsCashEntry(cash);
        assertThat(move.cashEntryId()).contains(cash);
        assertThat(move.valueEntryId()).isEmpty();

        move.ownsValueEntry(value);
        assertThat(move.cashEntryId()).isEmpty();

        move.releaseValueEffect();
        assertThat(move.valueEntryId()).isEmpty();
        assertThat(move.cashEntryId()).isEmpty();

        assertThatThrownBy(() -> move.ownsValueEntry(null))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> move.ownsCashEntry(null)).isInstanceOf(NullPointerException.class);
    }

    @Test
    void two_moves_are_the_same_only_once_saved_with_the_same_id() {
        InvestmentMove one =
                InvestmentMove.filed(HOUSEHOLD, ASSET, ROW, MoveKind.CONTRIBUTION, MEMBER);
        InvestmentMove two =
                InvestmentMove.filed(HOUSEHOLD, ASSET, ROW, MoveKind.CONTRIBUTION, MEMBER);

        assertThat(one).isEqualTo(one);
        assertThat(one).isNotEqualTo(two);
        assertThat(one).isNotEqualTo("a move");
        assertThat(one.id()).isNull();

        UUID id = UUID.randomUUID();
        ReflectionTestUtils.setField(one, "id", id);
        assertThat(one).isNotEqualTo(two);
        assertThat(two).isNotEqualTo(one);
        ReflectionTestUtils.setField(two, "id", id);
        assertThat(one).isEqualTo(two);
        assertThat(one.hashCode()).isEqualTo(two.hashCode()).isNotZero();
        ReflectionTestUtils.setField(two, "id", UUID.randomUUID());
        assertThat(one).isNotEqualTo(two);

        assertThat(one.id()).isEqualTo(id);
        assertThat(one.toString()).contains(id.toString()).contains(ASSET.toString());
    }

    @Test
    void its_timestamps_and_version_are_hibernates() {
        InvestmentMove move =
                InvestmentMove.filed(HOUSEHOLD, ASSET, ROW, MoveKind.CONTRIBUTION, MEMBER);
        assertThat(move.createdAt()).isNull();
        assertThat(move.version()).isZero();

        Instant at = Instant.parse("2026-08-20T12:00:00Z");
        ReflectionTestUtils.setField(move, "createdAt", at);
        ReflectionTestUtils.setField(move, "version", 3L);
        assertThat(move.createdAt()).isEqualTo(at);
        assertThat(move.version()).isEqualTo(3L);
    }
}
