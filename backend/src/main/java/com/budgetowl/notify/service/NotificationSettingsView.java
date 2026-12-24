package com.budgetowl.notify.service;

import com.budgetowl.notify.domain.DeliveryFailure;
import com.budgetowl.notify.domain.DestinationKind;
import java.time.Instant;
import java.util.List;

/**
 * A member's notification settings as any screen may see them. <b>No URL, topic or token</b>: the
 * destination is its kind, its host and whether a token is saved (rule 7).
 *
 * @param available the instance switch is on and the key is set, so a destination can be saved
 * @param kind null with no destination
 * @param host null with no destination
 * @param lanHosts the home-network hosts the administrator lists, which a destination may name
 * @param systemHealthOffered the caller is the instance administrator
 */
public record NotificationSettingsView(
        boolean available,
        boolean instanceEnabled,
        boolean keyConfigured,
        List<String> lanHosts,
        DestinationKind kind,
        String host,
        boolean tokenSaved,
        boolean billsDue,
        boolean debtPaymentsDue,
        boolean bankSync,
        boolean systemHealth,
        boolean systemHealthOffered,
        int leadDays,
        boolean includeDetails,
        Instant lastSuccessAt,
        Instant lastFailureAt,
        DeliveryFailure lastFailure,
        Integer lastFailureStatus,
        Instant retryAfter,
        long version) {}
