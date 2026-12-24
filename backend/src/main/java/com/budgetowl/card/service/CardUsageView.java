package com.budgetowl.card.service;

import com.budgetowl.card.domain.CreditUsage;
import com.budgetowl.card.domain.UsageThresholds;
import java.util.List;
import java.util.UUID;

/**
 * The household's credit usage (docs/features/money-flow.md, "Credit limits and usage"): each card
 * with a limit, and per currency the total of what those cards owe against the total of their
 * limits. Never one figure across currencies: no rate is invented (ADR-0022).
 *
 * @param cards every card with a limit, archived ones included and marked, ordered as the accounts
 *     list orders them
 * @param totals one per currency, open cards only, the household's base currency first
 */
public record CardUsageView(UsageThresholds thresholds, List<Card> cards, List<Total> totals) {

    public CardUsageView {
        cards = List.copyOf(cards);
        totals = List.copyOf(totals);
    }

    public record Card(UUID accountId, boolean archived, CreditUsage usage) {}

    /**
     * @param usage what the open cards in this currency owe (each one's owed, none below zero)
     *     against what their limits add up to
     * @param cardCount how many cards make it up
     */
    public record Total(CreditUsage usage, int cardCount) {}

    @Override
    public String toString() {
        return "CardUsageView[cards=" + cards.size() + "]";
    }
}
