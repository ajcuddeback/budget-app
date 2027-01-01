package com.budgetowl.imports.service;

import com.budgetowl.account.domain.Account;
import com.budgetowl.account.persistence.AccountRepository;
import com.budgetowl.bill.domain.StatusSource;
import com.budgetowl.bill.persistence.AutoMatchedLink;
import com.budgetowl.bill.persistence.BillOccurrenceRepository;
import com.budgetowl.bill.persistence.BillRepository;
import com.budgetowl.bill.persistence.FundMoveState;
import com.budgetowl.card.service.CardService;
import com.budgetowl.imports.domain.ImportPair;
import com.budgetowl.imports.domain.ImportPairAllocation;
import com.budgetowl.imports.persistence.ImportLedgerRepository;
import com.budgetowl.imports.persistence.ImportPairAllocationRepository;
import com.budgetowl.imports.persistence.ImportPairRepository;
import com.budgetowl.transaction.domain.Transaction;
import com.budgetowl.transaction.persistence.TransactionRepository;
import com.budgetowl.transfer.service.TransferService;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.SortedSet;
import java.util.TreeSet;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * What undoing an import takes back beyond the rows it inserted (docs/features/file-import.md rule
 * 13, ADR-0059), before those rows are removed:
 *
 * <ol>
 *   <li>the <b>transfers it wrote</b> are deleted, as Pay a card's undo deletes them: the debt
 *       payment, the bill's paid status and the lump sum's share go with them ({@link
 *       TransferService#delete});
 *   <li>the <b>pairs it made</b> are split back into two rows ({@link TransferService#split}),
 *       after the card items the pairing paid are released (a payment that paid items cannot be
 *       split); the bank's own row, now ordinary again, is then removed with the batch's rows;
 *   <li>the <b>rows it adopted</b> get back what they were ({@link ImportAdopter#restore}).
 * </ol>
 *
 * <p>The cards are locked first, in id order, as every writer of a card payment does, then each
 * step takes the rest in its own order. A transfer or pair somebody has since deleted or split is
 * simply not there, and there is nothing to do for it.
 */
@Service
public class ImportUndoEffects {

    private static final Logger log = LoggerFactory.getLogger(ImportUndoEffects.class);

    private final ImportLedgerRepository ledger;
    private final ImportPairRepository pairs;
    private final TransactionRepository transactions;
    private final AccountRepository accounts;
    private final TransferService transfers;
    private final CardService cards;
    private final ImportAdopter adopter;
    private final ImportPairAllocationRepository allocations;
    private final BillOccurrenceRepository occurrences;
    private final BillRepository bills;
    private final com.budgetowl.bill.service.BillSaveUpService saveUps;

    /** Nine collaborators: one for each thing an import can have done (rule 13). */
    public ImportUndoEffects(
            ImportLedgerRepository ledger,
            ImportPairRepository pairs,
            TransactionRepository transactions,
            AccountRepository accounts,
            TransferService transfers,
            CardService cards,
            ImportAdopter adopter,
            ImportPairAllocationRepository allocations,
            BillOccurrenceRepository occurrences,
            BillRepository bills,
            com.budgetowl.bill.service.BillSaveUpService saveUps) {
        this.saveUps = saveUps;
        this.ledger = ledger;
        this.pairs = pairs;
        this.transactions = transactions;
        this.accounts = accounts;
        this.transfers = transfers;
        this.cards = cards;
        this.adopter = adopter;
        this.allocations = allocations;
        this.occurrences = occurrences;
        this.bills = bills;
    }

    /** What an undo took back. */
    public record Undone(int transfers, int pairs, int adopted) {}

    @Transactional(propagation = Propagation.MANDATORY)
    public Undone undo(UUID actorId, UUID householdId, UUID batchId) {
        List<UUID> written = ledger.findWrittenTransfers(householdId, batchId);
        List<ImportPair> made =
                pairs.findAllByHouseholdIdAndBatchIdOrderByTransferGroupIdAsc(householdId, batchId);

        // Every card either touches, locked in id order before any of them is undone.
        Map<UUID, List<Transaction>> legs = new HashMap<>();
        SortedSet<UUID> accountIds = new TreeSet<>();
        List<UUID> groups = new ArrayList<>(written);
        made.forEach(pair -> groups.add(pair.transferGroupId()));
        for (UUID group : groups) {
            List<Transaction> found = transactions.findTransferLegs(householdId, group);
            legs.put(group, found);
            found.forEach(leg -> accountIds.add(leg.accountId()));
        }
        // A saving-up bill's payment this batch's row settled may have moved its fund back from
        // savings (ADR-0093): undoing the match un-pays it, and the move goes too, so both of the
        // move's accounts are locked with the cards, before the rows and the bills (the security
        // review of 93a31058, H3).
        List<AutoMatchedLink> matched =
                occurrences.findAutoMatchedByImportBatch(householdId, batchId);
        List<FundMoveState> movesBefore = fundMovesOf(householdId, matched);
        SortedSet<UUID> moveAccounts = moveAccountsOf(householdId, movesBefore);
        SortedSet<UUID> toLock = new TreeSet<>(accountIds);
        toLock.addAll(moveAccounts);
        Map<UUID, Account> cardsOf = new HashMap<>();
        for (UUID id : toLock) {
            Optional<Account> card =
                    accounts.findByIdAndHouseholdId(id, householdId).filter(Account::isCard);
            if (card.isPresent() || moveAccounts.contains(id)) {
                accounts.findByIdAndHouseholdIdForUpdate(id, householdId)
                        .filter(Account::isCard)
                        .ifPresent(locked -> cardsOf.put(locked.id(), locked));
            }
        }

        // Bills a charge rule settled with this batch's rows go back to unpaid before the rows go
        // (#112); what a person attached by hand or in a check-in keeps its record. Locked in the
        // app's order, after the cards above: each transaction's row, then each bill, both in id
        // order, and only then are the occurrences read.
        for (UUID transactionId :
                new TreeSet<>(matched.stream().map(AutoMatchedLink::transactionId).toList())) {
            transactions.findByIdAndHouseholdIdForUpdate(transactionId, householdId);
        }
        for (UUID billId : new TreeSet<>(matched.stream().map(AutoMatchedLink::billId).toList())) {
            bills.findByIdAndHouseholdIdForUpdate(billId, householdId);
        }
        // Read again under the bills' locks, which every Move from Savings takes: a move recorded
        // or removed between the first read and the locks may name an account not locked first,
        // so the undo stops, writing nothing, and the person tries again (the review of f4cd4178,
        // N2). Read as values, not entities: the occurrences this transaction already holds would
        // come back as first read, hiding the move (the review of 843b446d, L2).
        if (movedMeanwhile(movesBefore, fundMovesOf(householdId, matched))) {
            throw new com.budgetowl.common.ConflictException(
                    com.budgetowl.common.ErrorCode.STALE_VERSION,
                    "a bill this import paid moved money back from savings meanwhile; try again");
        }
        for (AutoMatchedLink link : matched) {
            occurrences
                    .findByIdAndHouseholdId(link.occurrenceId(), householdId)
                    // Still this batch's row's match: another charge may have taken the occurrence
                    // since the ids were read, and that match is not this import's to undo.
                    .filter(
                            each ->
                                    each.statusSource() == StatusSource.AUTO_MATCHED
                                            && each.transactionId()
                                                    .filter(link.transactionId()::equals)
                                                    .isPresent())
                    .ifPresent(
                            occurrence -> {
                                saveUps.undoMove(actorId, householdId, occurrence);
                                occurrence.markDue();
                                occurrences.saveAndFlush(occurrence);
                            });
        }

        int deleted = 0;
        for (UUID group : written) {
            if (legs.get(group).size() == 2) {
                transfers.delete(actorId, group);
                deleted++;
            }
        }
        int split = 0;
        for (ImportPair pair : made) {
            List<Transaction> both = legs.get(pair.transferGroupId());
            if (both.size() != 2) {
                continue;
            }
            List<UUID> allocated =
                    allocations.findAllByHouseholdIdAndPairId(householdId, pair.id()).stream()
                            .map(ImportPairAllocation::allocationId)
                            .toList();
            for (Transaction leg : both) {
                if (cardsOf.containsKey(leg.accountId()) && leg.amount().signum() > 0) {
                    cards.releaseItems(householdId, leg.id(), allocated);
                }
            }
            long version = both.stream().mapToLong(Transaction::version).sum();
            transfers.split(actorId, pair.transferGroupId(), version);
            split++;
        }
        int adopted = adopter.restore(householdId, batchId);
        log.info(
                "import undone effects householdId={} importBatchId={} transfers={} pairs={}"
                        + " adopted={}",
                householdId,
                batchId,
                deleted,
                split,
                adopted);
        return new Undone(deleted, split, adopted);
    }

    /**
     * The accounts of the moves back from savings that the occurrences this import auto-matched
     * recorded (ADR-0093): locked with the cards, before the rows and the bills (H3).
     */
    private SortedSet<UUID> moveAccountsOf(UUID householdId, List<FundMoveState> moves) {
        SortedSet<UUID> found = new TreeSet<>();
        for (FundMoveState move : moves) {
            Optional.of(move)
                    .filter(FundMoveState::ownsAMove)
                    .map(FundMoveState::moveTransactionId)
                    .flatMap(leg -> transactions.findByIdAndHouseholdId(leg, householdId))
                    .flatMap(Transaction::transferGroupId)
                    .ifPresent(
                            group ->
                                    transactions
                                            .findTransferLegs(householdId, group)
                                            .forEach(leg -> found.add(leg.accountId())));
        }
        return found;
    }

    /** The move-back state of the occurrences this import auto-matched, read from the database. */
    private List<FundMoveState> fundMovesOf(UUID householdId, List<AutoMatchedLink> matched) {
        if (matched.isEmpty()) {
            return List.of();
        }
        return occurrences.findFundMoves(
                householdId,
                new TreeSet<>(matched.stream().map(AutoMatchedLink::occurrenceId).toList()));
    }

    /**
     * Whether any auto-matched occurrence's move back from savings changed between the read before
     * the locks and the read under them: recorded, removed, or replaced by another (N2, L2). Any
     * change stops the undo, including one whose accounts happen to be locked already: the
     * occurrence this transaction holds would be saved over a state it never saw.
     */
    static boolean movedMeanwhile(List<FundMoveState> before, List<FundMoveState> after) {
        return !Set.copyOf(before).equals(Set.copyOf(after));
    }
}
