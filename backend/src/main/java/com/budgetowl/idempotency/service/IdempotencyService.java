package com.budgetowl.idempotency.service;

import com.budgetowl.common.ErrorCode;
import com.budgetowl.common.InvalidRequestException;
import com.budgetowl.household.domain.HouseholdMember;
import com.budgetowl.household.service.MembershipService;
import com.budgetowl.idempotency.persistence.IdempotencyKeyRepository;
import com.budgetowl.idempotency.persistence.IdempotencyKeyRepository.StoredKey;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.DefaultTransactionDefinition;

/**
 * Retry-safe money writes (ADR-0063): the key row and the write it protects live and die in one
 * database transaction.
 *
 * <p>{@link #begin} opens that transaction, checks the caller may write, and claims the key with an
 * {@code INSERT ... ON CONFLICT DO NOTHING}. The handler then runs <em>inside</em> it — every
 * service's {@code @Transactional} joins rather than starts one — and {@link #complete} stores the
 * response and commits, so the write, the key and the stored response become visible together or
 * not at all. {@link #abort} rolls the whole thing back, key included, so a retry after a failure
 * runs fresh.
 *
 * <p><b>Concurrent duplicates.</b> Two requests with one key reach the unique index together; the
 * second blocks there until the first commits (then it replays the stored response) or rolls back
 * (then it runs). Nothing here takes an application lock. A lock the database refuses surfaces as
 * the same {@code 409 record-busy} every other write maps it to.
 *
 * <p><b>Scope.</b> A key matches only within the caller's household — read from their verified
 * membership, never from the request — and the caller's own user id. {@code VIEWER} is refused here
 * before any row is written.
 *
 * <p>It owns a transaction programmatically because the boundary has to wrap a controller call, and
 * {@code @Transactional} is allowed on services alone (the architecture test).
 */
@Service
public class IdempotencyService {

    /** How long a stored response is replayed. A key older than this behaves as new. */
    public static final Duration RETENTION = Duration.ofHours(24);

    private static final int CLAIM_ATTEMPTS = 3;

    /**
     * How long a duplicate waits for the first request, as {@code DebtLocks} bounds its own waits
     * (ADR-0043). Past it the duplicate is a {@code 409 record-busy} the client may send again.
     */
    static final Duration LOCK_TIMEOUT = Duration.ofSeconds(5);

    /** What {@link #begin} decided. */
    public sealed interface Outcome permits Proceed, Replay {}

    /** The key is new: run the handler, then {@link #complete} or {@link #abort}. */
    public record Proceed(Claim claim) implements Outcome {}

    /** The key was seen with this same request: answer with what was stored; write nothing. */
    public record Replay(int status, String body) implements Outcome {}

    /** The open transaction and the row it claimed. Not shared between threads. */
    public static final class Claim {
        private final TransactionStatus transaction;
        private final UUID id;
        private final UUID householdId;
        private final UUID userId;
        private boolean finished;

        private Claim(TransactionStatus transaction, UUID id, UUID householdId, UUID userId) {
            this.transaction = transaction;
            this.id = id;
            this.householdId = householdId;
            this.userId = userId;
        }

        /** Whether the transaction has been committed or rolled back. */
        public boolean isFinished() {
            return finished;
        }
    }

    private final PlatformTransactionManager transactions;
    private final MembershipService memberships;
    private final IdempotencyKeyRepository keys;
    private final Clock clock;

    public IdempotencyService(
            PlatformTransactionManager transactions,
            MembershipService memberships,
            IdempotencyKeyRepository keys,
            Clock clock) {
        this.transactions = transactions;
        this.memberships = memberships;
        this.keys = keys;
        this.clock = clock;
    }

    /**
     * @throws com.budgetowl.common.ForbiddenException for a caller who may not write — before
     *     anything is stored
     * @throws InvalidRequestException {@code idempotency-key-reused} when the key was used for a
     *     different request
     */
    public Outcome begin(UUID userId, IdempotencyKey key, String fingerprint) {
        Objects.requireNonNull(key, "key");
        TransactionStatus transaction =
                transactions.getTransaction(new DefaultTransactionDefinition());
        try {
            HouseholdMember membership = memberships.requireWriteAccess(userId);
            UUID householdId = membership.household().id();
            Instant now = clock.instant();

            // Bounded for everything that can wait on another request's row: the expired-key delete
            // and the claim. Restored before the handler runs, so its own waits are exactly what
            // they were without a key.
            keys.boundTheWait(LOCK_TIMEOUT);
            keys.deleteIfOlderThan(householdId, userId, key.value(), now.minus(RETENTION));

            UUID id = UUID.randomUUID();
            for (int attempt = 0; attempt < CLAIM_ATTEMPTS; attempt++) {
                if (keys.claim(id, householdId, userId, key.value(), fingerprint, now)) {
                    keys.restoreTheWait();
                    return new Proceed(new Claim(transaction, id, householdId, userId));
                }
                StoredKey stored = keys.find(householdId, userId, key.value()).orElse(null);
                if (stored != null) {
                    // Nothing to write: the transaction only read. Rolled back, not committed, so
                    // it can never be mistaken for the write it replaces.
                    transactions.rollback(transaction);
                    return replayOrRefuse(stored, fingerprint);
                }
                // The row that blocked the claim was rolled back and deleted between the claim and
                // the read. Try to claim it again.
            }
            throw new IllegalStateException("could not claim an idempotency key");
        } catch (RuntimeException failure) {
            rollbackQuietly(transaction);
            throw failure;
        }
    }

    /**
     * Stores the response and commits the write with it.
     *
     * <p>A failure to commit — a deferred constraint, say — propagates, and the whole transaction
     * is rolled back by the transaction manager.
     */
    public void complete(Claim claim, int status, String body) {
        try {
            keys.complete(claim.householdId, claim.userId, claim.id, status, body);
            claim.finished = true;
            transactions.commit(claim.transaction);
        } catch (RuntimeException failure) {
            claim.finished = true;
            rollbackQuietly(claim.transaction);
            throw failure;
        }
    }

    /** Rolls everything back, the key row with it. Safe to call after {@link #complete}. */
    public void abort(Claim claim) {
        if (claim.finished) {
            return;
        }
        claim.finished = true;
        rollbackQuietly(claim.transaction);
    }

    private Outcome replayOrRefuse(StoredKey stored, String fingerprint) {
        if (!stored.requestFingerprint().equals(fingerprint)) {
            throw new InvalidRequestException(
                    ErrorCode.IDEMPOTENCY_KEY_REUSED,
                    "the key was used for a different request",
                    Map.of("header", IdempotencyKey.HEADER));
        }
        if (!stored.isComplete()) {
            // A committed row is always complete (ck_idempotency_keys_response_paired and the
            // order of complete and commit). Not guessed at: a blank response is not a replay.
            throw new IllegalStateException("a committed idempotency key has no response");
        }
        return new Replay(stored.responseStatus(), stored.responseBody());
    }

    private void rollbackQuietly(TransactionStatus transaction) {
        if (!transaction.isCompleted()) {
            transactions.rollback(transaction);
        }
    }
}
