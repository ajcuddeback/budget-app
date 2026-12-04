package com.budgetowl.debt.domain;

import com.budgetowl.common.HouseholdOwned;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.Collection;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

/**
 * A debt's terms from a month (ADR-0056): the rate, the minimum, the payment and horizon a rate is
 * solved from, the three per-payment parts of a bill, and the debt's own extra.
 *
 * <p>Month <em>m</em> uses the row in force in <em>m</em>: the latest that started on or before it,
 * else the undated first row, which has always applied. Interest is charged once a month
 * (ADR-0043), so a day inside a month would be a precision nothing downstream can use.
 *
 * <p><b>A draft until it is saved, immutable after.</b> A change from a month copies the row in
 * force then ({@link #copyFrom}), applies the change with the setters below, and saves the copy
 * beside the rows it replaces. The setters are the {@link Debt} ones, moved here with the same
 * rules, so the terms editor's validation is the same whichever month it edits. The columns are not
 * updatable, so a saved row changing in memory writes nothing.
 *
 * <p>Amounts are plain figures in the debt's currency, which the debt names; the service that
 * parses them has already checked it. Read through {@code DebtTermsHistoryService}; the {@code
 * debts} columns are a mirror for an older release, and an architecture test keeps readers off
 * them.
 */
@Entity
@Table(name = "debt_terms")
public class DebtTermsRow implements HouseholdOwned {

