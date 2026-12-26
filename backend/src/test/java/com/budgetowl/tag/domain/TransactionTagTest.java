package com.budgetowl.tag.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

/** The link between a transaction and a tag takes its household from the tag, never a caller. */
class TransactionTagTest {

    private static final UUID TAG = UUID.fromString("00000000-0000-4000-8000-0000000000aa");
    private static final UUID HOUSEHOLD = UUID.fromString("00000000-0000-4000-8000-0000000000bb");
    private static final UUID ROW = UUID.fromString("00000000-0000-4000-8000-0000000000cc");

    @Test
    void aLinkCarriesTheTagsIdAndHouseholdAndIsNewUntilSaved() {
        TransactionTag link = TransactionTag.of(ROW, tag());

        assertThat(link.householdId()).isEqualTo(HOUSEHOLD);
        assertThat(link.getId()).isEqualTo(new TransactionTag.Key(ROW, TAG));
        assertThat(link.isNew()).isTrue();

        ReflectionTestUtils.setField(link, "createdAt", Instant.EPOCH);
        assertThat(link.isNew()).as("saved once, it is never inserted again").isFalse();
    }

    @Test
    void aLinkNeedsATransaction() {
        assertThatNullPointerException()
                .isThrownBy(() -> TransactionTag.of(null, tag()))
                .withMessage("transactionId");
    }

    @Test
    void theKeyHibernateBuildsIsEmpty() {
        assertThat(new TransactionTag.Key()).isEqualTo(new TransactionTag.Key(null, null));
    }

    private static Tag tag() {
        Tag tag = TagTest.tag();
        ReflectionTestUtils.setField(tag, "id", TAG);
        ReflectionTestUtils.setField(tag, "householdId", HOUSEHOLD);
        return tag;
    }
}
