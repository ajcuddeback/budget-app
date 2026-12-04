package com.budgetowl.debt.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;

import java.math.BigDecimal;
import java.time.YearMonth;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** A debt's terms, from a month (ADR-0056). */
class DebtTermsRowTest {

    private static final UUID HOUSEHOLD = UUID.randomUUID();

    @Test
    void a_month_uses_the_latest_row_that_started_on_or_before_it() {
        DebtTermsRow first = first("100");
        DebtTermsRow spring = from(first, "2027-03");
        DebtTermsRow winter = from(first, "2026-12");
        List<DebtTermsRow> all = List.of(spring, first, winter);

        assertThat(DebtTermsRow.inEffectIn(all, YearMonth.of(2026, 11))).isSameAs(first);
        assertThat(DebtTermsRow.inEffectIn(all, YearMonth.of(2026, 12)))
                .as("the month a row starts in is the first month it applies")
                .isSameAs(winter);
        assertThat(DebtTermsRow.inEffectIn(all, YearMonth.of(2027, 2))).isSameAs(winter);
        assertThat(DebtTermsRow.inEffectIn(all, YearMonth.of(2027, 3))).isSameAs(spring);
        assertThat(DebtTermsRow.inEffectIn(all, YearMonth.of(1950, 1)))
                .as("the first row has always applied")
                .isSameAs(first);
    }

    @Test
    void a_debt_with_no_row_for_a_month_is_a_broken_invariant() {
        assertThatIllegalStateException()
                .isThrownBy(() -> DebtTermsRow.inEffectIn(List.of(), YearMonth.of(2026, 8)));
        assertThatIllegalStateException()
                .isThrownBy(
                        () ->
                                DebtTermsRow.inEffectIn(
                                        List.of(from(first("100"), "2026-12")),
                                        YearMonth.of(2026, 8)));
    }

    @Test
    void a_draft_starts_as_a_copy_and_changing_it_leaves_the_row_it_came_from() {
        DebtTermsRow base = first("100");
        base.enterApr(new BigDecimal("12.000"));
        base.setEscrowPerPayment(new BigDecimal("600"));
        DebtTermsRow draft = DebtTermsRow.copyFrom(base, YearMonth.of(2027, 1));

        assertThat(draft.sameFiguresAs(base)).isTrue();
        assertThat(draft.effectiveMonth()).contains(YearMonth.of(2027, 1));
        assertThat(base.effectiveMonth()).isEmpty();

        draft.setEscrowPerPayment(new BigDecimal("650"));
        draft.releaseApr();

        assertThat(draft.sameFiguresAs(base)).isFalse();
        assertThat(base.escrowPerPayment()).contains(new BigDecimal("600"));
        assertThat(base.apr()).contains(new BigDecimal("12.000"));
        assertThat(draft.apr()).isEmpty();
    }

    @Test
    void the_same_figures_at_another_scale_are_the_same_figures() {
        DebtTermsRow a = first("100");
        a.setExtraPerMonth(new BigDecimal("5.0"));
        DebtTermsRow b = DebtTermsRow.copyFrom(a, YearMonth.of(2027, 1));
        b.setExtraPerMonth(new BigDecimal("5.0000"));
        b.setMinimumPayment(new BigDecimal("100.00"));

        assertThat(a.sameFiguresAs(b)).isTrue();
        b.setExtraPerMonth(null);
        assertThat(a.sameFiguresAs(b)).isFalse();
    }

    @Test
    void the_rules_the_debts_columns_have_hold_for_every_row() {
        DebtTermsRow row = first("100");

        assertThatIllegalArgumentException()
                .isThrownBy(() -> row.setMinimumPayment(BigDecimal.valueOf(-1)));
        assertThatIllegalArgumentException().isThrownBy(() -> row.enterApr(BigDecimal.valueOf(-1)));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> row.enterApr(BigDecimal.valueOf(1000)));
        assertThatIllegalArgumentException().isThrownBy(() -> row.enterPayment(BigDecimal.ZERO));
        assertThatIllegalArgumentException().isThrownBy(() -> row.enterMonthsLeft(0));
        assertThatIllegalArgumentException().isThrownBy(() -> row.setOriginalTermMonths(601));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> row.setFeesPerPayment(BigDecimal.valueOf(-1)));
        row.enterApr(BigDecimal.ZERO);
        row.setMinimumPayment(BigDecimal.ZERO);
        assertThat(row.apr()).as("zero is a real promotional rate").contains(BigDecimal.ZERO);
    }

    @Test
    void three_entered_values_over_determine_and_the_horizon_has_one_face() {
        DebtTermsRow row = first("100");
        row.enterApr(new BigDecimal("5"));
        row.enterPayment(new BigDecimal("300"));

        assertThat(row.isOverDetermined()).isFalse();
        row.enterMonthsLeft(24);
        assertThat(row.isOverDetermined()).isTrue();
        assertThat(row.hasEnteredHorizon()).isTrue();
        row.enterPayoffMonth(YearMonth.of(2028, 9));
        assertThat(row.monthsLeft()).as("the two faces are one unknown").isEmpty();
        assertThat(row.payoffMonth()).contains(YearMonth.of(2028, 9));
        assertThat(row.hasBothFacesOfTheHorizon()).isFalse();
        row.releaseHorizon();
        assertThat(row.isOverDetermined()).isFalse();
    }

    @Test
    void a_first_row_belongs_to_one_debt_only() {
        DebtTermsRow row = first("100");
        UUID debt = UUID.randomUUID();
        row.forDebt(debt);

        row.forDebt(debt);
        assertThatIllegalStateException().isThrownBy(() -> row.forDebt(UUID.randomUUID()));
        assertThat(row.debtId()).isEqualTo(debt);
    }

    @Test
    void a_row_is_never_printed_with_a_rate_or_an_amount() {
        DebtTermsRow row = first("1234.56");
        row.enterApr(new BigDecimal("22.900"));

        assertThat(row.toString()).doesNotContain("1234").doesNotContain("22.9");
    }

    private static DebtTermsRow first(String minimum) {
        return DebtTermsRow.startingWith(HOUSEHOLD, new BigDecimal(minimum));
    }

    private static DebtTermsRow from(DebtTermsRow base, String month) {
        return DebtTermsRow.copyFrom(base, YearMonth.parse(month));
    }
}
