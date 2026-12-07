package com.budgetowl.idempotency.service;

import com.budgetowl.idempotency.persistence.IdempotencyKeyRepository;
import java.time.Clock;
import java.time.Instant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Deletes stored responses older than {@link IdempotencyService#RETENTION} (ADR-0063), in bounded
 * batches so one run never holds a long lock or a long transaction on a busy instance.
 *
 * <p>Not needed for correctness: {@link IdempotencyService#begin} treats a key past the retention
 * as new whether or not this has reached it. It exists so the table does not grow without limit.
 */
@Service
public class IdempotencyPurge {

    private static final Logger log = LoggerFactory.getLogger(IdempotencyPurge.class);

    /** Rows per statement, and so per transaction. */
    static final int BATCH_SIZE = 500;

    /** A run stops after this many batches and carries on at its next turn. */
    static final int MAXIMUM_BATCHES = 200;

    private final IdempotencyKeyRepository keys;
    private final TransactionTemplate transaction;
    private final Clock clock;

    public IdempotencyPurge(
            IdempotencyKeyRepository keys, PlatformTransactionManager transactions, Clock clock) {
        this.keys = keys;
        this.transaction = new TransactionTemplate(transactions);
        this.clock = clock;
    }

    /**
     * @return how many rows were deleted
     */
    public int purgeExpired() {
        Instant cutoff = clock.instant().minus(IdempotencyService.RETENTION);
        int total = 0;
        for (int batch = 0; batch < MAXIMUM_BATCHES; batch++) {
            Integer deleted =
                    transaction.execute(status -> keys.deleteBatchOlderThan(cutoff, BATCH_SIZE));
            int count = deleted == null ? 0 : deleted;
            total += count;
            if (count < BATCH_SIZE) {
                break;
            }
        }
        if (total > 0) {
            log.info("Purged {} expired idempotency keys", total);
        }
        return total;
    }
}
