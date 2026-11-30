package com.budgetowl.card.domain;

import static org.assertj.core.api.Assertions.assertThat;

import com.budgetowl.account.domain.Account;
import com.budgetowl.account.domain.AccountType;
import com.budgetowl.common.Money;
import com.budgetowl.domain.Ids;
import com.budgetowl.household.domain.Household;
import com.budgetowl.transaction.domain.Transaction;
import com.budgetowl.transaction.domain.TransactionStatus;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Currency;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** What counts as a card item (docs/features/money-flow.md, "Card items"). */
class CardItemsTest {

    private static final Instant UPGRADE = Instant.parse("2026-11-01T00:00:00Z");

    private final Household household =
            Ids.withId(Household.named("Home", Currency.getInstance("USD")));
    private final Account card = account(AccountType.CREDIT_CARD, UPGRADE);

    @Test
    void spendingOnACardSinceItsItemsBeganIsAnItem() {
        assertThat(CardItems.isItem(card, spent(card, "-40.00", UPGRADE))).isTrue();
        assertThat(CardItems.isItem(card, spent(card, "-40.00", UPGRADE.plusSeconds(60)))).isTrue();
    }

    @Test
    void spendingRecordedBeforeTheUpgradeIsNotAnItem() {
        assertThat(CardItems.isItem(card, spent(card, "-40.00", UPGRADE.minusSeconds(1))))
                .isFalse();
    }

    @Test
    void moneyIntoTheCardIsNotAnItem() {
        assertThat(CardItems.isItem(card, spent(card, "25.00", UPGRADE))).isFalse();
    }

    @Test
    void halfOfATransferIsNotAnItem() {
        Transaction leg = spent(card, "-25.00", UPGRADE);
        leg.linkToTransfer(UUID.randomUUID());

        assertThat(CardItems.isItem(card, leg)).isFalse();
    }

    @Test
    void spendingOnAnotherAccountIsNotAnItemOfThisCard() {
        Account other = account(AccountType.CREDIT_CARD, UPGRADE);

        assertThat(CardItems.isItem(card, spent(other, "-40.00", UPGRADE))).isFalse();
    }

    @Test
    void anAccountThatIsNotACardHasNoItems() {
        Account checking = account(AccountType.CHECKING, null);

        assertThat(CardItems.isItem(checking, spent(checking, "-40.00", UPGRADE))).isFalse();
    }

    @Test
    void aCardWithoutAStartingPointCountsEverySpend() {
        Account fresh = account(AccountType.CREDIT_CARD, null);

        assertThat(CardItems.since(fresh)).isEqualTo(Instant.EPOCH);
        assertThat(CardItems.since(card)).isEqualTo(UPGRADE);
    }

    private Account account(AccountType type, Instant itemsSince) {
        Account account =
                Ids.withId(Account.of(household, "Travel Card", type, Money.of("0.00", "USD")));
        return itemsSince == null
                ? account
                : Ids.withInstant(account, "cardItemsSince", itemsSince);
    }

    private static Transaction spent(Account account, String amount, Instant createdAt) {
        Transaction transaction =
                Transaction.of(
                        account,
                        LocalDate.parse("2026-11-10"),
                        Money.of(amount, "USD"),
                        TransactionStatus.CLEARED);
        return Ids.withInstant(transaction, "createdAt", createdAt);
    }
}
