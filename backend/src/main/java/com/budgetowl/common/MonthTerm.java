package com.budgetowl.common;

import java.time.YearMonth;
import java.util.List;
import java.util.UUID;

/**
 * One part of a month's committed figure: what it adds up, item by item, and the items of the same
 * kind that add nothing, each with the reason (ADR-0049).
 *
 * @param amount the sum of {@code items}
 */
public record MonthTerm(Money amount, List<Item> items, List<NotCounted> notCounted) {

    public MonthTerm {
        items = List.copyOf(items);
        notCounted = List.copyOf(notCounted);
    }

    /** Redacted: names and amounts are the household's month. */
    @Override
    public String toString() {
        return "MonthTerm[items=" + items.size() + ", notCounted=" + notCounted.size() + "]";
    }

    /** Why an item adds nothing to the month. */
    public enum Reason {
        NOTHING_THIS_MONTH,
        OTHER_CURRENCY,
        ARCHIVED,
        /**
         * No longer produced (#111): a category is a label and covers nothing, so only ownership
         * counts. Kept so a client built against 0.6.2 still parses the value (ADR-0064).
         */
        COVERED_BY_PLAN,
        /**
         * A debt the payoff plan clears before this month, or the bill that paid it (ADR-0081). A
         * client that predates it shows the name alone.
         */
        PAID_OFF_BY_PLAN
    }

    public record Item(UUID id, String name, Money amount) {

        @Override
        public String toString() {
            return "Item[id=" + id + "]";
        }
    }

    /**
     * @param repeatsFrom for an envelope that repeats every month from a later month, that month;
     *     otherwise null
     */
    public record NotCounted(UUID id, String name, Reason reason, YearMonth repeatsFrom) {

        public NotCounted(UUID id, String name, Reason reason) {
            this(id, name, reason, null);
        }

        @Override
        public String toString() {
            return "NotCounted[id=" + id + ", reason=" + reason + "]";
        }
    }
}
