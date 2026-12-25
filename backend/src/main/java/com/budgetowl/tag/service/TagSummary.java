package com.budgetowl.tag.service;

import java.util.UUID;

/** A tag and how many transactions carry it, for the tag list. */
public record TagSummary(UUID id, String name, long transactionCount) {

    /** Redacted: a tag's name can say more about a household than its owner would like logged. */
    @Override
    public String toString() {
        return "TagSummary[id=" + id + "]";
    }
}
