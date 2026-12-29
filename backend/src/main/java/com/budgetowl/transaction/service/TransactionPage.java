package com.budgetowl.transaction.service;

import com.budgetowl.common.Money;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * One page of the ledger, plus the counts the envelope needs.
 *
 * @param pageTotal the sum of the amounts ON THIS PAGE, or null when the page mixes currencies.
 *     Null rather than a converted figure: ADR-0022 keeps conversion in the display layer, and a
 *     server-side total across currencies would be a number nobody could check. A single-account
 *     ledger always has one currency, which is the case the total is for
 * @param tagTotal with a tag filter (#96), every matching row on every page summed; null without
 *     one, when nothing matched, or when the rows mix currencies, for the reason above
 * @param dayTotals one per day on this page, newest first (0.9.0): every row the filter matches on
 *     that day, on this page or another, summed. Empty for an empty page
 * @param newFromBank the rows on this page that are New to the caller (#184, rule 33d)
 */
public record TransactionPage(
        List<TransactionView> transactions,
        Money pageTotal,
        int page,
        int size,
        long totalElements,
        int totalPages,
        Money tagTotal,
        List<DayTotal> dayTotals,
        Set<UUID> newFromBank) {

    public TransactionPage {
        dayTotals = List.copyOf(dayTotals);
        newFromBank = Set.copyOf(newFromBank);
    }

    /**
     * One day header's figure.
     *
     * @param total null when the day's rows mix currencies: never a converted figure (ADR-0022)
     */
    public record DayTotal(LocalDate date, Money total) {

        /** An amount is somebody's money and is never logged. */
        @Override
        public String toString() {
            return "DayTotal[date=" + date + "]";
        }
    }
}
