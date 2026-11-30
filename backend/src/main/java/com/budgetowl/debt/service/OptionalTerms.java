package com.budgetowl.debt.service;

import com.budgetowl.common.Change;
import java.util.Objects;

/**
 * The optional figures a debt can carry beyond its terms (docs/features/debt-plan.md, What a debt
 * pays each month; ADR-0047). Every one is optional on {@code POST} and {@code PATCH}, so a client
 * that predates them sends none and the debt reads as it did.
 *
 * <p>Each amount is a three-way change, as on {@link DebtChanges}: absent leaves it, null clears
 * it, a value sets it. On a create, absent and null are the same.
 *
 * @param billSplitConfirmed true to say the bill carries nothing beyond the parts given. Sending
 *     any of the three parts confirms the split as well; null or false changes nothing
 * @param noRollOver true or false to set it; null leaves it
 */
public record OptionalTerms(
        Change<String> escrowPerPayment,
        Change<String> insurancePerPayment,
        Change<String> feesPerPayment,
        Change<String> extraPerMonth,
        Boolean billSplitConfirmed,
        Change<Integer> originalTermMonths,
        Boolean noRollOver) {

    public OptionalTerms {
        Objects.requireNonNull(escrowPerPayment, "escrowPerPayment");
        Objects.requireNonNull(insurancePerPayment, "insurancePerPayment");
        Objects.requireNonNull(feesPerPayment, "feesPerPayment");
        Objects.requireNonNull(extraPerMonth, "extraPerMonth");
        Objects.requireNonNull(originalTermMonths, "originalTermMonths");
    }

    /** Nothing mentioned: what an older client sends. */
    public static OptionalTerms none() {
        return new OptionalTerms(
                Change.unchanged(),
                Change.unchanged(),
                Change.unchanged(),
                Change.unchanged(),
                null,
                Change.unchanged(),
                null);
    }

    /** Amounts are never logged. */
    @Override
    public String toString() {
        return "OptionalTerms[billSplitConfirmed=" + billSplitConfirmed + "]";
    }
}
