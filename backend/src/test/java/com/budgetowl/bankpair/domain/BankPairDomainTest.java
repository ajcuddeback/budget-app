package com.budgetowl.bankpair.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class BankPairDomainTest {

    private static final UUID HOUSEHOLD = UUID.randomUUID();
    private static final Instant FIRST = Instant.parse("2026-11-03T10:00:00Z");
    private static final Instant LATER = Instant.parse("2026-11-04T10:00:00Z");

    @Test
    void aPairIsTwoDifferentRowsAndRemembersWhoMadeIt() {
        UUID out = UUID.randomUUID();
        UUID in = UUID.randomUUID();
        UUID group = UUID.randomUUID();

        BankAutoPair pair = BankAutoPair.of(HOUSEHOLD, group, out, in, true);

        assertThat(pair.householdId()).isEqualTo(HOUSEHOLD);
        assertThat(pair.transferGroupId()).isEqualTo(group);
        assertThat(pair.outTransactionId()).isEqualTo(out);
        assertThat(pair.inTransactionId()).isEqualTo(in);
        assertThat(pair.chosen()).isTrue();
        assertThat(pair.dismissedAt()).isEmpty();
        assertThat(pair.undoneAt()).isEmpty();
        assertThat(pair.toString()).startsWith("BankAutoPair[id=");
        assertThatThrownBy(() -> BankAutoPair.of(HOUSEHOLD, group, out, out, false))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> BankAutoPair.of(null, group, out, in, false))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    void dismissingAndUndoingKeepTheFirstTime() {
        BankAutoPair pair =
                BankAutoPair.of(
                        HOUSEHOLD, UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), false);

        pair.dismiss(FIRST);
        pair.dismiss(LATER);
        pair.undo(FIRST);
        pair.undo(LATER);

        assertThat(pair.dismissedAt()).contains(FIRST);
        assertThat(pair.undoneAt()).contains(FIRST);
        assertThatThrownBy(
                        () ->
                                BankAutoPair.of(
                                                HOUSEHOLD,
                                                UUID.randomUUID(),
                                                UUID.randomUUID(),
                                                UUID.randomUUID(),
                                                false)
                                        .dismiss(null))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    void anAnswerAndAnAllocationNameTheirRow() {
        UUID row = UUID.randomUUID();
        BankRowAnswer answer = BankRowAnswer.of(HOUSEHOLD, row, BankRowAnswer.Kind.OUTSIDE);
        assertThat(answer.transactionId()).isEqualTo(row);
        assertThat(answer.answer()).isEqualTo(BankRowAnswer.Kind.OUTSIDE);
        assertThat(answer.householdId()).isEqualTo(HOUSEHOLD);
        assertThat(answer.toString()).contains("OUTSIDE").doesNotContain(row.toString());

        UUID allocation = UUID.randomUUID();
        com.budgetowl.card.domain.CardSettlementAllocation made =
                com.budgetowl.card.domain.CardSettlementAllocation.of(
                        HOUSEHOLD, UUID.randomUUID(), allocation);
        assertThat(made.allocationId()).isEqualTo(allocation);
        assertThat(made.householdId()).isEqualTo(HOUSEHOLD);
        assertThatThrownBy(() -> BankRowAnswer.of(HOUSEHOLD, row, null))
                .isInstanceOf(NullPointerException.class);
    }
}
