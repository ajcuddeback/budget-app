package com.budgetowl.idempotency.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class RequestFingerprintTest {

    private static final String ROUTE = "/api/goals/{id}/contributions";
    private static final Map<String, String> GOAL =
            Map.of("id", "11111111-1111-1111-1111-111111111111");

    private static byte[] bytes(String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }

    private static String of(String body) {
        return RequestFingerprint.of("POST", ROUTE, GOAL, Map.of(), bytes(body));
    }

    @Test
    void is_sixty_four_lower_case_hex_characters() {
        assertThat(of("{\"amount\":\"10.00\"}")).matches("[0-9a-f]{64}");
    }

    @Test
    void the_same_request_has_the_same_fingerprint() {
        assertThat(of("{\"amount\":\"10.00\"}")).isEqualTo(of("{\"amount\":\"10.00\"}"));
    }

    @Test
    void key_order_and_whitespace_in_the_body_do_not_matter() {
        assertThat(of("{\"amount\":\"10.00\",\"date\":\"2026-08-01\"}"))
                .isEqualTo(of("{ \"date\" : \"2026-08-01\",\n  \"amount\":\"10.00\" }"));
    }

    @Test
    void nested_objects_are_sorted_too() {
        assertThat(of("{\"a\":{\"x\":1,\"y\":2},\"b\":[{\"q\":1,\"r\":2}]}"))
                .isEqualTo(of("{\"b\":[{\"r\":2,\"q\":1}],\"a\":{\"y\":2,\"x\":1}}"));
    }

    @Test
    void array_order_does_matter() {
        assertThat(of("{\"ids\":[1,2]}")).isNotEqualTo(of("{\"ids\":[2,1]}"));
    }

    @Test
    void a_number_is_compared_by_value() {
        assertThat(of("{\"n\":1.0}")).isEqualTo(of("{\"n\":1}"));
        assertThat(of("{\"n\":0.00}")).isEqualTo(of("{\"n\":0}"));
        assertThat(of("{\"n\":100}")).isEqualTo(of("{\"n\":1e2}"));
    }

    @Test
    void a_string_amount_is_compared_exactly_as_sent() {
        assertThat(of("{\"amount\":\"10.00\"}")).isNotEqualTo(of("{\"amount\":\"10.0\"}"));
    }

    @Test
    void a_string_and_a_number_with_the_same_digits_are_different_requests() {
        assertThat(of("{\"amount\":\"10\"}")).isNotEqualTo(of("{\"amount\":10}"));
    }

    @Test
    void a_different_amount_is_a_different_request() {
        assertThat(of("{\"amount\":\"10.00\"}")).isNotEqualTo(of("{\"amount\":\"10.01\"}"));
    }

    @Test
    void a_null_field_and_an_absent_field_are_different_requests() {
        assertThat(of("{\"note\":null}")).isNotEqualTo(of("{}"));
    }

    @Test
    void a_different_method_is_a_different_request() {
        assertThat(RequestFingerprint.of("PUT", ROUTE, GOAL, Map.of(), bytes("{}")))
                .isNotEqualTo(RequestFingerprint.of("POST", ROUTE, GOAL, Map.of(), bytes("{}")));
    }

    @Test
    void a_different_route_is_a_different_request() {
        assertThat(RequestFingerprint.of("POST", "/api/transfers", GOAL, Map.of(), bytes("{}")))
                .isNotEqualTo(RequestFingerprint.of("POST", ROUTE, GOAL, Map.of(), bytes("{}")));
    }

    @Test
    void a_different_path_variable_is_a_different_request() {
        Map<String, String> other = Map.of("id", "22222222-2222-2222-2222-222222222222");

        assertThat(RequestFingerprint.of("POST", ROUTE, other, Map.of(), bytes("{}")))
                .isNotEqualTo(RequestFingerprint.of("POST", ROUTE, GOAL, Map.of(), bytes("{}")));
    }

    @Test
    void a_different_query_is_a_different_request() {
        assertThat(
                        RequestFingerprint.of(
                                "POST", ROUTE, GOAL, Map.of("a", List.of("1")), bytes("{}")))
                .isNotEqualTo(RequestFingerprint.of("POST", ROUTE, GOAL, Map.of(), bytes("{}")));
    }

    @Test
    void query_parameter_order_does_not_matter() {
        assertThat(
                        RequestFingerprint.of(
                                "POST",
                                ROUTE,
                                GOAL,
                                Map.of("a", List.of("1"), "b", List.of("2")),
                                bytes("{}")))
                .isEqualTo(
                        RequestFingerprint.of(
                                "POST",
                                ROUTE,
                                GOAL,
                                Map.of("b", List.of("2"), "a", List.of("1")),
                                bytes("{}")));
    }

    @Test
    void parts_cannot_be_shifted_into_each_other() {
        assertThat(RequestFingerprint.of("POST", "/a", Map.of("x", "bc"), Map.of(), bytes("")))
                .isNotEqualTo(
                        RequestFingerprint.of(
                                "POST", "/a", Map.of("xb", "c"), Map.of(), bytes("")));
        assertThat(RequestFingerprint.of("POST", "/ab", Map.of(), Map.of(), bytes("")))
                .isNotEqualTo(RequestFingerprint.of("POSTA", "/b", Map.of(), Map.of(), bytes("")));
    }

    @Test
    void an_empty_body_has_a_fingerprint() {
        assertThat(of("")).matches("[0-9a-f]{64}").isNotEqualTo(of("{}"));
    }

    @Test
    void a_body_that_is_not_json_is_compared_as_the_bytes_it_is() {
        assertThat(of("not json")).isEqualTo(of("not json")).isNotEqualTo(of("not  json"));
    }

    @Test
    void the_canonical_body_is_compact_and_sorted() {
        assertThat(
                        RequestFingerprint.canonicalBody(
                                bytes("{ \"b\": [1, \"x\", null, true], \"a\": 1.50 }")))
                .isEqualTo("{\"a\":1.5,\"b\":[1,\"x\",null,true]}");
    }
}
