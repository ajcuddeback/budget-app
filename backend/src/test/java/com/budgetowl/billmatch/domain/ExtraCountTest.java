package com.budgetowl.billmatch.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

import com.budgetowl.billmatch.domain.ExtraCount.Planned;
import com.budgetowl.billmatch.domain.StatementMatch.OpenDate;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;

/** "Count the extra $X toward {Month}'s planned extra?" (#170): which planned extra, and X. */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class ExtraCountTest {

    private static final UUID LOAN = UUID.fromString("00000000-0000-4000-8000-0000000000a1");
    private static final UUID OTHER = UUID.fromString("00000000-0000-4000-8000-0000000000a2");
    private static final LocalDate DUE = LocalDate.of(2026, 12, 15);

    private static OpenDate fixed(String expected) {
        return new OpenDate(DUE, new BigDecimal(expected), null, false);
    }

    private static OpenDate varies(String expected, String giveOrTake) {
        return new OpenDate(DUE, new BigDecimal(expected), new BigDecimal(giveOrTake), false);
    }

    private static Planned own(String remaining) {
        return new Planned(UUID.randomUUID(), LOAN, null, new BigDecimal(remaining));
    }

    private static BigDecimal money(String amount) {
        return new BigDecimal(amount);
    }

    @Test
    void the_extra_is_what_was_paid_beyond_the_scheduled_amount() {
        assertThat(ExtraCount.extra(money("450.00"), fixed("300.00"), money("500.00")))
                .hasValueSatisfying(x -> assertThat(x).isEqualByComparingTo("150.00"));
    }

    @Test
    void it_is_measured_from_the_scheduled_amount_not_the_top_of_the_range() {
        assertThat(ExtraCount.extra(money("450.00"), varies("300.00", "20.00"), money("500.00")))
                .hasValueSatisfying(x -> assertThat(x).isEqualByComparingTo("150.00"));
    }

    @Test
    void it_is_capped_at_what_is_left_of_the_planned_extra() {
        assertThat(ExtraCount.extra(money("450.00"), fixed("300.00"), money("100.00")))
                .hasValueSatisfying(x -> assertThat(x).isEqualByComparingTo("100.00"));
        assertThat(ExtraCount.extra(money("450.00"), fixed("300.00"), money("150.00")))
                .hasValueSatisfying(x -> assertThat(x).isEqualByComparingTo("150.00"));
    }

    @Test
    void nothing_is_offered_at_or_inside_the_top_of_the_range() {
        assertThat(ExtraCount.extra(money("300.00"), fixed("300.00"), money("500.00"))).isEmpty();
        assertThat(ExtraCount.extra(money("320.00"), varies("300.00", "20.00"), money("500.00")))
                .isEmpty();
        assertThat(ExtraCount.extra(money("250.00"), fixed("300.00"), money("500.00"))).isEmpty();
    }

    @Test
    void one_cent_above_the_range_counts_the_cents_beyond_the_scheduled_amount() {
        assertThat(ExtraCount.extra(money("320.01"), varies("300.00", "20.00"), money("500.00")))
                .hasValueSatisfying(x -> assertThat(x).isEqualByComparingTo("20.01"));
        assertThat(ExtraCount.extra(money("300.01"), fixed("300.00"), money("500.00")))
                .hasValueSatisfying(x -> assertThat(x).isEqualByComparingTo("0.01"));
    }

    @Test
    void nothing_is_offered_when_nothing_is_left() {
        assertThat(ExtraCount.extra(money("450.00"), fixed("300.00"), BigDecimal.ZERO)).isEmpty();
    }

    @Test
    void the_debts_own_planned_extra_or_one_the_plan_sends_here_is_picked_in_order() {
        Planned elsewhere = new Planned(UUID.randomUUID(), OTHER, null, money("100"));
        Planned spent = own("0");
        Planned plan = new Planned(UUID.randomUUID(), null, LOAN, money("80"));
        Planned mine = own("200");

        assertThat(ExtraCount.pick(List.of(elsewhere, spent, plan, mine), LOAN)).contains(plan);
        assertThat(ExtraCount.pick(List.of(elsewhere, spent, mine, plan), LOAN)).contains(mine);
    }

    @Test
    void a_let_the_plan_decide_row_sent_to_another_debt_or_nowhere_is_not_this_debts() {
        Planned toOther = new Planned(UUID.randomUUID(), null, OTHER, money("80"));
        Planned nowhere = new Planned(UUID.randomUUID(), null, null, money("80"));

        assertThat(ExtraCount.pick(List.of(toOther, nowhere), LOAN)).isEmpty();
        assertThat(ExtraCount.pick(List.of(), LOAN)).isEmpty();
    }

    @Test
    void the_offer_names_the_planned_extra_and_the_amount() {
        Planned mine = own("500.00");

        assertThat(ExtraCount.offer(money("450.00"), fixed("300.00"), List.of(mine), LOAN))
                .hasValueSatisfying(
                        offer -> {
                            assertThat(offer.plannedExtraId()).isEqualTo(mine.id());
                            assertThat(offer.amount()).isEqualByComparingTo("150.00");
                        });
        assertThat(ExtraCount.offer(money("300.00"), fixed("300.00"), List.of(mine), LOAN))
                .isEmpty();
        assertThat(ExtraCount.offer(money("450.00"), fixed("300.00"), List.of(own("0")), LOAN))
                .isEmpty();
    }

    @Test
    void nothing_it_reads_may_be_missing_and_nothing_it_returns_is_printed() {
        assertThatNullPointerException().isThrownBy(() -> ExtraCount.pick(List.of(), null));
        assertThatNullPointerException()
                .isThrownBy(() -> ExtraCount.extra(null, fixed("1"), BigDecimal.ONE));
        assertThatNullPointerException()
                .isThrownBy(() -> ExtraCount.extra(BigDecimal.ONE, null, BigDecimal.ONE));
        assertThatNullPointerException()
                .isThrownBy(() -> ExtraCount.extra(BigDecimal.ONE, fixed("1"), null));
        assertThatNullPointerException()
                .isThrownBy(() -> new Planned(null, LOAN, null, BigDecimal.ONE));
        assertThatNullPointerException()
                .isThrownBy(() -> new Planned(UUID.randomUUID(), LOAN, null, null));
        assertThatNullPointerException()
                .isThrownBy(() -> new ExtraCount.Offer(null, BigDecimal.ONE));
        assertThatNullPointerException()
                .isThrownBy(() -> new ExtraCount.Offer(UUID.randomUUID(), null));
        assertThat(own("12.34").toString()).doesNotContain("12.34");
        assertThat(new ExtraCount.Offer(LOAN, money("12.34")).toString()).doesNotContain("12.34");
    }

    // ------------------------------------------------------------------- a card payment (#172)

    @Test
    void a_card_payment_counts_what_it_paid_beyond_the_regular_payment() {
        assertThat(
                        ExtraCount.cardExtra(
                                money("1400.00"), money("50.00"), money("0"), money("1400.00")))
                .hasValueSatisfying(x -> assertThat(x).isEqualByComparingTo("1350.00"));
    }

    @Test
    void the_whole_card_payment_counts_once_an_earlier_one_met_the_regular_payment() {
        assertThat(
                        ExtraCount.cardExtra(
                                money("300.00"), money("50.00"), money("50.00"), money("1400.00")))
                .hasValueSatisfying(x -> assertThat(x).isEqualByComparingTo("300.00"));
        assertThat(
                        ExtraCount.cardExtra(
                                money("300.00"), money("50.00"), money("20.00"), money("1400.00")))
                .as("what is still due of the regular payment comes off first")
                .hasValueSatisfying(x -> assertThat(x).isEqualByComparingTo("270.00"));
    }

    @Test
    void a_card_payment_is_capped_at_what_is_left_of_the_planned_extra() {
        assertThat(
                        ExtraCount.cardExtra(
                                money("1400.00"), money("50.00"), money("0"), money("500.00")))
                .hasValueSatisfying(x -> assertThat(x).isEqualByComparingTo("500.00"));
    }

    @Test
    void a_card_payment_of_no_more_than_the_regular_payment_counts_nothing() {
        assertThat(
                        ExtraCount.cardExtra(
                                money("50.00"), money("50.00"), money("0"), money("500.00")))
                .isEmpty();
        assertThat(
                        ExtraCount.cardExtra(
                                money("40.00"), money("50.00"), money("0"), money("500.00")))
                .isEmpty();
        assertThat(ExtraCount.cardExtra(money("400.00"), money("50.00"), money("0"), money("0")))
                .as("nothing left of the planned extra")
                .isEmpty();
    }

    @Test
    void the_card_offer_names_the_planned_extra_it_picks() {
        Planned theirs = new Planned(UUID.randomUUID(), OTHER, null, money("900.00"));
        Planned mine = own("600.00");

        assertThat(
                        ExtraCount.cardOffer(
                                money("1000.00"),
                                money("50.00"),
                                money("0"),
                                List.of(theirs, mine),
                                LOAN))
                .hasValueSatisfying(
                        offer -> {
                            assertThat(offer.plannedExtraId()).isEqualTo(mine.id());
                            assertThat(offer.amount()).isEqualByComparingTo("600.00");
                        });
        assertThat(
                        ExtraCount.cardOffer(
                                money("1000.00"), money("50.00"), money("0"), List.of(), LOAN))
                .isEmpty();
    }
}
