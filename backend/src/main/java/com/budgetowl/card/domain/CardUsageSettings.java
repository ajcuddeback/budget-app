package com.budgetowl.card.domain;

import com.budgetowl.common.HouseholdOwned;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/**
 * A household's card usage thresholds ({@code card_usage_settings}, V72). Read-only here: the row
 * is written by one upsert ({@code CardUsageSettingsRepository#upsert}), so two members saving at
 * once never collide on a first insert. No row means {@link UsageThresholds#DEFAULTS}.
 */
@Entity
@Table(name = "card_usage_settings")
public class CardUsageSettings implements HouseholdOwned {

    @Id
    @Column(name = "household_id", nullable = false, updatable = false)
    private UUID householdId;

    @Column(name = "warnings_on", nullable = false)
    private boolean warningsOn;

    @Column(name = "note_percent", nullable = false)
    private short notePercent;

    @Column(name = "warning_percent", nullable = false)
    private short warningPercent;

    @Column(name = "high_percent", nullable = false)
    private short highPercent;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected CardUsageSettings() {
        // Hibernate.
    }

    @Override
    public UUID householdId() {
        return householdId;
    }

    public UsageThresholds thresholds() {
        return new UsageThresholds(warningsOn, notePercent, warningPercent, highPercent);
    }

    public Instant updatedAt() {
        return updatedAt;
    }

    @Override
    public String toString() {
        return "CardUsageSettings[householdId=" + householdId + "]";
    }
}
