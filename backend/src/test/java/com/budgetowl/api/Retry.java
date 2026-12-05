package com.budgetowl.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import java.util.UUID;

/**
 * What a phone does on a flaky connection: send a request with an {@code Idempotency-Key}, then
 * send it again (ADR-0063).
 */
final class Retry {

    static final String HEADER = "Idempotency-Key";
    static final String REPLAYED = "Idempotent-Replayed";

    private Retry() {}

    static String newKey() {
        return UUID.randomUUID().toString();
    }

    static ApiResponse send(ApiClient client, String method, String path, String body, String key) {
        return client.send(method, path, body, Map.of(HEADER, key));
    }

    /**
     * Sends the request, then the very same request again under the same key.
     *
     * <p>Asserts what every retry-safe endpoint shares: the first answer was a success and not a
     * replay, and the second is the same status and the same body, marked as a replay.
     *
     * @return the first response, for the caller to assert on what was written
     */
    static ApiResponse twice(ApiClient client, String method, String path, String body) {
        String key = newKey();

        ApiResponse first = send(client, method, path, body, key);
        ApiResponse second = send(client, method, path, body, key);

        assertThat(first.status()).as(first.body()).isBetween(200, 299);
        assertThat(first.header(REPLAYED)).as("the first answer is not a replay").isEmpty();
        assertThat(second.status()).as(second.body()).isEqualTo(first.status());
        assertThat(second.body())
                .as("the retry gets the first answer back")
                .isEqualTo(first.body());
        assertThat(second.header(REPLAYED)).as("the retry says it is a replay").contains("true");
        return first;
    }
}
