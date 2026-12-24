package com.budgetowl.advice.service;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.Currency;
import java.util.List;

/**
 * A month's Over by and the tips that apply now (docs/features/money-flow.md, "Over by", "Tips").
 *
 * @param today the server's date the figures were worked out on
 * @param overBy null when the month is not over
 * @param tips only for the current month, and none the household has dismissed
 */
public record MoneyAdvice(
        YearMonth period, Currency currency, LocalDate today, OverBy overBy, List<Tip> tips) {

    public MoneyAdvice {
        tips = List.copyOf(tips);
    }

    @Override
    public String toString() {
        return "MoneyAdvice[period=" + period + ", tips=" + tips.size() + "]";
    }
}
