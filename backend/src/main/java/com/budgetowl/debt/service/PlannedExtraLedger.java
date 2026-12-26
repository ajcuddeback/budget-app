package com.budgetowl.debt.service;

import com.budgetowl.debt.domain.DebtPlannedExtra;
import com.budgetowl.debt.persistence.CardPaymentExtraRepository;
import com.budgetowl.debt.persistence.DebtPaymentRepository;
import com.budgetowl.debt.persistence.DebtPlannedExtraRepository;
import com.budgetowl.debt.persistence.DebtPlannedPart;
import com.budgetowl.debt.persistence.PlannedExtraPaid;
import java.math.BigDecimal;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Reads a household's planned extras, and what has been paid against them, into a {@link
 * PlannedExtraBook} (ADR-0057).
 *
 * <p>Below the services that decide anything, so the plan, the budget and the planned-extra service
 * can all use it without depending on one another. It takes the household the caller has already
 * resolved from the caller's verified membership; it never resolves one from a request.
 *
 * <p>What has been paid against a row is the parts of the debt payments linked to it <b>and</b> the
 * parts of the card payments counted toward it (V92, #172): a card the plan reads from its account
 * has no debt payment to carry the link. Both are read here, once, so the plan, the budget, the
 * planned-extra views and the link checks add the same two sums.
 *
 * <p>A household with no rows costs one query: with no row there is nothing for a payment to link
 * to, so nothing else is read.
 */
@Component
public class PlannedExtraLedger {

    private final DebtPlannedExtraRepository extras;
    private final DebtPaymentRepository payments;
    private final CardPaymentExtraRepository cardPayments;

    public PlannedExtraLedger(
            DebtPlannedExtraRepository extras,
            DebtPaymentRepository payments,
            CardPaymentExtraRepository cardPayments) {
        this.extras = extras;
        this.payments = payments;
        this.cardPayments = cardPayments;
    }

    /** The household's book as of {@code current}, the month the plan starts in. */
    @Transactional(propagation = Propagation.MANDATORY, readOnly = true)
    public PlannedExtraBook book(UUID householdId, YearMonth current) {
        List<DebtPlannedExtra> found = extras.findAllForHousehold(householdId);
        if (found.isEmpty()) {
            return PlannedExtraBook.empty(current);
        }
        Map<UUID, BigDecimal> paid = new HashMap<>();
        for (PlannedExtraPaid row : payments.plannedExtraPaid(householdId)) {
            paid.merge(row.plannedExtraId(), row.paid(), BigDecimal::add);
        }
        for (PlannedExtraPaid row : cardPayments.plannedExtraPaid(householdId)) {
            paid.merge(row.plannedExtraId(), row.paid(), BigDecimal::add);
        }
        List<PlannedExtraBook.Row> rows = new ArrayList<>(found.size());
        for (DebtPlannedExtra extra : found) {
            rows.add(
                    new PlannedExtraBook.Row(
                            extra.id(),
                            extra.debtId().orElse(null),
                            extra.month(),
                            extra.amount(),
                            extra.note().orElse(null),
                            extra.version(),
                            paid.getOrDefault(extra.id(), BigDecimal.ZERO),
                            extra.createdAt()));
        }
        Map<UUID, BigDecimal> linked = new HashMap<>();
        for (DebtPlannedPart part :
                payments.plannedPartsByDebt(
                        householdId, current.atDay(1), current.atEndOfMonth())) {
            linked.merge(part.debtId(), part.part(), BigDecimal::add);
        }
        for (DebtPlannedPart part :
                cardPayments.plannedPartsByDebt(
                        householdId, current.atDay(1), current.atEndOfMonth())) {
            linked.merge(part.debtId(), part.part(), BigDecimal::add);
        }
        return new PlannedExtraBook(current, rows, linked);
    }
}
