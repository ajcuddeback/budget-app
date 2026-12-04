package com.budgetowl.bill.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;

import com.budgetowl.common.Money;
import com.budgetowl.common.schedule.Recurrence;
import com.budgetowl.domain.Ids;
import com.budgetowl.household.domain.Household;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Currency;
import java.util.List;
import org.junit.jupiter.api.Test;

/** A bill's amount terms, from a date (ADR-0056). */
class BillTermsTest {

    private static final Currency GBP = Currency.getInstance("GBP");

    @Test
    void an_occurrence_uses_the_latest_terms_that_started_on_or_before_its_due_date() {
        BillTerms first = terms(null, "40.00");
        BillTerms raised = terms("2026-09-01", "55.00");
        BillTerms later = terms("2027-01-01", "60.00");
        List<BillTerms> all = List.of(later, first, raised);

        assertThat(BillTerms.inEffectOn(all, LocalDate.parse("2026-08-31"))).isSameAs(first);
        assertThat(BillTerms.inEffectOn(all, LocalDate.parse("2026-09-01")))
                .as("the date a row starts on is the first day it applies")
                .isSameAs(raised);
        assertThat(BillTerms.inEffectOn(all, LocalDate.parse("2026-12-31"))).isSameAs(raised);
        assertThat(BillTerms.inEffectOn(all, LocalDate.parse("2099-01-01"))).isSameAs(later);
        assertThat(BillTerms.inEffectOn(all, LocalDate.parse("1901-01-01")))
                .as("the first row has always applied")
                .isSameAs(first);
    }

    @Test
    void a_bill_with_no_terms_at_all_is_a_broken_invariant_and_not_a_default() {
        assertThatIllegalStateException()
                .isThrownBy(() -> BillTerms.inEffectOn(List.of(), LocalDate.parse("2026-09-01")));
        assertThatIllegalStateException()
                .isThrownBy(
                        () ->
                                BillTerms.inEffectOn(
                                        List.of(terms("2026-09-01", "55.00")),
                                        LocalDate.parse("2026-08-31")));
    }

    @Test
    void the_figures_carry_the_rules_the_bills_columns_have() {
        Bill bill = bill();

        assertThatIllegalArgumentException()
                .isThrownBy(
                        () -> BillTerms.of(bill, null, Money.of("-1.00", "GBP"), false, null, GBP));
        assertThatIllegalArgumentException()
                .isThrownBy(
                        () -> BillTerms.of(bill, null, Money.of("1.00", "EUR"), false, null, GBP))
                .withMessageContaining("base currency");
        assertThatIllegalArgumentException()
                .as("a varying amount needs a tolerance")
                .isThrownBy(
                        () -> BillTerms.of(bill, null, Money.of("1.00", "GBP"), true, null, GBP));
        assertThatIllegalArgumentException()
                .as("a fixed amount has none")
                .isThrownBy(
                        () ->
                                BillTerms.of(
                                        bill,
                                        null,
                                        Money.of("1.00", "GBP"),
                                        false,
                                        new BigDecimal("2.00"),
                                        GBP));
        assertThat(BillTerms.of(bill, null, Money.zero(GBP), false, null, GBP).expectedAmount())
                .as("a bill that is nothing right now is still a bill")
                .isEqualByComparingTo("0");
    }

    @Test
    void rows_with_the_same_figures_are_the_same_whatever_their_dates() {
        BillTerms a = terms(null, "40.00");
        BillTerms b = terms("2026-09-01", "40.0000");

        assertThat(a.sameFiguresAs(b)).isTrue();
        assertThat(a.sameFiguresAs(terms("2026-09-01", "40.01"))).isFalse();
        assertThat(
                        a.sameFiguresAs(
                                BillTerms.of(
                                        bill(),
                                        null,
                                        Money.of("40.00", "GBP"),
                                        true,
                                        new BigDecimal("5"),
                                        GBP)))
                .isFalse();
    }

    @Test
    void a_row_is_never_printed_with_its_amount() {
        assertThat(terms(null, "1234.56").toString()).doesNotContain("1234");
    }

    private static BillTerms terms(String from, String amount) {
        return BillTerms.of(
                bill(),
                from == null ? null : LocalDate.parse(from),
                Money.of(amount, "GBP"),
                false,
                null,
                GBP);
    }

    private static Bill bill() {
        Household household = Ids.withId(Household.named("Ada and Grace", GBP));
        return Ids.withId(
                Bill.of(household, "Water", Money.of("40.00", "GBP"), Recurrence.monthly(15), GBP));
    }
}
