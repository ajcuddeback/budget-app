package com.budgetowl.bankpair.service;

import com.budgetowl.bankpair.domain.BankAutoPair;
import com.budgetowl.bankpair.persistence.BankAutoPairRepository;
import com.budgetowl.transfer.service.SyncedTransferSplit;
import java.time.Clock;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * A pair of two synced rows split by hand is remembered like an undone match (ADR-0082 decision 6,
 * amended 2026-12-30): a {@code bank_auto_pairs} record, chosen and undone at once, so the matcher
 * never pairs those two rows on its own again and the hand pairing never suggests them. A pair the
 * matcher made already has its record (its Undo splits through here too) and gains no second one.
 * Runs in the split's own transaction; no migration, no notice. Ids only in the log.
 */
@Component
public class SplitPairMemory {

    private static final Logger log = LoggerFactory.getLogger(SplitPairMemory.class);

    private final BankAutoPairRepository pairs;
    private final Clock clock;

    public SplitPairMemory(BankAutoPairRepository pairs, Clock clock) {
        this.pairs = pairs;
        this.clock = clock;
    }

    @EventListener
    public void on(SyncedTransferSplit split) {
        boolean remembered =
                pairs
                        .naming(
                                split.householdId(),
                                List.of(split.outTransactionId(), split.inTransactionId()))
                        .stream()
                        .anyMatch(
                                pair ->
                                        (pair.outTransactionId().equals(split.outTransactionId())
                                                        && pair.inTransactionId()
                                                                .equals(split.inTransactionId()))
                                                || (pair.outTransactionId()
                                                                .equals(split.inTransactionId())
                                                        && pair.inTransactionId()
                                                                .equals(split.outTransactionId())));
        if (remembered) {
            return;
        }
        BankAutoPair memory =
                BankAutoPair.of(
                        split.householdId(),
                        split.transferGroupId(),
                        split.outTransactionId(),
                        split.inTransactionId(),
                        true);
        memory.undo(clock.instant());
        pairs.saveAndFlush(memory);
        log.info(
                "bank pair remembered after a split householdId={} autoPairId={} transferGroupId={}",
                split.householdId(),
                memory.id(),
                split.transferGroupId());
    }
}
