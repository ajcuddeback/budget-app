package com.budgetowl.card.persistence;

import java.time.LocalDate;
import java.util.UUID;

/** An unpaid card item, as much as a reminder of it needs. */
public record CardReminderRow(UUID transactionId, UUID accountId, LocalDate date) {}
