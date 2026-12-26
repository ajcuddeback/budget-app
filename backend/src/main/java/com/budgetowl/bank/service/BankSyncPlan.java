package com.budgetowl.bank.service;

import com.budgetowl.bank.domain.FetchWindow;
import com.budgetowl.bank.domain.Secret;
import com.budgetowl.bank.domain.SyncTrigger;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** What one claimed sync set out to do. The write rechecks all of it (rule 16). */
record BankSyncPlan(
        UUID householdId,
        UUID connectionId,
        UUID leaseToken,
        UUID runId,
        SyncTrigger trigger,
        UUID actorId,
        Secret credential,
        FetchWindow window,
        Instant claimedAt,
        List<PlannedLink> links,
        Instant countedAt) {

    record PlannedLink(UUID linkId, UUID accountId, LocalDate syncFrom) {}

    @Override
    public String toString() {
        return "BankSyncPlan[connectionId=" + connectionId + "]";
    }
}
