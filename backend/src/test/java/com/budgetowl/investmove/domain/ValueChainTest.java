package com.budgetowl.investmove.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class ValueChainTest {

    private static final LocalDate DAY = LocalDate.of(2026, 12, 1);
    private static final Instant AT = Instant.parse("2026-12-01T10:00:00Z");

    private static ValueChain.Entry typed(int day, String value) {
        return new ValueChain.Entry(
                UUID.randomUUID(), DAY.plusDays(day), AT, new BigDecimal(value), null);
    }

    private static ValueChain.Entry moved(int day, String stored, String moved) {
        return moved(day, 0, stored, moved);
    }

    private static ValueChain.Entry moved(int day, int second, String stored, String moved) {
        return new ValueChain.Entry(
                UUID.randomUUID(),
                DAY.plusDays(day),
                AT.plusSeconds(second),
                new BigDecimal(stored),
                new BigDecimal(moved));
    }

    @Test
    void a_contribution_adds_to_the_value_before_it() {
        ValueChain.Entry typed = typed(0, "10000.00");
        ValueChain.Entry moved = moved(5, "0", "500.00");

        Map<UUID, BigDecimal> changed = ValueChain.rebuild(List.of(moved, typed));

        assertThat(changed).containsOnlyKeys(moved.id());
        assertThat(changed.get(moved.id())).isEqualByComparingTo("10500.00");
    }

    @Test
    void a_withdrawal_takes_away_and_never_below_zero() {
        ValueChain.Entry typed = typed(0, "300.00");
        ValueChain.Entry out = moved(1, "0", "-100.00");
        ValueChain.Entry tooMuch = moved(2, "1", "-900.00");
        ValueChain.Entry after = moved(3, "0", "50.00");

        Map<UUID, BigDecimal> changed = ValueChain.rebuild(List.of(typed, out, tooMuch, after));

        assertThat(changed.get(out.id())).isEqualByComparingTo("200.00");
        assertThat(changed.get(tooMuch.id())).isEqualByComparingTo("0");
        assertThat(changed.get(after.id())).as("builds from zero").isEqualByComparingTo("50.00");
    }

    @Test
    void moves_build_on_each_other_and_an_entry_already_right_is_left_out() {
        ValueChain.Entry typed = typed(0, "1000");
        ValueChain.Entry first = moved(1, "1100", "100");
        ValueChain.Entry second = moved(2, "0", "200");

        Map<UUID, BigDecimal> changed = ValueChain.rebuild(List.of(second, first, typed));

        assertThat(changed).containsOnlyKeys(second.id());
        assertThat(changed.get(second.id())).isEqualByComparingTo("1300");
    }

    @Test
    void undoing_an_earlier_move_takes_its_money_out_of_the_later_ones() {
        ValueChain.Entry typed = typed(0, "1000");
        // First was 1100 (+100) and is gone; second still says 1300.
        ValueChain.Entry second = moved(2, "1300", "200");

        Map<UUID, BigDecimal> changed = ValueChain.rebuild(List.of(typed, second));

        assertThat(changed.get(second.id())).isEqualByComparingTo("1200");
    }

    @Test
    void a_move_dated_before_another_adds_to_the_later_one_too() {
        ValueChain.Entry typed = typed(0, "1000");
        ValueChain.Entry later = moved(5, "1200", "200");
        ValueChain.Entry earlier = moved(2, 60, "0", "50");

        Map<UUID, BigDecimal> changed = ValueChain.rebuild(List.of(typed, later, earlier));

        assertThat(changed.get(earlier.id())).isEqualByComparingTo("1050");
        assertThat(changed.get(later.id())).isEqualByComparingTo("1250");
    }

    @Test
    void a_typed_value_between_two_moves_is_the_new_starting_point() {
        ValueChain.Entry first = typed(0, "1000");
        ValueChain.Entry before = moved(1, "1100", "100");
        ValueChain.Entry retyped = typed(3, "5000");
        ValueChain.Entry after = moved(4, "1300", "200");

        Map<UUID, BigDecimal> changed = ValueChain.rebuild(List.of(first, before, retyped, after));

        assertThat(changed).containsOnlyKeys(after.id());
        assertThat(changed.get(after.id())).isEqualByComparingTo("5200");
    }

    @Test
    void the_first_entry_being_a_move_starts_from_zero() {
        ValueChain.Entry only = moved(0, "0", "250.00");

        assertThat(ValueChain.rebuild(List.of(only)).get(only.id())).isEqualByComparingTo("250.00");
    }

    @Test
    void entries_on_one_day_are_taken_in_the_order_they_were_written() {
        ValueChain.Entry typedLater =
                new ValueChain.Entry(
                        UUID.randomUUID(), DAY, AT.plusSeconds(10), new BigDecimal("900"), null);
        ValueChain.Entry move = moved(0, 0, "0", "100");
        ValueChain.Entry next = moved(1, "0", "1");

        Map<UUID, BigDecimal> changed =
                ValueChain.rebuild(new ArrayList<>(List.of(next, typedLater, move)));

        assertThat(changed.get(move.id())).as("before the typed value").isEqualByComparingTo("100");
        assertThat(changed.get(next.id())).as("after it").isEqualByComparingTo("901");
    }

    @Test
    void no_entries_change_nothing() {
        assertThat(ValueChain.rebuild(List.of())).isEmpty();
        assertThat(ValueChain.rebuild(List.of(typed(0, "5")))).isEmpty();
    }

    @Test
    void an_entry_reads_as_owned_only_with_money_moved_and_never_prints_a_value() {
        ValueChain.Entry typed = typed(0, "123.45");
        ValueChain.Entry move = moved(0, "1", "1");

        assertThat(typed.ownedByAMove()).isFalse();
        assertThat(move.ownedByAMove()).isTrue();
        assertThat(typed.toString()).doesNotContain("123.45");
    }

    @Test
    void an_entry_prints_its_id_and_never_its_value() {
        ValueChain.Entry entry = moved(2, "1234.56", "-789.01");
        assertThat(entry.toString()).contains(entry.id().toString());
        assertThat(entry.toString()).doesNotContain("1234.56").doesNotContain("789.01");
    }
}
