package com.budgetowl.bill.service;

import com.budgetowl.common.Money;
import java.util.List;
import java.util.UUID;

/**
 * One month's bills and what they come to.
 *
 * <p>Totalling across bills is safe where totalling across accounts is not (ADR-0022): every bill
 * in a household is denominated in the household's base currency, so nothing is converted.
 *
 * @param total what the month's bills come to in all — <b>paid ones included</b>, at what was
 *     really paid. Rent that has already gone is not money still available, so a total that counted
 *     only the unpaid ones would rise every time somebody ticked a bill off
 * @param outstanding the part of {@code total} not yet settled. The secondary figure: "£340 of
 *     £1,200 still to pay"
 * @param overdue the part of {@code outstanding} whose due date has passed
 * @param byAccount the listed bills with a Paid from account, grouped by it, in name order
 */
public record BillsForPeriod(
        List<BillView> bills,
        Money total,
        Money outstanding,
        Money overdue,
        List<AccountBills> byAccount) {

    /** Redacted — see {@code BillView}. */
    @Override
    public String toString() {
        return "BillsForPeriod[bills=" + bills.size() + "]";
    }

    /**
     * What one bill adds to {@link #total}: a paid occurrence at what was paid, a due one at what
     * was budgeted, a skipped one nothing; a bill saving up, its month's share (ADR-0093).
     */
    public static Money monthAmount(BillView bill) {
        if (bill.saveUp() != null) {
            // A bill saving up counts its share, in place of its occurrences (ADR-0093).
            return bill.saveUp().figures().counts();
        }
        Money sum = Money.zero(bill.expectedAmount().currency());
        for (OccurrenceView occurrence : bill.occurrences()) {
            sum =
                    switch (occurrence.status()) {
                        case SKIPPED -> sum;
                        case PAID -> sum.plus(occurrence.actualAmount());
                        case DUE -> sum.plus(occurrence.expectedAmount());
                    };
        }
        return sum;
    }

    /**
     * The bills one account pays: "On CITI: Netflix, Spotify, Phone · $187.00 this month".
     *
     * @param total what those bills come to this month, by the rule {@link #total} uses
     */
    public record AccountBills(
            UUID accountId, String accountName, boolean archived, List<UUID> billIds, Money total) {

        /** Redacted — see {@code BillView}. */
        @Override
        public String toString() {
            return "AccountBills[accountId=" + accountId + ", bills=" + billIds.size() + "]";
        }
    }
}
