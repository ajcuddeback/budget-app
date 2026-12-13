package com.budgetowl.bill.service;

import com.budgetowl.bill.domain.OccurrenceStatus;
import java.time.LocalDate;
import java.util.UUID;

/**
 * What a household is recording about one occurrence.
 *
 * <p><b>No version.</b> This is a statement of fact about the world — "we paid this" — not an edit
 * of a field two people might be holding different copies of, and the same statement made twice is
 * the same statement. The endpoint is a {@code PUT} for exactly that reason (ADR-0032).
 *
 * @param actualAmount what was really paid, for {@code PAID}. Null means "what was budgeted", so
 *     the common case is one tap
 * @param paidDate when, for {@code PAID}. Null means today
 * @param today the client's own date, or null for the server's ({@code HouseholdDay}): what "today"
 *     means when {@code paidDate} is null
 * @param paidFromAccountId for {@code PAID} only, and optional: "Paid from" — the same save records
 *     the spending transaction in this account. Null leaves whatever is linked as it is
 * @param requireTransaction the client's opt-in to "Mark paid always records or links" (#115): a
 *     {@code PAID} that would leave the occurrence with no transaction is refused with {@code 422
 *     bill-paid-needs-transaction}. False keeps the bare tick older clients send
 */
public record StatusRecord(
        OccurrenceStatus status,
        String actualAmount,
        LocalDate paidDate,
        LocalDate today,
        UUID paidFromAccountId,
        boolean requireTransaction) {

    /** A statement from a client that does not opt in: the bare tick is accepted. */
    public StatusRecord(
            OccurrenceStatus status,
            String actualAmount,
            LocalDate paidDate,
            LocalDate today,
            UUID paidFromAccountId) {
        this(status, actualAmount, paidDate, today, paidFromAccountId, false);
    }
}
