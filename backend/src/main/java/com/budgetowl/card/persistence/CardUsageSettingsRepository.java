package com.budgetowl.card.persistence;

import com.budgetowl.card.domain.CardUsageSettings;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

/** A household's card usage thresholds. Every method names the household (ADR-0017). */
public interface CardUsageSettingsRepository extends Repository<CardUsageSettings, UUID> {

    Optional<CardUsageSettings> findByHouseholdId(UUID householdId);

    /**
     * Writes the household's one row, creating it the first time. Native because JPQL has no
     * upsert, and an upsert is what keeps two members saving at once from colliding on the primary
     * key; every value is a bound parameter.
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(
            value =
                    """
                    INSERT INTO card_usage_settings
                        (household_id, warnings_on, note_percent, warning_percent, high_percent)
                    VALUES (:householdId, :warningsOn, :notePercent, :warningPercent, :highPercent)
                    ON CONFLICT (household_id) DO UPDATE SET
                        warnings_on = EXCLUDED.warnings_on,
                        note_percent = EXCLUDED.note_percent,
                        warning_percent = EXCLUDED.warning_percent,
                        high_percent = EXCLUDED.high_percent,
                        updated_at = now()
                    """,
            nativeQuery = true)
    void upsert(
            @Param("householdId") UUID householdId,
            @Param("warningsOn") boolean warningsOn,
            @Param("notePercent") int notePercent,
            @Param("warningPercent") int warningPercent,
            @Param("highPercent") int highPercent);
}
