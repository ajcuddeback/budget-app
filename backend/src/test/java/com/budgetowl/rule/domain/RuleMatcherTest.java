package com.budgetowl.rule.domain;

import static org.assertj.core.api.Assertions.assertThat;

import com.budgetowl.checkin.domain.RuleMatchKind;
import com.budgetowl.rule.domain.RuleMatcher.Candidate;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;

/** docs/features/transaction-rules.md, rules 1–3: what a rule matches, and which one wins. */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class RuleMatcherTest {

    private static final UUID GROCERIES = UUID.randomUUID();
    private static final UUID CHECKING = UUID.randomUUID();
    private static final UUID CARD = UUID.randomUUID();

    private static Candidate rule(RuleMatchKind kind, String text) {
        return new Candidate(
                UUID.randomUUID(), kind, RuleMatcher.fold(text), null, null, null, GROCERIES, null);
    }

    @Test
    void contains_starts_with_and_exact_ignore_case() {
        RuleMatcher contains = RuleMatcher.of(List.of(rule(RuleMatchKind.CONTAINS, "kroger")));
        RuleMatcher starts = RuleMatcher.of(List.of(rule(RuleMatchKind.STARTS_WITH, "Kroger")));
        RuleMatcher exact = RuleMatcher.of(List.of(rule(RuleMatchKind.EXACT, "KROGER")));

        assertThat(contains.first("SQ *KROGER #123", CHECKING, new BigDecimal("-5"))).isPresent();
        assertThat(starts.first("kroger #123", CHECKING, new BigDecimal("-5"))).isPresent();
        assertThat(starts.first("SQ *KROGER", CHECKING, new BigDecimal("-5"))).isEmpty();
        assertThat(exact.first(" Kroger ", CHECKING, new BigDecimal("-5"))).isPresent();
        assertThat(exact.first("Kroger #1", CHECKING, new BigDecimal("-5"))).isEmpty();
    }

    @Test
    void the_first_rule_in_order_wins_even_when_a_later_one_fits_better() {
        Candidate broad = rule(RuleMatchKind.CONTAINS, "amazon");
        Candidate narrow = rule(RuleMatchKind.EXACT, "amazon prime");

        RuleMatcher matcher = RuleMatcher.of(List.of(broad, narrow));

        assertThat(matcher.first("AMAZON PRIME", CHECKING, BigDecimal.ONE)).contains(broad);
    }

    @Test
    void the_account_and_the_range_narrow_a_rule_and_the_range_is_a_size() {
        Candidate onCard =
                new Candidate(
                        UUID.randomUUID(),
                        RuleMatchKind.CONTAINS,
                        "shell",
                        CARD,
                        new BigDecimal("10"),
                        new BigDecimal("80.00"),
                        GROCERIES,
                        null);
        RuleMatcher matcher = RuleMatcher.of(List.of(onCard));

        assertThat(matcher.first("SHELL OIL", CARD, new BigDecimal("-45.10"))).isPresent();
        assertThat(matcher.first("SHELL OIL", CARD, new BigDecimal("45.10")))
                .as("a refund of the same size")
                .isPresent();
        assertThat(matcher.first("SHELL OIL", CARD, new BigDecimal("-80.0000"))).isPresent();
        assertThat(matcher.first("SHELL OIL", CARD, new BigDecimal("-80.01"))).isEmpty();
        assertThat(matcher.first("SHELL OIL", CARD, new BigDecimal("-9.99"))).isEmpty();
        assertThat(matcher.first("SHELL OIL", CHECKING, new BigDecimal("-45.10"))).isEmpty();
    }

    @Test
    void a_row_with_no_payee_meets_no_rule() {
        RuleMatcher matcher = RuleMatcher.of(List.of(rule(RuleMatchKind.CONTAINS, "a")));

        assertThat(matcher.first(null, CHECKING, BigDecimal.ONE)).isEmpty();
        assertThat(matcher.first("  ", CHECKING, BigDecimal.ONE)).isEmpty();
    }

    @Test
    void a_rule_that_files_nothing_still_wins_and_acts_on_nothing() {
        Candidate archived =
                new Candidate(
                        UUID.randomUUID(),
                        RuleMatchKind.CONTAINS,
                        "kroger",
                        null,
                        null,
                        null,
                        null,
                        null);
        Candidate later = rule(RuleMatchKind.CONTAINS, "kroger");

        RuleMatcher matcher = RuleMatcher.of(List.of(archived, later));

        assertThat(matcher.first("KROGER", CHECKING, BigDecimal.ONE)).contains(archived);
        assertThat(archived.acts()).isFalse();
    }

    @Test
    void text_that_looks_like_a_pattern_is_only_text() {
        RuleMatcher matcher = RuleMatcher.of(List.of(rule(RuleMatchKind.CONTAINS, "(a+)+$")));

        assertThat(
                        matcher.first(
                                "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa!",
                                CHECKING,
                                BigDecimal.ONE))
                .isEmpty();
        assertThat(matcher.first("x(a+)+$y", CHECKING, BigDecimal.ONE)).isPresent();
    }
}
