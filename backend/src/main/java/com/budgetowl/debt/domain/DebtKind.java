package com.budgetowl.debt.domain;

/**
 * What shape of debt this is (docs/features/debt-plan.md).
 *
 * <p>Two, because the designs show two and because the pair changes what the words on screen mean
 * rather than what the arithmetic does: the recurrence is identical for both, and {@code
 * originalBalance} is a progress baseline on an installment loan and a phrase that means nothing on
 * a revolving card.
 *
 * <p>What the household calls the debt — a car loan, a mortgage — is its {@link DebtType}, which
 * decides this. The kind stays its own column because a client that predates types reads and writes
 * it.
 */
public enum DebtKind {

    /** Revolving: a balance that can go up again. */
    CREDIT_CARD,

    /** A fixed advance being paid down — a car loan, a student loan. */
    INSTALLMENT
}
