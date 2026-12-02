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

    DebtTimeline(
            Currency base,
            List<Debt> debts,
            Map<UUID, List<PaymentFact>> payments,
            Map<UUID, Bill> bills,
            Map<UUID, List<DebtAnchorRepository.Anchor>> anchors) {
        this.base = base;
        this.debts = List.copyOf(debts);
        this.payments = payments;
        this.bills = bills;
        this.anchors = anchors;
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
     * The anchor in force on {@code day}: <b>the one written most recently</b> among those dated on
     * or before it. A later-written anchor replaces every older one dated on or after its own date,
     * which is what the debts table does (it holds the last one written), so a statement confirmed
     * for an earlier date than a guess wins from its own date on. Null when none is dated that
     * early.
     */
    DebtAnchorRepository.Anchor anchorOn(UUID debtId, java.time.LocalDate day) {
        DebtAnchorRepository.Anchor found = null;
        for (DebtAnchorRepository.Anchor anchor : anchors.getOrDefault(debtId, List.of())) {
            if (anchor.anchorDate().isAfter(day)) {
                break;
            }
            if (found == null || !anchor.writtenAt().isBefore(found.writtenAt())) {
                found = anchor;
            }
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
     * The day a debt is first known: its earliest kept anchor, or its current one when none is
     * kept. From that day {@link #anchorOn} always has an answer, and before it never does, so the
     * start rule and the anchor choice cannot disagree; an anchor a later-written one replaced
     * entirely (a guess dated after the statement that corrected it) is not the earliest.
     */
    public java.time.LocalDate firstKnownDay(Debt debt) {
        List<DebtAnchorRepository.Anchor> kept = anchors.getOrDefault(debt.id(), List.of());
        return kept.isEmpty() ? debt.anchorDate() : kept.getFirst().anchorDate();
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
