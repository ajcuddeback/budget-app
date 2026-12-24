package com.budgetowl.card.web;

import com.budgetowl.card.domain.CreditUsage;
import com.budgetowl.card.domain.UsageLevel;
import com.budgetowl.card.domain.UsageThresholds;
import com.budgetowl.card.service.CardUsageView;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

/**
 * Response bodies for credit usage. {@link CreditUsageResponse} is the one shape usage takes on the
 * wire, wherever it appears: a card's page, the household's usage, a debt.
 */
public final class CardUsageResponses {

    private CardUsageResponses() {}

    /**
     * How much of a limit is used. Amounts are strings in {@code currency} (ADR-0006).
     *
     * @param available the limit less what is owed: negative when over the limit
     * @param utilization owed ÷ limit to four places ({@code "0.3400"}); above 1 when over
     * @param level {@code NONE}, {@code NOTE}, {@code WARNING} or {@code HIGH}; a client that meets
     *     another value treats it as {@code NONE}
     * @param levelPercent the threshold {@code level} is above, or null for {@code NONE}
     */
    public record CreditUsageResponse(
            String currency,
            BigDecimal owed,
            BigDecimal creditLimit,
            BigDecimal available,
            BigDecimal utilization,
            UsageLevel level,
            Integer levelPercent) {

        public static CreditUsageResponse of(CreditUsage usage) {
            return usage == null
                    ? null
                    : new CreditUsageResponse(
                            usage.creditLimit().currency().getCurrencyCode(),
                            usage.owed().amount(),
                            usage.creditLimit().amount(),
                            usage.available().amount(),
                            usage.utilization(),
                            usage.level(),
                            usage.levelPercent());
        }

        @Override
        public String toString() {
            return "CreditUsageResponse[level=" + level + "]";
        }
    }

    public record ThresholdsResponse(
            boolean warningsOn, int notePercent, int warningPercent, int highPercent) {

        static ThresholdsResponse of(UsageThresholds thresholds) {
            return new ThresholdsResponse(
                    thresholds.warningsOn(),
                    thresholds.notePercent(),
                    thresholds.warningPercent(),
                    thresholds.highPercent());
        }
    }

    /**
     * {@code GET /api/card-usage}.
     *
     * @param cards every card with a limit, archived ones marked
     * @param totals per currency, open cards only; never summed across currencies
     */
    public record HouseholdUsageResponse(
            ThresholdsResponse thresholds, List<CardUsageEntry> cards, List<CurrencyTotal> totals) {

        static HouseholdUsageResponse of(CardUsageView view) {
            return new HouseholdUsageResponse(
                    ThresholdsResponse.of(view.thresholds()),
                    view.cards().stream()
                            .map(
                                    card ->
                                            new CardUsageEntry(
                                                    card.accountId(),
                                                    card.archived(),
                                                    CreditUsageResponse.of(card.usage())))
                            .toList(),
                    view.totals().stream()
                            .map(
                                    total ->
                                            new CurrencyTotal(
                                                    CreditUsageResponse.of(total.usage()),
                                                    total.cardCount()))
                            .toList());
        }
    }

    public record CardUsageEntry(UUID accountId, boolean archived, CreditUsageResponse usage) {}

    /**
     * @param cardCount how many open cards with a limit, in this currency, make it up
     */
    public record CurrencyTotal(CreditUsageResponse usage, int cardCount) {}
}
