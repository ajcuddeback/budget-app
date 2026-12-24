package com.budgetowl.advice.service;

import com.budgetowl.account.service.AccountView;
import com.budgetowl.period.service.PeriodSummary;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.Currency;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * What one advice read works from, loaded once for the caller's household.
 *
 * @param accountsById every account of the household, archived included
 * @param checking the open checking accounts in the base currency, the most money first: where a
 *     card is paid from
 * @param summary the month's What's left, exactly as the summary endpoint reports it; null only for
 *     a card tip's dismissal, which reads no month figure
 */
record AdviceContext(
        UUID actorId,
        UUID householdId,
        Currency currency,
        LocalDate today,
        YearMonth period,
        Map<UUID, AccountView> accountsById,
        List<AccountView> checking,
        List<AccountView> savings,
        PeriodSummary summary,
        CheckingForecasts.Forecast forecast) {

    /** The month asked about is the one today is in: dates and tips apply. */
    boolean isCurrentMonth() {
        return period.equals(YearMonth.from(today));
    }

    @Override
    public String toString() {
        return "AdviceContext[period=" + period + "]";
    }
}
