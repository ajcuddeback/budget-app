package com.budgetowl.card.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

import com.budgetowl.domain.Ids;
import java.math.BigDecimal;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class CardItemPaymentTest {

    private final UUID household = UUID.randomUUID();
    private final UUID item = UUID.randomUUID();
    private final UUID payment = UUID.randomUUID();

    @Test
    void recordsHowMuchOfOneItemOnePaymentPaid() {
        CardItemPayment paid =
                CardItemPayment.of(household, item, payment, new BigDecimal("40.00"));

        assertThat(paid.householdId()).isEqualTo(household);
        assertThat(paid.itemId()).isEqualTo(item);
        assertThat(paid.paymentId()).isEqualTo(payment);
        assertThat(paid.amount()).isEqualByComparingTo("40.00");
    }

    @Test
    void paysOnlyAPositiveAmount() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> CardItemPayment.of(household, item, payment, BigDecimal.ZERO));
        assertThatIllegalArgumentException()
                .isThrownBy(
                        () ->
                                CardItemPayment.of(
                                        household, item, payment, new BigDecimal("-1.00")));
    }

    @Test
    void needsEveryReference() {
        BigDecimal amount = BigDecimal.ONE;

        assertThatNullPointerException()
                .isThrownBy(() -> CardItemPayment.of(null, item, payment, amount));
        assertThatNullPointerException()
                .isThrownBy(() -> CardItemPayment.of(household, null, payment, amount));
        assertThatNullPointerException()
                .isThrownBy(() -> CardItemPayment.of(household, item, null, amount));
        assertThatNullPointerException()
                .isThrownBy(() -> CardItemPayment.of(household, item, payment, null));
    }

    @Test
    void isEqualOnlyByTheIdentityTheDatabaseGaveIt() {
        UUID id = UUID.randomUUID();
        CardItemPayment one =
                Ids.withId(CardItemPayment.of(household, item, payment, BigDecimal.ONE), id);
        CardItemPayment same =
                Ids.withId(CardItemPayment.of(household, item, payment, BigDecimal.TEN), id);
        CardItemPayment unsaved = CardItemPayment.of(household, item, payment, BigDecimal.ONE);

        assertThat(one).isEqualTo(same).hasSameHashCodeAs(same);
        assertThat(unsaved)
                .isNotEqualTo(CardItemPayment.of(household, item, payment, BigDecimal.ONE));
        assertThat(one).isNotEqualTo(unsaved);
        assertThat(unsaved).isEqualTo(unsaved);
    }

    @Test
    void neverPrintsTheAmount() {
        CardItemPayment paid =
                CardItemPayment.of(household, item, payment, new BigDecimal("1234.56"));

        // The amount with its decimal point: a random UUID in the same string can hold "1234"
        // (about 1 run in 65,000), but never a ".".
        assertThat(paid.toString()).doesNotContain("1234.56").doesNotContain("234.5");
    }
}
