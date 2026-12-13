package com.budgetowl.bill.persistence;

import java.util.UUID;

/** An occurrence a charge rule settled, and the bill and transaction to lock before undoing it. */
public record AutoMatchedLink(UUID occurrenceId, UUID billId, UUID transactionId) {}
