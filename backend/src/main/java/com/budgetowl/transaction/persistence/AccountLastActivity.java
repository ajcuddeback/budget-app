package com.budgetowl.transaction.persistence;

import java.time.LocalDate;
import java.util.UUID;

/**
 * The date of an account's newest row, a balance correction included (redesign API gap 3).
 *
 * @param lastOn never null for a row that appears at all, because an account with no transactions
 *     produces no group
 */
public record AccountLastActivity(UUID accountId, LocalDate lastOn) {}
