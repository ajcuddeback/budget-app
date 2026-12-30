package com.budgetowl.transfer.service;

import java.util.UUID;

/**
 * A transfer whose two legs a bank sync both wrote has been split back into two rows (ADR-0082,
 * amended 2026-12-30). Published inside the split's own database transaction, so whoever hears it
 * writes in that transaction: the bank matcher remembers the two rows and never pairs them on its
 * own again. Ids only.
 *
 * @param outTransactionId the row money left
 * @param inTransactionId the row it arrived in
 */
public record SyncedTransferSplit(
        UUID householdId, UUID transferGroupId, UUID outTransactionId, UUID inTransactionId) {}
