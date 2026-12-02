package com.budgetowl.debt.persistence;

import com.budgetowl.debt.domain.PaymentProvenance;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/**
 * One stored payment, reduced to what reading a debt's balance on a past day needs: when, how much
 * of it was principal, and how it got here. A read model, never written.
 *
 * <p>Amounts are never logged.
 */
public record PaymentFact(
        UUID id,
        UUID debtId,
        LocalDate paidDate,
        BigDecimal amount,
        BigDecimal interest,
        BigDecimal principal,
        PaymentProvenance provenance) {

    /**
     * Whether this payment is part of the balance rolled forward from an anchor dated {@code
     * anchorDate}: on or after it, except a statement correction dated on it, which is the row that
     * explains where the anchor came from. The same two rules as {@code
     * DebtPaymentRepository.principalPaidSinceAnchor}, which is where they are argued.
     */
    public boolean countsAgainstAnchor(LocalDate anchorDate) {
        if (paidDate.isBefore(anchorDate)) {
            return false;
        }
        return !(paidDate.equals(anchorDate)
                && provenance == PaymentProvenance.STATEMENT_CORRECTION);
    }

    @Override
    public String toString() {
        return "PaymentFact[id=" + id + ", debtId=" + debtId + "]";
    }
}
