package com.budgetowl.transaction.domain;

import com.budgetowl.common.HouseholdOwned;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.util.UUID;
import org.hibernate.annotations.Immutable;

/**
 * A transaction as the category lines it divides into (#96), read from the view {@code
 * transaction_category_lines} (V85): an unsplit row is one line, its own category and amount, and a
 * split row is its {@link TransactionSplit}s.
 *
 * <p>Every read that groups or filters by category reads this, never {@code
 * Transaction.categoryId}, so a split is counted under each of its categories and nowhere twice.
 * Immutable: there is nothing to write here.
 */
@Entity
@Immutable
@Table(name = "transaction_category_lines")
public class TransactionCategoryLine implements HouseholdOwned {

    @Id
    @Column(name = "id")
    private UUID id;

    @Column(name = "household_id")
    private UUID householdId;

    @Column(name = "transaction_id")
    private UUID transactionId;

    @Column(name = "category_id")
    private UUID categoryId;

    @Column(name = "amount")
    private BigDecimal amount;

    protected TransactionCategoryLine() {
        // Hibernate.
    }

    @Override
    public UUID householdId() {
        return householdId;
    }
}
