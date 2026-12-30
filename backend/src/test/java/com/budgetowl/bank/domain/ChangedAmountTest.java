package com.budgetowl.bank.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class ChangedAmountTest {

    private static final LocalDate DAY = LocalDate.of(2026, 12, 20);

    @ParameterizedTest(name = "{0} days -> {1}")
    @CsvSource({"0, true", "5, true", "-5, true", "6, false", "-6, false"})
    void theWindowIsFiveDaysEitherSide(int days, boolean close) {
        assertThat(ChangedAmount.close(DAY.plusDays(days), money("-48"), DAY, money("-40")))
                .isEqualTo(close);
    }

    @ParameterizedTest(name = "{0} against -40 -> {1}")
    @CsvSource({
        "-50.00, true",
        "-50.01, false",
        "-30.00, true",
        "-29.99, false",
        "-40.00, true",
        "-41.00, true"
    })
    void theAmountMayMoveAQuarterOfWhatWasTypedEitherWay(String bank, boolean close) {
        assertThat(ChangedAmount.close(DAY, money(bank), DAY, money("-40.00"))).isEqualTo(close);
    }

    @Test
    void theDirectionMustBeTheSame() {
        assertThat(ChangedAmount.close(DAY, money("40.00"), DAY, money("-40.00"))).isFalse();
        assertThat(ChangedAmount.close(DAY, money("45.00"), DAY, money("40.00"))).isTrue();
        assertThat(ChangedAmount.close(DAY, money("0"), DAY, money("0"))).isFalse();
    }

    @ParameterizedTest(name = "{0} / {1} -> {2}")
    @CsvSource({
        "OLIVE GARDEN 1234 MAPLETON FL, Olive Garden, true",
        "Olive Garden, olive garden, true",
        "SHELL OIL 57444, Shell, true",
        "BP#1234, BP, true",
        "TST* OLIVE-GARDEN, Olive Garden, true",
        "OLIVE GARDEN, Garden Center, false",
        "SHELLFISH SHACK, Shell, false",
        "SHELL OIL, Olive Garden, false",
        "AMZN MKTP US, Amazon, false"
    })
    void thePayeeMustMatchAsWholeWords(String bank, String recorded, boolean matches) {
        assertThat(ChangedAmount.payeeMatches(List.of(bank), recorded)).isEqualTo(matches);
    }

    @Test
    void aRuleNameCountsAndNoPayeeNeverMatches() {
        assertThat(ChangedAmount.payeeMatches(List.of("AMZN MKTP US", "Amazon"), "Amazon"))
                .isTrue();
        assertThat(ChangedAmount.payeeMatches(List.of("OLIVE GARDEN"), null)).isFalse();
        assertThat(ChangedAmount.payeeMatches(List.of("OLIVE GARDEN"), "  ")).isFalse();
        assertThat(ChangedAmount.payeeMatches(List.of(), "Olive Garden")).isFalse();
    }

    @Test
    void neverMatchesOnAmountAlone() {
        Map<Integer, Integer> matched =
                ChangedAmount.match(
                        List.of(bank(0, DAY, "-48", "SHELL OIL")),
                        List.of(recorded(0, DAY, "-48", "Olive Garden")));

        assertThat(matched).isEmpty();
    }

    @Test
    void matchesOneToOneClosestDayFirst() {
        Map<Integer, Integer> matched =
                ChangedAmount.match(
                        List.of(
                                bank(10, DAY, "-48", "OLIVE GARDEN"),
                                bank(11, DAY.plusDays(1), "-47", "OLIVE GARDEN")),
                        List.of(
                                recorded(20, DAY.minusDays(3), "-40", "Olive Garden"),
                                recorded(21, DAY.plusDays(1), "-40", "Olive Garden")));

        // Row 11 is 0 days from 21; row 10 then takes the other, 3 days away.
        assertThat(matched).containsExactlyInAnyOrderEntriesOf(Map.of(11, 21, 10, 20));
    }

    @Test
    void onTheSameDayTheSmallerChangeWins() {
        Map<Integer, Integer> matched =
                ChangedAmount.match(
                        List.of(bank(0, DAY, "-48", "OLIVE GARDEN")),
                        List.of(
                                recorded(0, DAY, "-40", "Olive Garden"),
                                recorded(1, DAY, "-46", "Olive Garden")));

        assertThat(matched).containsExactlyEntriesOf(Map.of(0, 1));
    }

    @Test
    void aRecordedRowIsTakenOnceAndTiesGoToTheEarlierRow() {
        Map<Integer, Integer> matched =
                ChangedAmount.match(
                        List.of(
                                bank(0, DAY, "-48", "OLIVE GARDEN"),
                                bank(1, DAY, "-48", "OLIVE GARDEN")),
                        List.of(recorded(0, DAY, "-40", "Olive Garden")));

        assertThat(matched).containsExactlyEntriesOf(Map.of(0, 0));
    }

    @Test
    void aBankRowWithNoPayeeIsNeverAsked() {
        assertThat(
                        ChangedAmount.match(
                                List.of(
                                        new ChangedAmount.Bank(
                                                0,
                                                DAY,
                                                money("-48"),
                                                java.util.Arrays.asList((String) null))),
                                List.of(recorded(0, DAY, "-40", "Olive Garden"))))
                .isEmpty();
    }

    private static ChangedAmount.Bank bank(int at, LocalDate date, String amount, String payee) {
        return new ChangedAmount.Bank(at, date, money(amount), List.of(payee));
    }

    private static ChangedAmount.Recorded recorded(
            int at, LocalDate date, String amount, String payee) {
        return new ChangedAmount.Recorded(at, date, money(amount), payee);
    }

    private static BigDecimal money(String amount) {
        return new BigDecimal(amount);
    }
}
