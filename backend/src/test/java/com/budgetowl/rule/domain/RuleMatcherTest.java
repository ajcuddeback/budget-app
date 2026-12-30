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
    void all_lists_every_rule_the_row_meets_in_order_and_none_for_no_payee() {
        // #163: a bill's statement names need every match, so two bills are seen as two.
        Candidate broad = rule(RuleMatchKind.CONTAINS, "volta");
        Candidate other = rule(RuleMatchKind.EXACT, "kroger");
        Candidate narrow = rule(RuleMatchKind.STARTS_WITH, "volta pioneer");
        Candidate inCard =
                new Candidate(
                        UUID.randomUUID(),
                        RuleMatchKind.CONTAINS,
                        "volta",
                        CARD,
                        null,
                        null,
                        null,
                        null);

        RuleMatcher matcher = RuleMatcher.of(List.of(broad, other, narrow, inCard));

        assertThat(matcher.all("VOLTA PIONEER GAS", CHECKING, null)).containsExactly(broad, narrow);
        assertThat(matcher.all("VOLTA PIONEER GAS", CARD, BigDecimal.ONE))
                .containsExactly(broad, narrow, inCard);
        assertThat(matcher.all(null, CHECKING, null)).isEmpty();
        assertThat(matcher.all("  ", CHECKING, null)).isEmpty();
        assertThat(matcher.all("ENT", CHECKING, null)).isEmpty();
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
    void a_row_exactly_the_size_of_the_lower_end_is_in_range() {
        Candidate fromTen =
                new Candidate(
                        UUID.randomUUID(),
                        RuleMatchKind.CONTAINS,
                        "shell",
                        null,
                        new BigDecimal("10.00"),
                        null,
                        GROCERIES,
                        null);
        RuleMatcher matcher = RuleMatcher.of(List.of(fromTen));

        assertThat(matcher.first("SHELL OIL", CARD, new BigDecimal("-10"))).contains(fromTen);
    }

    @Test
    void a_row_with_no_amount_is_outside_any_range() {
        Candidate fromTen =
                new Candidate(
                        UUID.randomUUID(),
                        RuleMatchKind.CONTAINS,
                        "shell",
                        null,
                        new BigDecimal("10.00"),
                        null,
                        GROCERIES,
                        null);
        Candidate upToEighty =
                new Candidate(
                        UUID.randomUUID(),
                        RuleMatchKind.CONTAINS,
                        "shell",
                        null,
                        null,
                        new BigDecimal("80.00"),
                        GROCERIES,
                        null);

        assertThat(RuleMatcher.of(List.of(fromTen)).first("SHELL", CARD, null)).isEmpty();
        assertThat(RuleMatcher.of(List.of(upToEighty)).first("SHELL", CARD, null)).isEmpty();
        assertThat(
                        RuleMatcher.of(List.of(rule(RuleMatchKind.CONTAINS, "shell")))
                                .first("SHELL", CARD, null))
                .isPresent();
    }

    @Test
    void a_matcher_knows_whether_it_has_any_rules() {
        assertThat(RuleMatcher.of(List.of()).isEmpty()).isTrue();
        assertThat(RuleMatcher.of(List.of(rule(RuleMatchKind.EXACT, "a"))).isEmpty()).isFalse();
    }

    @Test
    void a_rule_acts_when_it_files_or_renames() {
        Candidate renames =
                new Candidate(
                        UUID.randomUUID(),
                        RuleMatchKind.EXACT,
                        "amzn mktp",
                        null,
                        null,
                        null,
                        null,
                        "Amazon");

        assertThat(renames.acts()).isTrue();
        assertThat(rule(RuleMatchKind.EXACT, "a").acts()).isTrue();
    }

    @Test
    void a_rule_prints_no_payee_text() {
        UUID id = UUID.fromString("00000000-0000-0000-0000-000000000099");
        Candidate candidate =
                new Candidate(id, RuleMatchKind.EXACT, "kroger", null, null, null, null, null);

        assertThat(candidate).hasToString("Candidate[id=" + id + "]");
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
