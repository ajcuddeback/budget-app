package com.budgetowl.imports.domain;

import com.budgetowl.common.HouseholdOwned;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import org.hibernate.annotations.CreationTimestamp;

/**
 * "Payments with this payee text go to that card" ({@code import_card_rules}, V52; docs/features/
 * file-import.md rule 13). <b>Only ever a pre-selection</b>: an import review shows what a rule
 * chose and the person can change it, so a rule is never applied unseen (ADR-0059).
 *
 * <p>The pattern is the normalised payee text ({@link CardPaymentText#normalise}), which is already
 * stored as a payee; nothing new about a statement is kept.
 */
@Entity
@Table(name = "import_card_rules")
public class ImportCardRule implements HouseholdOwned {

    /** The most rules one household keeps. */
    public static final int MAXIMUM_PER_HOUSEHOLD = 500;

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "household_id", nullable = false, updatable = false)
    private UUID householdId;

    @Column(name = "pattern", nullable = false, updatable = false)
    private String pattern;

    @Column(name = "card_account_id", nullable = false)
    private UUID cardAccountId;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected ImportCardRule() {
        // Hibernate.
    }

    /**
     * @param householdId the caller's verified membership's, never the request's
     * @param pattern already normalised
     */
    public static ImportCardRule of(UUID householdId, String pattern, UUID cardAccountId) {
        ImportCardRule rule = new ImportCardRule();
        rule.householdId = Objects.requireNonNull(householdId, "householdId");
        rule.pattern = Objects.requireNonNull(pattern, "pattern");
        rule.cardAccountId = Objects.requireNonNull(cardAccountId, "cardAccountId");
        return rule;
    }

    public UUID id() {
        return id;
    }

    @Override
    public UUID householdId() {
        return householdId;
    }

    public String pattern() {
        return pattern;
    }

    public UUID cardAccountId() {
        return cardAccountId;
    }

    /** The card this payee text is now remembered for. */
    public void pointAt(UUID newCardAccountId) {
        this.cardAccountId = Objects.requireNonNull(newCardAccountId, "cardAccountId");
    }

    public Instant createdAt() {
        return createdAt;
    }

    /** Ids only: the pattern is somebody's payee text. */
    @Override
    public String toString() {
        return "ImportCardRule[id=" + id + "]";
    }
}
