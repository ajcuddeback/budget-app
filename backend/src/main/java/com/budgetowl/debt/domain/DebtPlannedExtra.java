package com.budgetowl.debt.domain;

import com.budgetowl.common.HouseholdOwned;
import com.budgetowl.common.Money;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

/**
 * An extra payment planned for one month, on top of the minimums and the plan's regular extra
 * (ADR-0057, docs/features/debt-plan.md, "Planned extra payments and Pay extra").
 *
 * <p>For one debt, or for <b>Let the plan decide</b> when {@link #debtId()} is empty: that target
 * is derived on every read from the strategy and is never stored, so a change of strategy retargets
 * it. A debt's row is in that debt's currency; a Let-the-plan-decide row is in the base currency.
 *
 * <p>Deleting the debt deletes its rows (the foreign key cascades); archiving it keeps them, and
 * they stop counting. A payment fulfils a row through {@code DebtPayment.plannedExtraId}, which is
 * the only thing that stops the row and the payment both counting.
 */
@Entity
@Table(name = "debt_planned_extras")
public class DebtPlannedExtra implements HouseholdOwned {

    public static final int NOTE_MAX_LENGTH = 500;

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "household_id", nullable = false, updatable = false)
    private UUID householdId;

    @Column(name = "debt_id")
    private UUID debtId;

    @Column(name = "month", nullable = false)
    private LocalDate month;

    @Column(name = "amount", nullable = false)
    private BigDecimal amount;

    @Column(name = "note")
    private String note;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Version
    @Column(name = "version", nullable = false)
    private long version;

    /** For Hibernate and the factory. Does nothing and cannot throw. */
    protected DebtPlannedExtra() {
        // Hibernate, and of().
    }

    /**
     * @param debtId the debt it is for, or null for Let the plan decide. Already resolved through
     *     the household by the caller
     */
    public static DebtPlannedExtra of(
            UUID householdId, UUID debtId, YearMonth month, Money amount, String note) {
        DebtPlannedExtra row = new DebtPlannedExtra();
        row.householdId = Objects.requireNonNull(householdId, "householdId");
        row.debtId = debtId;
        row.reschedule(month);
        row.changeAmount(amount);
        row.annotate(note);
        return row;
    }

    public UUID id() {
        return id;
    }

    @Override
    public UUID householdId() {
        return householdId;
    }

    /** Empty for Let the plan decide. */
    public Optional<UUID> debtId() {
        return Optional.ofNullable(debtId);
    }

    public YearMonth month() {
        return YearMonth.from(month);
    }

    public BigDecimal amount() {
        return amount;
    }

    public Optional<String> note() {
        return Optional.ofNullable(note);
    }

    public Instant createdAt() {
        return createdAt;
    }

    public long version() {
        return version;
    }

    /** Points the row at another debt, or at Let the plan decide with null. */
    public void retarget(UUID newDebtId) {
        this.debtId = newDebtId;
    }

    public void reschedule(YearMonth newMonth) {
        this.month = Objects.requireNonNull(newMonth, "month").atDay(1);
    }

    public void changeAmount(Money newAmount) {
        Objects.requireNonNull(newAmount, "amount");
        if (!newAmount.isPositive()) {
            throw new IllegalArgumentException("a planned extra is a positive amount");
        }
        this.amount = newAmount.amount();
    }

    /** A blank note is cleared rather than stored: {@code ck_debt_planned_extras_note}. */
    public void annotate(String newNote) {
        if (newNote == null || newNote.isBlank()) {
            this.note = null;
            return;
        }
        String trimmed = newNote.strip();
        if (trimmed.length() > NOTE_MAX_LENGTH) {
            throw new IllegalArgumentException(
                    "a note is at most " + NOTE_MAX_LENGTH + " characters");
        }
        this.note = trimmed;
    }

    /** Ids and a month. Never an amount or a note: a planned extra is a statement of income. */
    @Override
    public String toString() {
        return "DebtPlannedExtra[id=" + id + ", debtId=" + debtId + ", month=" + month + "]";
    }
}
