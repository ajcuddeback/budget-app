package com.budgetowl.advice.domain;

import com.budgetowl.common.HouseholdOwned;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

/**
 * A tip somebody in the household dismissed (V73, docs/features/money-flow.md, "Tips"). Tips are
 * worked out on every read and never stored; this row only says that one of them, for one occasion,
 * stays hidden for the whole household.
 *
 * <p>Written once and never changed. {@code tip_key} is one the server had just offered the
 * household; it is never taken from a client as given.
 */
@Entity
@Table(name = "dismissed_tips")
public class DismissedTip implements HouseholdOwned {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "household_id", nullable = false, updatable = false)
    private UUID householdId;

    @Column(name = "tip_key", nullable = false, updatable = false)
    private String tipKey;

    @Column(name = "dismissed_by", updatable = false)
    private UUID dismissedBy;

    @Column(name = "dismissed_at", nullable = false, updatable = false)
    private Instant dismissedAt;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    /** For Hibernate and the factory. Does nothing and cannot throw. */
    protected DismissedTip() {
        // Hibernate.
    }

    /** The key is one the service has just offered this household. */
    public static DismissedTip of(UUID householdId, String tipKey, UUID dismissedBy, Instant at) {
        DismissedTip tip = new DismissedTip();
        tip.householdId = Objects.requireNonNull(householdId, "householdId");
        tip.tipKey = Objects.requireNonNull(tipKey, "tipKey");
        tip.dismissedBy = dismissedBy;
        tip.dismissedAt = Objects.requireNonNull(at, "at");
        return tip;
    }

    public UUID id() {
        return id;
    }

    @Override
    public UUID householdId() {
        return householdId;
    }

    public String tipKey() {
        return tipKey;
    }

    public UUID dismissedBy() {
        return dismissedBy;
    }

    public Instant dismissedAt() {
        return dismissedAt;
    }

    /** The key names a card and a date: ids only. */
    @Override
    public String toString() {
        return "DismissedTip[id=" + id + "]";
    }
}
