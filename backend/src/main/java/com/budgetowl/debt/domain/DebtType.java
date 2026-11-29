package com.budgetowl.debt.domain;

/**
 * What the household calls a debt (docs/features/debt-plan.md, Types).
 *
 * <p>A label: the arithmetic is the same for every type. Each type has one {@link DebtKind}, and
 * {@code ck_debts_type_kind} keeps the two stored columns in agreement. Like the servicer, a type
 * is never logged: {@link #MEDICAL} says something about somebody's health.
 */
public enum DebtType {
    CREDIT_CARD(DebtKind.CREDIT_CARD),
    /** A line of credit or an overdraft: revolving, like a card. */
    LINE_OF_CREDIT(DebtKind.CREDIT_CARD),
    CAR_LOAN(DebtKind.INSTALLMENT),
    STUDENT_LOAN(DebtKind.INSTALLMENT),
    MORTGAGE(DebtKind.INSTALLMENT),
    PERSONAL_LOAN(DebtKind.INSTALLMENT),
    MEDICAL(DebtKind.INSTALLMENT),
    OTHER(DebtKind.INSTALLMENT);

    private final DebtKind kind;

    DebtType(DebtKind kind) {
        this.kind = kind;
    }

    public DebtKind kind() {
        return kind;
    }

    /** The type a debt takes when only its kind is known: a client that predates types. */
    public static DebtType of(DebtKind kind) {
        return kind == DebtKind.CREDIT_CARD ? CREDIT_CARD : OTHER;
    }
}
