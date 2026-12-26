package com.budgetowl.card.service;

import java.time.LocalDate;
import java.util.UUID;

/** An unpaid card item a phone may remind its member of: which, on which card, and its date. */
public record CardReminder(UUID transactionId, UUID accountId, LocalDate date) {}
