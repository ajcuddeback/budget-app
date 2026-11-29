package com.budgetowl.debt.service;

import com.budgetowl.common.Money;
import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.util.Currency;

/**
 * A loan's minimum checked against the annuity formula for its original terms (#50;
 * docs/features/debt-plan.md, A mortgage's original terms).
 *
 * <p>{@code P = B·r ÷ (1 − (1 + r)^−n)}, {@code r = apr ÷ 1200}, and {@code B ÷ n} at a zero rate,
 * rounded half-even to the minor unit, as the projection rounds. <b>It never replaces the
 * minimum</b>, which stays what the household entered; the page only says when they differ by more
 * than one minor unit.
 */
public record OriginationCheck(
        Money originalBalance,
        BigDecimal apr,
        int termMonths,
        Money formulaPayment,
        Money minimumPayment,
        boolean agrees) {

    private static final BigDecimal MONTHLY_RATE_DIVISOR = new BigDecimal("1200");

    /** The check, or null when the debt lacks a term, an original balance or a usable rate. */
    public static OriginationCheck of(DebtFacts facts) {
        Integer term = facts.debt().originalTermMonths().orElse(null);
        Money original = facts.debt().originalBalance().orElse(null);
        if (term == null || original == null || !facts.aprDerivable()) {
            return null;
        }
        Money formula = annuity(original, facts.apr(), term);
        Money minimum = facts.debt().minimumPayment();
        BigDecimal unit = BigDecimal.ONE.movePointLeft(scale(original.currency()));
        boolean agrees = formula.minus(minimum).amount().abs().compareTo(unit) <= 0;
        return new OriginationCheck(original, facts.apr(), term, formula, minimum, agrees);
    }

    static Money annuity(Money balance, BigDecimal apr, int months) {
        Currency currency = balance.currency();
        BigDecimal rate = apr.divide(MONTHLY_RATE_DIVISOR, MathContext.DECIMAL128);
        BigDecimal payment;
        if (rate.signum() == 0) {
            payment = balance.amount().divide(BigDecimal.valueOf(months), MathContext.DECIMAL128);
        } else {
            BigDecimal growth = BigDecimal.ONE.add(rate).pow(months, MathContext.DECIMAL128);
            BigDecimal discount =
                    BigDecimal.ONE.subtract(BigDecimal.ONE.divide(growth, MathContext.DECIMAL128));
            payment = balance.amount().multiply(rate).divide(discount, MathContext.DECIMAL128);
        }
        return Money.of(payment.setScale(scale(currency), RoundingMode.HALF_EVEN), currency);
    }

    private static int scale(Currency currency) {
        int digits = currency.getDefaultFractionDigits();
        return digits < 0 ? Money.SCALE : Math.min(digits, Money.SCALE);
    }

    /** Amounts are never logged. */
    @Override
    public String toString() {
        return "OriginationCheck[termMonths=" + termMonths + ", agrees=" + agrees + "]";
    }
}
