package com.budgetowl.transfer.service;

import com.budgetowl.account.domain.Account;
import com.budgetowl.account.persistence.AccountRepository;
import com.budgetowl.card.service.CardPaymentSettlement;
import com.budgetowl.household.service.MembershipService;
import com.budgetowl.transaction.domain.Transaction;
import com.budgetowl.transfer.service.TransferService.PairRequest;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * "These two rows are one transfer", by hand (file-import.md rule 12), and since 0.8.0 a card
 * payment when it is one: a pair into a card from an account that is not a card settles the card
 * through {@link CardPaymentSettlement}, the same path the bank matcher and an import take
 * (ADR-0082). Splitting the pair takes back what it paid. Pairs made before 0.8.0 settled nothing
 * and are left as they are.
 *
 * <p><b>Move money into a card settles it the same way</b> (#176, G2): the card's unpaid items
 * oldest first, the manually tracked debt held at the card, and the card's bill, as <i>Pay a
 * card</i> does, through the same {@link CardPaymentSettlement}. Undo (deleting the transfer) takes
 * back exactly that. Pay a card, Pay from and an import settle in their own paths and never come
 * through here, so nothing is settled twice. <b>Locks:</b> the card first, then what the settlement
 * takes (debts, planned extras, bills).
 */
@Service
public class PairingService {

    private final MembershipService memberships;
    private final AccountRepository accounts;
    private final TransferService transfers;
    private final CardPaymentSettlement settlement;

    public PairingService(
            MembershipService memberships,
            AccountRepository accounts,
            TransferService transfers,
            CardPaymentSettlement settlement) {
        this.memberships = memberships;
        this.accounts = accounts;
        this.transfers = transfers;
        this.settlement = settlement;
    }

    /**
     * <i>Move money</i> (#176, G2): {@link TransferService#create(UUID, NewTransfer)}, then, when
     * the money arrives on a card from an account that is not one in its currency ({@link
     * CardPaymentSettlement#applies}), the card is settled as Pay a card settles it. The card's row
     * lock is taken before the transfer is written and held through the settlement.
     */
    @Transactional
    public TransferView moveMoney(UUID actorId, NewTransfer requested) {
        UUID householdId = memberships.requireWriteAccess(actorId).household().id();
        Account from = account(requested.fromAccountId(), householdId);
        Account to = account(requested.toAccountId(), householdId);
        boolean cardPayment = from != null && to != null && CardPaymentSettlement.applies(from, to);
        if (cardPayment) {
            accounts.findByIdAndHouseholdIdForUpdate(to.id(), householdId);
        }
        TransferView moved = transfers.create(actorId, requested);
        if (!cardPayment) {
            return moved;
        }
        Transaction cardLeg = transfers.arrivingLeg(householdId, moved.id());
        settlement.settle(actorId, householdId, to, cardLeg, from.id());
        return transfers.get(actorId, moved.id());
    }

    /** The account, when the id is this household's; the transfer itself answers the rest. */
    private Account account(UUID accountId, UUID householdId) {
        return accountId == null
                ? null
                : accounts.findByIdAndHouseholdId(accountId, householdId).orElse(null);
    }

    /**
     * Pairs the two rows (every rule of {@link TransferService#pair}), then settles the card when
     * it is a card payment. One database transaction: the card's lock, taken by the pairing, is
     * held through the settlement.
     */
    @Transactional
    public TransferView pair(UUID actorId, UUID transactionId, PairRequest request) {
        TransferView paired = transfers.pair(actorId, transactionId, request);
        UUID householdId = memberships.requireWriteAccess(actorId).household().id();
        Account from =
                accounts.findByIdAndHouseholdId(paired.fromAccountId(), householdId).orElseThrow();
        Account to =
                accounts.findByIdAndHouseholdId(paired.toAccountId(), householdId).orElseThrow();
        if (CardPaymentSettlement.applies(from, to)) {
            Transaction cardLeg = transfers.arrivingLeg(householdId, paired.id());
            settlement.settle(actorId, householdId, to, cardLeg, from.id());
            return transfers.get(actorId, paired.id());
        }
        return paired;
    }
}
