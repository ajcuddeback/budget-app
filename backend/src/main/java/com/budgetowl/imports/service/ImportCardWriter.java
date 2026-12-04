package com.budgetowl.imports.service;

import com.budgetowl.account.domain.Account;
import com.budgetowl.card.service.CardPaymentEffects;
import com.budgetowl.card.service.CardPaymentService;
import com.budgetowl.card.service.CardService;
import com.budgetowl.card.service.NewLumpSum;
import com.budgetowl.common.Money;
import com.budgetowl.imports.domain.CardPaymentText;
import com.budgetowl.imports.domain.ImportCardRule;
import com.budgetowl.imports.domain.ImportPair;
import com.budgetowl.imports.domain.ImportPairAllocation;
import com.budgetowl.imports.persistence.ImportCardRuleRepository;
import com.budgetowl.imports.persistence.ImportPairAllocationRepository;
import com.budgetowl.imports.persistence.ImportPairRepository;
import com.budgetowl.transaction.domain.Transaction;
import com.budgetowl.transfer.service.TransferService;
import com.budgetowl.transfer.service.TransferService.PairRequest;
import com.budgetowl.transfer.service.TransferView;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * What an import writes for a card payment (docs/features/file-import.md rule 13, #65, ADR-0059).
 * Always inside the commit's own transaction, with every card already locked (in id order) and the
 * rows to pair locked after them.
 *
 * <ul>
 *   <li><b>Pay</b>: exactly what <b>Pay a card</b> writes, through {@link CardPaymentService}: a
 *       transfer per card from the statement's account, the card's unpaid items paid oldest first,
 *       the debt payment and the bill. The bank line's identity rides on the transfer, or on the
 *       lump sum's group.
 *   <li><b>Pair</b>: the line and the card's own recorded row of the same payment become one
 *       transfer through {@link TransferService#pair} (rule 12, with its guards: envelope, bill,
 *       versions, archived accounts). <b>The end state is then the one Pay a card leaves</b>: the
 *       card leg pays the card's unpaid items oldest first and the debt and the bill follow, both
 *       through the code Pay a card runs. Each leg keeps its own date. Undoing the import releases
 *       the items and splits the pair.
 * </ul>
 */
@Service
public class ImportCardWriter {

    private static final Logger log = LoggerFactory.getLogger(ImportCardWriter.class);

    private final CardPaymentService payments;
    private final CardService cards;
    private final CardPaymentEffects effects;
    private final TransferService transfers;
    private final ImportPairRepository pairs;
    private final ImportCardRuleRepository rules;
    private final ImportPairAllocationRepository allocations;

    /** Seven collaborators: Pay a card's four parts, and what an import records of a pair. */
    public ImportCardWriter(
            CardPaymentService payments,
            CardService cards,
            CardPaymentEffects effects,
            TransferService transfers,
            ImportPairRepository pairs,
            ImportCardRuleRepository rules,
            ImportPairAllocationRepository allocations) {
        this.payments = payments;
        this.cards = cards;
        this.effects = effects;
        this.transfers = transfers;
        this.pairs = pairs;
        this.rules = rules;
        this.allocations = allocations;
    }

    /** Pays one card, or several as one lump sum, from the statement's account. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void pay(
            UUID actorId,
            Account bank,
            UUID batchId,
            Classified line,
            List<NewLumpSum.Line> shares) {
        payments.pay(
                actorId,
                new NewLumpSum(
                        bank.id(),
                        line.row().date(),
                        line.row().note(),
                        shares,
                        new NewLumpSum.Origin(batchId, line.externalId())));
    }

    /**
     * Makes {@code one} and {@code other} a transfer, and then a card payment.
     *
     * @param one a row this import has just written, flushed
     * @param other the recorded row it is the same payment as, locked by the caller
     * @param card the card either of them is on, locked by the caller
     * @return the transfer's group
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public UUID pair(
            UUID actorId,
            UUID householdId,
            UUID batchId,
            Transaction one,
            Transaction other,
            Account card) {
        TransferView paired =
                transfers.pair(
                        actorId,
                        one.id(),
                        new PairRequest(other.id(), one.version(), other.version()));
        UUID groupId = paired.id();
        ImportPair made = pairs.save(ImportPair.of(householdId, batchId, groupId));

        Transaction cardLeg = one.accountId().equals(card.id()) ? one : other;
        Transaction otherLeg = cardLeg == one ? other : one;
        List<UUID> allocated = cards.payItemsOldestFirst(householdId, card, cardLeg);
        // Recorded, so undo deletes these and only these.
        for (UUID allocation : allocated) {
            allocations.save(ImportPairAllocation.of(householdId, made.id(), allocation));
        }
        effects.apply(
                actorId,
                householdId,
                List.of(
                        new CardPaymentEffects.Paid(
                                card,
                                groupId,
                                Money.of(cardLeg.amount(), card.currency()),
                                cardLeg.date(),
                                otherLeg.accountId())));
        log.info(
                "import paired householdId={} importBatchId={} transferGroupId={} accountId={}"
                        + " items={}",
                householdId,
                batchId,
                groupId,
                card.id(),
                allocated.size());
        return groupId;
    }

    /**
     * Remembers that this payee text paid this card. A rule only ever pre-selects. Nothing is saved
     * for a line with no payee text, or once the household has {@link
     * ImportCardRule#MAXIMUM_PER_HOUSEHOLD} rules (a convenience is never worth refusing a commit
     * for).
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void remember(UUID householdId, String payee, UUID cardAccountId) {
        String pattern = CardPaymentText.normalise(payee);
        if (pattern == null) {
            return;
        }
        Optional<ImportCardRule> known = rules.findByHouseholdIdAndPattern(householdId, pattern);
        if (known.isPresent()) {
            if (!known.get().cardAccountId().equals(cardAccountId)) {
                known.get().pointAt(cardAccountId);
                rules.saveAndFlush(known.get());
            }
            return;
        }
        if (rules.countByHouseholdId(householdId) >= ImportCardRule.MAXIMUM_PER_HOUSEHOLD) {
            return;
        }
        rules.saveAndFlush(ImportCardRule.of(householdId, pattern, cardAccountId));
    }
}
