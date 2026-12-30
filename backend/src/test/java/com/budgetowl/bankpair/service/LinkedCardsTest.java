package com.budgetowl.bankpair.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.budgetowl.account.domain.Account;
import com.budgetowl.bank.domain.BankAccountLink;
import com.budgetowl.bankpair.domain.PairMatcher;
import java.util.Currency;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * Which names of a linked card a bank's line may use as evidence (ADR-0082, amended 2026-12-30).
 */
class LinkedCardsTest {

    private static Account account(UUID id, String name, boolean card, String lastFour) {
        Account account = mock(Account.class);
        when(account.id()).thenReturn(id);
        when(account.name()).thenReturn(name);
        when(account.isCard()).thenReturn(card);
        when(account.currency()).thenReturn(Currency.getInstance("USD"));
        when(account.lastFour()).thenReturn(Optional.ofNullable(lastFour));
        return account;
    }

    private static BankAccountLink link(UUID accountId, String bankName, String accountName) {
        BankAccountLink link = mock(BankAccountLink.class);
        when(link.accountId()).thenReturn(accountId);
        when(link.bankName()).thenReturn(bankName);
        when(link.accountName()).thenReturn(accountName);
        return link;
    }

    @Test
    void theCardsOwnNamesAndUniqueFourButNeverItsBanksName() {
        UUID cardId = UUID.randomUUID();
        UUID checkingId = UUID.randomUUID();
        Map<UUID, Account> open =
                Map.of(
                        cardId, account(cardId, "Travel Card", true, "8812"),
                        checkingId, account(checkingId, "Everyday", false, "4412"));
        List<PairMatcher.LinkedCard> cards =
                BankPairService.linkedCards(
                        open,
                        List.of(
                                link(cardId, "Capital One", "Venture Rewards"),
                                link(checkingId, "Riverbank", "Checking")),
                        Map.of("8812", 1L, "4412", 1L));

        assertThat(cards)
                .singleElement()
                .satisfies(
                        card -> {
                            assertThat(card.names())
                                    .containsExactly("Travel Card", "Venture Rewards");
                            assertThat(card.names()).doesNotContain("Capital One");
                            assertThat(card.lastFour()).isEqualTo("8812");
                        });
        // "CAPITAL ONE AUTO PMT" names the bank, not the card: never held.
        assertThat(PairMatcher.paysALinkedCard("CAPITAL ONE AUTO PMT", cards)).isFalse();
        assertThat(PairMatcher.paysALinkedCard("CAPITAL ONE ONLINE PMT", cards)).isFalse();
    }

    @Test
    void aSharedLastFourIsLeftOut() {
        UUID cardId = UUID.randomUUID();
        List<PairMatcher.LinkedCard> cards =
                BankPairService.linkedCards(
                        Map.of(cardId, account(cardId, "Card", true, "4412")),
                        List.of(link(cardId, "Northbank", "Card")),
                        Map.of("4412", 2L));

        assertThat(cards.getFirst().lastFour()).isNull();
        assertThat(PairMatcher.paysALinkedCard("CARD PAYMENT TO TESCO 4412", cards)).isFalse();
    }
}
