package com.budgetowl.notify.web;

import com.budgetowl.auth.service.TransportAuthentication;
import com.budgetowl.bank.domain.Secret;
import com.budgetowl.notify.domain.DestinationKind;
import com.budgetowl.notify.service.AlertChanges;
import com.budgetowl.notify.service.NewDestination;
import com.budgetowl.notify.service.NotificationSettingsService;
import com.budgetowl.notify.web.NotificationRequests.SetDestinationRequest;
import com.budgetowl.notify.web.NotificationRequests.UpdateNotificationSettingsRequest;
import com.budgetowl.notify.web.NotificationResponses.NotificationSettingsResponse;
import com.budgetowl.notify.web.NotificationResponses.TestResponse;
import jakarta.validation.Valid;
import java.util.Optional;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * The caller's own notification settings (docs/features/notifications.md, ADR-0074). No route
 * carries an id: every one acts on the authenticated member's row and nobody else's.
 */
@RestController
@RequestMapping("/api/notification-settings")
public class NotificationSettingsController {

    private final NotificationSettingsService notifications;

    public NotificationSettingsController(NotificationSettingsService notifications) {
        this.notifications = notifications;
    }

    @GetMapping
    NotificationSettingsResponse get(TransportAuthentication caller) {
        return NotificationSettingsResponse.of(notifications.view(caller.userId()));
    }

    @PatchMapping
    NotificationSettingsResponse update(
            TransportAuthentication caller,
            @Valid @RequestBody UpdateNotificationSettingsRequest body) {
        return NotificationSettingsResponse.of(
                notifications.update(
                        caller.userId(),
                        new AlertChanges(
                                body.billsDue(),
                                body.debtPaymentsDue(),
                                body.bankSync(),
                                body.systemHealth(),
                                body.leadDays(),
                                body.includeDetails(),
                                body.version())));
    }

    @PutMapping("/destination")
    NotificationSettingsResponse setDestination(
            TransportAuthentication caller, @Valid @RequestBody SetDestinationRequest body) {
        return NotificationSettingsResponse.of(
                notifications.setDestination(
                        caller.userId(),
                        new NewDestination(
                                DestinationKind.valueOf(body.kind()),
                                secret(body.serverUrl()),
                                secret(body.topic()),
                                secret(body.token()),
                                Boolean.TRUE.equals(body.keepToken()),
                                secret(body.webhookUrl()))));
    }

    @DeleteMapping("/destination")
    NotificationSettingsResponse removeDestination(TransportAuthentication caller) {
        return NotificationSettingsResponse.of(notifications.removeDestination(caller.userId()));
    }

    @PostMapping("/test")
    TestResponse test(TransportAuthentication caller) {
        return TestResponse.of(notifications.test(caller.userId()));
    }

    /** A blank field is an absent one: a form sends "" for an empty box. */
    private static Optional<Secret> secret(String value) {
        return value == null || value.isBlank() ? Optional.empty() : Optional.of(Secret.of(value));
    }
}
