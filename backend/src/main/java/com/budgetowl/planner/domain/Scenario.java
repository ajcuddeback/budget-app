package com.budgetowl.planner.domain;

import com.budgetowl.common.HouseholdOwned;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

/**
 * A household's named what-if (ADR-0061).
 *
 * <p>It holds no plan data. A scenario follows the real plan and stores only the changes made to
 * it, as {@link ScenarioChange} rows. It is shared with the whole household: a {@code VIEWER} reads
 * it and never writes it.
 */
@Entity
@Table(name = "scenarios")
public class Scenario implements HouseholdOwned {

    public static final int NAME_MAX_LENGTH = 80;

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "household_id", nullable = false, updatable = false)
    private UUID householdId;

    @Column(name = "name", nullable = false)
    private String name;

    @Column(name = "created_by", updatable = false)
    private UUID createdBy;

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
    protected Scenario() {
        // Hibernate, and of().
    }

    public static Scenario of(UUID householdId, String name, UUID createdBy) {
        Scenario scenario = new Scenario();
        scenario.householdId = Objects.requireNonNull(householdId, "householdId");
        scenario.createdBy = createdBy;
        scenario.rename(name);
        return scenario;
    }

    public UUID id() {
        return id;
    }

    @Override
    public UUID householdId() {
        return householdId;
    }

    public String name() {
        return name;
    }

    public UUID createdBy() {
        return createdBy;
    }

    public Instant createdAt() {
        return createdAt;
    }

    public Instant updatedAt() {
        return updatedAt;
    }

    public long version() {
        return version;
    }

    /**
     * @throws IllegalArgumentException if blank or longer than {@link #NAME_MAX_LENGTH} once
     *     trimmed
     */
    public void rename(String newName) {
        String trimmed = Objects.requireNonNull(newName, "name").strip();
        if (trimmed.isEmpty() || trimmed.length() > NAME_MAX_LENGTH) {
            throw new IllegalArgumentException("a scenario name is 1 to 80 characters");
        }
        this.name = trimmed;
    }

    /** Stamps the row as changed when only its changes were. */
    public void touch() {
        this.updatedAt = Instant.now();
    }

    /** Redacted: a scenario's name is the household's own words. */
    @Override
    public String toString() {
        return "Scenario[id=" + id + "]";
    }
}
