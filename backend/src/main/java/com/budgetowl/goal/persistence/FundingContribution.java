package com.budgetowl.goal.persistence;

import java.util.UUID;

/**
 * The goal contribution a transaction is linked to, for the chip on its ledger row.
 *
 * @param billId set when the goal is a bill's fund (ADR-0093): the row shows a bill chip, never a
 *     goal link that would be a 404
 */
public record FundingContribution(
        UUID transactionId, UUID contributionId, UUID goalId, String goalName, UUID billId) {

    /** Redacted: a goal's name says what a household is saving for. */
    @Override
    public String toString() {
        return "FundingContribution[contributionId=" + contributionId + "]";
    }
}
