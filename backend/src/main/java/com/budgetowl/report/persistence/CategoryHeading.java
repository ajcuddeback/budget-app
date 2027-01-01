package com.budgetowl.report.persistence;

import com.budgetowl.category.domain.CategoryKind;
import java.util.UUID;

/** A category and its parent, for a report line that the ledger alone did not produce (D11). */
public record CategoryHeading(
        UUID categoryId,
        String name,
        Boolean archived,
        CategoryKind kind,
        UUID parentId,
        String parentName,
        Boolean parentArchived) {

    /** Ids only: a category's name is among the most disclosing things a report holds. */
    @Override
    public String toString() {
        return "CategoryHeading[categoryId=" + categoryId + "]";
    }
}
