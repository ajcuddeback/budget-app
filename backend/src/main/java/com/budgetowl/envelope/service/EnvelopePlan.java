package com.budgetowl.envelope.service;

import com.budgetowl.common.Money;
import com.budgetowl.common.MonthTerm;
import com.budgetowl.envelope.service.EnvelopeInputs.EnvelopeRow;
import com.budgetowl.envelope.service.EnvelopeInputs.SeriesRow;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * The compute half of the envelope term, from {@link EnvelopeInputs} alone (ADR-0061). It reads the
 * repeats a month has not yet been given and counts them, and it writes nothing.
 */
public final class EnvelopePlan {

    private EnvelopePlan() {}

    /**
     * What one month's envelopes set aside in all: its live envelopes, archived excluded, plus
     * every repeat not yet copied into the month at the amount the copy would have (ADR-0051).
     */
    public static Money allocated(EnvelopeInputs inputs) {
        Money total = Money.zero(inputs.currency());
        for (EnvelopeRow row : inputs.month()) {
            if (!row.archived()) {
                total = total.plus(Money.of(row.amount(), inputs.currency()));
            }
        }
        for (SeriesRow unfilled : inputs.unfilled()) {
            total = total.plus(Money.of(unfilled.amount(), inputs.currency()));
        }
        return total;
    }

    /**
     * What the month's envelopes were spent beyond what they set aside (ADR-0064). Each unarchived
     * envelope adds {@code max(0, spent - allocated)}, and an archived one adds everything spent
     * from it, because its allocation counts nothing. Underspending adds nothing and takes nothing
     * off, so together with the allocated line each envelope counts {@code max(allocated, spent)}.
     */
    public static OverPlan overPlan(EnvelopeInputs inputs) {
        Money total = Money.zero(inputs.currency());
        List<OverPlan.Item> items = new ArrayList<>();
        for (EnvelopeRow row : inputs.month()) {
            Money spent = Money.of(row.spent(), inputs.currency());
            Money allocated = Money.of(row.amount(), inputs.currency());
            Money over = row.archived() ? spent : spent.minus(allocated);
            if (!over.isPositive()) {
                continue;
            }
            total = total.plus(over);
            items.add(
                    new OverPlan.Item(
                            row.id(), row.name(), allocated, spent, over, row.archived()));
        }
        return new OverPlan(total, items);
    }

    /**
     * The categories the month's plan already budgets through an envelope: every unarchived
     * envelope's, and each repeat's not yet copied in. Spending there is in the allocated line.
     */
    public static Set<UUID> budgetedCategories(EnvelopeInputs inputs) {
        Set<UUID> categories = new HashSet<>();
        for (EnvelopeRow row : inputs.month()) {
            if (!row.archived() && row.categoryId() != null) {
                categories.add(row.categoryId());
            }
        }
        for (SeriesRow series : inputs.unfilled()) {
            if (series.categoryId() != null) {
                categories.add(series.categoryId());
            }
        }
        return categories;
    }

    /**
     * {@link #allocated} envelope by envelope, with the envelopes that add nothing and why
     * (ADR-0049). A month with no envelopes lists the latest earlier month's as {@code
     * NOTHING_THIS_MONTH}, which is the usual reason the line reads zero, and each repeat that
     * starts in a later month with that month.
     */
    public static MonthTerm term(EnvelopeInputs inputs) {
        Money allocated = allocated(inputs);
        List<MonthTerm.Item> items = new ArrayList<>();
        List<MonthTerm.NotCounted> notCounted = new ArrayList<>();
        for (SeriesRow series : inputs.unfilled()) {
            if (series.amount().signum() == 0) {
                notCounted.add(
                        new MonthTerm.NotCounted(
                                series.id(), series.name(), MonthTerm.Reason.NOTHING_THIS_MONTH));
            } else {
                items.add(
                        new MonthTerm.Item(
                                series.id(),
                                series.name(),
                                Money.of(series.amount(), allocated.currency())));
            }
        }
        if (inputs.month().isEmpty() && inputs.unfilled().isEmpty()) {
            for (SeriesRow later : inputs.startingLater()) {
                notCounted.add(
                        new MonthTerm.NotCounted(
                                later.id(),
                                later.name(),
                                MonthTerm.Reason.NOTHING_THIS_MONTH,
                                later.firstPeriod()));
            }
            for (EnvelopeRow earlier : inputs.latestEarlier()) {
                if (!earlier.archived()) {
                    notCounted.add(
                            new MonthTerm.NotCounted(
                                    earlier.id(),
                                    earlier.name(),
                                    MonthTerm.Reason.NOTHING_THIS_MONTH));
                }
            }
        }
        for (EnvelopeRow envelope : inputs.month()) {
            if (envelope.archived()) {
                notCounted.add(
                        new MonthTerm.NotCounted(
                                envelope.id(), envelope.name(), MonthTerm.Reason.ARCHIVED));
            } else if (envelope.amount().signum() == 0) {
                notCounted.add(
                        new MonthTerm.NotCounted(
                                envelope.id(),
                                envelope.name(),
                                MonthTerm.Reason.NOTHING_THIS_MONTH));
            } else {
                items.add(
                        new MonthTerm.Item(
                                envelope.id(),
                                envelope.name(),
                                Money.of(envelope.amount(), allocated.currency())));
            }
        }
        return new MonthTerm(allocated, items, notCounted);
    }
}
