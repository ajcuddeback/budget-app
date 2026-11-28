package com.budgetowl.transaction.service;

import com.budgetowl.common.Money;
import java.time.LocalDate;
import java.util.UUID;

/**
 * The spending transaction a plan item records in its own save ("Paid with", "Paid from").
 *
 * @param accountId as the request named it — resolved through the household before use
 * @param spent positive, in the plan item's currency; recorded as money leaving the account
 * @param payeeId an already-resolved payee of the household, or null
 * @param categoryId an already-resolved category of the household, or null
 */
public record PlannedSpending(
        UUID accountId, LocalDate date, Money spent, UUID payeeId, UUID categoryId) {}
