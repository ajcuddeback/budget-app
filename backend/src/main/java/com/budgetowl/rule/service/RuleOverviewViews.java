package com.budgetowl.rule.service;

import com.budgetowl.checkin.domain.RuleMatchKind;
import com.budgetowl.rule.domain.RecentMatches;
import com.budgetowl.rule.service.RuleViews.RuleView;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** What the Rules page reads (docs/features/rules.md, API). Amounts are strings (ADR-0006). */
public final class RuleOverviewViews {

    private RuleOverviewViews() {}

    /** {@code GET /api/rules/summary}: whether More lists Rules, and how many rules there are. */
    public record Summary(boolean listed, int count) {}

    /** {@code GET /api/rules/overview}. */
    public record Overview(
            int recentDays,
            List<CategoriseRule> categorise,
            List<BillRule> bills,
            List<BankRowRule> bankRows,
            int bankRowsMore) {}

    /** A categorise rule exactly as {@code GET /api/rules} lists it, with its recent line. */
    public record CategoriseRule(RuleView rule, RecentView recent) {}

    /**
     * A bill's statement name.
     *
     * @param amountFrom the bill's expected amount less its give or take; equal to {@code amountTo}
     *     for a fixed bill
     * @param remembered copied from a charge rule (<em>Remember this payee</em>)
     * @param debtName a debt this bill pays, which a mark can pay down too, or null
     * @param paysACard the bill pays a card's debt, so no name ever marks it: the card payment does
     *     ({@code AutomaticBillPayment.paysACard}, the predicate the decider uses)
     */
    public record BillRule(
            UUID id,
            UUID billId,
            String billName,
            boolean billActive,
            RuleMatchKind matchKind,
            String matchText,
            UUID accountId,
            String accountName,
            String amountFrom,
            String amountTo,
            String currency,
            String debtName,
            boolean paysACard,
            boolean remembered,
            RecentView recent) {

        @Override
        public String toString() {
            return "BillRule[id=" + id + "]";
        }
    }

    /** A remembered answer about one bank row: {@code NONE} or {@code OUTSIDE}. */
    public record BankRowRule(
            UUID transactionId,
            String answer,
            LocalDate date,
            String amount,
            String currency,
            String payeeName,
            String accountName) {

        @Override
        public String toString() {
            return "BankRowRule[" + transactionId + "]";
        }
    }

    /** How many recent rows a rule met; {@code latest} is null when it met none. */
    public record RecentView(int count, RecentRow latest) {

        static RecentView of(RecentMatches.Recent recent) {
            return new RecentView(
                    recent.count(),
                    recent.latest()
                            .map(
                                    row ->
                                            new RecentRow(
                                                    row.date(),
                                                    row.amount().toPlainString(),
                                                    row.currency(),
                                                    row.payeeName()))
                            .orElse(null));
        }
    }

    /** The newest row a rule met. {@code amount} is signed: money out is negative. */
    public record RecentRow(LocalDate date, String amount, String currency, String payeeName) {

        @Override
        public String toString() {
            return "RecentRow[" + date + "]";
        }
    }
}
