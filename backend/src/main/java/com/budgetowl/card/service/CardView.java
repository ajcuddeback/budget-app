package com.budgetowl.card.service;

import com.budgetowl.card.domain.CreditUsage;
import com.budgetowl.common.Money;
import com.budgetowl.transaction.domain.CardCharge;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * A card's page (docs/features/money-flow.md, "Card items").
 *
 * @param owed what the card owes: its balance the other way up, negative when it is in credit
 * @param utilization owed ÷ limit to four places, zero when it owes nothing, or null with no limit
 * @param unpaidTotal what every unpaid item still owes, not only the ones in {@code items}
 * @param items the unpaid items, oldest first, at most {@link CardService#MAXIMUM_ITEMS}
 * @param payments the latest payments into the card, newest first
 * @param debtId the debt this card was added to the plan as, or null
 * @param paidThisMonth what arrived on the card by transfer this calendar month (the instance's
 *     time zone)
 * @param paidLastMonth the same, last month
 * @param minimumPayment the minimum in force of the debt the card is linked to, or null
 * @param nextDueDate the next date the card's due day falls on, today included, or null with no due
 *     day
 * @param usage how much of the limit is used, with the available credit and the household's level
 *     for it (#64, #31), or null with no limit
 * @param paysDebtId the debt a payment into the card pays down (#172): its ledger debt, else the
 *     manually tracked debt a payment would be logged on; null for neither. Pay a card reads the
 *     month's planned extras for it
 */
public record CardView(
        UUID accountId,
        String name,
        String lastFour,
        boolean archived,
        Money owed,
        Money creditLimit,
        BigDecimal utilization,
        Integer statementDay,
        Integer dueDay,
        BigDecimal apr,
        Money unpaidTotal,
        long unpaidCount,
        List<Item> items,
        boolean itemsTruncated,
        List<CardPaymentView> payments,
        UUID debtId,
        Money paidThisMonth,
        Money paidLastMonth,
        Money minimumPayment,
        LocalDate nextDueDate,
        CreditUsage usage,
        UUID paysDebtId) {

    /**
     * @param amount the transaction's own, negative
     * @param owed what is still owed on it, positive
     */
    public record Item(
            UUID transactionId,
            LocalDate date,
            String payeeName,
            String note,
            CardCharge charge,
            Money amount,
            Money owed) {

        @Override
        public String toString() {
            return "Item[transactionId=" + transactionId + "]";
        }
    }

    /** Redacted: names, digits and amounts. */
    @Override
    public String toString() {
        return "CardView[accountId=" + accountId + ", unpaidCount=" + unpaidCount + "]";
    }
}
