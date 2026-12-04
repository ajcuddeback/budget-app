package com.budgetowl.debt.service;

import com.budgetowl.bill.domain.Bill;
import com.budgetowl.debt.domain.Debt;
import com.budgetowl.debt.persistence.DebtAnchorRepository;
import com.budgetowl.debt.persistence.PaymentFact;
import java.util.Currency;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * One household's debts, their payments and linked bills, loaded once by {@link
 * DebtBalanceService#timeline} so any debt can be read on any day with no further query.
 *
 * <p>Holds a memo of solved rates and so is for one caller on one thread, for the length of one
 * computation. Amounts are never logged.
 */
public final class DebtTimeline {

    private final Currency base;
    private final List<Debt> debts;
    private final Map<UUID, List<PaymentFact>> payments;
    private final Map<UUID, Bill> bills;
    private final Map<UUID, List<DebtAnchorRepository.Anchor>> anchors;
    private final Map<DebtBalanceService.RateKey, DebtBalanceService.Rate> rates = new HashMap<>();
    private final DebtTermsTimeline debtTerms;
    private final com.budgetowl.bill.service.BillTermsTimeline billTerms;

    DebtTimeline(
            Currency base,
            List<Debt> debts,
            Map<UUID, List<PaymentFact>> payments,
            Map<UUID, Bill> bills,
            Map<UUID, List<DebtAnchorRepository.Anchor>> anchors,
            DebtTermsTimeline debtTerms,
            com.budgetowl.bill.service.BillTermsTimeline billTerms) {
        this.debtTerms = debtTerms;
        this.billTerms = billTerms;
        this.base = base;
        this.debts = List.copyOf(debts);
        this.payments = payments;
        this.bills = bills;
        Map<UUID, List<DebtAnchorRepository.Anchor>> inForce = new HashMap<>();
        anchors.forEach((debtId, kept) -> inForce.put(debtId, notSuperseded(kept)));
        this.anchors = inForce;
    }

    /**
     * The anchors that can be the one in force on some day: every anchor except those superseded by
     * a <b>later-written confirmation dated on or before it</b> (#73). A confirmation is any anchor
     * that is not an old statement; <b>an old statement supersedes nothing</b>, so adding one for
     * an earlier date can fill days before the debt's first anchor and between anchors, but can
     * never override a later confirmation. Oldest date first, then oldest written.
     *
     * @param kept ordered by date, then by when it was written
     */
    static List<DebtAnchorRepository.Anchor> notSuperseded(List<DebtAnchorRepository.Anchor> kept) {
        // Newest written first, so the earliest date among the confirmations written after an
        // anchor is known when it is reached. Anchors written at the same instant do not
        // supersede one another: a group is compared with what came strictly after it.
        List<DebtAnchorRepository.Anchor> byWritten = new java.util.ArrayList<>(kept);
        byWritten.sort(
                java.util.Comparator.comparing(DebtAnchorRepository.Anchor::writtenAt).reversed());
        java.util.Set<DebtAnchorRepository.Anchor> superseded =
                java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
        java.time.LocalDate earliestLaterConfirmation = null;
        int index = 0;
        while (index < byWritten.size()) {
            int end = index;
            java.time.Instant at = byWritten.get(index).writtenAt();
            while (end < byWritten.size() && byWritten.get(end).writtenAt().equals(at)) {
                end++;
            }
            for (int i = index; i < end; i++) {
                DebtAnchorRepository.Anchor anchor = byWritten.get(i);
                if (earliestLaterConfirmation != null
                        && !earliestLaterConfirmation.isAfter(anchor.anchorDate())) {
                    superseded.add(anchor);
                }
            }
            for (int i = index; i < end; i++) {
                DebtAnchorRepository.Anchor anchor = byWritten.get(i);
                if (!anchor.isPastStatement()
                        && (earliestLaterConfirmation == null
                                || anchor.anchorDate().isBefore(earliestLaterConfirmation))) {
                    earliestLaterConfirmation = anchor.anchorDate();
                }
            }
            index = end;
        }
        List<DebtAnchorRepository.Anchor> inForce = new java.util.ArrayList<>(kept.size());
        for (DebtAnchorRepository.Anchor anchor : kept) {
            if (!superseded.contains(anchor)) {
                inForce.add(anchor);
            }
        }
        return List.copyOf(inForce);
    }

    /** Every debt of the household, archived and settled ones included. */
    public List<Debt> debts() {
        return debts;
    }

    public Currency base() {
        return base;
    }

    /** The debt's payments, oldest first. */
    List<PaymentFact> paymentsOf(UUID debtId) {
        return payments.getOrDefault(debtId, List.of());
    }

    /**
     * The anchor in force on {@code day}: among the anchors not superseded (see {@link
     * #notSuperseded}), <b>the latest dated on or before it</b>, the latest written if two share a
     * date. A statement confirmed for an earlier date than a guess replaces the guess from its own
     * date, which is what the debts table does (it holds the last one written), so yesterday's
     * cached figure agrees with {@code /api/debts}; an old statement fills the days before. Null
     * when none is dated that early.
     */
    DebtAnchorRepository.Anchor anchorOn(UUID debtId, java.time.LocalDate day) {
        DebtAnchorRepository.Anchor found = null;
        for (DebtAnchorRepository.Anchor anchor : anchors.getOrDefault(debtId, List.of())) {
            if (anchor.anchorDate().isAfter(day)) {
                break;
            }
            found = anchor;
        }
        return found;
    }

    /** Where a debt's reading has got to, so a day after the last costs only the rows between. */
    static final class Cursor {
        java.time.LocalDate day;
        int paid;
        int monthStart;
        int summed;
        java.time.LocalDate summedFor;
        java.math.BigDecimal principal;

        void reset() {
            day = null;
            paid = 0;
            monthStart = 0;
            summed = 0;
            summedFor = null;
            principal = null;
        }
    }

    private final Map<UUID, Cursor> cursors = new HashMap<>();

    Cursor cursorOf(UUID debtId) {
        return cursors.computeIfAbsent(debtId, id -> new Cursor());
    }

    /**
     * The day a debt is first known: its earliest anchor in force, or its current one when none is
     * kept. From that day {@link #anchorOn} always has an answer, and before it never does, so the
     * start rule and the anchor choice cannot disagree; an anchor a later-written confirmation
     * replaced entirely (a guess dated after the statement that corrected it) is not the earliest,
     * and an old statement is.
     */
    public java.time.LocalDate firstKnownDay(Debt debt) {
        List<DebtAnchorRepository.Anchor> kept = anchors.getOrDefault(debt.id(), List.of());
        return kept.isEmpty() ? debt.anchorDate() : kept.getFirst().anchorDate();
    }

    /** Every debt's terms by month, loaded with the timeline (ADR-0056). */
    public DebtTermsTimeline debtTerms() {
        return debtTerms;
    }

    /** Every bill's terms by date, loaded with the timeline (ADR-0056). */
    public com.budgetowl.bill.service.BillTermsTimeline billTerms() {
        return billTerms;
    }

    Bill billOf(UUID billId) {
        return bills.get(billId);
    }

    Map<DebtBalanceService.RateKey, DebtBalanceService.Rate> rates() {
        return rates;
    }

    @Override
    public String toString() {
        return "DebtTimeline[debts=" + debts.size() + "]";
    }
}