    private static final BigDecimal APR_CEILING = new BigDecimal("1000");

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "household_id", nullable = false, updatable = false)
    private UUID householdId;

    @Column(name = "debt_id", nullable = false, updatable = false)
    private UUID debtId;

    @Column(name = "effective_month", updatable = false)
    private LocalDate effectiveMonth;

    @Column(name = "apr", updatable = false)
    private BigDecimal apr;

    @Column(name = "minimum_payment", nullable = false, updatable = false)
    private BigDecimal minimumPayment;

    @Column(name = "payment", updatable = false)
    private BigDecimal payment;

    @Column(name = "months_left", updatable = false)
    private Integer monthsLeft;

    @Column(name = "payoff_month", updatable = false)
    private LocalDate payoffMonth;

    @Column(name = "original_term_months", updatable = false)
    private Integer originalTermMonths;

    @Column(name = "escrow_per_payment", updatable = false)
    private BigDecimal escrowPerPayment;

    @Column(name = "insurance_per_payment", updatable = false)
    private BigDecimal insurancePerPayment;

    @Column(name = "fees_per_payment", updatable = false)
    private BigDecimal feesPerPayment;

    @Column(name = "extra_per_month", updatable = false)
    private BigDecimal extraPerMonth;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    /** For Hibernate and the factories. Does nothing and cannot throw. */
    protected DebtTermsRow() {
        // Hibernate, startingWith() and copyFrom().
    }

    /**
     * A new debt's first terms, undated: a draft with only the minimum, which every debt has.
     *
     * @param debtId null until the debt is saved; {@link #forDebt} then names it
     */
    public static DebtTermsRow startingWith(UUID householdId, BigDecimal minimumPayment) {
        DebtTermsRow row = new DebtTermsRow();
        row.householdId = Objects.requireNonNull(householdId, "householdId");
        row.setMinimumPayment(minimumPayment);
        return row;
    }

    /**
     * A draft from {@code month}: the same figures as {@code base}, to be changed and saved.
     *
     * @param month the first month the draft applies to; null for an undated first row
     */
    public static DebtTermsRow copyFrom(DebtTermsRow base, YearMonth month) {
        DebtTermsRow row = new DebtTermsRow();
        row.householdId = base.householdId;
        row.debtId = base.debtId;
        row.effectiveMonth = month == null ? null : month.atDay(1);
        row.apr = base.apr;
        row.minimumPayment = base.minimumPayment;
        row.payment = base.payment;
        row.monthsLeft = base.monthsLeft;
        row.payoffMonth = base.payoffMonth;
        row.originalTermMonths = base.originalTermMonths;
        row.escrowPerPayment = base.escrowPerPayment;
        row.insurancePerPayment = base.insurancePerPayment;
        row.feesPerPayment = base.feesPerPayment;
        row.extraPerMonth = base.extraPerMonth;
        return row;
    }

    /** Names the saved debt a first row belongs to. A saved row's debt never changes. */
    public void forDebt(UUID savedDebtId) {
        if (debtId != null && !debtId.equals(savedDebtId)) {
            throw new IllegalStateException("terms belong to one debt");
        }
        this.debtId = Objects.requireNonNull(savedDebtId, "debtId");
    }

    /**
     * The row in force in {@code month}: the latest that started on or before it, else the undated
     * first row.
     *
     * @throws IllegalStateException if none apply: every debt has an undated first row, so this is
     *     a broken invariant, not an input
     */
    public static DebtTermsRow inEffectIn(Collection<DebtTermsRow> all, YearMonth month) {
        int wanted = month.getYear() * 12 + month.getMonthValue() - 1;
        DebtTermsRow best = null;
        for (DebtTermsRow row : all) {
            if (row.effectiveMonth != null
                    && row.effectiveMonth.getYear() * 12 + row.effectiveMonth.getMonthValue() - 1
                            > wanted) {
                continue;
            }
            if (best == null || startsAfter(row, best)) {
                best = row;
            }
        }
        if (best == null) {
            throw new IllegalStateException("a debt has no terms for a month");
        }
        return best;
    }

    private static boolean startsAfter(DebtTermsRow candidate, DebtTermsRow current) {
        if (candidate.effectiveMonth == null) {
            return false;
        }
        return current.effectiveMonth == null
                || candidate.effectiveMonth.isAfter(current.effectiveMonth);
    }

    public UUID id() {
        return id;
    }

    @Override
    public UUID householdId() {
        return householdId;
    }

    public UUID debtId() {
        return debtId;
    }

    /** The first month these apply to; empty for the first row, which has always applied. */
    public Optional<YearMonth> effectiveMonth() {
        return Optional.ofNullable(effectiveMonth).map(YearMonth::from);
    }

    public Optional<BigDecimal> apr() {
        return Optional.ofNullable(apr);
    }

    public BigDecimal minimumPayment() {
        return minimumPayment;
    }

    public Optional<BigDecimal> payment() {
        return Optional.ofNullable(payment);
    }

    public Optional<Integer> monthsLeft() {
        return Optional.ofNullable(monthsLeft);
    }

    public Optional<YearMonth> payoffMonth() {
        return Optional.ofNullable(payoffMonth).map(YearMonth::from);
    }

    public Optional<Integer> originalTermMonths() {
        return Optional.ofNullable(originalTermMonths);
    }

    public Optional<BigDecimal> escrowPerPayment() {
        return Optional.ofNullable(escrowPerPayment);
    }

    public Optional<BigDecimal> insurancePerPayment() {
        return Optional.ofNullable(insurancePerPayment);
    }

    public Optional<BigDecimal> feesPerPayment() {
        return Optional.ofNullable(feesPerPayment);
    }

    public Optional<BigDecimal> extraPerMonth() {
        return Optional.ofNullable(extraPerMonth);
    }

    /** Whether a horizon is entered, in either face. */
    public boolean hasEnteredHorizon() {
        return monthsLeft != null || payoffMonth != null;
    }

    /**
     * Whether all three of the rate, the payment and the horizon are entered: one equation relates
     * them, so that is {@code 422 terms-over-determined}.
     */
    public boolean isOverDetermined() {
        return apr != null && payment != null && hasEnteredHorizon();
    }

    /** Both faces of the one horizon entered: they are one unknown and two answers can disagree. */
    public boolean hasBothFacesOfTheHorizon() {
        return monthsLeft != null && payoffMonth != null;
    }

    // ------------------------------------------------------------------------------- drafting

    public void setMinimumPayment(BigDecimal floor) {
        Objects.requireNonNull(floor, "minimumPayment");
        if (floor.signum() < 0) {
            throw new IllegalArgumentException("a minimum payment cannot be negative");
        }
        this.minimumPayment = floor;
    }

    public void enterApr(BigDecimal rate) {
        Objects.requireNonNull(rate, "apr");
        if (rate.signum() < 0 || rate.compareTo(APR_CEILING) >= 0) {
            throw new IllegalArgumentException("a rate is at least 0% and under 1000%");
        }
        this.apr = rate;
    }

    public void releaseApr() {
        this.apr = null;
    }

    public void enterPayment(BigDecimal made) {
        Objects.requireNonNull(made, "payment");
        if (made.signum() <= 0) {
            throw new IllegalArgumentException("an entered payment clears something");
        }
        this.payment = made;
    }

    public void releasePayment() {
        this.payment = null;
    }

    public void enterMonthsLeft(int months) {
        if (months < 1) {
            throw new IllegalArgumentException("a horizon is at least one month");
        }
        this.monthsLeft = months;
        this.payoffMonth = null;
    }

    public void enterPayoffMonth(YearMonth month) {
        this.payoffMonth = Objects.requireNonNull(month, "payoffMonth").atDay(1);
        this.monthsLeft = null;
    }

    public void releaseHorizon() {
        this.monthsLeft = null;
        this.payoffMonth = null;
    }

    public void setEscrowPerPayment(BigDecimal amount) {
        this.escrowPerPayment = notNegativeOrNull(amount, "escrow");
    }

    public void setInsurancePerPayment(BigDecimal amount) {
        this.insurancePerPayment = notNegativeOrNull(amount, "insurance");
    }

    public void setFeesPerPayment(BigDecimal amount) {
        this.feesPerPayment = notNegativeOrNull(amount, "fees");
    }

    public void setExtraPerMonth(BigDecimal amount) {
        this.extraPerMonth = notNegativeOrNull(amount, "extra");
    }

    public void setOriginalTermMonths(Integer months) {
        if (months != null && (months < 1 || months > 600)) {
            throw new IllegalArgumentException("an original term is 1 to 600 months");
        }
        this.originalTermMonths = months;
    }

    private static BigDecimal notNegativeOrNull(BigDecimal amount, String what) {
        if (amount != null && amount.signum() < 0) {
            throw new IllegalArgumentException("a " + what + " amount cannot be negative");
        }
        return amount;
    }

    /** Whether these carry the same figures as {@code other}, whatever their months. */
    public boolean sameFiguresAs(DebtTermsRow other) {
        return same(apr, other.apr)
                && same(minimumPayment, other.minimumPayment)
                && same(payment, other.payment)
                && Objects.equals(monthsLeft, other.monthsLeft)
                && Objects.equals(payoffMonth, other.payoffMonth)
                && Objects.equals(originalTermMonths, other.originalTermMonths)
                && same(escrowPerPayment, other.escrowPerPayment)
                && same(insurancePerPayment, other.insurancePerPayment)
                && same(feesPerPayment, other.feesPerPayment)
                && same(extraPerMonth, other.extraPerMonth);
    }

    private static boolean same(BigDecimal a, BigDecimal b) {
        return a == null ? b == null : b != null && a.compareTo(b) == 0;
    }

    /** Rates and amounts are never logged. */
    @Override
    public String toString() {
        return "DebtTermsRow[id=" + id + ", debtId=" + debtId + "]";
    }
}
