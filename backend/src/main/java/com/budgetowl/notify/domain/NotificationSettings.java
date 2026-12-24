package com.budgetowl.notify.domain;

import com.budgetowl.bank.domain.SealedSecret;
import com.budgetowl.bank.domain.SecretBinding;
import com.budgetowl.common.HouseholdOwned;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.hibernate.annotations.UpdateTimestamp;

/**
 * One member's notification choices and destination (V79, ADR-0074).
 *
 * <p>The destination's URL and token are held only sealed, and nothing here hands them out but as
 * {@link SealedSecret}s for the sender to open. What any screen may know is {@link #kind()}, {@link
 * #host()} and {@link #hasToken()}.
 */
@Entity
@Table(name = "notification_settings")
public class NotificationSettings implements HouseholdOwned {

    /** What every destination URL and token is sealed for: never reused for another kind. */
    public static final String TARGET_PURPOSE = "budgetowl:notification-target";

    public static final String TOKEN_PURPOSE = "budgetowl:notification-token";

    /** The first wait after a failure, doubled each time up to {@link #LONGEST_BACKOFF}. */
    public static final Duration FIRST_BACKOFF = Duration.ofMinutes(15);

    public static final Duration LONGEST_BACKOFF = Duration.ofHours(12);

    @Id
    @Column(name = "user_id", nullable = false, updatable = false)
    private UUID userId;

    @Column(name = "household_id", nullable = false, updatable = false)
    private UUID householdId;

    @Column(name = "bills_due", nullable = false)
    private boolean billsDue;

    @Column(name = "debt_payments_due", nullable = false)
    private boolean debtPaymentsDue;

    @Column(name = "bank_sync", nullable = false)
    private boolean bankSync;

    @Column(name = "system_health", nullable = false)
    private boolean systemHealth;

    @Column(name = "lead_days", nullable = false)
    private short leadDays;

    @Column(name = "include_details", nullable = false)
    private boolean includeDetails;

    @Enumerated(EnumType.STRING)
    @Column(name = "destination_kind")
    private DestinationKind kind;

    @Column(name = "destination_host")
    private String host;

    @Column(name = "target_secret")
    private byte[] targetSecret;

    @Column(name = "target_nonce")
    private byte[] targetNonce;

    @Column(name = "target_key_id")
    private String targetKeyId;

    @Column(name = "token_secret")
    private byte[] tokenSecret;

    @Column(name = "token_nonce")
    private byte[] tokenNonce;

    @Column(name = "token_key_id")
    private String tokenKeyId;

    @Column(name = "last_success_at")
    private Instant lastSuccessAt;

