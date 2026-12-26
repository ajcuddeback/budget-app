package com.budgetowl.notify.service;

import static org.assertj.core.api.Assertions.assertThat;

import ch.qos.logback.classic.Level;
import com.budgetowl.api.ApiResponse;
import com.budgetowl.api.LogCapture;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * A member's ntfy token, topic and webhook URL are secrets (ADR-0074), and none of them reaches the
 * log with the root logger at {@code DEBUG} (#157): not from the request body, a validation
 * failure, an unreadable body, the send, or a refused send.
 */
class NotificationLogDisclosureIT extends NotificationTestBase {

    private static final String TOPIC = "SENTINELTOPIC";
    private static final String TOKEN = "tk_SENTINELTOKEN";
    private static final String HOOK = "SENTINELHOOKPATH";

    @Test
    void noDestinationSecretReachesTheLogAtDebug() {
        Household household = seedHousehold();
        switchNotificationsOn();
        List<Integer> statuses = new ArrayList<>();
        List<String> lines;
        List<String> carrying = new ArrayList<>();
        try (LogCapture log = LogCapture.at(Level.DEBUG)) {
            statuses.add(saveNtfy(household.member(), TOPIC, TOKEN).status());
            statuses.add(test(household).status());
            resetStub();
            STUB.answer(new StubDestination.Answer(401, null, Duration.ZERO, 0));
            statuses.add(test(household).status());
            // Over-long, unreadable, and a webhook whose path and query are the secret.
            statuses.add(saveNtfy(household.member(), TOPIC, TOKEN.repeat(40)).status());
            statuses.add(
                    household
                            .member()
                            .put(
                                    "/api/notification-settings/destination",
                                    "{\"kind\":\"NTFY\",\"token\":\"" + TOKEN)
                            .status());
            statuses.add(
                    household
                            .member()
                            .put(
                                    "/api/notification-settings/destination",
                                    "{\"kind\":\"WEBHOOK\",\"webhookUrl\":\"%s/%s?key=%s\"}"
                                            .formatted(stubServer(), HOOK, TOKEN))
                            .status());
            resetStub();
            statuses.add(test(household).status());
            lines = log.lines();
            for (String secret : List.of(TOPIC, TOKEN, HOOK)) {
                carrying.addAll(log.carrying(secret));
            }
            // The stub destination is the JDK's HttpServer, inside this test, logging what it was
            // sent; a real ntfy server's log is its own. Only this application's lines count.
            carrying.removeIf(line -> line.startsWith("com.sun.net.httpserver "));
        }

        assertThat(statuses).containsExactly(200, 200, 200, 400, 400, 200, 200);
        assertThat(STUB.requests).as("the webhook was sent to").hasSize(1);
        assertThat(STUB.requests.getFirst().path()).contains(HOOK);
        assertThat(lines)
                .as("the capture is working, and sees the framework at DEBUG")
                .anyMatch(line -> line.contains("Securing PUT /api/notification-settings"));
        assertThat(carrying).as("no event may carry a destination secret").isEmpty();
    }

    private ApiResponse test(Household household) {
        return household.member().post("/api/notification-settings/test", "{}");
    }
}
