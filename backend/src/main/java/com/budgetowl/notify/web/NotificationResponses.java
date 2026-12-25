package com.budgetowl.notify.web;

import com.budgetowl.notify.domain.DeliveryFailure;
import com.budgetowl.notify.domain.DestinationKind;
import com.budgetowl.notify.service.NotificationHttpClient;
import com.budgetowl.notify.service.NotificationSettingsView;
import java.time.Instant;
import java.util.List;

/** Response bodies. <b>No URL, topic or token, ever</b>: the host and "token saved" only. */
public final class NotificationResponses {

    private NotificationResponses() {}

    /**
     * @param available the administrator has switched notifications on and the key is set
     * @param lanHosts the home-network hosts a destination may name, as the administrator lists
     *     them
     * @param destination null with none saved
     * @param systemHealthOffered the caller is the instance administrator
     * @param lastFailure why the last send failed, when the last send failed
     * @param retryAfter when the scheduled sender tries this destination again after a failure
     */
    public record NotificationSettingsResponse(
            boolean available,
            boolean instanceEnabled,
            boolean keyConfigured,
            List<String> lanHosts,
            Destination destination,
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
            long version) {

        static NotificationSettingsResponse of(NotificationSettingsView view) {
            return new NotificationSettingsResponse(
                    view.available(),
                    view.instanceEnabled(),
                    view.keyConfigured(),
                    view.lanHosts(),
                    view.kind() == null
                            ? null
                            : new Destination(view.kind(), view.host(), view.tokenSaved()),
                    view.billsDue(),
                    view.debtPaymentsDue(),
                    view.bankSync(),
                    view.systemHealth(),
                    view.systemHealthOffered(),
                    view.leadDays(),
                    view.includeDetails(),
                    view.lastSuccessAt(),
                    view.lastFailureAt(),
                    view.lastFailure(),
                    view.lastFailureStatus(),
                    view.retryAfter(),
                    view.version());
        }
    }

    /**
     * @param host the host, and the port when it is not the scheme's
     * @param tokenSaved an ntfy token is saved (never the token)
     */
    public record Destination(DestinationKind kind, String host, boolean tokenSaved) {}

    /**
     * @param status the HTTP status the server answered with, for {@code REJECTED}
     */
    public record TestResponse(boolean delivered, DeliveryFailure failure, Integer status) {

        static TestResponse of(NotificationHttpClient.Outcome outcome) {
            return new TestResponse(outcome.delivered(), outcome.failure(), outcome.status());
        }
    }
}
