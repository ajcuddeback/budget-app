package com.budgetowl.notify.web;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * Request bodies for a member's notification settings. The destination's URLs, topic and token are
 * secrets (ADR-0074): every record here that can carry one prints none of it, because MVC logs
 * request bodies at {@code DEBUG}.
 */
public final class NotificationRequests {

    private NotificationRequests() {}

    /**
     * A partial change to the alert choices. Absent fields are left as they are.
     *
     * @param version the version the caller read
     */
    public record UpdateNotificationSettingsRequest(
            Boolean billsDue,
            Boolean debtPaymentsDue,
            Boolean bankSync,
            Boolean systemHealth,
            @Min(1) @Max(3) Integer leadDays,
            Boolean includeDetails,
            @NotNull Long version) {}

    /**
     * A destination, replacing any saved one (rules 5 to 8).
     *
     * @param kind {@code NTFY} with {@code serverUrl} and {@code topic}, and optionally {@code
     *     token}; or {@code WEBHOOK} with {@code webhookUrl}
     * @param keepToken keep the saved ntfy token when {@code token} is absent; the same host only
     */
    public record SetDestinationRequest(
            @NotNull @Pattern(regexp = "^(NTFY|WEBHOOK)$") String kind,
            @Size(max = 2048) String serverUrl,
            @Size(max = 64) String topic,
            @Size(max = 256) String token,
            Boolean keepToken,
            @Size(max = 2048) String webhookUrl) {

        @Override
        public String toString() {
            return "SetDestinationRequest[redacted]";
        }
    }
}
