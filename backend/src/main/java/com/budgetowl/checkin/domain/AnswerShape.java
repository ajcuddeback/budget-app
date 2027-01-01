package com.budgetowl.checkin.domain;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/**
 * The references one answer carries, already resolved through the household by the service.
 *
 * <p>{@link #requireFits} is the Java statement of the per-kind {@code CHECK}s in V20. Both exist
 * on purpose: this gives a clean refusal before anything is flushed, and the constraint holds
 * whatever path a future change writes by.
 */
public record AnswerShape(
        UUID categoryId,
        UUID billId,
        LocalDate dueDate,
        UUID goalId,
        UUID debtId,
        BigDecimal amount,
        boolean remember,
        boolean recordDebtPayment,
        UUID accountId,
        UUID paidFromAccountId,
        UUID linkedTransactionId) {

    /** A shape that names no account and no payment: most answers. */
    public AnswerShape(
            UUID categoryId,
            UUID billId,
            LocalDate dueDate,
            UUID goalId,
            UUID debtId,
            BigDecimal amount,
            boolean remember,
            boolean recordDebtPayment,
            UUID accountId) {
        this(
                categoryId,
                billId,
                dueDate,
                goalId,
                debtId,
                amount,
                remember,
                recordDebtPayment,
                accountId,
                null,
                null);
    }

    /** A shape that names no account: every answer but a surplus paid from one. */
    public AnswerShape(
            UUID categoryId,
            UUID billId,
            LocalDate dueDate,
            UUID goalId,
            UUID debtId,
            BigDecimal amount,
            boolean remember,
            boolean recordDebtPayment) {
        this(
                categoryId,
                billId,
                dueDate,
                goalId,
                debtId,
                amount,
                remember,
                recordDebtPayment,
                null);
    }

    public static AnswerShape none() {
        return new AnswerShape(null, null, null, null, null, null, false, false);
    }

    public static AnswerShape category(UUID categoryId, boolean remember) {
        return new AnswerShape(categoryId, null, null, null, null, null, remember, false);
    }

    public static AnswerShape target(
            UUID billId, LocalDate dueDate, boolean remember, boolean recordDebtPayment) {
        return new AnswerShape(
                null, billId, dueDate, null, null, null, remember, recordDebtPayment);
    }

    /**
     * An overdue bill marked paid (#115): optionally recorded from an account, or linked to an
     * existing transaction, never both. Neither is the bare tick older clients send.
     */
    public static AnswerShape markPaid(
            boolean recordDebtPayment, UUID paidFromAccountId, UUID linkedTransactionId) {
        return new AnswerShape(
                null,
                null,
                null,
                null,
                null,
                null,
                false,
                recordDebtPayment,
                null,
                paidFromAccountId,
                linkedTransactionId);
    }

    public static AnswerShape debtPrompt(boolean recordDebtPayment) {
        return new AnswerShape(null, null, null, null, null, null, false, recordDebtPayment);
    }

    public static AnswerShape allocation(UUID goalId, UUID debtId, BigDecimal amount) {
        return new AnswerShape(null, null, null, goalId, debtId, amount, false, false, null);
    }

    /** The surplus answer, with the account it comes out of (#88, #89), or null for none. */
    public static AnswerShape allocation(
            UUID goalId, UUID debtId, BigDecimal amount, UUID accountId) {
        return new AnswerShape(null, null, null, goalId, debtId, amount, false, false, accountId);
    }

    /**
     * @throws IllegalArgumentException when the shape is not one this kind and choice may carry
     */
    /** A saving-up item's Set aside, from this account (#212). */
    public static AnswerShape saveUp(UUID fromAccountId) {
        return new AnswerShape(null, null, null, null, null, null, false, false, fromAccountId);
    }

    void requireFits(ItemKind kind, AnswerChoice choice) {
        boolean accountFits =
                kind == ItemKind.ALLOCATION
                        ? choice != AnswerChoice.ROLL_OVER
                        : kind == ItemKind.SAVE_UP && choice == AnswerChoice.SET_ASIDE;
        if (accountId != null && !accountFits) {
            throw new IllegalArgumentException("that answer does not fit this kind of item");
        }
        boolean paidHow = paidFromAccountId != null || linkedTransactionId != null;
        if (paidHow
                && (kind != ItemKind.OVERDUE_BILL
                        || choice != AnswerChoice.MARK_PAID
                        || (paidFromAccountId != null && linkedTransactionId != null))) {
            throw new IllegalArgumentException("that answer does not fit this kind of item");
        }
        boolean fits =
                switch (kind) {
                    case OVERDUE_BILL ->
                            noCategory()
                                    && noTarget()
                                    && noAllocation()
                                    && !remember
                                    && (choice == AnswerChoice.MARK_PAID || !recordDebtPayment);
                    case UNUSUAL_CHARGE ->
                            noCategory()
                                    && noAllocation()
                                    && !remember
                                    && !recordDebtPayment
                                    && (choice == AnswerChoice.PREPAID ? hasTarget() : noTarget());
                    case CATEGORIZE ->
                            noTarget()
                                    && noAllocation()
                                    && !recordDebtPayment
                                    && (choice == AnswerChoice.CATEGORY
                                            ? categoryId != null
                                            : categoryId == null && !remember);
                    case BILL_CHARGE ->
                            noCategory()
                                    && noAllocation()
                                    && (choice == AnswerChoice.ATTACH
                                            ? hasTarget()
                                            : noTarget() && !remember && !recordDebtPayment);
                    case SAVE_UP ->
                            noCategory()
                                    && noTarget()
                                    && noAllocation()
                                    && !remember
                                    && !recordDebtPayment
                                    && (choice == AnswerChoice.SET_ASIDE) == (accountId != null);
                    case ALLOCATION ->
                            noCategory()
                                    && noTarget()
                                    && !remember
                                    && !recordDebtPayment
                                    && amount != null
                                    && amount.signum() > 0
                                    && (choice == AnswerChoice.DEBT) == (debtId != null)
                                    && (choice == AnswerChoice.GOAL) == (goalId != null);
                };
        if (!fits) {
            throw new IllegalArgumentException("that answer does not fit this kind of item");
        }
    }

    private boolean noCategory() {
        return categoryId == null;
    }

    private boolean noTarget() {
        return billId == null && dueDate == null;
    }

    private boolean hasTarget() {
        return billId != null && dueDate != null;
    }

    private boolean noAllocation() {
        return goalId == null && debtId == null && amount == null;
    }

    /** Redacted: an amount and the ids it moves between. */
    @Override
    public String toString() {
        return "AnswerShape[]";
    }
}
