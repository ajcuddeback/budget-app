package com.budgetowl.imports.service;

import com.budgetowl.imports.domain.ImportAdoption;
import com.budgetowl.imports.persistence.ImportAdoptionRepository;
import com.budgetowl.imports.persistence.ImportLedgerRepository;
import com.budgetowl.imports.persistence.LedgerDetail;
import com.budgetowl.imports.service.Classified.LikelyMatch;
import com.budgetowl.transaction.domain.Transaction;
import com.budgetowl.transaction.domain.TransactionStatus;
import com.budgetowl.transaction.persistence.TransactionRepository;
import com.budgetowl.transaction.service.TransactionSplits;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * "Same one": a recorded row adopts the bank's line, and undoing the import gives it back
 * (docs/features/file-import.md rule 13, ADR-0059).
 *
 * <p><b>What it takes from the line</b>: the {@code external_id} (so the next import of the
 * statement finds a tier-1 duplicate), {@code CLEARED} (unless the row is already cleared or
 * reconciled), the bank's date unless something holds the row's date ({@link
 * LedgerDetail#dateAdoptable}), and the payee only when the row has none. <b>Nothing else
 * moves</b>: category, note, envelope, bill, debt payment, goal and card links all stay.
 *
 * <p>Always inside the commit's own transaction, with the row's lock held by the caller. What is
 * adopted is the row the server matched, read again here under that lock; if it is no longer what
 * the preview showed, nothing is written and the commit is stale.
 */
@Service
public class ImportAdopter {

    private static final Logger log = LoggerFactory.getLogger(ImportAdopter.class);

    private final TransactionRepository transactions;
    private final ImportLedgerRepository ledger;
    private final ImportAdoptionRepository adoptions;
    private final TransactionSplits held;

    public ImportAdopter(
            TransactionRepository transactions,
            ImportLedgerRepository ledger,
            ImportAdoptionRepository adoptions,
            TransactionSplits held) {
        this.held = held;
        this.transactions = transactions;
        this.ledger = ledger;
        this.adoptions = adoptions;
    }

    /**
     * @param recorded the matched row, locked by the caller
     * @param now what the row is now, read after the lock
     * @param payeeIds the payees the commit made or found, by the line's payee text
     * @throws com.budgetowl.common.ConflictException {@code import-preview-stale} when the row is
     *     no longer what the preview matched
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void adopt(
            UUID householdId,
            UUID batchId,
            Transaction recorded,
            LedgerDetail now,
            Classified line,
            Map<String, UUID> payeeIds) {
        LikelyMatch asked = line.likelyMatch();
        if (asked == null
                || now == null
                || !asked.sameOffered()
                || !now.sameOffered()
                || recorded.externalId().isPresent()
                || recorded.importBatchId().isPresent()
                || recorded.amount().compareTo(line.row().amount()) != 0
                || !recorded.date().equals(asked.date())
                || now.dateAdoptable() != asked.adoptable().date()
                || (now.payeeId() == null && now.transferGroupId() == null)
                        != asked.adoptable().payee()) {
            throw ImportWriter.stale();
        }
        // A row a debt payment names keeps its month (#170): the payment's interest month and its
        // planned extra's. Within the month the statement's day is taken as for any row.
        LocalDate statementDate = line.row().date();
        boolean keepsMonth =
                !YearMonth.from(statementDate).equals(YearMonth.from(recorded.date()))
                        && held.paysADebt(recorded);
        Previous previous =
                take(
                        recorded,
                        now,
                        line.externalId(),
                        keepsMonth ? recorded.date() : statementDate,
                        line.row().payee() == null ? null : payeeIds.get(line.row().payee()));
        if (previous == null) {
            throw ImportWriter.stale();
        }
        adoptions.save(
                ImportAdoption.of(
                        householdId,
                        batchId,
                        recorded.id(),
                        previous.date(),
                        previous.payeeId(),
                        previous.status(),
                        recorded.date(),
                        recorded.payeeId().orElse(null),
                        recorded.status()));
        log.info(
                "import adopted householdId={} importBatchId={} transactionId={}",
                householdId,
                batchId,
                recorded.id());
    }

    /** What a row was before it took a bank line. */
    public record Previous(LocalDate date, UUID payeeId, TransactionStatus status) {}

    /**
     * What "Same one" does to the recorded row, for every source of bank lines (file import and a
     * bank sync's question). The caller holds the row's lock and has checked that the row is the
     * one the person was shown and may be adopted.
     *
     * @param payeeId the bank's payee, used only when the row has none and is not a transfer leg
     * @return what the row was, or null when it already has a bank identity and nothing changed
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public Previous take(
            Transaction recorded,
            LedgerDetail now,
            String externalId,
            LocalDate bankDate,
            UUID payeeId) {
        if (ledger.adoptExternalId(recorded.householdId(), recorded.id(), externalId) != 1) {
            return null;
        }
        Previous previous =
                new Previous(recorded.date(), recorded.payeeId().orElse(null), recorded.status());
        if (now.dateAdoptable() && !bankDate.equals(recorded.date())) {
            recorded.on(bankDate);
        }
        // A transfer has no payee (ck_transactions_transfer_has_no_payee), whatever the line says.
        if (previous.payeeId() == null && now.transferGroupId() == null && payeeId != null) {
            recorded.payTo(payeeId);
        }
        if (recorded.status() == TransactionStatus.PENDING) {
            recorded.markAs(TransactionStatus.CLEARED);
        }
        transactions.saveAndFlush(recorded);
        return previous;
    }

    /**
     * Undo: gives every row the batch adopted back what it was. Only what the import set is
     * restored — a date, payee or status somebody changed since stays as they left it — and the row
     * loses the bank's identity, so the statement offers it again.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public int restore(UUID householdId, UUID batchId) {
        List<ImportAdoption> taken =
                adoptions.findAllByHouseholdIdAndBatchIdOrderByTransactionIdAsc(
                        householdId, batchId);
        int restored = 0;
        for (ImportAdoption adoption : taken) {
            Transaction row =
                    transactions
                            .findByIdAndHouseholdIdForUpdate(adoption.transactionId(), householdId)
                            .orElse(null);
            if (row == null) {
                continue;
            }
            ledger.releaseExternalId(householdId, row.id());
            // Read under the lock, as it is now. A row something holds the date of since (an
            // envelope entry, a transfer, a paid card item, a reconciled period) keeps its date:
            // moving it here would bypass what keeps those in step, so it is left alone.
            boolean dateFree =
                    ledger.details(householdId, List.of(row.id())).stream()
                            .findFirst()
                            .map(LedgerDetail::dateRestorable)
                            .orElse(false);
            if (dateFree && row.date().equals(adoption.adoptedDate())) {
                row.on(adoption.previousDate());
            }
            if (adoption.adoptedPayeeId() != null
                    && row.payeeId().filter(adoption.adoptedPayeeId()::equals).isPresent()) {
                row.payTo(adoption.previousPayeeId());
            }
            if (row.status() == adoption.adoptedStatus()) {
                row.markAs(adoption.previousStatus());
            }
            transactions.saveAndFlush(row);
            restored++;
        }
        return restored;
    }
}
