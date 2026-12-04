package com.budgetowl.debt.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.budgetowl.debt.persistence.DebtAnchorRepository.Anchor;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;

/**
 * Which kept anchors can be the one in force on some day (docs/features/debt-plan.md, "Old
 * statements"): every anchor except those superseded by a later-written confirmation dated on or
 * before it, and an old statement supersedes nothing.
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class DebtTimelineAnchorsTest {

    private static final UUID DEBT = UUID.randomUUID();
    private static final Instant T0 = Instant.parse("2026-01-01T00:00:00Z");

    private static Anchor anchor(String date, String balance, String source, int writtenAfter) {
        return new Anchor(
                UUID.randomUUID(),
                DEBT,
                LocalDate.parse(date),
                new BigDecimal(balance),
                source,
                T0.plusSeconds(writtenAfter));
    }

    private static List<String> balances(List<Anchor> kept) {
        return kept.stream().map(anchor -> anchor.balance().toPlainString()).toList();
    }

    private static List<Anchor> byDate(Anchor... anchors) {
        return java.util.Arrays.stream(anchors)
                .sorted(
                        java.util.Comparator.comparing(Anchor::anchorDate)
                                .thenComparing(Anchor::writtenAt))
                .toList();
    }

    @Test
    void a_confirmation_dated_earlier_than_a_guess_and_written_later_replaces_the_guess() {
        Anchor guess = anchor("2026-08-15", "1000", "CONFIRMED", 1);
        Anchor statement = anchor("2026-07-31", "800", "CONFIRMED", 2);

        List<Anchor> inForce = DebtTimeline.notSuperseded(byDate(guess, statement));

        assertThat(balances(inForce)).containsExactly("800");
    }

    @Test
    void a_confirmation_dated_later_than_a_guess_leaves_the_guess_in_force_before_it() {
        Anchor guess = anchor("2026-08-10", "1000", "CONFIRMED", 1);
        Anchor statement = anchor("2026-08-15", "800", "CONFIRMED", 2);

        List<Anchor> inForce = DebtTimeline.notSuperseded(byDate(guess, statement));

        assertThat(balances(inForce)).containsExactly("1000", "800");
    }

    @Test
    void an_old_statement_supersedes_nothing_whatever_it_was_written_after() {
        Anchor guess = anchor("2026-08-10", "1000", "CONFIRMED", 1);
        Anchor statement = anchor("2026-08-15", "800", "CONFIRMED", 2);
        Anchor old = anchor("2026-08-01", "5000", "PAST_STATEMENT", 3);

        List<Anchor> inForce = DebtTimeline.notSuperseded(byDate(guess, statement, old));

        assertThat(balances(inForce)).containsExactly("5000", "1000", "800");
    }

    @Test
    void an_old_statement_is_itself_replaced_by_a_confirmation_written_after_it_and_dated_before() {
        Anchor creation = anchor("2026-08-10", "1000", "CONFIRMED", 1);
        Anchor old = anchor("2026-07-01", "5000", "PAST_STATEMENT", 2);
        Anchor statement = anchor("2026-06-15", "900", "CONFIRMED", 3);

        List<Anchor> inForce = DebtTimeline.notSuperseded(byDate(creation, old, statement));

        assertThat(balances(inForce)).containsExactly("900");
    }

    @Test
    void anchors_written_at_the_same_instant_do_not_supersede_one_another() {
        Anchor first = anchor("2026-08-10", "1000", "CONFIRMED", 1);
        Anchor second = anchor("2026-08-01", "700", "CONFIRMED", 1);

        List<Anchor> inForce = DebtTimeline.notSuperseded(byDate(first, second));

        assertThat(balances(inForce)).containsExactly("700", "1000");
    }

    @Test
    void no_anchors_leaves_none() {
        assertThat(DebtTimeline.notSuperseded(List.of())).isEmpty();
    }
}
