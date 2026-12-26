package com.budgetowl.ownmatch.domain;

import com.budgetowl.checkin.domain.RuleMatchKind;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.util.Objects;
import java.util.UUID;

/** How a loan with no bill shows on the statement: its servicer's pull (#176, AG3). */
@Entity
@Table(name = "debt_statement_names")
public class DebtStatementName extends OwnStatementName {

    @Column(name = "debt_id", nullable = false, updatable = false)
    private UUID debtId;

    /** For Hibernate and the factory. Does nothing and cannot throw. */
    protected DebtStatementName() {
        // Hibernate.
    }

    public static DebtStatementName of(
            UUID householdId,
            UUID debtId,
            RuleMatchKind kind,
            String text,
            UUID accountId,
            UUID createdBy) {
        DebtStatementName name = new DebtStatementName();
        name.fill(householdId, kind, text, accountId, createdBy);
        name.debtId = Objects.requireNonNull(debtId, "debtId");
        return name;
    }

    @Override
    public UUID ownerId() {
        return debtId;
    }
}
