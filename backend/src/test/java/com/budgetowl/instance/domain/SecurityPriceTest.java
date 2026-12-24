package com.budgetowl.instance.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** A ticker's closing price for a day, from the opt-in feed (V74, ADR-0071). */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class SecurityPriceTest {

    private static final LocalDate DAY = LocalDate.of(2026, 12, 23);
    private static final Instant TAKEN = Instant.parse("2026-12-23T21:00:00Z");
    private static final Instant FETCHED = Instant.parse("2026-12-24T06:00:00Z");

    @Test
    void a_price_is_kept_for_its_ticker_and_day_with_when_it_was_taken_and_fetched() {
        SecurityPrice row = SecurityPrice.of("VTI", DAY, new BigDecimal("301.5"), TAKEN, FETCHED);

        assertThat(row.symbol()).isEqualTo("VTI");
        assertThat(row.day()).isEqualTo(DAY);
        assertThat(row.price()).isEqualTo(new BigDecimal("301.5000"));
        assertThat(row.takenAt()).isEqualTo(TAKEN);
        assertThat(row.fetchedAt()).isEqualTo(FETCHED);
    }

    @ParameterizedTest
    @CsvSource({"301.12345, 301.1234", "301.12355, 301.1236", "301.12346, 301.1235"})
    void a_price_is_rounded_half_even_to_four_places(String fed, String kept) {
        SecurityPrice row = SecurityPrice.of("VTI", DAY, new BigDecimal(fed), TAKEN, FETCHED);

        assertThat(row.price()).isEqualTo(new BigDecimal(kept));
    }

    @Test
    void a_later_price_for_the_day_replaces_the_earlier_one() {
        SecurityPrice row = SecurityPrice.of("VTI", DAY, new BigDecimal("301.5"), TAKEN, TAKEN);

        row.replaceWith(new BigDecimal("302.25"), FETCHED, FETCHED.plusSeconds(5));

        assertThat(row.price()).isEqualTo(new BigDecimal("302.2500"));
        assertThat(row.takenAt()).isEqualTo(FETCHED);
        assertThat(row.fetchedAt()).isEqualTo(FETCHED.plusSeconds(5));
        assertThat(row.symbol()).isEqualTo("VTI");
    }

    @Test
    void a_price_and_both_times_are_required() {
        SecurityPrice row = SecurityPrice.of("VTI", DAY, BigDecimal.ONE, TAKEN, FETCHED);

        assertThatNullPointerException().isThrownBy(() -> row.replaceWith(null, TAKEN, FETCHED));
        assertThatNullPointerException()
                .isThrownBy(() -> row.replaceWith(BigDecimal.ONE, null, FETCHED));
        assertThatNullPointerException()
                .isThrownBy(() -> row.replaceWith(BigDecimal.ONE, TAKEN, null));
    }

    @Test
    void a_ticker_and_a_day_are_required() {
        assertThatNullPointerException()
                .isThrownBy(() -> SecurityPrice.of(null, DAY, BigDecimal.ONE, TAKEN, FETCHED));
        assertThatNullPointerException()
                .isThrownBy(() -> SecurityPrice.of("VTI", null, BigDecimal.ONE, TAKEN, FETCHED));
    }

    @Test
    void its_text_is_the_day_and_never_the_price() {
        SecurityPrice row = SecurityPrice.of("VTI", DAY, new BigDecimal("301.5"), TAKEN, FETCHED);

        assertThat(row.toString()).isEqualTo("SecurityPrice[day=2026-12-23]");
    }

    @Test
    void keys_with_the_same_ticker_and_day_are_equal_and_hash_alike() {
        SecurityPrice.Key key = new SecurityPrice.Key("VTI", DAY);
        SecurityPrice.Key same = new SecurityPrice.Key("VTI", DAY);

        assertThat(key).isEqualTo(same).hasSameHashCodeAs(same);
        assertThat(key.symbol()).isEqualTo("VTI");
        assertThat(key.day()).isEqualTo(DAY);
    }

    @Test
    void keys_differ_by_ticker_or_by_day() {
        SecurityPrice.Key key = new SecurityPrice.Key("VTI", DAY);

        assertThat(key).isNotEqualTo(new SecurityPrice.Key("BND", DAY));
        assertThat(key).isNotEqualTo(new SecurityPrice.Key("VTI", DAY.plusDays(1)));
        assertThat(key).isNotEqualTo("VTI");
        assertThat(key).isNotEqualTo(null);
    }
}
