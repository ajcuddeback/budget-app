package com.budgetowl.debt.service;

import com.budgetowl.common.AmountText;
import com.budgetowl.common.ErrorCode;
import com.budgetowl.common.InvalidRequestException;
import com.budgetowl.common.Money;
import com.budgetowl.debt.domain.Debt;
import com.budgetowl.debt.domain.DebtPlannedExtra;
import com.budgetowl.household.domain.Household;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.Currency;
import java.util.Map;

/**
 * Whether a payment may count toward a planned extra, and how much of it (ADR-0057). One rule for a
 * debt payment and for a card payment (#172), so Log payment, Pay extra, Pay a card and the Needs
 * you answer refuse the same things the same way.
 *
 * <p>Plain Java with no database: the caller holds the debt's lock and then the planned extra's,
 * and passes what the row's other payments already carry, read under that lock.
 */
public final class PlannedExtraLinkRules {

    private PlannedExtraLinkRules() {}

    /**
     * The part, or a {@code 422 planned-extra-link-invalid}: when the payment's month is not the
     * row's, when the row names another debt, when a Let-the-plan-decide row meets a debt in
     * another currency, when the part is more than the payment, and when the parts linked to the
     * row would sum above its amount.
     *
     * @param amount what the payment paid, in the debt's currency
     * @param part the part as the caller wrote it; null for what is left of the row, capped at the
     *     payment
     * @param others what the row's other payments already carry
     */
    public static Money requireLinkable(
            Household household,
            Debt debt,
            DebtPlannedExtra extra,
            Money amount,
            LocalDate paidDate,
            String part,
            Money others) {
        Currency currency = debt.currency();
        if (!extra.month().equals(YearMonth.from(paidDate))) {
            throw refused("month-differs");
        }
        if (extra.debtId().isPresent()) {
            if (!extra.debtId().get().equals(debt.id())) {
                throw refused("other-debt");
            }
        } else if (!currency.equals(household.baseCurrency())) {
            throw refused("currency-differs");
        }
        Money left = Money.of(extra.amount(), currency).minus(others);
        if (part == null) {
            Money capped = left.compareTo(amount) < 0 ? left : amount;
            if (!capped.isPositive()) {
                throw refused("exceeds-planned-extra");
            }
            return capped;
        }
        Money wanted =
                AmountText.parse(part, currency, AmountText.Sign.POSITIVE, "plannedExtraPart");
        if (wanted.compareTo(amount) > 0) {
            throw refused("part-exceeds-payment");
        }
        if (wanted.compareTo(left) > 0) {
            throw refused("exceeds-planned-extra");
        }
        return wanted;
    }

    /** The refusal, {@code 422 planned-extra-link-invalid} with {@code params.reason}. */
    public static InvalidRequestException refused(String reason) {
        return new InvalidRequestException(
                ErrorCode.PLANNED_EXTRA_LINK_INVALID,
                "this payment cannot fulfil that planned extra",
                Map.of("field", "plannedExtraId", "reason", reason));
    }
}
