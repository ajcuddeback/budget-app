package com.budgetowl.transaction.service;

import com.budgetowl.common.Money;
import java.time.LocalDate;
import java.util.UUID;

/**
 * The money-in transaction a paycheck marked received records in its own save (#87).
 *
 * @param accountId the income source's own account, re-read under the source's lock — never one a
 *     request named; resolved through the household before use
 * @param received positive, in the household's currency
 * @param payeeId an already-resolved payee of the household, or null
 */
public record PlannedDeposit(UUID accountId, LocalDate date, Money received, UUID payeeId) {}
