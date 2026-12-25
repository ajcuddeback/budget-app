package com.budgetowl.debt.service;

import com.budgetowl.common.ErrorCode;
import com.budgetowl.common.InvalidRequestException;
import com.budgetowl.common.Money;
import com.budgetowl.debt.domain.BalanceSource;
import com.budgetowl.debt.domain.Debt;
import com.budgetowl.debt.domain.DebtKind;
import com.budgetowl.debt.domain.DebtType;
import com.budgetowl.debt.persistence.DebtRepository;
import java.time.LocalDate;
import java.util.Currency;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * A loan at the bank keeping a debt's balance (bank-connections.md rule 32b, ADR-0078).
 *
 * <p>The bank's figure becomes the debt's anchor for the bank's day, with source {@link
 * BalanceSource#LINKED_STATEMENT}, through the same step Confirm balance takes: a figure that
 * disagrees with the arithmetic writes a correction row, and every anchor is kept for the history.
 * Nothing here writes a ledger row. The household always comes from the caller's own row.
 */
@Service
public class DebtBankService {

    /** What recording a bank balance did. */
    public enum Recorded {
        RECORDED,
        /** The same figure for the same day was already the anchor. */
        UNCHANGED,
        /** Older than the debt's anchor: a later figure stands. */
        OLDER,
        /** The debt can no longer be kept by a bank: archived, at a card, or not a loan. */
        NOT_ALLOWED
    }

    /** A debt a bank loan may keep. */
    public record LinkableDebt(UUID debtId, String name, DebtType type, Currency currency) {}

    /** The types a new debt from the bank may take: the installment ones (rule 32b). */
    public static final List<DebtType> LOAN_TYPES =
            List.of(
                    DebtType.PERSONAL_LOAN,
                    DebtType.CAR_LOAN,
                    DebtType.STUDENT_LOAN,
                    DebtType.MORTGAGE,
                    DebtType.MEDICAL,
                    DebtType.OTHER);

    private final DebtRepository debts;
    private final DebtLocks locks;
    private final DebtService service;
    private final DebtBalanceService balances;

    public DebtBankService(
            DebtRepository debts,
            DebtLocks locks,
            DebtService service,
            DebtBalanceService balances) {
        this.debts = debts;
        this.locks = locks;
        this.service = service;
        this.balances = balances;
    }

    /**
     * Debts a bank loan may keep: installment ones, not archived, not taking their balance from a
     * card account. A line of credit is revolving and is spent from, so it is an account whose rows
     * sync, never a loan link.
     */
    @Transactional(readOnly = true)
    public List<LinkableDebt> linkable(UUID householdId) {
        return debts.findAllForHousehold(householdId, false).stream()
                .filter(DebtBankService::keepable)
                .map(debt -> new LinkableDebt(debt.id(), debt.name(), debt.type(), debt.currency()))
                .toList();
    }

    private static boolean keepable(Debt debt) {
        return debt.kind() == DebtKind.INSTALLMENT
                && !debt.isArchived()
                && !debt.isBalanceFromAccount();
    }

    /**
     * Refuses a debt this household does not have ({@code 404}), or one a bank loan may not keep,
     * or in another currency ({@code 400}). Takes the debt's lock.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void requireLinkable(UUID householdId, UUID debtId, Currency currency) {
        Debt debt = locks.lock(debtId, householdId);
        if (!keepable(debt)) {
            throw new InvalidRequestException(
                    ErrorCode.VALIDATION_FAILED,
                    "only an open loan can be kept by the bank",
                    Map.of("field", "debtId"));
        }
        if (!debt.currency().equals(currency)) {
            throw new InvalidRequestException(
                    ErrorCode.LINK_CURRENCY_MISMATCH,
                    "the loan and the debt are in different currencies",
                    Map.of("field", "debtId"));
        }
    }

    /**
     * A new debt named after the bank's loan, owing what the bank says on its day. The rate and the
     * monthly payment are the household's: the bank does not send them, and a payoff plan needs
     * both.
     *
     * @param householdId the actor's household, as the caller resolved it from their membership
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public UUID createFromBank(
            UUID actorId,
            UUID householdId,
            String name,
            DebtType type,
            Money owed,
            LocalDate asOf,
            String apr,
            String minimumPayment) {
        if (!LOAN_TYPES.contains(type)) {
            throw new InvalidRequestException(
                    ErrorCode.VALIDATION_FAILED,
                    "a loan from the bank is an installment debt",
                    Map.of("field", "debtType"));
        }
        LocalDate day = notAfterToday(asOf);
        DebtDetailView made =
                service.create(
                        actorId,
                        new NewDebt(
                                name,
                                DebtKind.INSTALLMENT.name(),
                                type.name(),
                                null,
                                owed.currency().getCurrencyCode(),
                                owed.amount().toPlainString(),
                                day,
                                apr,
                                minimumPayment,
                                null,
                                null,
                                null,
                                null,
                                null,
                                null,
                                null,
                                null,
                                null));
        UUID debtId = made.debt().id();
        Debt debt = locks.lock(debtId, householdId);
        debt.anchorAt(owed, day, BalanceSource.LINKED_STATEMENT);
        debts.saveAndFlush(debt);
        return debtId;
    }

    /** The debt's currency, read without a lock; empty for a debt this household lacks. */
    @Transactional(readOnly = true)
    public Optional<Currency> currencyOf(UUID householdId, UUID debtId) {
        return debts.findByIdAndHouseholdId(debtId, householdId).map(Debt::currency);
    }

    /** Records the bank's figure inside the caller's transaction: a link being saved. */
    @Transactional(propagation = Propagation.MANDATORY)
    public Recorded record(UUID householdId, UUID debtId, Money owed, LocalDate asOf) {
        return apply(householdId, debtId, owed, asOf);
    }

    /**
     * Records the bank's figure from a sync, in its own transaction, so a refusal or a busy row
     * leaves every other account's sync as it was.
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public Recorded recordFromSync(UUID householdId, UUID debtId, Money owed, LocalDate asOf) {
        return apply(householdId, debtId, owed, asOf);
    }

    private Recorded apply(UUID householdId, UUID debtId, Money owed, LocalDate asOf) {
        Objects.requireNonNull(owed, "owed");
        if (owed.isNegative()) {
            throw new IllegalArgumentException("what is owed is never negative");
        }
        Debt debt = locks.lock(debtId, householdId);
        if (!keepable(debt) || !debt.currency().equals(owed.currency())) {
            return Recorded.NOT_ALLOWED;
        }
        LocalDate day = notAfterToday(asOf);
        if (day.isBefore(debt.anchorDate())) {
            return Recorded.OLDER;
        }
        if (day.equals(debt.anchorDate())
                && debt.balanceSource() == BalanceSource.LINKED_STATEMENT
                && balances.factsFor(debt).balance().equals(owed)) {
            return Recorded.UNCHANGED;
        }
        service.reanchor(householdId, debt, owed, day, BalanceSource.LINKED_STATEMENT, null);
        debts.saveAndFlush(debt);
        return Recorded.RECORDED;
    }

    /** A bank may stamp a balance ahead of the household's day; it is never a future anchor. */
    private LocalDate notAfterToday(LocalDate asOf) {
        LocalDate today = balances.today();
        return asOf.isAfter(today) ? today : asOf;
    }
}
