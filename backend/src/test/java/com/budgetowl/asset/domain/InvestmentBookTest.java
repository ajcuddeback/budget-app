package com.budgetowl.asset.domain;

import static org.assertj.core.api.Assertions.assertThat;

import com.budgetowl.asset.domain.InvestmentBook.Holding;
import com.budgetowl.asset.domain.InvestmentBook.PricePoint;
import com.budgetowl.asset.domain.InvestmentBook.PriceSource;
import com.budgetowl.asset.domain.MetalMovements.Movement;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Currency;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;

/** What an investment held and was worth on a day (#99, assets.md "Valuation"). */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class InvestmentBookTest {

    private static final Currency USD = Currency.getInstance("USD");
    private static final Currency JPY = Currency.getInstance("JPY");

    private static final LocalDate JAN = LocalDate.of(2026, 1, 10);
    private static final LocalDate FEB = LocalDate.of(2026, 2, 10);
    private static final LocalDate MAR = LocalDate.of(2026, 3, 10);

    private static final UUID VTI = UUID.randomUUID();
    private static final UUID BND = UUID.randomUUID();
    private static final UUID CASH = UUID.randomUUID();

    private static Movement bought(LocalDate date, String quantity) {
        return new Movement(date, new BigDecimal(quantity));
    }

    private static Movement sold(LocalDate date, String quantity) {
        return new Movement(date, new BigDecimal(quantity).negate());
    }

    private static PricePoint price(LocalDate day, String price, PriceSource source) {
        return new PricePoint(day, new BigDecimal(price), source);
    }

    @Test
    void a_value_past_a_trillion_is_held_to_it_and_the_unheld_highest_is_known() {
        InvestmentBook book =
                new InvestmentBook(
                        USD,
                        List.of(
                                new Holding(
                                        VTI,
                                        SecurityType.FUND,
                                        List.of(bought(JAN, "999999999")),
                                        List.of(price(JAN, "999999", PriceSource.MANUAL))),
                                new Holding(
                                        BND,
                                        SecurityType.BOND,
                                        List.of(bought(JAN, "999999999")),
                                        List.of(price(JAN, "999999", PriceSource.MANUAL)))));

        assertThat(book.valueOn(JAN).value().amount())
                .isEqualByComparingTo(InvestmentBook.MAXIMUM_VALUE);
        assertThat(book.highestValue()).isEqualByComparingTo("1999997998000002");
    }

    @Test
    void the_value_is_the_quantity_of_the_day_times_the_price_of_the_day() {
        InvestmentBook book =
                new InvestmentBook(
                        USD,
                        List.of(
                                new Holding(
                                        VTI,
                                        SecurityType.FUND,
                                        List.of(bought(JAN, "10"), bought(MAR, "5")),
                                        List.of(
                                                price(JAN, "200", PriceSource.MANUAL),
                                                price(FEB, "210", PriceSource.FEED)))));

        assertThat(book.valueOn(JAN).value().amount()).isEqualByComparingTo("2000");
        assertThat(book.valueOn(FEB).value().amount()).isEqualByComparingTo("2100");
        assertThat(book.valueOn(MAR).value().amount()).isEqualByComparingTo("3150");
        assertThat(book.quantityOn(VTI, FEB)).isEqualByComparingTo("10");
    }

    @Test
    void each_position_is_rounded_half_even_to_the_minor_unit_once_and_then_added() {
        InvestmentBook book =
                new InvestmentBook(
                        USD,
                        List.of(
                                new Holding(
                                        VTI,
                                        SecurityType.STOCK,
                                        List.of(bought(JAN, "1")),
                                        List.of(price(JAN, "0.005", PriceSource.MANUAL))),
                                new Holding(
                                        BND,
                                        SecurityType.BOND,
                                        List.of(bought(JAN, "3")),
                                        List.of(price(JAN, "0.005", PriceSource.MANUAL)))));

        // 0.005 rounds half-even to 0.00 and 0.015 to 0.02: 0.02 in all. Adding first and
        // rounding the 0.020 once would give the same here only by luck; the parts are checked.
        assertThat(book.positionValueOn(VTI, JAN).orElseThrow().amount())
                .isEqualByComparingTo("0.00");
        assertThat(book.positionValueOn(BND, JAN).orElseThrow().amount())
                .isEqualByComparingTo("0.02");
        assertThat(book.valueOn(JAN).value().amount()).isEqualByComparingTo("0.02");
    }

    @Test
    void a_currency_with_no_minor_unit_rounds_to_whole_units() {
        InvestmentBook book =
                new InvestmentBook(
                        JPY,
                        List.of(
                                new Holding(
                                        VTI,
                                        SecurityType.STOCK,
                                        List.of(bought(JAN, "3")),
                                        List.of(price(JAN, "100.5", PriceSource.MANUAL)))));

        assertThat(book.valueOn(JAN).value().amount()).isEqualByComparingTo("302");
    }

    @Test
    void cash_counts_at_a_price_of_one_and_needs_no_price() {
        InvestmentBook book =
                new InvestmentBook(
                        USD,
                        List.of(
                                new Holding(
                                        CASH,
                                        SecurityType.CASH,
                                        List.of(bought(JAN, "250.50")),
                                        List.of())));

        assertThat(book.valueOn(JAN).value().amount()).isEqualByComparingTo("250.50");
        assertThat(book.priceOn(CASH, JAN).orElseThrow().price()).isEqualByComparingTo("1");
    }

    @Test
    void a_position_held_with_no_price_is_unpriced_and_adds_nothing() {
        InvestmentBook book =
                new InvestmentBook(
                        USD,
                        List.of(
                                new Holding(
                                        VTI,
                                        SecurityType.FUND,
                                        List.of(bought(JAN, "10")),
                                        List.of(price(JAN, "200", PriceSource.MANUAL))),
                                new Holding(
                                        BND,
                                        SecurityType.BOND,
                                        List.of(bought(JAN, "4")),
                                        List.of(price(MAR, "70", PriceSource.MANUAL)))));

        InvestmentBook.Valuation january = book.valueOn(JAN);
        assertThat(january.value().amount()).isEqualByComparingTo("2000");
        assertThat(january.unpriced()).isEqualTo(1);
        assertThat(book.positionValueOn(BND, JAN)).isEmpty();
        assertThat(book.valueOn(MAR).unpriced()).isZero();
    }

    @Test
    void with_nothing_held_priced_it_has_no_value_rather_than_zero() {
        InvestmentBook book =
                new InvestmentBook(
                        USD,
                        List.of(
                                new Holding(
                                        VTI,
                                        SecurityType.FUND,
                                        List.of(bought(JAN, "10")),
                                        List.of())));

        assertThat(book.valueOn(JAN).value()).isNull();
        assertThat(book.valueOn(JAN).unpriced()).isEqualTo(1);
    }

    @Test
    void sold_down_to_nothing_it_is_worth_zero_not_unknown() {
        InvestmentBook book =
                new InvestmentBook(
                        USD,
                        List.of(
                                new Holding(
                                        VTI,
                                        SecurityType.FUND,
                                        List.of(bought(JAN, "10"), sold(FEB, "10")),
                                        List.of())));

        assertThat(book.valueOn(FEB).value().amount()).isEqualByComparingTo("0");
        assertThat(book.positionValueOn(VTI, FEB).orElseThrow().isZero()).isTrue();
    }

    @Test
    void before_the_first_entry_the_holdings_have_not_started() {
        InvestmentBook book =
                new InvestmentBook(
                        USD,
                        List.of(
                                new Holding(
                                        VTI,
                                        SecurityType.FUND,
                                        List.of(bought(FEB, "10")),
                                        List.of(price(JAN, "200", PriceSource.MANUAL)))));

        assertThat(book.startedBy(JAN)).isFalse();
        assertThat(book.startedBy(FEB)).isTrue();
        assertThat(book.firstEntryDate()).contains(FEB);
        assertThat(new InvestmentBook(USD, List.of()).startedBy(MAR)).isFalse();
    }

    @Test
    void on_one_date_a_typed_price_wins_over_the_banks_and_the_banks_over_the_feeds() {
        InvestmentBook book =
                new InvestmentBook(
                        USD,
                        List.of(
                                new Holding(
                                        VTI,
                                        SecurityType.FUND,
                                        List.of(bought(JAN, "1")),
                                        List.of(
                                                price(JAN, "3", PriceSource.MANUAL),
                                                price(JAN, "1", PriceSource.FEED),
                                                price(JAN, "2", PriceSource.BANK),
                                                price(FEB, "5", PriceSource.FEED),
                                                price(FEB, "4", PriceSource.BANK)))));

        assertThat(book.priceOn(VTI, JAN).orElseThrow().source()).isEqualTo(PriceSource.MANUAL);
        assertThat(book.priceOn(VTI, FEB).orElseThrow().price()).isEqualByComparingTo("4");
        // A later date beats any source.
        assertThat(book.priceOn(VTI, MAR).orElseThrow().day()).isEqualTo(FEB);
    }

    @Test
    void the_days_its_value_can_change_are_its_entry_and_price_dates() {
        InvestmentBook book =
                new InvestmentBook(
                        USD,
                        List.of(
                                new Holding(
                                        VTI,
                                        SecurityType.FUND,
                                        List.of(bought(FEB, "1")),
                                        List.of(
                                                price(JAN, "3", PriceSource.MANUAL),
                                                price(MAR, "4", PriceSource.FEED)))));

        assertThat(book.changeDays()).containsExactly(JAN, FEB, MAR);
    }
}
