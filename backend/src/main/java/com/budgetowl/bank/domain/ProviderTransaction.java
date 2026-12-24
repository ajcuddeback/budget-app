package com.budgetowl.bank.domain;

import com.budgetowl.common.Money;
import java.time.Instant;
import java.util.Objects;

/**
 * One posted bank row, already checked: a bounded amount, a date that is not in the future, and
 * text with no control or direction characters.
 *
 * @param payee empty when the provider sends none; likewise description and memo
 */
public record ProviderTransaction(
        String id, Instant postedAt, Money amount, String payee, String description, String memo) {

    public ProviderTransaction {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(postedAt, "postedAt");
        Objects.requireNonNull(amount, "amount");
        Objects.requireNonNull(payee, "payee");
        Objects.requireNonNull(description, "description");
        Objects.requireNonNull(memo, "memo");
    }

    /** Amounts and bank text are never logged (security model). */
    @Override
    public String toString() {
        return "ProviderTransaction[redacted]";
    }
}
