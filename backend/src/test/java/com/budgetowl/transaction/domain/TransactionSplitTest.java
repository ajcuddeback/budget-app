package com.budgetowl.transaction.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * A split line (#96) takes its household and transaction from the transaction it divides, never
 * from a caller; and the view row every category read uses answers with its household.
 */
class TransactionSplitTest {

    private static final UUID HOUSEHOLD = UUID.fromString("00000000-0000-4000-8000-0000000000aa");
    private static final UUID ROW = UUID.fromString("00000000-0000-4000-8000-0000000000bb");
    private static final UUID CATEGORY = UUID.fromString("00000000-0000-4000-8000-0000000000cc");

    @Test
    void aLineTakesItsHouseholdAndTransactionFromTheTransaction() {
        TransactionSplit line =
                TransactionSplit.of(transaction(), 3, CATEGORY, new BigDecimal("-12.5000"));

        assertThat(line.householdId()).isEqualTo(HOUSEHOLD);
        assertThat(line.transactionId()).isEqualTo(ROW);
        assertThat(line.position()).isEqualTo(3);
        assertThat(line.categoryId()).contains(CATEGORY);
        assertThat(line.amount()).isEqualByComparingTo("-12.50");
        assertThat(line.id()).as("the database's to give").isNull();
    }

    @Test
    void aLineMayNeedACategory() {
        TransactionSplit line = TransactionSplit.of(transaction(), 0, null, BigDecimal.ONE);

        assertThat(line.categoryId()).isEmpty();
    }

    @Test
    void aSavedLineAnswersWithItsId() {
        UUID id = UUID.randomUUID();
        TransactionSplit line = TransactionSplit.of(transaction(), 0, null, BigDecimal.ONE);
        ReflectionTestUtils.setField(line, "id", id);

        assertThat(line.id()).isEqualTo(id);
    }

    @Test
    void aCategoryLineAnswersWithItsHousehold() {
        TransactionCategoryLine line = new TransactionCategoryLine();
        ReflectionTestUtils.setField(line, "householdId", HOUSEHOLD);

        assertThat(line.householdId()).isEqualTo(HOUSEHOLD);
    }

    private static Transaction transaction() {
        Transaction transaction = mock(Transaction.class);
        when(transaction.householdId()).thenReturn(HOUSEHOLD);
        when(transaction.id()).thenReturn(ROW);
        return transaction;
    }
}
