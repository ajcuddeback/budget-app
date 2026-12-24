package com.budgetowl.notify.service;

import com.budgetowl.auth.domain.UserAccount;
import com.budgetowl.auth.persistence.UserAccountRepository;
import com.budgetowl.bank.domain.SealedSecret;
import com.budgetowl.bank.domain.Secret;
import com.budgetowl.bank.service.SecretSealer;
import com.budgetowl.bank.service.UnsealException;
import com.budgetowl.common.ConflictException;
import com.budgetowl.common.ErrorCode;
import com.budgetowl.common.ForbiddenException;
import com.budgetowl.common.InvalidRequestException;
import com.budgetowl.config.NotificationProperties;
import com.budgetowl.household.domain.HouseholdMember;
import com.budgetowl.household.service.MembershipService;
import com.budgetowl.instance.domain.InstanceSettings;
import com.budgetowl.instance.persistence.InstanceSettingsRepository;
import com.budgetowl.notify.domain.DeliveryFailure;
import com.budgetowl.notify.domain.DestinationKind;
import com.budgetowl.notify.domain.NotificationSettings;
import com.budgetowl.notify.persistence.NotificationSettingsRepository;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * A member's own notification settings (docs/features/notifications.md rules 5 to 11, ADR-0074).
 *
 * <p><b>Own row only.</b> Every method takes the member from the security context and nothing else:
 * no route carries an id, so there is no other member's row to name. Every role may use it, a
 * {@code VIEWER} included (rule 10): it writes no household data.
 *
 * <p><b>The destination is write-only.</b> It is sealed on the way in and leaves this class only as
 * its kind, its host and whether a token is saved.
 */
@Service
public class NotificationSettingsService {

    private final NotificationSettingsRepository settings;
    private final MembershipService memberships;
    private final InstanceSettingsRepository instance;
    private final UserAccountRepository users;
    private final SecretSealer sealer;
    private final NotificationSender sender;
    private final NotificationOutcomes outcomes;
    private final NotificationTestRateLimiter tests;
    private final TransactionTemplate transaction;
    private final Duration testFloor;

    public NotificationSettingsService(
            NotificationSettingsRepository settings,
            MembershipService memberships,
            InstanceSettingsRepository instance,
            UserAccountRepository users,
            SecretSealer sealer,
            NotificationSender sender,
            NotificationOutcomes outcomes,
            NotificationTestRateLimiter tests,
            PlatformTransactionManager transactions,
            NotificationProperties properties) {
        this.settings = settings;
        this.memberships = memberships;
        this.instance = instance;
        this.users = users;
        this.sealer = sealer;
        this.sender = sender;
        this.outcomes = outcomes;
        this.tests = tests;
        this.transaction = new TransactionTemplate(transactions);
        this.testFloor = properties.deadline();
    }

    @Transactional(readOnly = true)
    public NotificationSettingsView view(UUID actorId) {
        HouseholdMember membership = memberships.requireMembership(actorId);
        UUID householdId = membership.household().id();
        NotificationSettings row =
                settings.findByUserIdAndHouseholdId(actorId, householdId)
                        .orElseGet(() -> NotificationSettings.newFor(actorId, householdId));
        return view(row, currentInstance(), isAdministrator(actorId));
    }

    /**
     * @throws InvalidRequestException {@code notifications-off} or {@code notifications-no-key}
     * @throws ForbiddenException {@code not-instance-admin} for System health by anybody else
     * @throws ConflictException {@code stale-version}
     */
    @Transactional
    public NotificationSettingsView update(UUID actorId, AlertChanges changes) {
        InstanceSettings current = requireAvailable();
        UUID householdId = memberships.requireMembership(actorId).household().id();
        boolean administrator = isAdministrator(actorId);
        NotificationSettings row = lockOrNew(actorId, householdId);
        if (row.version() != changes.version()) {
            throw new ConflictException(
                    ErrorCode.STALE_VERSION, "the notification settings changed since read");
        }
        if (Boolean.TRUE.equals(changes.systemHealth()) && !administrator) {
            throw new ForbiddenException(
                    ErrorCode.NOT_INSTANCE_ADMIN, "System health alerts are the administrator's");
        }
        row.chooseAlerts(
                or(changes.billsDue(), row.billsDue()),
                or(changes.debtPaymentsDue(), row.debtPaymentsDue()),
                or(changes.bankSync(), row.bankSync()),
                or(changes.systemHealth(), row.systemHealth()) && administrator);
        if (changes.leadDays() != null) {
            if (changes.leadDays() != 1 && changes.leadDays() != 3) {
                throw new InvalidRequestException(
                        ErrorCode.VALIDATION_FAILED,
                        "lead days are 1 or 3",
                        Map.of("field", "leadDays"));
            }
            row.remindDaysAhead(changes.leadDays());
        }
        if (changes.includeDetails() != null) {
            row.includeDetails(changes.includeDetails());
        }
        return view(settings.saveAndFlush(row), current, administrator);
    }

