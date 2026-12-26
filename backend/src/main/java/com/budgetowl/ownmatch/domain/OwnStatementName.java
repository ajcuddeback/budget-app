package com.budgetowl.ownmatch.domain;

import com.budgetowl.checkin.domain.RuleMatchKind;
import com.budgetowl.common.HouseholdOwned;
import jakarta.persistence.Column;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.MappedSuperclass;
import jakarta.persistence.Version;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

/**
 * How a paycheck or a loan with no bill shows on the statement (#176, AG1 and AG3): text a row's
 * payee contains, starts with or is, ignoring case, optionally only in one account, as a bill's
 * statement name is (ADR-0083). It says whose row it is; the amount and the date decide whether to
 * link it or ask.
 */
@MappedSuperclass
public abstract class OwnStatementName implements HouseholdOwned {

    /** The most one source or debt carries, and a household. The database does not hold these. */
    public static final int MAXIMUM_PER_OWNER = 10;

    public static final int MAXIMUM_PER_HOUSEHOLD = 500;

    /** Code points, after trimming; the database holds it too. */
    public static final int TEXT_MAX = 80;

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "household_id", nullable = false, updatable = false)
    private UUID householdId;

    @Enumerated(EnumType.STRING)
    @Column(name = "match_kind", nullable = false)
    private RuleMatchKind matchKind;

    @Column(name = "match_text", nullable = false)
    private String matchText;

    @Column(name = "account_id")
    private UUID accountId;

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

    /** For Hibernate. Does nothing and cannot throw. */
    protected OwnStatementName() {
        // Hibernate.
    }

    /** The ids are resolved through the household by the caller; the text trimmed and checked. */
    protected final void fill(
            UUID householdId, RuleMatchKind kind, String text, UUID accountId, UUID createdBy) {
        this.householdId = Objects.requireNonNull(householdId, "householdId");
        this.matchKind = Objects.requireNonNull(kind, "kind");
        this.matchText = Objects.requireNonNull(text, "text");
        this.accountId = accountId;
        this.createdBy = createdBy;
    }

    /** The income source or debt the name belongs to. */
    public abstract UUID ownerId();

    public UUID id() {
        return id;
    }

    @Override
    public UUID householdId() {
        return householdId;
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

    public Instant createdAt() {
        return createdAt;
    }

    /** Ids only: the text is how somebody's money shows on their statement. */
    @Override
    public String toString() {
        return getClass().getSimpleName() + "[id=" + id + "]";
    }
}
