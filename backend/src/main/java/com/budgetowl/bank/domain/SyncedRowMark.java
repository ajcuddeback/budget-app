package com.budgetowl.bank.domain;

import com.budgetowl.common.HouseholdOwned;
import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.io.Serializable;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import org.hibernate.annotations.Immutable;

/**
 * A provider row a sync processed (rule 21), read only so the ledger can ask which of its rows a
 * sync <em>wrote</em>, and when (#184, rule 33d): a row adopted by Same one carries the bank's
 * identity too, but was typed by a person, so it is never New. {@code BankFeedStore} writes these.
 */
@Entity
@Immutable
@Table(name = "bank_seen_transactions")
public class SyncedRowMark implements HouseholdOwned {

    /** The table's own key. */
    @Embeddable
    public static class Key implements Serializable {

        @Column(name = "household_id", nullable = false)
        private UUID householdId;

        @Column(name = "provider_account_hash", nullable = false)
        private String providerAccountHash;

        @Column(name = "provider_txn_hash", nullable = false)
        private String providerTxnHash;

        protected Key() {
            // Hibernate.
        }

        @Override
        public boolean equals(Object other) {
            return other instanceof Key key
                    && Objects.equals(householdId, key.householdId)
                    && Objects.equals(providerAccountHash, key.providerAccountHash)
                    && Objects.equals(providerTxnHash, key.providerTxnHash);
        }

        @Override
        public int hashCode() {
            return Objects.hash(householdId, providerAccountHash, providerTxnHash);
        }
    }

    @EmbeddedId private Key key;

    @Column(name = "household_id", nullable = false, insertable = false, updatable = false)
    private UUID householdId;

    @Column(name = "transaction_id", insertable = false, updatable = false)
    private UUID transactionId;

    @Column(name = "written", nullable = false, insertable = false, updatable = false)
    private boolean written;

    @Column(name = "created_at", nullable = false, insertable = false, updatable = false)
    private Instant createdAt;

    protected SyncedRowMark() {
        // Hibernate.
    }

    @Override
    public UUID householdId() {
        return householdId;
    }

    @Override
    public String toString() {
        return "SyncedRowMark[redacted]";
    }
}