    /**
     * Saves a destination, replacing any before it, sealed (rules 5 to 8).
     *
     * @throws InvalidRequestException {@code notification-destination-invalid} naming the field,
     *     {@code notification-token-host-changed}, or the instance is not available
     */
    @Transactional
    public NotificationSettingsView setDestination(UUID actorId, NewDestination destination) {
        Objects.requireNonNull(destination, "destination");
        InstanceSettings current = requireAvailable();
        UUID householdId = memberships.requireMembership(actorId).household().id();
        boolean administrator = isAdministrator(actorId);
        LanHosts lan = LanHosts.of(current.notificationsLanHosts());
        NotificationTarget target = target(destination, lan);

        Optional<NotificationSettings> existing =
                settings.findByUserIdAndHouseholdIdForUpdate(actorId, householdId);
        NotificationSettings row =
                existing.orElseGet(() -> NotificationSettings.newFor(actorId, householdId));
        if (existing.isEmpty()) {
            // A first destination starts with the alerts a member most likely wants (rule 11).
            row.chooseAlerts(true, true, true, administrator);
        }

        Optional<SealedSecret> token = Optional.empty();
        if (destination.kind() == DestinationKind.NTFY) {
            if (destination.token().isPresent()) {
                token = Optional.of(sealer.seal(destination.token().get(), row.tokenBinding()));
            } else if (destination.keepToken() && row.hasToken()) {
                boolean sameServer =
                        row.kind().orElse(null) == DestinationKind.NTFY
                                && savedTarget(row, lan).map(target::sameServer).orElse(false);
                if (!sameServer) {
                    throw new InvalidRequestException(
                            ErrorCode.NOTIFICATION_TOKEN_HOST_CHANGED,
                            "a saved token is kept only for the same server",
                            Map.of("field", "keepToken"));
                }
                token = row.sealedToken();
            }
        }
        SealedSecret sealedTarget = sealer.seal(Secret.of(target.url()), row.targetBinding());
        row.sendTo(destination.kind(), target.displayHost(), sealedTarget, token);
        return view(settings.saveAndFlush(row), current, administrator);
    }

    /**
     * Forgets the destination; always allowed, so a member can withdraw it whatever is switched.
     */
    @Transactional
    public NotificationSettingsView removeDestination(UUID actorId) {
        UUID householdId = memberships.requireMembership(actorId).household().id();
        NotificationSettings row = lockOrNew(actorId, householdId);
        if (row.hasDestination()) {
            row.removeDestination();
            row = settings.saveAndFlush(row);
        }
        return view(row, currentInstance(), isAdministrator(actorId));
    }

    /**
     * Sends one test message now (rule 20). Not transactional: the claim on the rate limit and the
     * read happen first, the request goes out with no transaction open, and the outcome is recorded
     * after.
     *
     * @throws ConflictException {@code notification-destination-missing}
     */
    public NotificationHttpClient.Outcome test(UUID actorId) {
        NotificationSettings row =
                Objects.requireNonNull(
                        transaction.execute(
                                status -> {
                                    requireAvailable();
                                    UUID householdId =
                                            memberships.requireMembership(actorId).household().id();
                                    return settings.findByUserIdAndHouseholdId(actorId, householdId)
                                            .filter(NotificationSettings::hasDestination)
                                            .orElseThrow(
                                                    () ->
                                                            new ConflictException(
                                                                    ErrorCode
                                                                            .NOTIFICATION_DESTINATION_MISSING,
                                                                    "no destination saved"));
                                }));
        tests.requireAllowed(actorId);
        LanHosts lan = LanHosts.of(currentInstance().notificationsLanHosts());
        long started = System.nanoTime();
        NotificationHttpClient.Outcome outcome = sender.send(row, NotificationContent.test(), lan);
        outcomes.record(row.userId(), row.householdId(), outcome);
        padToFloor(outcome, started);
        return outcome;
    }

