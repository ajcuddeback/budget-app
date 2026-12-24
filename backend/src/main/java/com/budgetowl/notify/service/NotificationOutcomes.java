package com.budgetowl.notify.service;

import com.budgetowl.notify.domain.NotificationSettings;
import com.budgetowl.notify.persistence.NotificationSettingsRepository;
import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Writes how a send went onto the member's row, which is what the settings screen shows (rule 16).
 * Its own bean so the send itself is never inside the transaction.
 */
@Service
public class NotificationOutcomes {

    private final NotificationSettingsRepository settings;
    private final Clock clock;

    public NotificationOutcomes(NotificationSettingsRepository settings, Clock clock) {
        this.settings = settings;
        this.clock = clock;
    }

    /**
     * @return when the destination may next be tried, after a failure; empty after a success, or
     *     when the member removed their destination meanwhile
     */
    @Transactional
    public Optional<Instant> record(
            UUID userId, UUID householdId, NotificationHttpClient.Outcome outcome) {
        Optional<NotificationSettings> found =
                settings.findByUserIdAndHouseholdIdForUpdate(userId, householdId)
                        .filter(NotificationSettings::hasDestination);
        if (found.isEmpty()) {
            return Optional.empty();
        }
        NotificationSettings row = found.get();
        Instant now = clock.instant();
        if (outcome.delivered()) {
            row.recordSuccess(now);
            settings.saveAndFlush(row);
            return Optional.empty();
        }
        row.recordFailure(now, outcome.failure(), outcome.status());
        settings.saveAndFlush(row);
        return row.retryAfter();
    }
}
