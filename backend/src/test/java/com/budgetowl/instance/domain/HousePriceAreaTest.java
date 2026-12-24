package com.budgetowl.instance.domain;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

/** The shape of each area's place ids, as V77's checks have it (ADR-0072). */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class HousePriceAreaTest {

    @ParameterizedTest
    @ValueSource(strings = {"CA", "DC", "TX"})
    void a_state_is_its_two_letter_postal_code(String placeId) {
        assertThat(HousePriceArea.STATE.isPlaceId(placeId)).isTrue();
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"ca", "C", "CAL", "12", "12345", " CA"})
    void anything_else_is_not_a_state(String placeId) {
        assertThat(HousePriceArea.STATE.isPlaceId(placeId)).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {"31080", "00001", "99999"})
    void a_metro_area_is_its_five_digit_code(String placeId) {
        assertThat(HousePriceArea.METRO.isPlaceId(placeId)).isTrue();
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"3108", "310800", "CA", "3108A", "31080\n"})
    void anything_else_is_not_a_metro_area(String placeId) {
        assertThat(HousePriceArea.METRO.isPlaceId(placeId)).isFalse();
    }
}
