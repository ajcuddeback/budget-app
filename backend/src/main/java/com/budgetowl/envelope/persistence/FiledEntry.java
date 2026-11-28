package com.budgetowl.envelope.persistence;

import java.time.LocalDate;
import java.util.UUID;

/**
 * The envelope entry a transaction is filed under, for the chip on its ledger row.
 *
 * @param period the first day of the envelope's month — a label (ADR-0031)
 */
public record FiledEntry(
        UUID transactionId, UUID entryId, UUID envelopeId, String envelopeName, LocalDate period) {}