    /**
     * An unreachable or refused test always takes the full deadline, so how long the answer took
     * says nothing about what is at the address (threat A12).
     */
    private void padToFloor(NotificationHttpClient.Outcome outcome, long startedNanos) {
        if (outcome.failure() != DeliveryFailure.UNREACHABLE
                && outcome.failure() != DeliveryFailure.REJECTED) {
            return;
        }
        long left = testFloor.toNanos() - (System.nanoTime() - startedNanos);
        if (left <= 0) {
            return;
        }
        try {
            Thread.sleep(Duration.ofNanos(left));
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    /** The URL saved now, read back to compare a new one with; empty if it cannot be opened. */
    private Optional<NotificationTarget> savedTarget(NotificationSettings row, LanHosts lan) {
        Optional<SealedSecret> sealed = row.sealedTarget();
        if (sealed.isEmpty()) {
            return Optional.empty();
        }
        try {
            return NotificationUrlPolicy.stored(
                    sealer.unseal(sealed.get(), row.targetBinding()).reveal(), lan);
        } catch (UnsealException unreadable) {
            return Optional.empty();
        }
    }

    // ----------------------------------------------------------------------------- helpers

    private static NotificationTarget target(NewDestination destination, LanHosts lan) {
        try {
            return switch (destination.kind()) {
                case NTFY -> {
                    if (destination.webhookUrl().isPresent()) {
                        throw new NotificationUrlPolicy.Refused("webhookUrl");
                    }
                    if (destination.token().isPresent()) {
                        NotificationUrlPolicy.requireToken(destination.token().get().reveal());
                    }
                    yield NotificationUrlPolicy.ntfy(
                            destination.serverUrl().map(Secret::reveal).orElse(null),
                            destination.topic().map(Secret::reveal).orElse(null),
                            lan);
                }
                case WEBHOOK -> {
                    if (destination.serverUrl().isPresent()) {
                        throw new NotificationUrlPolicy.Refused("serverUrl");
                    }
                    if (destination.topic().isPresent()) {
                        throw new NotificationUrlPolicy.Refused("topic");
                    }
                    if (destination.token().isPresent() || destination.keepToken()) {
                        throw new NotificationUrlPolicy.Refused("token");
                    }
                    yield NotificationUrlPolicy.webhook(
                            destination.webhookUrl().map(Secret::reveal).orElse(null), lan);
                }
            };
        } catch (NotificationUrlPolicy.Refused refused) {
            throw new InvalidRequestException(
                    ErrorCode.NOTIFICATION_DESTINATION_INVALID,
                    "destination refused",
                    Map.of("field", refused.field()));
        }
    }

    private NotificationSettings lockOrNew(UUID actorId, UUID householdId) {
        return settings.findByUserIdAndHouseholdIdForUpdate(actorId, householdId)
                .orElseGet(() -> NotificationSettings.newFor(actorId, householdId));
    }

    private InstanceSettings requireAvailable() {
        InstanceSettings current = currentInstance();
        if (!sealer.isConfigured()) {
            throw new InvalidRequestException(
                    ErrorCode.NOTIFICATIONS_NO_KEY, "no instance key", Map.of());
        }
        if (!current.isNotificationsEnabled()) {
            throw new InvalidRequestException(
                    ErrorCode.NOTIFICATIONS_OFF, "notifications are off", Map.of());
        }
        return current;
    }

    private InstanceSettings currentInstance() {
        return instance.findCurrent()
                .orElseThrow(() -> new IllegalStateException("instance_settings has no row"));
    }

    private boolean isAdministrator(UUID actorId) {
        return users.findById(actorId).map(UserAccount::isInstanceAdministrator).orElse(false);
    }

    private static boolean or(Boolean change, boolean current) {
        return change == null ? current : change;
    }

    private NotificationSettingsView view(
            NotificationSettings row, InstanceSettings current, boolean administrator) {
        boolean keyConfigured = sealer.isConfigured();
        return new NotificationSettingsView(
                keyConfigured && current.isNotificationsEnabled(),
                current.isNotificationsEnabled(),
                keyConfigured,
                // The list is the administrator's: members are not shown it.
                administrator ? LanHosts.of(current.notificationsLanHosts()).entries() : List.of(),
                row.kind().orElse(null),
                row.host().orElse(null),
                row.hasToken(),
                row.billsDue(),
                row.debtPaymentsDue(),
                row.bankSync(),
                row.systemHealth() && administrator,
                administrator,
                row.leadDays(),
                row.includeDetails(),
                row.lastSuccessAt().orElse(null),
                row.lastFailureAt().orElse(null),
                row.lastFailure().orElse(null),
                row.lastFailureStatus().orElse(null),
                row.retryAfter().orElse(null),
                row.version());
    }
}
