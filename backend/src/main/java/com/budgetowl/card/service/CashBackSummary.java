package com.budgetowl.card.service;

import com.budgetowl.common.Money;
import java.math.BigDecimal;
import java.time.YearMonth;
import java.util.List;
import java.util.UUID;

/**
 * A card's cash back section: what it earned this calendar year and last, its reward rate, the
 * estimate the rate gives for this month's purchases, and its recent cash back.
 *
 * @param rate in percent ({@code 1.500}), or null when none was given
 * @param purchasesThisMonth what was bought on the card this month, positive or zero
 * @param estimateThisMonth the rate times those purchases, rounded to the currency's minor unit; an
 *     estimate that moves no money. Null without a rate
 */
public record CashBackSummary(
        UUID cardAccountId,
        int year,
        Money thisYear,
        Money lastYear,
        BigDecimal rate,
        YearMonth month,
        Money purchasesThisMonth,
        Money estimateThisMonth,
        List<CashBackView> recent) {}
