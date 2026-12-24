package com.budgetowl.asset.domain;

import static com.budgetowl.asset.domain.Investments.HOUSEHOLD;
import static com.budgetowl.asset.domain.Investments.INVESTMENT;
import static com.budgetowl.asset.domain.Investments.POSITION;
import static com.budgetowl.asset.domain.Investments.USD;
import static com.budgetowl.asset.domain.Investments.aSavedCashLine;
import static com.budgetowl.asset.domain.Investments.aSavedPosition;
import static com.budgetowl.asset.domain.Investments.anInvestment;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

import com.budgetowl.domain.Ids;
import com.budgetowl.household.domain.Household;
import java.math.BigDecimal;
import java.time.Instant;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.util.ReflectionTestUtils;

/** What an investment holds of one ticker, or its cash line (#99, assets.md "Investments"). */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class InvestmentPositionTest {

    private static final Instant NOW = Instant.parse("2026-12-24T12:00:00Z");

    private static Asset saved(AssetKind kind) {
        return Ids.withId(
                Asset.of(
                        Ids.withId(Household.named("Rivera Household", USD), HOUSEHOLD),
                        "Brokerage",
                        kind,
                        USD),
                INVESTMENT);
    }

    @Test
    void a_ticker_position_belongs_to_its_investment_and_holds_nothing_yet() {
        InvestmentPosition position =
                InvestmentPosition.of(anInvestment(), "VTI", SecurityType.FUND);

        assertThat(position.householdId()).isEqualTo(HOUSEHOLD);
        assertThat(position.assetId()).isEqualTo(INVESTMENT);
        assertThat(position.symbol()).contains("VTI");
        assertThat(position.type()).isEqualTo(SecurityType.FUND);
        assertThat(position.isCash()).isFalse();
        assertThat(position.source()).isEqualTo(InvestmentSource.MANUAL);
        assertThat(position.quantity()).isEqualByComparingTo("0");
        assertThat(position.quantity().scale()).isEqualTo(InvestmentPosition.QUANTITY_SCALE);
        assertThat(position.name()).isEmpty();
    }

    @Test
    void the_cash_line_has_no_ticker() {
        InvestmentPosition cash = InvestmentPosition.cash(anInvestment());

        assertThat(cash.symbol()).isEmpty();
        assertThat(cash.type()).isEqualTo(SecurityType.CASH);
        assertThat(cash.isCash()).isTrue();
        assertThat(cash.assetId()).isEqualTo(INVESTMENT);
    }

    @Test
    void a_ticker_position_cannot_be_the_cash_line() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> InvestmentPosition.of(anInvestment(), "VTI", SecurityType.CASH));
    }

    @Test
    void a_ticker_position_needs_a_type() {
        assertThatNullPointerException()
                .isThrownBy(() -> InvestmentPosition.of(anInvestment(), "VTI", null));
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"vti", "VT I", "-VTI", ".VTI", "VTI/X", "ABCDEFGHIJKLMNOP"})
    void a_ticker_that_is_not_the_stored_shape_is_refused(String symbol) {
        assertThatIllegalArgumentException()
                .isThrownBy(
                        () -> InvestmentPosition.of(anInvestment(), symbol, SecurityType.STOCK));
    }

    @ParameterizedTest
    @ValueSource(strings = {"A", "BRK.B", "RDS-A", "9984", "ABCDEFGHIJKLMNO"})
    void a_ticker_of_one_to_fifteen_letters_digits_dots_and_dashes_is_kept(String symbol) {
        assertThat(InvestmentPosition.of(anInvestment(), symbol, SecurityType.STOCK).symbol())
                .contains(symbol);
    }

    @EnumSource(value = AssetKind.class, names = "INVESTMENT", mode = EnumSource.Mode.EXCLUDE)
    @ParameterizedTest
    void only_an_investment_holds_positions(AssetKind kind) {
        Asset other = saved(kind);

        assertThatIllegalArgumentException()
                .isThrownBy(() -> InvestmentPosition.of(other, "VTI", SecurityType.STOCK));
        assertThatIllegalArgumentException().isThrownBy(() -> InvestmentPosition.cash(other));
    }

    @Test
    void a_position_needs_a_saved_anInvestment() {
        Asset unsaved =
                Asset.of(
                        Ids.withId(Household.named("Rivera Household", USD), HOUSEHOLD),
                        "Brokerage",
                        AssetKind.INVESTMENT,
                        USD);

        assertThatNullPointerException().isThrownBy(() -> InvestmentPosition.cash(null));
        assertThatNullPointerException().isThrownBy(() -> InvestmentPosition.cash(unsaved));
    }

    @ParameterizedTest
    @CsvSource({"' vti ', VTI", "brk.b, BRK.B", "Rds-a, RDS-A", "'\tabc\n', ABC"})
    void a_typed_ticker_is_trimmed_and_upper_cased(String typed, String normalised) {
        assertThat(InvestmentPosition.normalise(typed)).contains(normalised);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"  ", "VT I", "VTI$", "abcdefghijklmnop"})
    void a_typed_ticker_that_is_still_not_a_ticker_normalises_to_nothing(String typed) {
        assertThat(InvestmentPosition.normalise(typed)).isEmpty();
    }

    @Test
    void a_name_is_trimmed() {
        InvestmentPosition position = aSavedPosition("VTI");

        position.rename("  Total Stock Market  ");

        assertThat(position.name()).contains("Total Stock Market");
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"   "})
    void a_blank_name_removes_it(String blank) {
        InvestmentPosition position = aSavedPosition("VTI");
        position.rename("Total Stock Market");

        position.rename(blank);

        assertThat(position.name()).isEmpty();
    }

    @Test
    void a_name_of_a_hundred_characters_is_kept_and_one_more_is_refused() {
        InvestmentPosition position = aSavedPosition("VTI");
        String hundred = "n".repeat(InvestmentPosition.NAME_MAX_LENGTH);

        position.rename(hundred);

        assertThat(position.name()).contains(hundred);
        assertThatIllegalArgumentException().isThrownBy(() -> position.rename(hundred + "n"));
        assertThat(position.name()).contains(hundred);
    }

    @Test
    void a_name_is_counted_in_characters_not_utf16_units() {
        InvestmentPosition position = aSavedPosition("VTI");
        String emoji = "\uD83D\uDCC8".repeat(InvestmentPosition.NAME_MAX_LENGTH);

        position.rename(emoji);

        assertThat(position.name()).contains(emoji);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" \t "})
    void a_blank_name_from_outside_fits_as_none(String blank) {
        assertThat(InvestmentPosition.fittedName(blank)).isNull();
    }

    @Test
    void a_name_from_outside_that_fits_is_only_trimmed() {
        String hundred = "n".repeat(InvestmentPosition.NAME_MAX_LENGTH);

        assertThat(InvestmentPosition.fittedName("  Vanguard  ")).isEqualTo("Vanguard");
        assertThat(InvestmentPosition.fittedName(" " + hundred + " ")).isEqualTo(hundred);
    }

    @Test
    void a_name_from_outside_that_is_too_long_is_cut_to_a_hundred_characters() {
        String long_ = "n".repeat(InvestmentPosition.NAME_MAX_LENGTH + 20);

        assertThat(InvestmentPosition.fittedName(long_))
                .isEqualTo("n".repeat(InvestmentPosition.NAME_MAX_LENGTH));
    }

    @Test
    void a_cut_name_never_splits_a_character_or_ends_in_space() {
        String emoji = "\uD83D\uDCC8";
        String name = emoji.repeat(98) + " x" + "y".repeat(10);

        String fitted = InvestmentPosition.fittedName(name);

        assertThat(fitted).isEqualTo(emoji.repeat(98) + " x");
        assertThat(fitted.codePointCount(0, fitted.length())).isEqualTo(100);
        assertThat(InvestmentPosition.fittedName(emoji.repeat(99) + " " + "z".repeat(5)))
                .isEqualTo(emoji.repeat(99));
    }

    @Test
    void a_ticker_position_can_change_between_security_types() {
        InvestmentPosition position = aSavedPosition("VTI");

        position.retype(SecurityType.FUND);

        assertThat(position.type()).isEqualTo(SecurityType.FUND);
    }

    @Test
    void a_ticker_position_never_becomes_the_cash_line() {
        InvestmentPosition position = aSavedPosition("VTI");

        assertThatIllegalArgumentException().isThrownBy(() -> position.retype(SecurityType.CASH));
        assertThat(position.type()).isEqualTo(SecurityType.STOCK);
    }

    @Test
    void the_cash_line_never_becomes_a_ticker_but_may_be_retyped_as_cash() {
        InvestmentPosition cash = aSavedCashLine();

        assertThatIllegalArgumentException().isThrownBy(() -> cash.retype(SecurityType.BOND));

        cash.retype(SecurityType.CASH);
        assertThat(cash.type()).isEqualTo(SecurityType.CASH);
    }

    @Test
    void retyping_needs_a_type() {
        InvestmentPosition position = aSavedPosition("VTI");

        assertThatNullPointerException().isThrownBy(() -> position.retype(null));
    }

    @Test
    void a_bank_sync_marks_where_the_quantity_came_from() {
        InvestmentPosition position = aSavedPosition("VTI");

        position.fromBank();

        assertThat(position.source()).isEqualTo(InvestmentSource.BANK);
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "12.5", "0.00000001", "999999999.99999999", "3.1400000000000"})
    void the_quantity_follows_a_total_of_zero_or_more_at_eight_decimals(String total) {
        InvestmentPosition position = aSavedPosition("VTI");

        position.followEntries(new BigDecimal(total), NOW);

        assertThat(position.quantity()).isEqualByComparingTo(total);
        assertThat(position.quantity().scale()).isEqualTo(InvestmentPosition.QUANTITY_SCALE);
    }

    @ParameterizedTest
    @ValueSource(strings = {"-0.00000001", "1000000000", "1000000001", "0.000000001"})
    void a_total_below_zero_at_the_maximum_or_finer_than_eight_decimals_is_refused(String total) {
        InvestmentPosition position = aSavedPosition("VTI");

        assertThatIllegalArgumentException()
                .isThrownBy(() -> position.followEntries(new BigDecimal(total), NOW));
        assertThat(position.quantity()).isEqualByComparingTo("0");
    }

    @Test
    void a_missing_total_is_refused() {
        InvestmentPosition position = aSavedPosition("VTI");

        assertThatIllegalArgumentException().isThrownBy(() -> position.followEntries(null, NOW));
    }

    @Test
    void following_entries_on_a_stopped_clock_still_moves_the_stamp_forward() {
        InvestmentPosition position = aSavedPosition("VTI");

        position.followEntries(new BigDecimal("1"), NOW);
        position.followEntries(new BigDecimal("2"), NOW);
        Instant stopped = (Instant) ReflectionTestUtils.getField(position, "updatedAt");
        position.followEntries(new BigDecimal("3"), NOW.plusSeconds(60));

        assertThat(stopped).isEqualTo(NOW.plusNanos(1_000));
        assertThat(ReflectionTestUtils.getField(position, "updatedAt"))
                .isEqualTo(NOW.plusSeconds(60));
    }

    @Test
    void its_text_is_ids_and_never_the_ticker() {
        InvestmentPosition position = aSavedPosition("VTI");

        assertThat(position.id()).isEqualTo(POSITION);
        assertThat(position.toString())
                .isEqualTo("InvestmentPosition[id=" + POSITION + ", assetId=" + INVESTMENT + "]");
    }
}
