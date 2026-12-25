package com.budgetowl.bank.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.budgetowl.common.Money;
import com.budgetowl.domain.Ids;
import java.time.Instant;
import java.util.Currency;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class BankInvestmentLinkTest {

    private static final Currency USD = Currency.getInstance("USD");
    private static final UUID HOUSEHOLD = UUID.fromString("00000000-0000-0000-0000-00000000000a");
    private static final UUID CONNECTION = UUID.fromString("00000000-0000-0000-0000-00000000000b");
    private static final UUID ASSET = UUID.fromString("00000000-0000-0000-0000-00000000000c");
    private static final UUID LINK = UUID.fromString("00000000-0000-0000-0000-00000000000d");
    private static final Instant NOON = Instant.parse("2026-03-10T12:00:00Z");

    private static BankInvestmentLink aLink() {
        return BankInvestmentLink.of(
                HOUSEHOLD, CONNECTION, ASSET, "hash-1", "Broker", "Brokerage", false);
    }

    @Test
    void aLinkKeepsWhatItWasMadeWith() {
        BankInvestmentLink link =
                BankInvestmentLink.of(
                        HOUSEHOLD, CONNECTION, ASSET, "hash-1", "Broker", "Brokerage", true);

        assertThat(link.householdId()).isEqualTo(HOUSEHOLD);
        assertThat(link.connectionId()).isEqualTo(CONNECTION);
        assertThat(link.assetId()).isEqualTo(ASSET);
        assertThat(link.providerAccountHash()).isEqualTo("hash-1");
        assertThat(link.bankName()).isEqualTo("Broker");
        assertThat(link.accountName()).isEqualTo("Brokerage");
        assertThat(link.createdAsset()).isTrue();
    }

    @Test
    void aLinkToAnExistingInvestmentCreatedNothing() {
        assertThat(aLink().createdAsset()).isFalse();
    }

    @Test
    void aNewLinkHasRecordedNothing() {
        BankInvestmentLink link = aLink();

        assertThat(link.bankValue(USD)).isEmpty();
        assertThat(link.valueAt()).isNull();
        assertThat(link.holdingsRead()).isZero();
        assertThat(link.holdingsSkipped()).isZero();
        assertThat(link.flag()).isEmpty();
    }

    @Test
    void aLinkRequiresItsHousehold() {
        assertThatThrownBy(
                        () ->
                                BankInvestmentLink.of(
                                        null,
                                        CONNECTION,
                                        ASSET,
                                        "hash-1",
                                        "Broker",
                                        "Brokerage",
                                        false))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    void aSyncRecordsTheBanksValueItsDateAndTheHoldingsCounted() {
        BankInvestmentLink link = aLink();

        link.bankSays(Money.of("98765.43", "USD"), NOON, 12, 3);

        assertThat(link.bankValue(USD)).contains(Money.of("98765.43", "USD"));
        assertThat(link.valueAt()).isEqualTo(NOON);
        assertThat(link.holdingsRead()).isEqualTo(12);
        assertThat(link.holdingsSkipped()).isEqualTo(3);
    }

    @Test
    void aSyncClearsTheLastFlag() {
        BankInvestmentLink link = aLink();
        link.flagged(InvestmentLinkFlag.NOT_RECORDED);

        link.bankSays(Money.of("1.00", "USD"), NOON, 1, 0);

        assertThat(link.flag()).isEmpty();
    }

    @Test
    void aSyncRequiresTheDateOfTheValue() {
        BankInvestmentLink link = aLink();

        assertThatThrownBy(() -> link.bankSays(Money.of("1.00", "USD"), null, 1, 0))
                .isInstanceOf(NullPointerException.class);
    }

    @ParameterizedTest
    @CsvSource({"-1, 0", "0, 0", "1, 1", "1000, 1000", "1001, 1000"})
    void theHoldingsCountsOfASyncAreHeldBetweenZeroAndAThousand(int given, int kept) {
        BankInvestmentLink link = aLink();

        link.bankSays(Money.of("1.00", "USD"), NOON, given, given);

        assertThat(link.holdingsRead()).isEqualTo(kept);
        assertThat(link.holdingsSkipped()).isEqualTo(kept);
    }

    @ParameterizedTest
    @CsvSource({"-1, 0", "0, 0", "1, 1", "1000, 1000", "1001, 1000"})
    void theHoldingsCountsSeenAloneAreHeldBetweenZeroAndAThousand(int given, int kept) {
        BankInvestmentLink link = aLink();

        link.holdingsSeen(given, given);

        assertThat(link.holdingsRead()).isEqualTo(kept);
        assertThat(link.holdingsSkipped()).isEqualTo(kept);
    }

    @Test
    void holdingsSeenAloneKeepsTheReadAndSkippedCountsApart() {
        BankInvestmentLink link = aLink();

        link.holdingsSeen(7, 2);

        assertThat(link.holdingsRead()).isEqualTo(7);
        assertThat(link.holdingsSkipped()).isEqualTo(2);
    }

    @Test
    void holdingsSeenAloneClearsTheLastFlagAndKeepsTheLastValue() {
        BankInvestmentLink link = aLink();
        link.bankSays(Money.of("500.00", "USD"), NOON, 1, 0);
        link.flagged(InvestmentLinkFlag.MISSING);

        link.holdingsSeen(2, 0);

        assertThat(link.flag()).isEmpty();
        assertThat(link.bankValue(USD)).contains(Money.of("500.00", "USD"));
        assertThat(link.valueAt()).isEqualTo(NOON);
    }

    @Test
    void aFlaggedLinkSaysWhy() {
        BankInvestmentLink link = aLink();

        link.flagged(InvestmentLinkFlag.NEGATIVE_BALANCE);

        assertThat(link.flag()).contains(InvestmentLinkFlag.NEGATIVE_BALANCE);
    }

    @Test
    void aSavedLinkReportsItsId() {
        assertThat(Ids.withId(aLink(), LINK).id()).isEqualTo(LINK);
    }

    @Test
    void toStringShowsTheIdAlone() {
        assertThat(Ids.withId(aLink(), LINK)).hasToString("BankInvestmentLink[id=" + LINK + "]");
    }
}
