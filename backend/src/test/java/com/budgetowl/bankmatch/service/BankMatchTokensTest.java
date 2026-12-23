package com.budgetowl.bankmatch.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.budgetowl.common.ConflictException;
import com.budgetowl.common.NotFoundException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class BankMatchTokensTest {

    private static final Instant NOW = Instant.parse("2026-11-03T12:00:00Z");

    private final MovingClock clock = new MovingClock();
    private final BankMatchTokens tokens = new BankMatchTokens(clock);
    private final UUID household = UUID.randomUUID();
    private final UUID row = UUID.randomUUID();

    @Test
    void reads_back_what_it_issued() {
        BankMatchTokens.Offer offer = tokens.read(household, tokens.issue(household, row, 4));

        assertThat(offer.transactionId()).isEqualTo(row);
        assertThat(offer.version()).isEqualTo(4);
    }

    @Test
    void refuses_an_expired_token_as_stale() {
        String token = tokens.issue(household, row, 0);
        clock.now = NOW.plus(BankMatchTokens.LIFETIME).plusSeconds(1);

        assertThatThrownBy(() -> tokens.read(household, token))
                .isInstanceOf(ConflictException.class);
    }

    @Test
    void refuses_an_altered_or_foreign_key_token_as_stale() {
        String token = tokens.issue(household, row, 0);
        String altered = (token.charAt(0) == 'A' ? "B" : "A") + token.substring(1);
        String otherKey = new BankMatchTokens(clock).issue(household, row, 0);

        for (String bad : new String[] {altered, otherKey, "nonsense", "", "a.b.c", "."}) {
            assertThatThrownBy(() -> tokens.read(household, bad))
                    .isInstanceOf(ConflictException.class);
        }
    }

    @Test
    void answers_another_households_token_as_not_found() {
        String token = tokens.issue(UUID.randomUUID(), row, 0);

        assertThatThrownBy(() -> tokens.read(household, token))
                .isInstanceOf(NotFoundException.class);
    }

    private static final class MovingClock extends Clock {
        private Instant now = NOW;

        @Override
        public java.time.ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(java.time.ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }
}
