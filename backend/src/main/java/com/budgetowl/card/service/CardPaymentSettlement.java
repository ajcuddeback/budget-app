package com.budgetowl.card.service;

import com.budgetowl.account.domain.Account;
import com.budgetowl.card.domain.CardSettlementAllocation;
import com.budgetowl.card.persistence.CardSettlementAllocationRepository;
import com.budgetowl.common.Money;
import com.budgetowl.transaction.domain.Transaction;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * <b>The one way a card payment made by pairing two rows settles the card</b> (ADR-0082,
 * money-flow.md "Card items"): by hand from the ledger, by the bank matcher, by answering its
 * question, and by an import's pair. The card leg pays the card's unpaid items oldest first, then
 * the debt payment and the card's bill follow ({@link CardPaymentEffects}), dated on the card leg.
 * What it allocated is recorded against the pair, so splitting or undoing the pair takes back these
 * and only these.
 *
 * <p>Applies only to money arriving on a card from an account that is not a card: Pay a card
 * refuses a card as the source, and so does this.
 */
@Service
public class CardPaymentSettlement {

    /** What a settlement did. */
    public record Settled(List<UUID> allocations, CardPaymentEffects.Effects effects) {

        public Settled {
            allocations = List.copyOf(allocations);
        }
    }

    private final CardService cards;
    private final CardPaymentEffects effects;
    private final CardSettlementAllocationRepository records;

    public CardPaymentSettlement(
            CardService cards,
            CardPaymentEffects effects,
            CardSettlementAllocationRepository records) {
        this.cards = cards;
        this.effects = effects;
        this.records = records;
    }

    /**
     * Whether a pair from {@code from} into {@code to} is a card payment this settles: into a card,
     * from an account that is not one, in the card's own currency. Across currencies the transfer
     * stands but settles nothing, as Pay a card refuses a source in another currency (no rate is
     * invented, ADR-0022).
     */
    public static boolean applies(Account from, Account to) {
        return to.isCard() && !from.isCard() && from.currency().equals(to.currency());
    }

    /**
     * Settles a card payment that has just been made by pairing. The caller holds the card's row
     * lock and has paired the rows, so {@code cardLeg} is a transfer leg into {@code card}.
     *
     * @param fromAccountId the account the money left, for the debt payment's "paid from"
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public Settled settle(
            UUID actorId, UUID householdId, Account card, Transaction cardLeg, UUID fromAccountId) {
        UUID groupId = cardLeg.transferGroupId().orElseThrow();
        List<UUID> allocated = cards.payItemsOldestFirst(householdId, card, cardLeg);
        for (UUID allocation : allocated) {
            records.save(CardSettlementAllocation.of(householdId, groupId, allocation));
        }
        CardPaymentEffects.Effects done =
                effects.apply(
                                actorId,
                                householdId,
                                List.of(
                                        new CardPaymentEffects.Paid(
                                                card,
                                                groupId,
                                                Money.of(cardLeg.amount(), card.currency()),
                                                cardLeg.date(),
                                                fromAccountId)))
                        .getFirst();
        return new Settled(allocated, done);
    }
}
