package com.budgetowl.income.persistence;

import java.time.LocalDate;
import java.util.UUID;

/** The paycheck a transaction was received as, for the chip on its ledger row. */
public record PayingReceipt(
        UUID transactionId, UUID incomeSourceId, String incomeSourceName, LocalDate payDate) {}
