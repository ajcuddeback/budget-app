package com.budgetowl.bankpair.domain;

import com.budgetowl.common.HouseholdOwned;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.util.Objects;
import java.util.UUID;

/**
 * What the person said about a synced row the matcher could not settle alone ({@code
 * bank_row_answers}, V90; ADR-0082). Either answer takes the row out of matching for good.
 */
@Entity
@Table(name = "bank_row_answers")
public class BankRowAnswer implements HouseholdOwned {

    /** The two answers that are remembered. Choosing an account is a pair, not an answer. */
    public enum Kind {
        /** "None of these": never asked about, or paired automatically, again. */
        NONE,
        /**
         * A card payment from an account Nightjar Budget doesn't track: not income, not a transfer.
         */
        OUTSIDE
    }

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "household_id", nullable = false, updatable = false)
    private UUID householdId;

    @Column(name = "transaction_id", nullable = false, updatable = false)
    private UUID transactionId;

    @Enumerated(EnumType.STRING)
    @Column(name = "answer", nullable = false, updatable = false)
    private Kind answer;

    protected BankRowAnswer() {
        // Hibernate.
    }

    public static BankRowAnswer of(UUID householdId, UUID transactionId, Kind answer) {
        BankRowAnswer made = new BankRowAnswer();
        made.householdId = Objects.requireNonNull(householdId, "householdId");
        made.transactionId = Objects.requireNonNull(transactionId, "transactionId");
        made.answer = Objects.requireNonNull(answer, "answer");
        return made;
    }

    public UUID id() {
        return id;
    }

    @Override
    public UUID householdId() {
        return householdId;
    }

    public UUID transactionId() {
        return transactionId;
    }

    public Kind answer() {
        return answer;
    }

    @Override
    public String toString() {
        return "BankRowAnswer[id=" + id + ", answer=" + answer + "]";
    }
}
