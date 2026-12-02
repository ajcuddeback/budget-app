package com.budgetowl.networth.service;

import java.time.LocalDate;
import java.util.Objects;
import java.util.UUID;

/**
 * Something that can move a past day's net worth was written (docs/features/net-worth-history.md,
 * ADR-0055). Published inside the writing transaction and acted on just before it commits, by
 * {@link NetWorthDirtyMarker}, in that transaction: a change that rolled back marks nothing.
 *
 * <p>Carries a household and a day, never a figure: the event says <em>where to look again</em>.
 *
 * @param householdId the household whose history is stale
 * @param fromDay the earliest day the change touches, or null when it may touch any of them and the
 *     whole history is rebuilt. Earlier than necessary is always safe; later never is
 */
public record NetWorthHistoryChanged(UUID householdId, LocalDate fromDay) {

    public NetWorthHistoryChanged {
        Objects.requireNonNull(householdId, "householdId");
    }

    /** Everything may have moved. */
    public static NetWorthHistoryChanged everything(UUID householdId) {
        return new NetWorthHistoryChanged(householdId, null);
    }
}
