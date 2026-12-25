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
