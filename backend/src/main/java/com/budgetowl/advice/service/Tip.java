package com.budgetowl.advice.service;

import com.budgetowl.common.Money;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * One rule-based tip (docs/features/money-flow.md, "Tips"; #31). Worked out from the household's
 * own figures on every read, never by a model and never by an outside service, and it carries every
 * number its arithmetic uses so a client can show it. A tip never moves money: the most it offers
 * is to open Pay a card, where the person decides.
 *
 * <p>Fields a kind does not use are null. A client skips a kind it does not know.
 *
 * @param key names this tip for this occasion; what a dismissal sends back
 * @param accountId the card the tip is about, or null for {@link Kind#CARD_SPENDING_PAST_LEFT}
 * @param fromAccountId the checking account to pay from
 * @param amount {@link Kind#PAY_CARD_TO_AVOID_INTEREST}: what to pay, the card's whole balance.
 *     {@link Kind#CARD_SPENDING_PAST_LEFT}: the month's card spending outside the plan
 * @param interest about what not paying by {@code dueDate} would cost, a whole unit
 * @param apr the card's APR, a percentage
 * @param days the balance's average age by the due date, in days
 * @param fromBalance what the checking account holds now
 * @param billsBefore the bills expected to leave it by the due date
 * @param incomeBefore the pay expected in it by the due date
 * @param lowestBalance the lowest it goes if the payment is made today; never below zero
 * @param left the month's What's left, for {@link Kind#CARD_SPENDING_PAST_LEFT}
 * @param cards each card's part of {@code amount}, for {@link Kind#CARD_SPENDING_PAST_LEFT}
 */
public record Tip(
        String key,
        Kind kind,
        UUID accountId,
        String accountName,
        UUID fromAccountId,
        String fromAccountName,
        Money amount,
        LocalDate dueDate,
        Money interest,
        BigDecimal apr,
        Integer days,
        Money fromBalance,
        Money billsBefore,
        Money incomeBefore,
        Money lowestBalance,
        Money left,
        List<CardShare> cards) {

    public Tip {
        cards = cards == null ? List.of() : List.copyOf(cards);
    }

    /** What a tip is about. Stored nowhere: the key carries it. */
    public enum Kind {
        /** Pay a card's balance from checking before its due date to avoid about this interest. */
        PAY_CARD_TO_AVOID_INTEREST,
        /** The month's card spending outside the plan is more than what's left. */
        CARD_SPENDING_PAST_LEFT
    }

    /** One card's part of the month's card spending outside the plan. */
    public record CardShare(UUID accountId, String accountName, Money amount) {

        @Override
        public String toString() {
            return "CardShare[accountId=" + accountId + "]";
        }
    }

    @Override
    public String toString() {
        return "Tip[kind=" + kind + "]";
    }
}
