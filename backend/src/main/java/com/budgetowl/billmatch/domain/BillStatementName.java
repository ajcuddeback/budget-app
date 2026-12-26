package com.budgetowl.billmatch.domain;

import com.budgetowl.checkin.domain.RuleMatchKind;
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
 * How a bill shows on the statement (ADR-0083): text a row's payee contains, starts with or is,
 * ignoring case, optionally only in one account. It says which bill a row is; whether the row is
 * marked paid is decided by the amount and the date ({@link StatementMatch}).
 */
@Entity
@Table(name = "bill_statement_names")
public class BillStatementName implements HouseholdOwned {

    /** The most a bill carries, and a household. The database does not hold these. */
    public static final int MAXIMUM_PER_BILL = 10;

    public static final int MAXIMUM_PER_HOUSEHOLD = 1_000;

    /** Code points, after trimming; the database holds it too. */
    public static final int TEXT_MAX = 80;

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "household_id", nullable = false, updatable = false)
    private UUID householdId;

    @Column(name = "bill_id", nullable = false)
    private UUID billId;

    @Enumerated(EnumType.STRING)
    @Column(name = "match_kind", nullable = false)
    private RuleMatchKind matchKind;

    @Column(name = "match_text", nullable = false)
    private String matchText;

    @Column(name = "account_id")
    private UUID accountId;

    @Column(name = "charge_rule_id")
    private UUID chargeRuleId;

    @Column(name = "created_by")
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

    /** For Hibernate and the factory. Does nothing and cannot throw. */
    protected BillStatementName() {
        // Hibernate.
    }

    /**
     * The ids have already been resolved through the household by the caller, and the text trimmed
     * and checked.
     */
    public static BillStatementName of(
            UUID householdId,
            UUID billId,
            RuleMatchKind kind,
            String text,
            UUID accountId,
            UUID createdBy) {
        BillStatementName name = new BillStatementName();
        name.householdId = Objects.requireNonNull(householdId, "householdId");
        name.billId = Objects.requireNonNull(billId, "billId");
        name.matchKind = Objects.requireNonNull(kind, "kind");
        name.matchText = Objects.requireNonNull(text, "text");
        name.accountId = accountId;
        name.createdBy = createdBy;
        return name;
    }

    /** The copy a charge rule keeps of itself: is exactly its payee, in its account. */
    public static BillStatementName copyOf(
            UUID householdId,
            UUID billId,
            String payeeName,
            UUID accountId,
            UUID chargeRuleId,
            UUID createdBy) {
        BillStatementName name =
                of(householdId, billId, RuleMatchKind.EXACT, payeeName, accountId, createdBy);
        name.chargeRuleId = Objects.requireNonNull(chargeRuleId, "chargeRuleId");
        return name;
    }

    /** A charge rule now pays another bill: its copy follows it. */
    public void moveTo(UUID newBillId) {
        this.billId = Objects.requireNonNull(newBillId, "billId");
    }

    public UUID id() {
        return id;
    }

    @Override
    public UUID householdId() {
        return householdId;
    }

    public UUID billId() {
        return billId;
    }

    public RuleMatchKind matchKind() {
        return matchKind;
    }

    public String matchText() {
        return matchText;
    }

    public Optional<UUID> accountId() {
        return Optional.ofNullable(accountId);
    }

    public Optional<UUID> chargeRuleId() {
        return Optional.ofNullable(chargeRuleId);
    }

    public Instant createdAt() {
        return createdAt;
    }

    public long version() {
        return version;
    }

    /** Ids only: the text is how somebody's bill shows on their statement. */
    @Override
    public String toString() {
        return "BillStatementName[id=" + id + "]";
    }
}
