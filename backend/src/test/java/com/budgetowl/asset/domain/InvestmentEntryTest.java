package com.budgetowl.asset.domain;

import static com.budgetowl.asset.domain.Investments.HOUSEHOLD;
import static com.budgetowl.asset.domain.Investments.INVESTMENT;
import static com.budgetowl.asset.domain.Investments.POSITION;
import static com.budgetowl.asset.domain.Investments.aSavedPosition;
import static com.budgetowl.asset.domain.Investments.anInvestment;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.budgetowl.domain.Ids;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

class InvestmentEntryTest {

    private static final LocalDate MARCH_10 = LocalDate.of(2026, 3, 10);
    private static final UUID ENTRY = UUID.fromString("00000000-0000-0000-0000-00000000000d");

    private static InvestmentEntry bought(String quantity) {
        return InvestmentEntry.of(
                aSavedPosition("VTI"),
                MetalEntryKind.BOUGHT,
                MARCH_10,
                new BigDecimal(quantity),
                InvestmentSource.MANUAL);
    }

    @Test
    void anEntryBelongsToThePositionItsInvestmentAndHousehold() {
        InvestmentEntry entry = bought("3");

        assertThat(entry.householdId()).isEqualTo(HOUSEHOLD);
        assertThat(entry.assetId()).isEqualTo(INVESTMENT);
        assertThat(entry.positionId()).isEqualTo(POSITION);
    }

    @Test
    void anEntryKeepsWhatWasEntered() {
        InvestmentEntry entry =
                InvestmentEntry.of(
                        aSavedPosition("VTI"),
                        MetalEntryKind.SOLD,
                        MARCH_10,
                        new BigDecimal("2.5"),
                        InvestmentSource.BANK);

        assertThat(entry.kind()).isEqualTo(MetalEntryKind.SOLD);
        assertThat(entry.entryDate()).isEqualTo(MARCH_10);
        assertThat(entry.source()).isEqualTo(InvestmentSource.BANK);
        assertThat(entry.quantity()).isEqualTo(new BigDecimal("2.50000000"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"0.00000001", "999999999.99999999", "4.0000000000"})
    void aQuantityAboveZeroBelowTheMaximumAtEightDecimalsIsKept(String quantity) {
        assertThat(bought(quantity).quantity()).isEqualByComparingTo(quantity);
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"0", "-1", "1000000000", "0.000000001"})
    void aQuantityOutsideTheRuleIsRefused(BigDecimal quantity) {
        assertThatThrownBy(
                        () ->
                                InvestmentEntry.of(
                                        aSavedPosition("VTI"),
                                        MetalEntryKind.BOUGHT,
                                        MARCH_10,
                                        quantity,
                                        InvestmentSource.MANUAL))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void anEntryRequiresAPosition() {
        assertThatThrownBy(
                        () ->
                                InvestmentEntry.of(
                                        null,
                                        MetalEntryKind.BOUGHT,
                                        MARCH_10,
                                        BigDecimal.ONE,
                                        InvestmentSource.MANUAL))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    void anEntryRequiresASavedPosition() {
        InvestmentPosition unsaved =
                InvestmentPosition.of(anInvestment(), "VTI", SecurityType.STOCK);

        assertThatThrownBy(
                        () ->
                                InvestmentEntry.of(
                                        unsaved,
                                        MetalEntryKind.BOUGHT,
                                        MARCH_10,
                                        BigDecimal.ONE,
                                        InvestmentSource.MANUAL))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    void anEntryRequiresAKind() {
        assertThatThrownBy(
                        () ->
                                InvestmentEntry.of(
                                        aSavedPosition("VTI"),
                                        null,
                                        MARCH_10,
                                        BigDecimal.ONE,
                                        InvestmentSource.MANUAL))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    void anEntryRequiresADate() {
        assertThatThrownBy(
                        () ->
                                InvestmentEntry.of(
                                        aSavedPosition("VTI"),
                                        MetalEntryKind.BOUGHT,
                                        null,
                                        BigDecimal.ONE,
                                        InvestmentSource.MANUAL))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    void anEntryRequiresASource() {
        assertThatThrownBy(
                        () ->
                                InvestmentEntry.of(
                                        aSavedPosition("VTI"),
                                        MetalEntryKind.BOUGHT,
                                        MARCH_10,
                                        BigDecimal.ONE,
                                        null))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    void aBoughtEntryMovesThePositionUpOnItsDate() {
        assertThat(bought("3").movement())
                .isEqualTo(new MetalMovements.Movement(MARCH_10, new BigDecimal("3.00000000")));
    }

    @Test
    void aSoldEntryMovesThePositionDownOnItsDate() {
        InvestmentEntry sold =
                InvestmentEntry.of(
                        aSavedPosition("VTI"),
                        MetalEntryKind.SOLD,
                        MARCH_10,
                        new BigDecimal("3"),
                        InvestmentSource.MANUAL);

        assertThat(sold.movement())
                .isEqualTo(new MetalMovements.Movement(MARCH_10, new BigDecimal("-3.00000000")));
    }

    @Test
    void aSavedEntryReportsItsIdAndCreation() {
        Instant noon = Instant.parse("2026-03-10T12:00:00Z");

        InvestmentEntry entry = Ids.withInstant(Ids.withId(bought("1"), ENTRY), "createdAt", noon);

        assertThat(entry.id()).isEqualTo(ENTRY);
        assertThat(entry.createdAt()).isEqualTo(noon);
    }

    @Test
    void toStringShowsIdsAndNeverTheQuantity() {
        assertThat(Ids.withId(bought("1"), ENTRY))
                .hasToString("InvestmentEntry[id=" + ENTRY + ", positionId=" + POSITION + "]");
    }
}
