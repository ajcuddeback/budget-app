package com.budgetowl.imports.service;

import com.budgetowl.account.domain.Account;
import com.budgetowl.account.persistence.AccountRepository;
import com.budgetowl.common.NotFoundException;
import com.budgetowl.common.web.PageResponse;
import com.budgetowl.household.domain.HouseholdMember;
import com.budgetowl.household.service.MembershipService;
import com.budgetowl.imports.domain.ImportBatch;
import com.budgetowl.imports.persistence.ImportAdoptionRepository;
import com.budgetowl.imports.persistence.ImportBatchRepository;
import com.budgetowl.imports.persistence.ImportLedgerRepository;
import com.budgetowl.imports.persistence.ImportPairRepository;
import com.budgetowl.investmove.service.InvestmentMoveService;
import com.budgetowl.networth.service.NetWorthHistoryChanged;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The imports a household has made, and undoing one (decision 5).
 *
 * <p>Every read is open to any member; undo needs {@code OWNER} or {@code MEMBER}, checked before
 * the batch is looked up. Another household's batch is a {@code 404}, the same answer as one that
 * never existed.
 */
@Service
public class ImportHistoryService {

    private static final Logger log = LoggerFactory.getLogger(ImportHistoryService.class);

    private final ImportBatchRepository batches;
    private final ImportLedgerRepository ledger;
    private final AccountRepository accounts;
    private final MembershipService memberships;
    private final ApplicationEventPublisher events;
    private final ImportUndoEffects undoEffects;
    private final InvestmentMoveService investmentMoves;
    private final ImportAdoptionRepository adoptions;
    private final ImportPairRepository pairs;

    public ImportHistoryService(
            ImportBatchRepository batches,
            ImportLedgerRepository ledger,
            AccountRepository accounts,
            MembershipService memberships,
            ApplicationEventPublisher events,
            ImportUndoEffects undoEffects,
            ImportAdoptionRepository adoptions,
            ImportPairRepository pairs,
            InvestmentMoveService investmentMoves) {
        this.batches = batches;
        this.ledger = ledger;
        this.accounts = accounts;
        this.memberships = memberships;
        this.events = events;
        this.undoEffects = undoEffects;
        this.investmentMoves = investmentMoves;
        this.adoptions = adoptions;
        this.pairs = pairs;
    }

    /** A page of history, newest first. */
    public record HistoryPage(
            List<ImportBatchView> content,
            int page,
            int size,
            long totalElements,
            int totalPages) {}

    /**
     * @param accountId null for every account; otherwise it must be this household's
     */
    @Transactional(readOnly = true)
    public HistoryPage list(UUID actorId, UUID accountId, int page, int size) {
        HouseholdMember membership = memberships.requireMembership(actorId);
        UUID householdId = membership.household().id();
        if (accountId != null) {
            requireAccount(accountId, householdId);
        }
        Page<ImportBatch> found =
                batches.findHistory(householdId, accountId, PageResponse.request(page, size));
        Map<UUID, Account> named = new HashMap<>();
        List<ImportBatchView> views =
                found.getContent().stream()
                        .map(
                                batch ->
                                        view(
                                                batch,
                                                named.computeIfAbsent(
                                                        batch.accountId(),
                                                        id -> requireAccount(id, householdId)),
                                                false))
                        .toList();
        return new HistoryPage(
                views,
                found.getNumber(),
                found.getSize(),
                found.getTotalElements(),
                found.getTotalPages());
    }

    @Transactional(readOnly = true)
    public ImportBatchView get(UUID actorId, UUID batchId) {
        HouseholdMember membership = memberships.requireMembership(actorId);
        UUID householdId = membership.household().id();
        ImportBatch batch = requireBatch(batchId, householdId);
        return view(batch, requireAccount(batch.accountId(), householdId), false);
    }

    /**
     * Undo: removes the batch's rows that are not transfer legs, and the batch, in one transaction.
     * A row since paired into a transfer stays — removing one leg would leave money that left one
     * account and arrived nowhere — and loses its link to the batch. Links from a bill occurrence,
     * envelope entry or debt payment to a removed row are cleared by their own foreign keys, which
     * is what the confirmation tells the person before they agree.
     */
    @Transactional
    public void undo(UUID actorId, UUID batchId) {
        HouseholdMember membership = memberships.requireWriteAccess(actorId);
        UUID householdId = membership.household().id();
        // The batch first, locked: an undo and a retried commit of it queue here.
        ImportBatch batch =
                batches.findByIdAndHouseholdIdForUpdate(batchId, householdId)
                        .orElseThrow(() -> new NotFoundException("no such import"));
        // The investments its rows are filed to (#161), before undoEffects takes any account:
        // asset, then account, then row, as every writer takes them (ADR-0079).
        investmentMoves.holdForImportUndo(householdId, batch.id());
        // What the import did beyond inserting rows (rule 13): the card transfers it wrote, the
        // pairs it made, the rows it adopted. Before its own rows go, because a pair's bank row is
        // an ordinary row again only once the pair is split.
        undoEffects.undo(actorId, householdId, batch.id());
        // A rule may have filed rows as money moved (#161): what each did to an investment's value
        // goes before the rows, which take the moves with them.
        investmentMoves.beforeRowsRemoved(
                householdId, ledger.findRemovableIds(householdId, batch.id()));
        int removed = ledger.deleteRemovable(householdId, batch.id());
        // A bulk delete never reaches the session, so nothing watching the flush sees it
        // (NetWorthHistoryWatch): the days those rows were dated on are rebuilt because this says
        // so.
        if (removed > 0) {
            events.publishEvent(NetWorthHistoryChanged.everything(householdId));
        }
        // The bulk delete cleared the persistence context, so the batch is read again before it is
        // removed rather than removed as a detached copy.
        batches.delete(requireBatch(batchId, householdId));
        log.info(
                "import undone householdId={} importBatchId={} accountId={} byUserId={} removed={}",
                householdId,
                batch.id(),
                batch.accountId(),
                actorId,
                removed);
    }

    /** The batch a retried commit already wrote, if this digest names one for this account. */
    @Transactional
    public Optional<ImportBatchView> alreadyWritten(
            UUID householdId, Account account, String previewDigest) {
        // Locked (not read-only: FOR UPDATE is refused there), so a retry waits for an undo.
        return batches.findByHouseholdIdAndPreviewDigestForUpdate(householdId, previewDigest)
                .filter(batch -> batch.accountId().equals(account.id()))
                .map(batch -> view(batch, account, false));
    }

    @Transactional(readOnly = true)
    public ImportBatchView view(ImportBatch batch, Account account, boolean created) {
        return new ImportBatchView(
                batch.id(),
                account.id(),
                account.name(),
                batch.format(),
                batch.counts(),
                batch.importedBy().orElse(null),
                batch.createdAt(),
                ledger.countRemovable(batch.householdId(), batch.id()),
                adoptions.countByHouseholdIdAndBatchId(batch.householdId(), batch.id()),
                pairs.countByHouseholdIdAndBatchId(batch.householdId(), batch.id())
                        + ledger.findWrittenTransfers(batch.householdId(), batch.id()).size(),
                created);
    }

    private ImportBatch requireBatch(UUID batchId, UUID householdId) {
        return batches.findByIdAndHouseholdId(batchId, householdId)
                .orElseThrow(() -> new NotFoundException("no such import"));
    }

    private Account requireAccount(UUID accountId, UUID householdId) {
        return accounts.findByIdAndHouseholdId(accountId, householdId)
                .orElseThrow(() -> new NotFoundException("no such account"));
    }
}
