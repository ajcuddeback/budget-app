package com.budgetowl.idempotency.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.budgetowl.common.DomainException;
import com.budgetowl.common.ErrorCode;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class IdempotencyKeyTest {

    @Test
    void accepts_a_uuid_which_is_what_a_phone_sends() {
        String uuid = UUID.randomUUID().toString();

        assertThat(new IdempotencyKey(uuid).value()).isEqualTo(uuid);
    }

    @Test
    void accepts_the_shortest_and_the_longest_length() {
        assertThat(new IdempotencyKey("abcdefgh").value()).hasSize(8);
        assertThat(new IdempotencyKey("a".repeat(128)).value()).hasSize(128);
    }

    @Test
    void accepts_every_character_of_the_alphabet() {
        assertThat(new IdempotencyKey("AZaz09_-").value()).isEqualTo("AZaz09_-");
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "",
                "abcdefg",
                "abcdefgh!",
                "abcd efgh",
                "abcdefgh\n",
                "abcdefgh\r\nX-Injected: 1",
                "abcdefgh.",
                "abcdefgh/",
                "abcdéfgh",
                "abcdefgh;DROP",
                "abcdefgh'"
            })
    void rejects_a_value_outside_the_shape(String value) {
        assertThatThrownBy(() -> new IdempotencyKey(value))
                .isInstanceOfSatisfying(
                        DomainException.class,
                        failure ->
                                assertThat(failure.errorCode())
                                        .isEqualTo(ErrorCode.IDEMPOTENCY_KEY_INVALID));
    }

    @Test
    void rejects_one_character_past_the_maximum() {
        assertThatThrownBy(() -> new IdempotencyKey("a".repeat(129)))
                .isInstanceOf(DomainException.class);
    }

    @Test
    void rejects_null() {
        assertThatThrownBy(() -> new IdempotencyKey(null)).isInstanceOf(DomainException.class);
    }

    @Test
    void no_header_means_no_key() {
        assertThat(IdempotencyKey.fromHeader(List.of())).isEmpty();
    }

    @Test
    void one_header_value_is_the_key() {
        assertThat(IdempotencyKey.fromHeader(List.of("abcdefgh")))
                .hasValueSatisfying(key -> assertThat(key.value()).isEqualTo("abcdefgh"));
    }

    @Test
    void two_header_values_are_refused_rather_than_one_chosen() {
        assertThatThrownBy(() -> IdempotencyKey.fromHeader(List.of("abcdefgh", "ijklmnop")))
                .isInstanceOfSatisfying(
                        DomainException.class,
                        failure ->
                                assertThat(failure.errorCode())
                                        .isEqualTo(ErrorCode.IDEMPOTENCY_KEY_INVALID));
    }

    @Test
    void a_refusal_never_contains_the_value_that_was_sent() {
        String sent = "not valid!!";

        assertThatThrownBy(() -> new IdempotencyKey(sent))
                .satisfies(failure -> assertThat(failure.getMessage()).doesNotContain(sent));
    }

    @Test
    void printing_a_key_does_not_print_it() {
        assertThat(new IdempotencyKey("secret-looking-key").toString())
                .doesNotContain("secret-looking-key");
    }
}
