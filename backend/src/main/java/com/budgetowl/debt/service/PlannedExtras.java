package com.budgetowl.debt.service;

import com.budgetowl.common.CurrencyMismatchException;
import com.budgetowl.common.Money;
import java.time.YearMonth;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * What a household has planned to pay on top of its plan, month by month, as one currency's ladder
 * reads it (ADR-0057, docs/features/debt-plan.md, "Planned extra payments and Pay extra").
 *
 * <p>Already <b>what the plan may count</b>. The caller has dropped past months, archived debts and
 * other currencies, and has taken each current-month row down to what is left of it after the
 * payments linked to it, so this holds a number to spend and the ladder never decides what a row
 * means. A row for a debt that has since cleared is the pool's, because it rolls on.
 *
 * <p>Looked up by month index, one hash probe per projected month: the ladder runs up to {@link
 * PayoffLadder#MAX_MONTHS} months for every rung and strategy, so a scan of the rows per month
 * would multiply the household's row cap by that.
 *
 * <p>Immutable once built. Not thread-safe while building, which one request does.
 */
public final class PlannedExtras {

    /** Nothing planned: the ladder then computes exactly what it did before planned extras. */
    public static final PlannedExtras NONE = new PlannedExtras(Map.of());

    /**
     * One month's money.
     *
     * @param pool to the top rung that takes roll-over, with the plan's own extra
     * @param byDebt added to that debt's payment, the excess rolling on like freed money
     * @param total the pool and every debt's, which is all the month adds to the plan
     */
    public record Month(Money pool, Map<UUID, Money> byDebt, Money total) {

        public Month {
            Objects.requireNonNull(pool, "pool");
            byDebt = Map.copyOf(byDebt);
            Objects.requireNonNull(total, "total");
        }

        @Override
        public String toString() {
            return "PlannedExtras.Month[debts=" + byDebt.size() + "]";
        }
    }

    private final Map<Integer, Month> months;

    private PlannedExtras(Map<Integer, Month> months) {
        this.months = months;
    }

    /** Starts a collection in {@code currency}. */
    public static Builder in(java.util.Currency currency) {
        return new Builder(currency);
    }

    /** The month's money, or null when nothing is planned in it. */
    public Month in(YearMonth month) {
        return months.get(epoch(month));
    }

    public boolean isEmpty() {
        return months.isEmpty();
    }

    /**
     * The most any one of the {@code count} months from {@code first} adds: the figure the ladder's
     * early exit adds to the most a month can pay, so that exit stays a bound and is not switched
     * off. Zero when nothing falls in the window; a row beyond it changes nothing the projection
     * computes.
     */
    Money mostInAMonth(YearMonth first, int count, java.util.Currency currency) {
        Money most = Money.zero(currency);
        int from = epoch(first);
        for (Map.Entry<Integer, Month> entry : months.entrySet()) {
            int at = entry.getKey();
            if (at >= from && at < from + count && entry.getValue().total().compareTo(most) > 0) {
                most = entry.getValue().total();
            }
        }
        return most;
    }

    private static int epoch(YearMonth month) {
        return month.getYear() * 12 + month.getMonthValue() - 1;
    }

    @Override
    public String toString() {
        return "PlannedExtras[months=" + months.size() + "]";
    }

    /** Collects rows; several in one month, for one debt or not, add up. */
    public static final class Builder {

        private final java.util.Currency currency;
        private final Map<Integer, Money> pools = new HashMap<>();
        private final Map<Integer, Map<UUID, Money>> debts = new HashMap<>();

        private Builder(java.util.Currency currency) {
            this.currency = Objects.requireNonNull(currency, "currency");
        }

        /**
         * @param debtId the debt it is added to, or null for the pool
         * @param amount what the plan may count of the row: positive
         * @throws CurrencyMismatchException if {@code amount} is not in the builder's currency
         */
        public Builder add(YearMonth month, UUID debtId, Money amount) {
            if (!amount.currency().equals(currency)) {
                throw new CurrencyMismatchException(currency, amount.currency());
            }
            if (!amount.isPositive()) {
                return this;
            }
            int at = epoch(month);
            if (debtId == null) {
                pools.merge(at, amount, Money::plus);
            } else {
                debts.computeIfAbsent(at, key -> new HashMap<>())
                        .merge(debtId, amount, Money::plus);
            }
            return this;
        }

        public PlannedExtras build() {
            Map<Integer, Month> built = new HashMap<>();
            java.util.Set<Integer> every = new java.util.HashSet<>(pools.keySet());
            every.addAll(debts.keySet());
            for (int at : every) {
                Money pool = pools.getOrDefault(at, Money.zero(currency));
                Map<UUID, Money> byDebt = debts.getOrDefault(at, Map.of());
                Money total = pool;
                for (Money part : byDebt.values()) {
                    total = total.plus(part);
                }
                built.put(at, new Month(pool, byDebt, total));
            }
            return built.isEmpty() ? NONE : new PlannedExtras(Map.copyOf(built));
        }
    }
}
