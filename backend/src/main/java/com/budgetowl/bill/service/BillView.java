package com.budgetowl.bill.service;

import com.budgetowl.common.Money;
import com.budgetowl.common.schedule.Recurrence;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * One bill, with the occurrences the period asked about implies.
 *
 * @param occurrences every occurrence in the period — four or five for a weekly bill, none for an
 *     irregular one or a yearly one outside its month
 * @param tolerance null unless the amount varies
 * @param startDate the first day an occurrence can fall on, or null
 * @param endDate the last day an occurrence can fall on, or null (#85)
 * @param ended whether the end date has gone by today: the bill reads as ended. Derived per
 *     request, never stored
 * @param paidFrom the account Mark paid preselects, or null
 * @param debt the debt this bill pays off, or null
 * @param payUrl where the bill is paid, as stored, or null
 * @param payAtUrl the address to show: the bill's own, else its debt's
 * @param nextTermsChange the date of the next change of amount already scheduled, or null, so a
 *     list can say "changes from 1 January" (ADR-0056)
 * @param saveUp the bill's fund and this month's share while it saves up (ADR-0093), or null
 */
public record BillView(
        UUID id,
        String name,
        UUID categoryId,
        String categoryName,
        String categoryParentName,
        Money expectedAmount,
        Recurrence recurrence,
        boolean amountVaries,
        BigDecimal tolerance,
        boolean active,
        LocalDate startDate,
        LocalDate endDate,
        boolean ended,
        PaidFrom paidFrom,
        LinkedDebt debt,
        String payUrl,
        String payAtUrl,
        List<OccurrenceView> occurrences,
        Instant createdAt,
        Instant updatedAt,
        LocalDate nextTermsChange,
        long version,
        SaveUp saveUp) {

    /**
     * A bill saving up (ADR-0093): the fund's account and the month's figures, {@link
     * SaveUpPlan.Figures}.
     *
     * @param open whether the switch is on: false for a fund switched off that still counts this
     *     month
     */
    public record SaveUp(
            UUID fundId,
            UUID accountId,
            String accountName,
            boolean accountArchived,
            boolean open,
            SaveUpPlan.Figures figures) {

        @Override
        public String toString() {
            return "SaveUp[fundId=" + fundId + "]";
        }
    }

    /** The same bill with these occurrences: a read that adds what a date's move would link. */
    public BillView withOccurrences(List<OccurrenceView> replaced) {
        return new BillView(
                id,
                name,
                categoryId,
                categoryName,
                categoryParentName,
                expectedAmount,
                recurrence,
                amountVaries,
                tolerance,
                active,
                startDate,
                endDate,
                ended,
                paidFrom,
                debt,
                payUrl,
                payAtUrl,
                List.copyOf(replaced),
                createdAt,
                updatedAt,
                nextTermsChange,
                version,
                saveUp);
    }

    /**
     * Redacted, as {@code AccountView} is: a generated one carries the bill's name and every
     * figure, and a view is one careless log statement from being printed.
     */
    @Override
    public String toString() {
        return "BillView[id=" + id + ", occurrences=" + occurrences.size() + "]";
    }

    /**
     * The debt a bill pays off (debts.bill_id), named, with its own pay address.
     *
     * @param debtPrompt whether "Also record this against {debt}" applies ({@code DebtBox}, L6)
     */
    public record LinkedDebt(
            UUID debtId, String name, String payUrl, LoggedPayment logged, boolean debtPrompt) {

        @Override
        public String toString() {
            return "LinkedDebt[debtId=" + debtId + "]";
        }
    }

    /**
     * A payment logged on the debt in the listed month that answers no bill: it may be the one
     * "Mark paid" would record, so clients ask unticked (#113).
     */
    public record LoggedPayment(Money amount, LocalDate date) {

        /** Redacted: an amount is somebody's money. */
        @Override
        public String toString() {
            return "LoggedPayment[date=" + date + "]";
        }
    }

    /**
     * The account a bill is paid from.
     *
     * @param archived still shown, marked, so the next Mark paid asks for another one
     */
    public record PaidFrom(UUID accountId, String accountName, boolean archived, boolean card) {

        /** Redacted: which account pays which bill is the household's business. */
        @Override
        public String toString() {
            return "PaidFrom[accountId=" + accountId + "]";
        }
    }
}
