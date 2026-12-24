package com.budgetowl.card.service;

import com.budgetowl.common.Money;
import java.util.List;
import java.util.UUID;

/**
 * Cash back earned over the household's cards, this calendar year and last (Insights).
 *
 * @param cards each card that earned any in either year, most this year first
 * @param totals one per currency, as the cards are: amounts in two currencies are never added
 */
public record CashBackReport(int year, List<Card> cards, List<Total> totals) {

    /** One card's figures. */
    public record Card(
            UUID accountId,
            String name,
            String lastFour,
            boolean archived,
            Money thisYear,
            Money lastYear) {}

    /** Every card in one currency. */
    public record Total(Money thisYear, Money lastYear) {}
}
