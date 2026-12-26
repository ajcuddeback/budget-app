package com.budgetowl.ownmatch.domain;

import com.budgetowl.checkin.domain.RuleMatchKind;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.util.Objects;
import java.util.UUID;

/** How an income source's paycheck shows on the statement (#176, AG1). */
@Entity
@Table(name = "income_statement_names")
public class IncomeStatementName extends OwnStatementName {

    @Column(name = "income_source_id", nullable = false, updatable = false)
    private UUID incomeSourceId;

    /** For Hibernate and the factory. Does nothing and cannot throw. */
    protected IncomeStatementName() {
        // Hibernate.
    }

    public static IncomeStatementName of(
            UUID householdId,
            UUID incomeSourceId,
            RuleMatchKind kind,
            String text,
            UUID accountId,
            UUID createdBy) {
        IncomeStatementName name = new IncomeStatementName();
        name.fill(householdId, kind, text, accountId, createdBy);
        name.incomeSourceId = Objects.requireNonNull(incomeSourceId, "incomeSourceId");
        return name;
    }

    @Override
    public UUID ownerId() {
        return incomeSourceId;
    }
}
