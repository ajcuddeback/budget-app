package com.budgetowl.tag.persistence;

import java.util.UUID;

/** A tag and how many transactions carry it. */
public record TagUse(UUID id, String name, long transactionCount) {

    /** Redacted: a tag's name can say more about a household than its owner would like logged. */
    @Override
    public String toString() {
        return "TagUse[id=" + id + "]";
    }
}
