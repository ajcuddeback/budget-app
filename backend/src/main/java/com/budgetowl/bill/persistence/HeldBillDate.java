package com.budgetowl.bill.persistence;

import java.time.LocalDate;
import java.util.UUID;

/**
 * A bill date an automatic mark held a debt's pay-down back on, read as values rather than as the
 * {@code BillOccurrence} entity: {@link BillOccurrenceRepository#findDebtPaymentHeldRows}.
 *
 * @param dueDate the bill date
 * @param transactionId the row that paid it
 */
public record HeldBillDate(LocalDate dueDate, UUID transactionId) {}
