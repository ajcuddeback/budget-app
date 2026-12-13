package com.budgetowl.envelope.service;

import com.budgetowl.common.Money;
import java.util.List;
import java.util.UUID;

/**
 * What the month's envelopes were spent past their allocations, envelope by envelope (ADR-0064).
 *
 * @param amount the sum of {@code items}
 */
public record OverPlan(Money amount, List<Item> items) {

    public OverPlan {
        items = List.copyOf(items);
    }

    /**
     * One envelope that was spent past its allocation, or an archived one that was spent from.
     *
     * @param allocated what the envelope set aside; for an archived one, what it had, which counts
     *     nothing in {@code envelopesAllocated}
     * @param spent the sum of its entries
     * @param amount what it adds: {@code spent - allocated}, or all of {@code spent} when archived
     * @param archived whether the envelope is archived, so none of its allocation was counted
     */
    public record Item(
            UUID id, String name, Money allocated, Money spent, Money amount, boolean archived) {

        @Override
        public String toString() {
            return "Item[id=" + id + "]";
        }
    }

    @Override
    public String toString() {
        return "OverPlan[items=" + items.size() + "]";
    }
}
