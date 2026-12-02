package com.budgetowl.networth.service;

import com.budgetowl.networth.persistence.NetWorthDirtyRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Records which households' histories are stale and from which day, for the writes that publish
 * {@link NetWorthHistoryChanged} themselves: the ones {@link NetWorthHistoryWatch} cannot see
 * because they bypass the session (docs/features/net-worth-history.md, ADR-0055).
 *
 * <p>Written <b>in the publisher's transaction, just before it commits</b>, on its connection: the
 * mark commits or rolls back with the change, so a rolled-back change marks nothing and a committed
 * one is never unmarked. Not after the commit on a connection of its own: that holds one connection
 * per in-flight request while asking the pool for a second, which starves it under concurrent
 * writes. With no transaction it runs at once.
 *
 * <p>Logs name a household and nothing else.
 */
@Component
public class NetWorthDirtyMarker {

    private static final Logger log = LoggerFactory.getLogger(NetWorthDirtyMarker.class);

    private final NetWorthDirtyRepository dirty;

    public NetWorthDirtyMarker(NetWorthDirtyRepository dirty) {
        this.dirty = dirty;
    }

    /** One row per household, keeping the earliest day; null (everything) wins. */
    @TransactionalEventListener(phase = TransactionPhase.BEFORE_COMMIT, fallbackExecution = true)
    public void onChanged(NetWorthHistoryChanged event) {
        dirty.mark(event.householdId(), event.fromDay());
        log.debug("net worth history marked householdId={}", event.householdId());
    }
}