    @Column(name = "last_failure_at")
    private Instant lastFailureAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "last_failure")
    private DeliveryFailure lastFailure;

    @Column(name = "last_failure_status")
    private Integer lastFailureStatus;

    @Column(name = "consecutive_failures", nullable = false)
    private int consecutiveFailures;

    @Column(name = "retry_after")
    private Instant retryAfter;

    @Column(name = "created_at", nullable = false, updatable = false, insertable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    /** Null until first saved, which is how a new row is told from an existing one. */
    @Version
    @Column(name = "version", nullable = false)
    private Long version;

    protected NotificationSettings() {
        // for JPA
    }

    /** A member's first row: every alert off and no destination, until they choose one. */
    public static NotificationSettings newFor(UUID userId, UUID householdId) {
        NotificationSettings settings = new NotificationSettings();
        settings.userId = Objects.requireNonNull(userId, "userId");
        settings.householdId = Objects.requireNonNull(householdId, "householdId");
        settings.leadDays = 1;
        return settings;
    }

    public UUID userId() {
        return userId;
    }

    @Override
    public UUID householdId() {
        return householdId;
    }

    public boolean billsDue() {
        return billsDue;
    }

    public boolean debtPaymentsDue() {
        return debtPaymentsDue;
    }

    public boolean bankSync() {
        return bankSync;
    }

    public boolean systemHealth() {
        return systemHealth;
    }

    public int leadDays() {
        return leadDays;
    }

    public boolean includeDetails() {
        return includeDetails;
    }

    public void chooseAlerts(
            boolean billsDue, boolean debtPaymentsDue, boolean bankSync, boolean systemHealth) {
        this.billsDue = billsDue;
        this.debtPaymentsDue = debtPaymentsDue;
        this.bankSync = bankSync;
        this.systemHealth = systemHealth;
    }

    /**
     * @throws IllegalArgumentException for anything but 1 or 3, which the request already refused
     */
    public void remindDaysAhead(int days) {
        if (days != 1 && days != 3) {
            throw new IllegalArgumentException("lead days are 1 or 3");
        }
        this.leadDays = (short) days;
    }

    public void includeDetails(boolean include) {
        this.includeDetails = include;
    }

    public Optional<DestinationKind> kind() {
        return Optional.ofNullable(kind);
    }

    public boolean hasDestination() {
        return kind != null;
    }

    /** Where messages go, for a screen: the host, and the port when it is not the scheme's. */
    public Optional<String> host() {
        return Optional.ofNullable(host);
    }

    public boolean hasToken() {
        return tokenSecret != null;
    }

    /** The URL, sealed. Present exactly when there is a destination. */
    public Optional<SealedSecret> sealedTarget() {
        return targetSecret == null
                ? Optional.empty()
                : Optional.of(new SealedSecret(targetSecret, targetNonce, targetKeyId));
    }

    public Optional<SealedSecret> sealedToken() {
        return tokenSecret == null
                ? Optional.empty()
                : Optional.of(new SealedSecret(tokenSecret, tokenNonce, tokenKeyId));
    }

    public SecretBinding targetBinding() {
        return new SecretBinding(TARGET_PURPOSE, userId, householdId);
    }

    public SecretBinding tokenBinding() {
        return new SecretBinding(TOKEN_PURPOSE, userId, householdId);
    }

    /**
     * A new destination, replacing any before it, with its delivery history cleared: the last
     * failure was another server's.
     */
    public void sendTo(
            DestinationKind kind, String host, SealedSecret target, Optional<SealedSecret> token) {
        this.kind = Objects.requireNonNull(kind, "kind");
        this.host = Objects.requireNonNull(host, "host");
        storeTarget(Objects.requireNonNull(target, "target"));
        storeToken(token.orElse(null));
        this.lastSuccessAt = null;
        this.lastFailureAt = null;
        this.lastFailure = null;
        this.lastFailureStatus = null;
        this.consecutiveFailures = 0;
        this.retryAfter = null;
    }

    /** The same credential under a new key (rotation): nothing else changes. */
    public void resealTarget(SealedSecret target) {
        storeTarget(Objects.requireNonNull(target, "target"));
    }

    public void resealToken(SealedSecret token) {
        storeToken(Objects.requireNonNull(token, "token"));
    }

    /** Forgets the destination entirely; the alert choices stay. */
    public void removeDestination() {
        this.kind = null;
        this.host = null;
        storeTarget(null);
        storeToken(null);
        this.lastSuccessAt = null;
        this.lastFailureAt = null;
        this.lastFailure = null;
        this.lastFailureStatus = null;
        this.consecutiveFailures = 0;
        this.retryAfter = null;
    }

    private void storeTarget(SealedSecret sealed) {
        this.targetSecret = sealed == null ? null : sealed.ciphertext();
        this.targetNonce = sealed == null ? null : sealed.nonce();
        this.targetKeyId = sealed == null ? null : sealed.keyId();
    }

    private void storeToken(SealedSecret sealed) {
        this.tokenSecret = sealed == null ? null : sealed.ciphertext();
        this.tokenNonce = sealed == null ? null : sealed.nonce();
        this.tokenKeyId = sealed == null ? null : sealed.keyId();
    }

    public Optional<Instant> lastSuccessAt() {
        return Optional.ofNullable(lastSuccessAt);
    }

    public Optional<Instant> lastFailureAt() {
        return Optional.ofNullable(lastFailureAt);
    }

    public Optional<DeliveryFailure> lastFailure() {
        return Optional.ofNullable(lastFailure);
    }

    public Optional<Integer> lastFailureStatus() {
        return Optional.ofNullable(lastFailureStatus);
    }

    public int consecutiveFailures() {
        return consecutiveFailures;
    }

    public Optional<Instant> retryAfter() {
        return Optional.ofNullable(retryAfter);
    }

    /** Whether the destination is waiting out a failure at {@code now}. */
    public boolean isBackingOff(Instant now) {
        return retryAfter != null && retryAfter.isAfter(now);
    }

    public void recordSuccess(Instant at) {
        this.lastSuccessAt = Objects.requireNonNull(at, "at");
        this.consecutiveFailures = 0;
        this.retryAfter = null;
    }

    /**
     * A failure, and the wait before the next try: 15 minutes, doubling to 12 hours.
     *
     * @param status the HTTP status for {@link DeliveryFailure#REJECTED}, otherwise null
     */
    public void recordFailure(Instant at, DeliveryFailure failure, Integer status) {
        this.lastFailureAt = Objects.requireNonNull(at, "at");
        this.lastFailure = Objects.requireNonNull(failure, "failure");
        this.lastFailureStatus = status;
        this.consecutiveFailures = Math.min(consecutiveFailures + 1, 1_000);
        this.retryAfter = at.plus(backoff(consecutiveFailures));
    }

    /** The wait after {@code failures} failures in a row. */
    public static Duration backoff(int failures) {
        Duration wait = FIRST_BACKOFF;
        for (int i = 1; i < failures && wait.compareTo(LONGEST_BACKOFF) < 0; i++) {
            wait = wait.multipliedBy(2);
        }
        return wait.compareTo(LONGEST_BACKOFF) > 0 ? LONGEST_BACKOFF : wait;
    }

    public long version() {
        return version == null ? 0 : version;
    }

    @Override
    public String toString() {
        return "NotificationSettings[userId=" + userId + ", kind=" + kind + "]";
    }
}
