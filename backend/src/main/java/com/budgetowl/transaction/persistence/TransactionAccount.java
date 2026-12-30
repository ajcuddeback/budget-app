package com.budgetowl.transaction.persistence;

import java.util.UUID;

/** The account one transaction is in: what "Paid from Riverbank Checking" names. */
public record TransactionAccount(UUID transactionId, UUID accountId, String accountName) {}
