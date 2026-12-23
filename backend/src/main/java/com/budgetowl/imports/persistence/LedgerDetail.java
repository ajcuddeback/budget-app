package com.budgetowl.imports.persistence;

import com.budgetowl.transaction.domain.TransactionStatus;
import java.util.UUID;

/**
 * What an import needs to know about a recorded row it may adopt: whether it has a payee, and
 * whether its date is held by something (docs/features/file-import.md rule 13).
 *
 * @param hasIdentity the row already carries a bank identity ({@code external_id})
 * @param fromAnImport the row was written by an import ({@code import_batch_id})
 * @param allocations card item allocations the row is in, as an item or as the payment
 * @param envelopeEntries envelope entries recorded against the row
 * @param metalEntries metal holding entries the row is the money of
 * @param assetSales asset sales the row is the money of
 */
public record LedgerDetail(
        UUID transactionId,
        UUID payeeId,
        String payeeName,
        TransactionStatus status,
        UUID transferGroupId,
        boolean hasIdentity,
        boolean fromAnImport,
        long allocations,
        long envelopeEntries,
        long metalEntries,
        long assetSales) {

    /**
     * Whether the bank's date may replace this row's: not a transfer leg, not a paid or part-paid
     * card item or an allocated card payment, not in an envelope (the entry would have to move with
     * it), and not in a reconciled statement period.
     */
    public boolean dateAdoptable() {
        return transferGroupId == null
                && allocations == 0
                && envelopeEntries == 0
                // A holding's entry and a sale keep their own date: the row's stays beside it.
                && metalEntries == 0
                && assetSales == 0
                && status != TransactionStatus.RECONCILED;
    }

    /**
     * Whether "Same one" may be offered: a row that already carries a bank identity, or that an
     * import wrote, is a statement line of its own and never adopts another (rule 13).
     */
    public boolean sameOffered() {
        return !hasIdentity && !fromAnImport;
    }

    /** A row's payee name is somebody's data. */
    @Override
    public String toString() {
        return "LedgerDetail[" + transactionId + "]";
    }
}
