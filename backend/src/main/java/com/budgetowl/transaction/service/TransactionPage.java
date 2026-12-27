package com.budgetowl.transaction.service;

import com.budgetowl.common.Money;
import java.time.Instant;
import java.util.List;

/**
 * One page of the ledger, plus the counts the envelope needs.
 *
 * @param pageTotal the sum of the amounts ON THIS PAGE, or null when the page mixes currencies.
 *     Null rather than a converted figure: ADR-0022 keeps conversion in the display layer, and a
 *     server-side total across currencies would be a number nobody could check. A single-account
 *     ledger always has one currency, which is the case the total is for
 * @param tagTotal with a tag filter (#96), every matching row on every page summed; null without
 *     one, when nothing matched, or when the rows mix currencies, for the reason above
 * @param newFromBankSince rows a sync wrote after this are New to the caller (#184, rule 33d)
 * @param newFromBank the rows on this page that are New to the caller
 */
public record TransactionPage(
        List<TransactionView> transactions,
        Money pageTotal,
        int page,
        int size,
        long totalElements,
        int totalPages,
        Money tagTotal,
        Instant newFromBankSince,
        java.util.Set<java.util.UUID> newFromBank) {}
