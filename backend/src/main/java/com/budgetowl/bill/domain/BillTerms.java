package com.budgetowl.bill.domain;

import com.budgetowl.common.HouseholdOwned;
import com.budgetowl.common.Money;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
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
 * What a bill is expected to cost, from a date (ADR-0056).
 *
 * <p>Each occurrence uses the terms in effect on its due date, so changing the amount does not
 * re-price the occurrences before the change. A bill's first terms have no date: they have always
 * applied. Never changed once written: a change from a date replaces the terms that start on or
 * after it with a new row, as income's do (ADR-0044).
 *
 * <p>Read only through {@code BillTermsHistoryService}; the {@code bills} columns are a mirror for
 * an older release, and an architecture test keeps readers off them.
 */
@Entity
@Table(name = "bill_terms")
public class BillTerms implements HouseholdOwned {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "household_id", nullable = false, updatable = false)
    private UUID householdId;

    @Column(name = "bill_id", nullable = false, updatable = false)
    private UUID billId;

    @Column(name = "effective_from", updatable = false)
    private LocalDate effectiveFrom;

    @Column(name = "expected_amount", nullable = false, updatable = false)
    private BigDecimal expectedAmount;

    @Column(name = "amount_varies", nullable = false, updatable = false)
    private boolean amountVaries;

    @Column(name = "tolerance", updatable = false)
    private BigDecimal tolerance;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    /** For Hibernate and the factory. Does nothing and cannot throw. */
    protected BillTerms() {
        // Hibernate, and of().
    }

    /**
     * @param effectiveFrom the first due date these apply to, or null for "always"
     * @param tolerance required when the amount varies and refused when it does not
     * @throws IllegalArgumentException if negative, not in the base currency, or a tolerance that
     *     does not match {@code amountVaries}
     */
    public static BillTerms of(
            Bill bill,
            LocalDate effectiveFrom,
            Money expectedAmount,
            boolean amountVaries,
            BigDecimal tolerance,
            Currency baseCurrency) {
        Objects.requireNonNull(bill, "bill");
        Objects.requireNonNull(bill.id(), "a bill is saved before its terms");
        Objects.requireNonNull(expectedAmount, "expectedAmount");
        if (!expectedAmount.currency().equals(baseCurrency)) {
            throw new IllegalArgumentException(
                    "a bill is denominated in the household's base currency");
        }
        if (expectedAmount.isNegative()) {
            throw new IllegalArgumentException("a bill amount cannot be negative");
        }
        if (amountVaries) {
            if (tolerance == null || tolerance.signum() < 0) {
                throw new IllegalArgumentException(
                        "a bill whose amount varies needs a tolerance of zero or more");
            }
        } else if (tolerance != null) {
            throw new IllegalArgumentException("a bill with a fixed amount has no tolerance");
        }
        BillTerms terms = new BillTerms();
        terms.householdId = bill.householdId();
        terms.billId = bill.id();
        terms.effectiveFrom = effectiveFrom;
        terms.expectedAmount = expectedAmount.amount();
        terms.amountVaries = amountVaries;
        terms.tolerance = tolerance;
        return terms;
    }

    /**
     * The terms that apply to an occurrence due on {@code date}: the latest that started on or
     * before it, else the undated first terms.
     *
     * @throws IllegalStateException if none apply: every bill has undated first terms, so this is a
     *     broken invariant, not an input
     */
    public static BillTerms inEffectOn(Collection<BillTerms> all, LocalDate date) {
        BillTerms best = null;
        for (BillTerms terms : all) {
            LocalDate from = terms.effectiveFrom;
            if (from != null && from.isAfter(date)) {
                continue;
            }
            if (best == null || startsAfter(terms, best)) {
                best = terms;
            }
        }
        if (best == null) {
            throw new IllegalStateException("a bill has no terms for a date");
        }
        return best;
    }

    private static boolean startsAfter(BillTerms candidate, BillTerms current) {
        if (candidate.effectiveFrom == null) {
            return false;
        }
        return current.effectiveFrom == null
                || candidate.effectiveFrom.isAfter(current.effectiveFrom);
    }

    public UUID id() {
        return id;
    }

    @Override
    public UUID householdId() {
        return householdId;
    }

    public UUID billId() {
        return billId;
    }

    /** The first due date these apply to; empty for the first terms, which have always applied. */
    public Optional<LocalDate> effectiveFrom() {
        return Optional.ofNullable(effectiveFrom);
    }

    /** With no currency attached: the household's base currency denominates every bill. */
    public BigDecimal expectedAmount() {
        return expectedAmount;
    }

    public boolean amountVaries() {
        return amountVaries;
    }

    /** How far from the expected amount is unremarkable. Present only when the amount varies. */
    public Optional<BigDecimal> tolerance() {
        return Optional.ofNullable(tolerance);
    }

    /** Whether these carry the same figures as {@code other}, whatever their dates. */
    public boolean sameFiguresAs(BillTerms other) {
        return expectedAmount.compareTo(other.expectedAmount) == 0
                && amountVaries == other.amountVaries
                && (tolerance == null
                        ? other.tolerance == null
                        : other.tolerance != null && tolerance.compareTo(other.tolerance) == 0);
    }

    /** Amounts are never logged. */
    @Override
    public String toString() {
        return "BillTerms[id=" + id + ", billId=" + billId + "]";
    }
}
