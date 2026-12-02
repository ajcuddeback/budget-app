package com.budgetowl.debt.service;

import com.budgetowl.common.Money;
import com.budgetowl.debt.domain.DebtTermsRow;
import java.math.BigDecimal;
import java.time.YearMonth;
import java.util.Currency;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * A debt's terms as they stand in one month: the {@link DebtTermsRow} in force then, with the
 * debt's currency so its figures are money (ADR-0056).
 *
 * <p>What every reader of a debt's rate, minimum, payment, horizon, per-payment parts or extra
 * holds, instead of the {@code Debt} entity's mirrored columns.
 */
public record DebtTermsInForce(Currency currency, DebtTermsRow row) {

    public DebtTermsInForce {
        Objects.requireNonNull(currency, "currency");
        Objects.requireNonNull(row, "row");
    }

    public UUID id() {
        return row.id();
    }

    /** The first month these apply to; empty for the first row, which has always applied. */
    public Optional<YearMonth> effectiveMonth() {
        return row.effectiveMonth();
    }

    public Optional<BigDecimal> apr() {
        return row.apr();
    }

    public Money minimumPayment() {
        return Money.of(row.minimumPayment(), currency);
    }

    public Optional<Money> payment() {
        return money(row.payment());
    }

    public Optional<Integer> monthsLeft() {
        return row.monthsLeft();
    }

    public Optional<YearMonth> payoffMonth() {
        return row.payoffMonth();
    }

    public boolean hasEnteredHorizon() {
        return row.hasEnteredHorizon();
    }

    public Optional<Integer> originalTermMonths() {
        return row.originalTermMonths();
    }

    public Optional<Money> escrowPerPayment() {
        return money(row.escrowPerPayment());
    }

    public Optional<Money> insurancePerPayment() {
        return money(row.insurancePerPayment());
    }

    public Optional<Money> feesPerPayment() {
        return money(row.feesPerPayment());
    }

    public Optional<Money> extraPerMonth() {
        return money(row.extraPerMonth());
    }

    private Optional<Money> money(Optional<BigDecimal> figure) {
        return figure.map(amount -> Money.of(amount, currency));
    }

    /** Rates and amounts are never logged. */
    @Override
    public String toString() {
        return "DebtTermsInForce[id=" + row.id() + "]";
    }
}
