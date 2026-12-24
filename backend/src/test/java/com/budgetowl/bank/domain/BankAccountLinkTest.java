package com.budgetowl.bank.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.budgetowl.common.Money;
import com.budgetowl.domain.Ids;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Currency;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class BankAccountLinkTest {

    private static final Currency USD = Currency.getInstance("USD");
    private static final UUID HOUSEHOLD = UUID.fromString("00000000-0000-0000-0000-00000000000a");
    private static final UUID CONNECTION = UUID.fromString("00000000-0000-0000-0000-00000000000b");
    private static final UUID ACCOUNT = UUID.fromString("00000000-0000-0000-0000-00000000000c");
    private static final UUID LINK = UUID.fromString("00000000-0000-0000-0000-00000000000d");
    private static final LocalDate MARCH_1 = LocalDate.of(2026, 3, 1);
    private static final Instant NOON = Instant.parse("2026-03-10T12:00:00Z");

    private static BankAccountLink aLink() {
        return aLinkTo(ACCOUNT);
    }

    private static BankAccountLink aLinkTo(UUID account) {
        return BankAccountLink.of(
                HOUSEHOLD,
                CONNECTION,
                account,
                "hash-1",
                "First Bank",
                "Checking",
                MARCH_1,
                null,
                false);
    }

    @Test
    void aLinkKeepsWhatItWasMadeWith() {
        BankAccountLink link =
                BankAccountLink.of(
                        HOUSEHOLD,
                        CONNECTION,
                        ACCOUNT,
                        "hash-1",
                        "First Bank",
                        "Checking",
                        MARCH_1,
                        NOON,
                        true);

        assertThat(link.householdId()).isEqualTo(HOUSEHOLD);
        assertThat(link.connectionId()).isEqualTo(CONNECTION);
        assertThat(link.accountId()).isEqualTo(ACCOUNT);
        assertThat(link.providerAccountHash()).isEqualTo("hash-1");
        assertThat(link.bankName()).isEqualTo("First Bank");
        assertThat(link.accountName()).isEqualTo("Checking");
        assertThat(link.syncFrom()).isEqualTo(MARCH_1);
        assertThat(link.cutoffAt()).contains(NOON);
        assertThat(link.createdAccount()).isTrue();
    }

    @Test
    void aLinkToAnExistingAccountHasNoCutoffAndCreatedNothing() {
        BankAccountLink link = aLink();

        assertThat(link.cutoffAt()).isEmpty();
        assertThat(link.createdAccount()).isFalse();
    }

    @Test
    void aNewLinkHasSyncedNothingAndIsUnflagged() {
        BankAccountLink link = aLink();

        assertThat(link.watermark()).isEmpty();
        assertThat(link.flag()).isEmpty();
        assertThat(link.bankBalance(USD)).isEmpty();
        assertThat(link.balanceAt()).isNull();
    }

    @Test
    void aLinkRequiresItsHousehold() {
        assertThatThrownBy(
                        () ->
                                BankAccountLink.of(
                                        null,
                                        CONNECTION,
                                        ACCOUNT,
                                        "hash-1",
                                        "First Bank",
                                        "Checking",
                                        MARCH_1,
                                        null,
                                        false))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    void movingSyncFromEarlierStartsAgainFromThere() {
        BankAccountLink link = aLink();
        link.fullySynced(NOON);

        link.syncFrom(MARCH_1.minusDays(1));

        assertThat(link.syncFrom()).isEqualTo(MARCH_1.minusDays(1));
        assertThat(link.watermark()).isEmpty();
    }

    @Test
    void settingSyncFromToTheSameDayKeepsTheWatermark() {
        BankAccountLink link = aLink();
        link.fullySynced(NOON);

        link.syncFrom(MARCH_1);

        assertThat(link.watermark()).contains(NOON);
    }

    @Test
    void movingSyncFromLaterKeepsTheWatermark() {
        BankAccountLink link = aLink();
        link.fullySynced(NOON);

        link.syncFrom(MARCH_1.plusDays(1));

        assertThat(link.syncFrom()).isEqualTo(MARCH_1.plusDays(1));
        assertThat(link.watermark()).contains(NOON);
    }

    @Test
    void namedTakesTheBanksNewNames() {
        BankAccountLink link = aLink();

        link.named("Second Bank", "Everyday");

        assertThat(link.bankName()).isEqualTo("Second Bank");
        assertThat(link.accountName()).isEqualTo("Everyday");
    }

    @Test
    void theBanksBalanceIsShownInTheCurrencyAskedFor() {
        BankAccountLink link = aLink();

        link.bankSays(Money.of("1234.56", "USD"), NOON);

        assertThat(link.bankBalance(USD)).contains(Money.of("1234.56", "USD"));
        assertThat(link.balanceAt()).isEqualTo(NOON);
    }

    @Test
    void aForgottenBalanceIsGoneWithItsDate() {
        BankAccountLink link = aLink();
        link.bankSays(Money.of("1234.56", "USD"), NOON);

        link.forgetBankBalance();

        assertThat(link.bankBalance(USD)).isEmpty();
        assertThat(link.balanceAt()).isNull();
    }

    @Test
    void theFirstFullSyncSetsTheWatermark() {
        BankAccountLink link = aLink();

        link.fullySynced(NOON);

        assertThat(link.watermark()).contains(NOON);
    }

    @Test
    void aLaterFullSyncAdvancesTheWatermark() {
        BankAccountLink link = aLink();
        link.fullySynced(NOON);

        link.fullySynced(NOON.plusSeconds(1));

        assertThat(link.watermark()).contains(NOON.plusSeconds(1));
    }

    @Test
    void anEarlierFullSyncNeverMovesTheWatermarkBack() {
        BankAccountLink link = aLink();
        link.fullySynced(NOON);

        link.fullySynced(NOON.minusSeconds(1));

        assertThat(link.watermark()).contains(NOON);
    }

    @Test
    void aFullSyncClearsTheFlag() {
        BankAccountLink link = aLink();
        link.flagged(LinkFlag.MISSING);

        link.fullySynced(NOON);

        assertThat(link.flag()).isEmpty();
    }

    @Test
    void aFullSyncThatMovesNoWatermarkStillClearsTheFlag() {
        BankAccountLink link = aLink();
        link.fullySynced(NOON);
        link.flagged(LinkFlag.MISSING);

        link.fullySynced(NOON.minusSeconds(1));

        assertThat(link.flag()).isEmpty();
    }

    @Test
    void aSuccessWithoutADateClearsTheFlagAndKeepsTheWatermark() {
        BankAccountLink link = aLink();
        link.fullySynced(NOON);
        link.flagged(LinkFlag.TOO_MANY_ROWS);

        link.succeededWithoutDate();

        assertThat(link.flag()).isEmpty();
        assertThat(link.watermark()).contains(NOON);
    }

    @Test
    void aFlaggedLinkSaysWhy() {
        BankAccountLink link = aLink();

        link.flagged(LinkFlag.CURRENCY_MISMATCH);

        assertThat(link.flag()).contains(LinkFlag.CURRENCY_MISMATCH);
    }

    @Test
    void linksLockInTheOrderOfTheirAccounts() {
        BankAccountLink later = aLinkTo(UUID.fromString("00000000-0000-0000-0000-000000000002"));
        BankAccountLink earlier = aLinkTo(UUID.fromString("00000000-0000-0000-0000-000000000001"));
        List<BankAccountLink> links = new ArrayList<>(List.of(later, earlier));

        links.sort(BankAccountLink.LOCK_ORDER);

        assertThat(links).containsExactly(earlier, later);
    }

    @Test
    void aSavedLinkReportsItsId() {
        assertThat(Ids.withId(aLink(), LINK).id()).isEqualTo(LINK);
    }

    @Test
    void toStringShowsTheIdAlone() {
        assertThat(Ids.withId(aLink(), LINK)).hasToString("BankAccountLink[id=" + LINK + "]");
    }
}
