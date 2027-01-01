package com.budgetowl.bill.service;

import com.budgetowl.common.Money;
import java.time.YearMonth;
import java.util.Objects;
import java.util.UUID;

/**
 * One adjustment Reports make for a bill that saves up (ADR-0093, D11): the one exception to "the
 * ledger, and only the ledger". A set-aside is the bill's spending in its label month; a payment
 * counts only what its fund did not cover, so what it covered comes off the payment's month; and a
 * fund switched off reports what it still held as a negative line in its last month.
 *
 * @param spending signed: positive adds to the month's spending, negative takes off it
 * @param categoryId where it counts, or null for uncategorised
 */
public record SaveUpSpread(
        YearMonth month, UUID billId, String billName, UUID categoryId, Kind kind, Money spending) {

    /** Why the month's spending moves. */
    public enum Kind {
        /** Money set aside, labelled this month: the bill's spending. */
        SET_ASIDE,
        /** What the fund paid of a payment dated this month: not this month's spending. */
        COVERED,
        /** "Returned to savings": what a fund switched off still held, in its last month. */
        RETURNED
    }

    public SaveUpSpread {
        Objects.requireNonNull(month, "month");
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(spending, "spending");
    }

    /** Ids only: a bill's name and an amount are the household's business. */
    @Override
    public String toString() {
        return "SaveUpSpread[month=" + month + ", billId=" + billId + ", kind=" + kind + "]";
    }
}
