package com.budgetowl.bank.domain;

import com.budgetowl.common.BankCheck;
import com.budgetowl.common.HouseholdOwned;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.UpdateTimestamp;
import org.hibernate.type.SqlTypes;

/**
 * One owner's bank access for one household. The credential is held only sealed.
 *
 * <p>Every change to a row is made while the service holds it {@code FOR UPDATE} (control C5), so
 * there is no version column.
 */
@Entity
@Table(name = "bank_connections")
public class BankConnection implements HouseholdOwned {

    /** Longer than the provider's total deadline (30 s), so a live sync never loses its lease. */
    public static final Duration LEASE = Duration.ofMinutes(5);

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "household_id", nullable = false, updatable = false)
    private UUID householdId;

    @Enumerated(EnumType.STRING)
    @Column(name = "provider", nullable = false, updatable = false)
    private ProviderId provider;

    @Column(name = "secret", nullable = false)
    private byte[] secret;

    @Column(name = "nonce", nullable = false)
    private byte[] nonce;

    @Column(name = "key_id", nullable = false)
    private String keyId;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false)
    private ConnectionStatus status;

    @Enumerated(EnumType.STRING)
    @Column(name = "suspend_reason")
    private SuspendReason suspendReason;

    @Column(name = "confirmed_marker", nullable = false)
    private UUID confirmedMarker;

    @Column(name = "lease_token")
    private UUID leaseToken;

    @Column(name = "lease_expires_at")
    private Instant leaseExpiresAt;

    @Column(name = "last_sync_at")
    private Instant lastSyncAt;

    @Column(name = "last_success_at")
    private Instant lastSuccessAt;

    @Column(name = "rate_limited_until")
    private Instant rateLimitedUntil;

    @Column(name = "last_error")
    private String lastError;

    @JdbcTypeCode(SqlTypes.ARRAY)
    @Column(name = "provider_messages", nullable = false)
    private String[] providerMessages = new String[0];

    @Column(name = "accounts_listed_at")
    private Instant accountsListedAt;

    @Column(name = "created_by", nullable = false)
    private UUID createdBy;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected BankConnection() {
        // Hibernate.
    }

    /**
     * A connection made with a freshly claimed credential. The id is what the secret is bound to.
     */
    public static BankConnection open(
            UUID id,
            UUID householdId,
            ProviderId provider,
            SealedSecret sealed,
            UUID ownerUserId,
            UUID restoreMarker) {
        BankConnection connection = new BankConnection();
        connection.id = Objects.requireNonNull(id, "id");
        connection.householdId = Objects.requireNonNull(householdId, "householdId");
        connection.provider = Objects.requireNonNull(provider, "provider");
        connection.reconnect(sealed, ownerUserId, restoreMarker);
        return connection;
    }

    /** A new credential: the connection becomes this owner's, and starts clean (rule 10). */
    public void reconnect(SealedSecret sealed, UUID ownerUserId, UUID restoreMarker) {
        store(sealed);
        this.createdBy = Objects.requireNonNull(ownerUserId, "ownerUserId");
        this.confirmedMarker = Objects.requireNonNull(restoreMarker, "restoreMarker");
        this.status = ConnectionStatus.OK;
        this.suspendReason = null;
        this.lastError = null;
        this.rateLimitedUntil = null;
        this.providerMessages = new String[0];
        this.accountsListedAt = null;
        release();
    }

    private void store(SealedSecret sealed) {
        this.secret = sealed.ciphertext();
        this.nonce = sealed.nonce();
        this.keyId = sealed.keyId();
    }

    public SealedSecret sealed() {
        return new SealedSecret(secret, nonce, keyId);
    }

    public SecretContext secretContext() {
        return new SecretContext(provider, id, householdId);
    }

    public void suspend(SuspendReason reason) {
        this.status = ConnectionStatus.SUSPENDED;
        this.suspendReason = Objects.requireNonNull(reason, "reason");
        release();
    }

    /** An owner confirms a restored connection (rule 4b). */
    public void resume(UUID restoreMarker) {
        this.confirmedMarker = Objects.requireNonNull(restoreMarker, "restoreMarker");
        this.status = ConnectionStatus.OK;
        this.suspendReason = null;
    }

    public boolean isSuspended() {
        return status == ConnectionStatus.SUSPENDED;
    }

    public boolean leaseHeld(Instant now) {
        return leaseToken != null && leaseExpiresAt.isAfter(now);
    }

    public UUID claimLease(Instant now) {
        this.leaseToken = UUID.randomUUID();
        this.leaseExpiresAt = now.plus(LEASE);
        return leaseToken;
    }

    public boolean holdsLease(UUID token) {
        return token != null && token.equals(leaseToken);
    }

    public void release() {
        this.leaseToken = null;
        this.leaseExpiresAt = null;
    }

    /** A sync that reached the provider and was written. */
    public void succeeded(Instant now, boolean partial, List<String> messages) {
        this.status = partial ? ConnectionStatus.PARTIAL : ConnectionStatus.OK;
        this.lastSyncAt = now;
        this.lastSuccessAt = now;
        this.lastError = null;
        this.rateLimitedUntil = null;
        this.providerMessages = messages.toArray(String[]::new);
    }

    /**
     * @param failure a class and status, never a message from anywhere (control C10)
     */
    public void failed(Instant now, ConnectionStatus failedAs, String failure) {
        this.status = Objects.requireNonNull(failedAs, "status");
        this.lastSyncAt = now;
        this.lastError = failure;
        this.rateLimitedUntil =
                failedAs == ConnectionStatus.RATE_LIMITED ? now.plus(Duration.ofHours(24)) : null;
    }

    /**
     * A call that failed without changing the state (an account list that found the bank
     * unreachable): only the reason is kept, for the Banks page (rule 33a).
     *
     * @param failure a class and status, never a message from anywhere (control C10)
     */
    public void attemptFailed(String failure) {
        this.lastError = failure;
    }

    /** Why the last call failed, as a kind, a fixed word and a status; null after a success. */
    public String lastError() {
        return lastError;
    }

    /** A sync that failed for a reason of ours: the state stays, and the schedule waits. */
    public void attempted(Instant now) {
        this.lastSyncAt = now;
    }

    /** The key is missing or the secret will not open: nothing was called (rule 3b). */
    public void unreadable(ConnectionStatus as) {
        this.status = as;
    }

    /** The key is back (rule 3b): no reconnect is needed. */
    public void keyReturned() {
        if (status == ConnectionStatus.KEY_UNAVAILABLE) {
            this.status = ConnectionStatus.OK;
        }
    }

    /**
     * The bank answered the account list. A reason kept by an earlier failure that left the state
     * alone is now out of date; one that set a state stays with it until a sync or a reconnect.
     */
    /**
     * The bank answered the account list, with these words of its own: shown on the Banks page and
     * with a list shown again (rule 15c).
     */
    public void accountsListed(Instant at, List<String> messages) {
        accountsListed(at);
        this.providerMessages = messages.toArray(String[]::new);
    }

    public void accountsListed(Instant at) {
        this.accountsListedAt = at;
        if (status != ConnectionStatus.NEEDS_RECONNECT
                && status != ConnectionStatus.RATE_LIMITED
                && status != ConnectionStatus.PROVIDER_DOWN) {
            this.lastError = null;
        }
    }

    /** Links changed, so the schedule takes it up at its next pass (rule 13). */
    public void due() {
        this.lastSyncAt = null;
    }

    public UUID id() {
        return id;
    }

    @Override
    public UUID householdId() {
        return householdId;
    }

    public ProviderId provider() {
        return provider;
    }

    public ConnectionStatus status() {
        return status;
    }

    public Optional<SuspendReason> suspendReason() {
        return Optional.ofNullable(suspendReason);
    }

    public UUID confirmedMarker() {
        return confirmedMarker;
    }

    public UUID createdBy() {
        return createdBy;
    }

    public Instant lastSyncAt() {
        return lastSyncAt;
    }

    public Instant lastSuccessAt() {
        return lastSuccessAt;
    }

    /** When it last reached the bank, and whether it is failing to now (#174). */
    public BankCheck check(Instant now) {
        return BankCheck.of(status.name(), lastSyncAt, lastSuccessAt, now);
    }

    public Instant rateLimitedUntil() {
        return rateLimitedUntil;
    }

    public Instant accountsListedAt() {
        return accountsListedAt;
    }

    public List<String> providerMessages() {
        return List.of(providerMessages);
    }

    public Instant createdAt() {
        return createdAt;
    }

    @Override
    public String toString() {
        return "BankConnection[id=" + id + ", status=" + status + "]";
    }
}
