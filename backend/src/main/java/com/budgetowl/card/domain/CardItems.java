package com.budgetowl.card.domain;

import com.budgetowl.account.domain.Account;
import com.budgetowl.transaction.domain.Transaction;
import java.time.Instant;

/**
 * What a card item is (docs/features/money-flow.md, "Card items"): money leaving a {@code
 * CREDIT_CARD} account, not half of a transfer, recorded on or after the card's {@code
 * card_items_since}. The repository's queries say the same in JPQL.
 */
public final class CardItems {

    private CardItems() {}

    public static boolean isItem(Account account, Transaction transaction) {
        return account.isCard()
                && transaction.accountId().equals(account.id())
                && transaction.amount().signum() < 0
                && !transaction.isTransfer()
                // A correction is not a purchase, and Pay a card never offers it (#133).
                && !transaction.isBalanceCorrection()
                && !transaction.createdAt().isBefore(since(account));
    }

    /** The earliest {@code created_at} an item may have: the epoch when every one counts. */
    public static Instant since(Account account) {
        return account.cardItemsSince().orElse(Instant.EPOCH);
    }
}
