package com.budgetowl.investmove.domain;

import com.budgetowl.common.HouseholdOwned;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

/**
 * Money moved between an account and an investment ({@code investment_moves}, V89; #161, ADR-0079).
 *
 * <p>It names the ledger row that is the money and holds no amount or date of its own: they are the
 * row's, so an edit of the row is an edit of the move. A filed row is neither spending nor income
 * and needs no category; every total that sums the ledger leaves it out.
 *
 * <p>What it recorded it owns (ADR-0045): undoing a move that wrote its row (Add money, Take money
 * out) deletes the row; one that filed a row already there (typed, or from the bank) leaves the row
 * and only lets go of it. It also owns what it did to the investment's value, at most one of a
 * value entry and a cash entry ({@link ValueRule}).
 */
@Entity
@Table(name = "investment_moves")
public class InvestmentMove implements HouseholdOwned {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "household_id", nullable = false, updatable = false)
    private UUID householdId;

    @Column(name = "asset_id", nullable = false, updatable = false)
    private UUID assetId;

    @Column(name = "transaction_id", nullable = false, updatable = false)
    private UUID transactionId;

    @Enumerated(EnumType.STRING)
    @Column(name = "kind", nullable = false, updatable = false)
    private MoveKind kind;

    @Column(name = "recorded_transaction", nullable = false, updatable = false)
    private boolean recordedTransaction;

    @Enumerated(EnumType.STRING)
    @Column(name = "filed_by", nullable = false, updatable = false)
    private FiledBy filedBy;

    @Column(name = "rule_run_id", updatable = false)
    private UUID ruleRunId;

    @Column(name = "value_entry_id")
    private UUID valueEntryId;

    @Column(name = "cash_entry_id")
    private UUID cashEntryId;

    @Column(name = "created_by", updatable = false)
    private UUID createdBy;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Version
    @Column(name = "version", nullable = false)
    private long version;

    protected InvestmentMove() {
        // Hibernate.
    }

    /**
     * A move that wrote its own row, from the investment.
     *
     * @param householdId the caller's verified household; the composite foreign keys refuse any
     *     other
     */
    public static InvestmentMove recorded(
            UUID householdId, UUID assetId, UUID transactionId, MoveKind kind, UUID createdBy) {
        return of(householdId, assetId, transactionId, kind, true, FiledBy.PERSON, null, createdBy);
    }

    /** A row already in the ledger, filed by a member. */
    public static InvestmentMove filed(
            UUID householdId, UUID assetId, UUID transactionId, MoveKind kind, UUID createdBy) {
        return of(
                householdId, assetId, transactionId, kind, false, FiledBy.PERSON, null, createdBy);
    }

    /**
     * A row a rule filed: a new one on import or sync, or a past one by Apply to past rows.
     *
     * @param ruleRunId the Apply to past rows run, so its undo can take it back; null on import or
     *     sync
     */
    public static InvestmentMove byRule(
            UUID householdId, UUID assetId, UUID transactionId, MoveKind kind, UUID ruleRunId) {
        return of(householdId, assetId, transactionId, kind, false, FiledBy.RULE, ruleRunId, null);
    }

    private static InvestmentMove of(
            UUID householdId,
            UUID assetId,
            UUID transactionId,
            MoveKind kind,
            boolean recorded,
            FiledBy filedBy,
            UUID ruleRunId,
            UUID createdBy) {
        InvestmentMove move = new InvestmentMove();
        move.householdId = Objects.requireNonNull(householdId, "householdId");
        move.assetId = Objects.requireNonNull(assetId, "assetId");
        move.transactionId = Objects.requireNonNull(transactionId, "transactionId");
        move.kind = Objects.requireNonNull(kind, "kind");
        move.recordedTransaction = recorded;
        move.filedBy = Objects.requireNonNull(filedBy, "filedBy");
        move.ruleRunId = ruleRunId;
        move.createdBy = createdBy;
        return move;
    }

    /** It moved the investment's value by this entry (an investment typed by hand). */
    public void ownsValueEntry(UUID entryId) {
        this.valueEntryId = Objects.requireNonNull(entryId, "entryId");
        this.cashEntryId = null;
    }

    /** It moved the investment's cash line by this entry (an investment valued from holdings). */
    public void ownsCashEntry(UUID entryId) {
        this.cashEntryId = Objects.requireNonNull(entryId, "entryId");
        this.valueEntryId = null;
    }

    /** It no longer changes the value: the entry it owned was taken back. */
    public void releaseValueEffect() {
        this.valueEntryId = null;
        this.cashEntryId = null;
    }

    public UUID id() {
        return id;
    }

    @Override
    public UUID householdId() {
        return householdId;
    }

    public UUID assetId() {
        return assetId;
    }

    public UUID transactionId() {
        return transactionId;
    }

    public MoveKind kind() {
        return kind;
    }

    /** Whether this move wrote its row, and so undoing it deletes the row. */
    public boolean recordedTransaction() {
        return recordedTransaction;
    }

    public FiledBy filedBy() {
        return filedBy;
    }

    public Optional<UUID> ruleRunId() {
        return Optional.ofNullable(ruleRunId);
    }

    public Optional<UUID> valueEntryId() {
        return Optional.ofNullable(valueEntryId);
    }

    public Optional<UUID> cashEntryId() {
        return Optional.ofNullable(cashEntryId);
    }

    public Instant createdAt() {
        return createdAt;
    }

    public long version() {
        return version;
    }

    @Override
    public boolean equals(Object other) {
        return this == other
                || (other instanceof InvestmentMove that && id != null && id.equals(that.id));
    }

    @Override
    public int hashCode() {
        return InvestmentMove.class.hashCode();
    }

    @Override
    public String toString() {
        return "InvestmentMove[id=" + id + ", assetId=" + assetId + "]";
    }
}
