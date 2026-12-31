package com.budgetowl.income.domain;

import com.budgetowl.common.HouseholdOwned;
import com.budgetowl.common.Money;
import com.budgetowl.common.schedule.Recurrence;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Collection;
import java.util.Currency;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

/**
 * What an income source pays, from a date (ADR-0044).
 *
 * <p>Each paycheck uses the terms in effect on its pay date, so changing pay does not rewrite the
 * months before the change. A source's first terms have no date: they have always applied.
 *
 * <p>Never changed once written. A change from a date replaces the terms that start on or after it
 * with new rows — see {@code IncomeService}.
 */
@Entity
@Table(name = "income_terms")
public class IncomeTerms implements HouseholdOwned {

    /** A week has 168 hours; more than that per week is a typing mistake. */
    public static final BigDecimal MAX_HOURS = BigDecimal.valueOf(168);

    private static final int HOURS_SCALE = 2;

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "household_id", nullable = false, updatable = false)
    private UUID householdId;

    @Column(name = "income_source_id", nullable = false, updatable = false)
    private UUID incomeSourceId;

    @Column(name = "effective_from", updatable = false)
    private LocalDate effectiveFrom;

    @Enumerated(EnumType.STRING)
    @Column(name = "pay_kind", nullable = false, updatable = false)
    private PayKind payKind;

    @Column(name = "amount", updatable = false)
    private BigDecimal amount;

    @Column(name = "hourly_rate", updatable = false)
    private BigDecimal hourlyRate;

    @Column(name = "min_hours", updatable = false)
    private BigDecimal minHours;

    @Column(name = "max_hours", updatable = false)
    private BigDecimal maxHours;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    /** For Hibernate and the factories. Does nothing and cannot throw. */
    protected IncomeTerms() {
        // Hibernate, fixed() and hourly().
    }

    /**
     * @param effectiveFrom the first pay date these apply to, or null for "always"
     */
    public static IncomeTerms fixed(
            IncomeSource source, LocalDate effectiveFrom, Money amount, Currency baseCurrency) {
        requireBaseCurrency(amount, baseCurrency);
        if (amount.isNegative()) {
            throw new IllegalArgumentException("an income amount cannot be negative");
        }
        IncomeTerms terms = forSource(source, effectiveFrom, PayKind.FIXED);
        terms.amount = amount.amount();
        return terms;
    }

    /**
     * @param minHours and {@code maxHours}: usual hours per week, 0 ≤ min ≤ max ≤ 168, max above
     *     zero, at most two decimal places
     */
    public static IncomeTerms hourly(
            IncomeSource source,
            LocalDate effectiveFrom,
            Money hourlyRate,
            BigDecimal minHours,
            BigDecimal maxHours,
            Currency baseCurrency) {
        requireBaseCurrency(hourlyRate, baseCurrency);
        if (hourlyRate.isNegative()) {
            throw new IllegalArgumentException("an hourly rate cannot be negative");
        }
        Objects.requireNonNull(minHours, "minHours");
        Objects.requireNonNull(maxHours, "maxHours");
        if (minHours.signum() < 0
                || maxHours.signum() <= 0
                || minHours.compareTo(maxHours) > 0
                || maxHours.compareTo(MAX_HOURS) > 0
                || minHours.stripTrailingZeros().scale() > HOURS_SCALE
                || maxHours.stripTrailingZeros().scale() > HOURS_SCALE) {
            throw new IllegalArgumentException("hours per week must be a range within 0–168");
        }
        IncomeTerms terms = forSource(source, effectiveFrom, PayKind.HOURLY);
        terms.hourlyRate = hourlyRate.amount();
        terms.minHours = minHours.setScale(HOURS_SCALE, RoundingMode.UNNECESSARY);
        terms.maxHours = maxHours.setScale(HOURS_SCALE, RoundingMode.UNNECESSARY);
        return terms;
    }

    /**
     * The terms that apply to a paycheck on {@code date}: the latest that started on or before it,
     * else the undated first terms.
     *
     * @throws IllegalStateException if none apply — every source has undated first terms, so this
     *     is a broken invariant, not an input
     */
    public static IncomeTerms inEffectOn(Collection<IncomeTerms> all, LocalDate date) {
        IncomeTerms best = null;
        for (IncomeTerms terms : all) {
            LocalDate from = terms.effectiveFrom;
            if (from != null && from.isAfter(date)) {
                continue;
            }
            if (best == null || startsAfter(terms, best)) {
                best = terms;
            }
        }
        if (best == null) {
            throw new IllegalStateException("an income source has no terms for a date");
        }
        return best;
    }

    /** The terms that start last: what the source pays from now on. */
    public static IncomeTerms latest(Collection<IncomeTerms> all) {
        IncomeTerms best = null;
        for (IncomeTerms terms : all) {
            if (best == null || startsAfter(terms, best)) {
                best = terms;
            }
        }
        if (best == null) {
            throw new IllegalStateException("an income source has no terms");
        }
        return best;
    }

    public UUID id() {
        return id;
    }

    @Override
    public UUID householdId() {
        return householdId;
    }

    public UUID incomeSourceId() {
        return incomeSourceId;
    }

    public Optional<LocalDate> effectiveFrom() {
        return Optional.ofNullable(effectiveFrom);
    }

    public PayKind payKind() {
        return payKind;
    }

    public Optional<BigDecimal> hourlyRate() {
        return Optional.ofNullable(hourlyRate);
    }

    public Optional<BigDecimal> minHours() {
        return Optional.ofNullable(minHours);
    }

    public Optional<BigDecimal> maxHours() {
        return Optional.ofNullable(maxHours);
    }

    /**
     * The plan figure for one paycheck: the fixed amount, or the rate times the <b>low end</b> of
     * the hours times the weeks one paycheck covers.
     */
    public Money paycheck(Recurrence schedule, Currency currency) {
        if (payKind == PayKind.FIXED) {
            return Money.of(amount, currency);
        }
        return hourlyPaycheck(hourlyRate, minHours, schedule, currency);
    }

    /** The high-end paycheck of hourly terms; empty for a fixed amount. */
    public Optional<Money> maxPaycheck(Recurrence schedule, Currency currency) {
        if (payKind == PayKind.FIXED) {
            return Optional.empty();
        }
        return Optional.of(hourlyPaycheck(hourlyRate, maxHours, schedule, currency));
    }

    /**
     * Rounded to the currency's minor unit, so the plan names an amount a paycheck could be. A
     * monthly paycheck covers 52⁄12 weeks, one every N months 52·N⁄12 and a yearly one 52; an
     * irregular source projects no paycheck, so its figure is one week's.
     */
    public static Money hourlyPaycheck(
            BigDecimal hourlyRate, BigDecimal hours, Recurrence schedule, Currency currency) {
        BigDecimal weekly = hourlyRate.multiply(hours);
        BigDecimal exact =
                switch (schedule.kind()) {
                    case WEEKLY, IRREGULAR, ONE_TIME -> weekly;
                    case FORTNIGHTLY -> weekly.multiply(BigDecimal.TWO);
                    case MONTHLY ->
                            weekly.multiply(BigDecimal.valueOf(52))
                                    .divide(BigDecimal.valueOf(12), 10, RoundingMode.HALF_EVEN);
                    case YEARLY -> weekly.multiply(BigDecimal.valueOf(52));
                    // N months of weeks: 52 × N ÷ 12, as monthly is 52 ÷ 12 (#210).
                    case EVERY_N_MONTHS ->
                            weekly.multiply(BigDecimal.valueOf(52L * schedule.everyMonths()))
                                    .divide(BigDecimal.valueOf(12), 10, RoundingMode.HALF_EVEN);
                };
        int minor = Math.max(0, currency.getDefaultFractionDigits());
        return Money.of(exact.setScale(minor, RoundingMode.HALF_EVEN), currency);
    }

    private static boolean startsAfter(IncomeTerms candidate, IncomeTerms current) {
        if (candidate.effectiveFrom == null) {
            return false;
        }
        return current.effectiveFrom == null
                || candidate.effectiveFrom.isAfter(current.effectiveFrom);
    }

    private static IncomeTerms forSource(
            IncomeSource source, LocalDate effectiveFrom, PayKind kind) {
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(source.id(), "a source is saved before its terms");
        IncomeTerms terms = new IncomeTerms();
        terms.householdId = source.householdId();
        terms.incomeSourceId = source.id();
        terms.effectiveFrom = effectiveFrom;
        terms.payKind = kind;
        return terms;
    }

    private static void requireBaseCurrency(Money figure, Currency baseCurrency) {
        Objects.requireNonNull(figure, "amount");
        if (!figure.currency().equals(baseCurrency)) {
            throw new IllegalArgumentException(
                    "income is denominated in the household's base currency");
        }
    }
}
