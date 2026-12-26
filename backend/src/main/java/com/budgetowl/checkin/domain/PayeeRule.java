package com.budgetowl.checkin.domain;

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
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

/**
 * A rule (#97, docs/features/transaction-rules.md): a match on payee text, optionally an account
 * and an amount range; a category to file under and/or a payee name to use.
 *
 * <p>Two shapes share the table, because the payee rules <em>are</em> the rules (V81). One from the
 * check-in's "always file this payee here" names a {@link #payeeId} and matches that payee's
 * current name exactly; one per payee ({@code uq_payee_rules_household_payee}), and a different
 * answer replaces its category. One written on the Rules screen has a {@link #matchKind} and {@link
 * #matchText} instead.
 *
 * <p><b>Rules act on new rows from an import or a bank sync, and on past rows that still need a
 * category only when a person asks</b> (ADR-0076, amending ADR-0041). They never move money.
 */
@Entity
@Table(name = "payee_rules")
public class PayeeRule implements HouseholdOwned {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "household_id", nullable = false, updatable = false)
    private UUID householdId;

    @Column(name = "payee_id")
    private UUID payeeId;

    @Column(name = "category_id")
    private UUID categoryId;

    @Enumerated(EnumType.STRING)
    @Column(name = "match_kind")
    private RuleMatchKind matchKind;

    @Column(name = "match_text")
    private String matchText;

    @Column(name = "account_id")
    private UUID accountId;

    @Column(name = "amount_min")
    private BigDecimal amountMin;

    @Column(name = "amount_max")
    private BigDecimal amountMax;

    @Column(name = "rename_to")
    private String renameTo;

    /** Files a matching row as money moved to or from this investment (#161). */
    @Column(name = "investment_asset_id")
    private UUID investmentAssetId;

    @Column(name = "position", nullable = false)
    private int position;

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
    protected PayeeRule() {
        // Hibernate.
    }

    /** The ids have already been resolved through the household by the caller. */
    public static PayeeRule of(UUID householdId, UUID payeeId, UUID categoryId, UUID createdBy) {
        PayeeRule rule = new PayeeRule();
        rule.householdId = Objects.requireNonNull(householdId, "householdId");
        rule.payeeId = Objects.requireNonNull(payeeId, "payeeId");
        rule.fileUnder(categoryId, createdBy);
        return rule;
    }

    /**
     * A rule from the Rules screen. Every id has been resolved through the household and the text
     * checked by the caller; the database's checks are the backstop.
     */
    public static PayeeRule matching(UUID householdId, Terms terms, int position, UUID createdBy) {
        PayeeRule rule = new PayeeRule();
        rule.householdId = Objects.requireNonNull(householdId, "householdId");
        rule.replace(terms, false, createdBy);
        rule.position = position;
        return rule;
    }

    /**
     * Replaces every field, as {@code PATCH /api/rules/{id}} does.
     *
     * @param keepPayee the new match is still exactly this rule's payee, so it keeps following the
     *     payee rather than its name as text
     */
    public void replace(Terms terms, boolean keepPayee, UUID by) {
        Objects.requireNonNull(terms, "terms");
        if (keepPayee && payeeId != null) {
            this.matchKind = null;
            this.matchText = null;
        } else {
            this.payeeId = null;
            this.matchKind = Objects.requireNonNull(terms.matchKind(), "matchKind");
            this.matchText = Objects.requireNonNull(terms.matchText(), "matchText");
        }
        this.accountId = terms.accountId();
        this.amountMin = terms.amountMin();
        this.amountMax = terms.amountMax();
        this.categoryId = terms.categoryId();
        this.renameTo = terms.renameTo();
        this.investmentAssetId = terms.investmentId();
        this.createdBy = by;
    }

    /** Its place in the order: lower is tried first. */
    public void moveTo(int newPosition) {
        this.position = newPosition;
    }

    /**
     * What a rule matches and does, already checked.
     *
     * @param amountMin a size, never a sign; null for no lower end
     */
    public record Terms(
            RuleMatchKind matchKind,
            String matchText,
            UUID accountId,
            BigDecimal amountMin,
            BigDecimal amountMax,
            UUID categoryId,
            String renameTo,
            UUID investmentId) {

        /** A rule that moves no money to an investment. */
        public Terms(
                RuleMatchKind matchKind,
                String matchText,
                UUID accountId,
                BigDecimal amountMin,
                BigDecimal amountMax,
                UUID categoryId,
                String renameTo) {
            this(matchKind, matchText, accountId, amountMin, amountMax, categoryId, renameTo, null);
        }

        /** Ids only: the text is somebody's payee. */
        @Override
        public String toString() {
            return "Terms[" + matchKind + "]";
        }
    }

    /** Replaces where the payee files, as a later check-in's different answer does. */
    public void fileUnder(UUID newCategoryId, UUID by) {
        this.categoryId = Objects.requireNonNull(newCategoryId, "categoryId");
        // A category and an investment are one or the other (V89): the later answer wins.
        this.investmentAssetId = null;
        this.createdBy = by;
    }

    public UUID id() {
        return id;
    }

    @Override
    public UUID householdId() {
        return householdId;
    }

    public UUID payeeId() {
        return payeeId;
    }

    public UUID categoryId() {
        return categoryId;
    }

    /** Null for a rule that names a payee: it matches that payee's name exactly. */
    public RuleMatchKind matchKind() {
        return matchKind;
    }

    public String matchText() {
        return matchText;
    }

    public UUID accountId() {
        return accountId;
    }

    public BigDecimal amountMin() {
        return amountMin;
    }

    public BigDecimal amountMax() {
        return amountMax;
    }

    public String renameTo() {
        return renameTo;
    }

    /** The investment a matching row is filed to as money moved, or null (#161). */
    public UUID investmentAssetId() {
        return investmentAssetId;
    }

    public int position() {
        return position;
    }

    public UUID createdBy() {
        return createdBy;
    }

    public Instant createdAt() {
        return createdAt;
    }

    public long version() {
        return version;
    }

    /** Ids only: a rule is a standing map of where a household shops and how it classifies it. */
    @Override
    public String toString() {
        return "PayeeRule[id=" + id + "]";
    }
}
