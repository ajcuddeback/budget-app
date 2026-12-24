package com.budgetowl.notify.persistence;

import com.budgetowl.notify.domain.NotificationSettings;
import jakarta.persistence.LockModeType;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

/** One member's settings. Every finder names the household (ADR-0017) and the member. */
public interface NotificationSettingsRepository extends Repository<NotificationSettings, UUID> {

    NotificationSettings saveAndFlush(NotificationSettings settings);

    Optional<NotificationSettings> findByUserIdAndHouseholdId(UUID userId, UUID householdId);

    /** The row lock every change to a member's settings, and every send's record, takes. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query(
            "select s from NotificationSettings s"
                    + " where s.userId = :userId and s.householdId = :householdId")
    Optional<NotificationSettings> findByUserIdAndHouseholdIdForUpdate(
            @Param("userId") UUID userId, @Param("householdId") UUID householdId);
}
