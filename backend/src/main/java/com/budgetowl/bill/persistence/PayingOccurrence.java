package com.budgetowl.bill.persistence;

import java.time.LocalDate;
import java.util.UUID;

/** The bill occurrence a transaction pays, for the chip on its ledger row. */
public record PayingOccurrence(
        UUID transactionId, UUID billId, String billName, LocalDate dueDate) {}
