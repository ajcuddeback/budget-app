package com.budgetowl.card.service;

import com.budgetowl.account.domain.Account;
import com.budgetowl.account.persistence.AccountRepository;
import com.budgetowl.common.ConflictException;
import com.budgetowl.common.ErrorCode;
import com.budgetowl.common.InvalidRequestException;
import com.budgetowl.debt.domain.Debt;
import com.budgetowl.debt.persistence.DebtRepository;
import com.budgetowl.debt.service.DebtPaymentService;
import com.budgetowl.debt.service.DebtPaymentView;
import com.budgetowl.debt.service.NewDebtPayment;
import com.budgetowl.household.service.MembershipService;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * A payment logged on a manually tracked debt <b>held at a card</b> that moves money (#176, G3):
 * <i>Log a payment</i> or <i>Pay extra</i> with <i>Take it out of</i> an account, or with the
 * bank's row. The money went into the card, so it is recorded as <i>Pay a card</i> records it: a
 * transfer from that account into the card, which pays the card's unpaid items oldest first, logs
 * the payment on this debt and marks its bill ({@link CardPaymentEffects}). Before, the debt was
 * paid down and a money-out row left checking, while the card owed the same and net worth fell by
 * the payment.
 *
 * <p>Every other payment is {@link DebtPaymentService#log}'s, unchanged: the payment alone, a debt
 * held nowhere or at another account. A row already in the ledger named as the payment of a debt
 * held at a card is refused with {@code pay-the-card} (#176 review, F3).
 *
 * <p>A card that is in the plan, or that has an older manually tracked debt Pay a card would log
 * on, is refused with {@code pay-the-card}: Pay a card is where its payment is made.
 *
 * <p><b>Locks:</b> Pay a card's own: the card, then the debts, the planned extra and the bill.
 */
@Service
public class CardHeldDebtPayments {

    private final MembershipService memberships;
    private final DebtRepository debts;
    private final AccountRepository accounts;
    private final CardDebtLinks links;
    private final CardPaymentService cardPayments;
    private final DebtPaymentService payments;

    public CardHeldDebtPayments(
            MembershipService memberships,
            DebtRepository debts,
            AccountRepository accounts,
            CardDebtLinks links,
            CardPaymentService cardPayments,
            DebtPaymentService payments) {
        this.memberships = memberships;
        this.debts = debts;
        this.accounts = accounts;
        this.links = links;
        this.cardPayments = cardPayments;
        this.payments = payments;
    }

    /**
     * Logs the payment, through Pay a card when it moves money into the card the debt is held at.
     *
     * @throws InvalidRequestException {@code validation-failed}, reason {@code pay-the-card}, for a
     *     card Pay a card would not log this debt's payment for
     */
    @Transactional
    public DebtPaymentView log(UUID actorId, UUID debtId, NewDebtPayment requested) {
        UUID householdId = memberships.requireWriteAccess(actorId).household().id();
        Optional<Account> card = cardHolding(householdId, debtId);
        boolean movesMoney =
                (Boolean.TRUE.equals(requested.recordTransaction())
                                && requested.paidFromAccountId() != null)
                        || requested.bankMatchToken() != null;
        if (card.isPresent() && requested.transactionId() != null) {
            // A row already in the ledger named as this payment (#170): logged on the debt alone it
            // would pay the debt down while the card's items and bill stay unpaid, and the row
            // could never pair with the card's own (#176 review, F3). Pay a card, or Needs you's
            // "Was this a payment to {card}?", records it as the card payment it is.
            throw payTheCard();
        }
        if (card.isEmpty() || !movesMoney) {
            return payments.log(actorId, debtId, requested);
        }
        boolean thisDebt =
                links.manualDebt(householdId, card.get().id())
                        .map(Debt::id)
                        .filter(debtId::equals)
                        .isPresent();
        if (!thisDebt || requested.paidFromAccountId() == null) {
            throw payTheCard();
        }
        LumpSumView paid =
                cardPayments.pay(
                        actorId,
                        new NewLumpSum(
                                requested.paidFromAccountId(),
                                requested.paidDate(),
                                requested.note(),
                                List.of(
                                        new NewLumpSum.Line(
                                                card.get().id(),
                                                requested.amount(),
                                                requested.plannedExtraId(),
                                                requested.plannedExtraPart(),
                                                null)),
                                null,
                                requested.bankMatchToken() == null
                                        ? null
                                        : List.of(requested.bankMatchToken())));
        UUID logged = paid.payments().getFirst().debtPaymentId();
        if (logged == null) {
            // The debt refused the payment (at the most payments it may hold): nothing is kept, as
            // logging it on the debt would have refused it too.
            throw new ConflictException(ErrorCode.CONFLICT, "the debt did not take the payment");
        }
        return payments.get(actorId, debtId, logged);
    }

    /** The card a manually tracked debt is held at, when it is held at one. */
    private Optional<Account> cardHolding(UUID householdId, UUID debtId) {
        return debts.findByIdAndHouseholdId(debtId, householdId)
                .filter(debt -> !debt.isBalanceFromAccount())
                .flatMap(Debt::accountId)
                .flatMap(held -> accounts.findByIdAndHouseholdId(held, householdId))
                .filter(Account::isCard);
    }

    private static InvalidRequestException payTheCard() {
        return new InvalidRequestException(
                ErrorCode.VALIDATION_FAILED,
                "this debt is paid by paying the card",
                Map.of("field", "paidFromAccountId", "reason", "pay-the-card"));
    }
}
