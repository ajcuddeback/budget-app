package com.budgetowl.household.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** The seen mark's range (#184): 1970-01-01 to the end of 9999-12-31, and nothing else stored. */
class MemberBankRowsSeenTest {

    @ParameterizedTest
    @ValueSource(
            strings = {
                "1970-01-01T00:00:00Z",
                "2026-12-27T10:00:00Z",
                "9999-12-31T00:00:00Z",
                "9999-12-31T23:59:59.999999999Z"
            })
    void takesAMarkFrom1970ToTheEndOf9999(String through) {
        assertThat(MemberBankRowsSeen.isMarkable(Instant.parse(through))).isTrue();
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "1969-12-31T23:59:59.999999999Z",
                "+10000-01-01T00:00:00Z",
                "-1000000000-01-01T00:00:00Z",
                "+1000000000-12-31T23:59:59.999999999Z"
            })
    void refusesAMarkBefore1970OrAfter9999(String through) {
        assertThat(MemberBankRowsSeen.isMarkable(Instant.parse(through))).isFalse();
    }

    @Test
    void neverHandsAMarkOutOfRangeToTheDatabase() {
        // No database: the guard must refuse before any statement is made.
        MemberBankRowsSeen seen = new MemberBankRowsSeen(null);

        assertThatThrownBy(
                        () ->
                                seen.markSeen(
                                        UUID.randomUUID(),
                                        UUID.randomUUID(),
                                        Instant.parse("+10000-01-01T00:00:00Z")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageNotContaining("10000");
    }
}
