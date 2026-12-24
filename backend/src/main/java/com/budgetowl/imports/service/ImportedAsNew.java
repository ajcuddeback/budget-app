package com.budgetowl.imports.service;

import java.util.Set;
import java.util.UUID;

/**
 * Lines of a statement that looked like a recorded row and that the person said are new ones (rule
 * 13). Published inside the commit's transaction, so nothing asks them the same thing again.
 */
public record ImportedAsNew(UUID householdId, Set<String> externalIds) {

    @Override
    public String toString() {
        return "ImportedAsNew[householdId=" + householdId + "]";
    }
}
