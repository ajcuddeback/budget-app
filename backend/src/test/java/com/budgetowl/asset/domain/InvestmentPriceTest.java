package com.budgetowl.asset.domain;

import static com.budgetowl.asset.domain.Investments.HOUSEHOLD;
import static com.budgetowl.asset.domain.Investments.INVESTMENT;
import static com.budgetowl.asset.domain.Investments.POSITION;
import static com.budgetowl.asset.domain.Investments.aSavedCashLine;
import static com.budgetowl.asset.domain.Investments.aSavedPosition;
import static com.budgetowl.asset.domain.Investments.anInvestment;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.budgetowl.domain.Ids;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

class InvestmentPriceTest {

    private static final LocalDate MARCH_10 = LocalDate.of(2026, 3, 10);
    private static final UUID PRICE = UUID.fromString("00000000-0000-0000-0000-00000000000e");

    private static InvestmentPrice typed(String price) {
        return InvestmentPrice.of(
                aSavedPosition("VTI"), MARCH_10, new BigDecimal(price), InvestmentSource.MANUAL);
    }

    @Test
    void aPriceBelongsToThePositionItsInvestmentAndHousehold() {
        InvestmentPrice price = typed("250");

        assertThat(price.householdId()).isEqualTo(HOUSEHOLD);
        assertThat(price.assetId()).isEqualTo(INVESTMENT);
        assertThat(price.positionId()).isEqualTo(POSITION);
    }

    @Test
    void aPriceKeepsItsDaySourceAndFourDecimals() {
        InvestmentPrice price =
                InvestmentPrice.of(
                        aSavedPosition("VTI"),
                        MARCH_10,
                        new BigDecimal("250.5"),
                        InvestmentSource.BANK);

        assertThat(price.priceDate()).isEqualTo(MARCH_10);
        assertThat(price.source()).isEqualTo(InvestmentSource.BANK);
        assertThat(price.price()).isEqualTo(new BigDecimal("250.5000"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"0.0001", "999999.9999", "12.340000"})
    void aPriceAboveZeroBelowTheMaximumAtFourDecimalsIsKept(String price) {
        assertThat(typed(price).price()).isEqualByComparingTo(price);
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"0", "-0.0001", "1000000", "0.00001"})
    void aPriceOutsideTheRuleIsRefused(BigDecimal price) {
        assertThatThrownBy(
                        () ->
                                InvestmentPrice.of(
                                        aSavedPosition("VTI"),
                                        MARCH_10,
                                        price,
                                        InvestmentSource.MANUAL))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void repriceReplacesTheDaysPrice() {
        InvestmentPrice price = typed("250");

        price.reprice(new BigDecimal("251.25"));

        assertThat(price.price()).isEqualTo(new BigDecimal("251.2500"));
    }

    @Test
    void aRefusedRepriceKeepsThePriceItHad() {
        InvestmentPrice price = typed("250");

        assertThatThrownBy(() -> price.reprice(BigDecimal.ZERO))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(price.price()).isEqualByComparingTo("250");
    }

    @Test
    void theCashLineHasNoPrice() {
        assertThatThrownBy(
                        () ->
                                InvestmentPrice.of(
                                        aSavedCashLine(),
                                        MARCH_10,
                                        BigDecimal.ONE,
                                        InvestmentSource.MANUAL))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void aPriceRequiresAPosition() {
        assertThatThrownBy(
                        () ->
                                InvestmentPrice.of(
                                        null, MARCH_10, BigDecimal.ONE, InvestmentSource.MANUAL))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    void aPriceRequiresASavedPosition() {
        InvestmentPosition unsaved =
                InvestmentPosition.of(anInvestment(), "VTI", SecurityType.STOCK);

        assertThatThrownBy(
                        () ->
                                InvestmentPrice.of(
                                        unsaved, MARCH_10, BigDecimal.ONE, InvestmentSource.MANUAL))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    void aPriceRequiresADate() {
        assertThatThrownBy(
                        () ->
                                InvestmentPrice.of(
                                        aSavedPosition("VTI"),
                                        null,
                                        BigDecimal.ONE,
                                        InvestmentSource.MANUAL))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    void aPriceRequiresASource() {
        assertThatThrownBy(
                        () ->
                                InvestmentPrice.of(
                                        aSavedPosition("VTI"), MARCH_10, BigDecimal.ONE, null))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    void aSavedPriceReportsItsId() {
        assertThat(Ids.withId(typed("1"), PRICE).id()).isEqualTo(PRICE);
    }

    @Test
    void toStringShowsIdsAndNeverThePrice() {
        assertThat(Ids.withId(typed("1"), PRICE))
                .hasToString("InvestmentPrice[id=" + PRICE + ", positionId=" + POSITION + "]");
    }
}
