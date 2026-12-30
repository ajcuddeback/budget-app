package com.budgetowl.rule.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.budgetowl.checkin.domain.RuleMatchKind;
import com.budgetowl.rule.domain.RecentMatches.Recent;
import com.budgetowl.rule.domain.RecentMatches.Row;
import com.budgetowl.rule.domain.RuleMatcher.Candidate;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;

/** docs/features/rules.md, rule 4: what each rule matched recently. */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class RecentMatchesTest {

    private static final UUID CHECKING = UUID.randomUUID();
    private static final UUID CARD = UUID.randomUUID();
    private static final UUID GROCERIES = UUID.randomUUID();

    private static Candidate rule(RuleMatchKind kind, String text, String renameTo) {
        return new Candidate(
                UUID.randomUUID(),
                kind,
                RuleMatcher.fold(text),
                null,
                null,
                null,
                GROCERIES,
                renameTo);
    }

    private static Candidate name(RuleMatchKind kind, String text, UUID account) {
        return new Candidate(
                UUID.randomUUID(), kind, RuleMatcher.fold(text), account, null, null, null, null);
    }

    private static Row row(String date, String amount, String payee, UUID account) {
        return new Row(LocalDate.parse(date), new BigDecimal(amount), "USD", account, payee);
    }

    @Test
    void a_row_counts_for_the_first_rule_it_meets_so_a_shadowed_rule_meets_none() {
        Candidate broad = rule(RuleMatchKind.CONTAINS, "kroger", null);
        Candidate shadowed = rule(RuleMatchKind.EXACT, "KROGER #123", null);
        Candidate other = rule(RuleMatchKind.STARTS_WITH, "shell", null);
        List<Row> rows =
                List.of(
                        row("2026-12-20", "-54.20", "KROGER #123", CHECKING),
                        row("2026-12-02", "-12.00", "Kroger fuel", CHECKING),
                        row("2026-11-30", "-40.00", "Target", CHECKING));

        Map<UUID, Recent> found = RecentMatches.firstMatch(List.of(broad, shadowed, other), rows);

        assertThat(found.get(broad.id()).count()).isEqualTo(2);
        assertThat(found.get(broad.id()).latest()).contains(rows.getFirst());
        assertThat(found.get(shadowed.id())).isEqualTo(Recent.NONE);
        assertThat(found.get(other.id())).isEqualTo(Recent.NONE);
        assertThat(found.keySet()).containsExactly(broad.id(), shadowed.id(), other.id());
    }

    @Test
    void a_row_already_renamed_counts_for_the_first_rule_that_renames_to_its_payee() {
        Candidate renames = rule(RuleMatchKind.STARTS_WITH, "SQ *BLUE BOTTLE", "Blue Bottle");
        Candidate later = rule(RuleMatchKind.CONTAINS, "coffee", "Blue Bottle");
        List<Row> rows =
                List.of(
                        row("2026-12-21", "-3.50", "Blue Bottle", CHECKING),
                        row("2026-12-20", "-4.00", "SQ *BLUE BOTTLE 0412", CHECKING));

        Map<UUID, Recent> found = RecentMatches.firstMatch(List.of(renames, later), rows);

        assertThat(found.get(renames.id()).count()).isEqualTo(2);
        assertThat(found.get(renames.id()).latest().orElseThrow().payeeName())
                .isEqualTo("Blue Bottle");
        assertThat(found.get(later.id())).isEqualTo(Recent.NONE);
    }

    @Test
    void statement_names_count_money_out_only_and_a_shared_name_counts_for_both_bills() {
        Candidate volta = name(RuleMatchKind.CONTAINS, "volta", null);
        Candidate tecoGas = name(RuleMatchKind.STARTS_WITH, "VOLTA PIONEER", null);
        Candidate onCard = name(RuleMatchKind.CONTAINS, "volta", CARD);
        List<Row> rows =
                List.of(
                        row("2026-12-20", "65.00", "VOLTA PIONEER GAS", CHECKING),
                        row("2026-12-03", "-65.00", "VOLTA PIONEER GAS", CHECKING),
                        row("2026-11-03", "-61.10", "VOLTA", CHECKING));

        Map<UUID, Recent> found = RecentMatches.everyMatch(List.of(volta, tecoGas, onCard), rows);

        assertThat(found.get(volta.id()).count()).as("a refund is not a payment").isEqualTo(2);
        assertThat(found.get(volta.id()).latest()).contains(rows.get(1));
        assertThat(found.get(tecoGas.id()).count()).isEqualTo(1);
        assertThat(found.get(onCard.id())).as("only rows in its account").isEqualTo(Recent.NONE);
    }

    @Test
    void no_rules_and_no_rows_are_empty_and_a_row_with_no_payee_meets_nothing() {
        Candidate any = rule(RuleMatchKind.CONTAINS, "a", null);

        assertThat(RecentMatches.firstMatch(List.of(), List.of())).isEmpty();
        assertThat(RecentMatches.everyMatch(List.of(), List.of())).isEmpty();
        assertThat(
                        RecentMatches.firstMatch(
                                        List.of(any),
                                        List.of(row("2026-12-01", "-1.00", null, CHECKING)))
                                .get(any.id()))
                .isEqualTo(Recent.NONE);
    }

    @Test
    void a_count_always_has_its_latest_row() {
        assertThatThrownBy(() -> new Recent(1, Optional.empty()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(
                        () -> new Recent(0, Optional.of(row("2026-12-01", "-1.00", "x", CHECKING))))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
