package com.budgetowl.goal.persistence;

import java.util.UUID;

/** The goal contribution a transaction is linked to, for the chip on its ledger row. */
public record FundingContribution(
        UUID transactionId, UUID contributionId, UUID goalId, String goalName) {

    /** Redacted: a goal's name says what a household is saving for. */
    @Override
    public String toString() {
        return "FundingContribution[contributionId=" + contributionId + "]";
    }
}
