package com.budgetowl.imports.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import com.budgetowl.transaction.domain.TransactionStatus;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class LedgerDetailTest {

    private static final UUID ROW = UUID.fromString("00000000-0000-0000-0000-00000000000a");
    private static final UUID PAYEE = UUID.fromString("00000000-0000-0000-0000-00000000000b");
    private static final UUID TRANSFER = UUID.fromString("00000000-0000-0000-0000-00000000000c");

    @Test
    void aPlainRowTakesTheBanksDateAndGivesItBack() {
        LedgerDetail row = aRow().build();

        assertThat(row.dateAdoptable()).isTrue();
        assertThat(row.dateRestorable()).isTrue();
    }

    @Test
    void aTransferLegKeepsItsDate() {
        LedgerDetail row = aRow().transfer(TRANSFER).build();

        assertThat(row.dateAdoptable()).isFalse();
        assertThat(row.dateRestorable()).isFalse();
    }

    @Test
    void aRowInACardAllocationKeepsItsDate() {
        LedgerDetail row = aRow().allocations(1).build();

        assertThat(row.dateAdoptable()).isFalse();
        assertThat(row.dateRestorable()).isFalse();
    }

    @Test
    void aRowInAnEnvelopeKeepsItsDate() {
        LedgerDetail row = aRow().envelopeEntries(1).build();

        assertThat(row.dateAdoptable()).isFalse();
        assertThat(row.dateRestorable()).isFalse();
    }

    @Test
    void aReconciledRowKeepsItsDate() {
        LedgerDetail row = aRow().status(TransactionStatus.RECONCILED).build();

        assertThat(row.dateAdoptable()).isFalse();
        assertThat(row.dateRestorable()).isFalse();
    }

    @Test
    void aClearedRowStillTakesTheBanksDate() {
        LedgerDetail row = aRow().status(TransactionStatus.CLEARED).build();

        assertThat(row.dateAdoptable()).isTrue();
    }

    @Test
    void aMetalHoldingsRowKeepsItsDateButAnUndoMayStillPutItBack() {
        LedgerDetail row = aRow().metalEntries(1).build();

        assertThat(row.dateAdoptable()).isFalse();
        assertThat(row.dateRestorable()).isTrue();
    }

    @Test
    void anAssetSalesRowKeepsItsDateButAnUndoMayStillPutItBack() {
        LedgerDetail row = aRow().assetSales(1).build();

        assertThat(row.dateAdoptable()).isFalse();
        assertThat(row.dateRestorable()).isTrue();
    }

    @Test
    void sameOneIsOfferedOnlyForARowWithNoBankIdentityAndNoImport() {
        assertThat(aRow().build().sameOffered()).isTrue();
        assertThat(aRow().hasIdentity().build().sameOffered()).isFalse();
        assertThat(aRow().fromAnImport().build().sameOffered()).isFalse();
    }

    @Test
    void printsNoPayeeName() {
        LedgerDetail row = aRow().build();

        assertThat(row).hasToString("LedgerDetail[" + ROW + "]");
    }

    private static Builder aRow() {
        return new Builder();
    }

    private static final class Builder {
        private TransactionStatus status = TransactionStatus.PENDING;
        private UUID transferGroupId;
        private boolean hasIdentity;
        private boolean fromAnImport;
        private long allocations;
        private long envelopeEntries;
        private long metalEntries;
        private long assetSales;

        Builder status(TransactionStatus value) {
            this.status = value;
            return this;
        }

        Builder transfer(UUID value) {
            this.transferGroupId = value;
            return this;
        }

        Builder hasIdentity() {
            this.hasIdentity = true;
            return this;
        }

        Builder fromAnImport() {
            this.fromAnImport = true;
            return this;
        }

        Builder allocations(long value) {
            this.allocations = value;
            return this;
        }

        Builder envelopeEntries(long value) {
            this.envelopeEntries = value;
            return this;
        }

        Builder metalEntries(long value) {
            this.metalEntries = value;
            return this;
        }

        Builder assetSales(long value) {
            this.assetSales = value;
            return this;
        }

        LedgerDetail build() {
            return new LedgerDetail(
                    ROW,
                    PAYEE,
                    "Corner Shop",
                    status,
                    transferGroupId,
                    hasIdentity,
                    fromAnImport,
                    allocations,
                    envelopeEntries,
                    metalEntries,
                    assetSales);
        }
    }
}
