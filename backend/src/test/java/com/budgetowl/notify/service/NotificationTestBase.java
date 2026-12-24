package com.budgetowl.notify.service;

import com.budgetowl.api.ApiClient;
import com.budgetowl.api.ApiResponse;
import com.budgetowl.api.ApiTestBase;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.test.context.TestPropertySource;

/**
 * The application over real HTTP with the notification client pointed at a stub destination on
 * loopback ({@link StubDestination#HOST}). Every other address is judged by the production rules,
 * so a test can still prove one is refused. Nothing here touches the network.
 */
@Import(NotificationTestBase.StubClient.class)
@TestPropertySource(
        properties = {
            "budgetowl.connections.key=QUJDREVGR0hJSktMTU5PUFFSU1RVVldYWVowMTIzNDU=",
            // The floor an unanswered or refused test is padded to; short, so the suite is quick.
            "budgetowl.notifications.deadline=1s",
            "spring.datasource.hikari.maximum-pool-size=8",
            "spring.datasource.hikari.minimum-idle=1"
        })
abstract class NotificationTestBase extends ApiTestBase {

    static final StubDestination STUB = startStub();

    @Autowired private NotificationTestRateLimiter testLimiter;

    @TestConfiguration
    static class StubClient {

        @Bean
        @Primary
        NotificationHttpClient stubNotificationHttpClient() {
            return STUB.client(Duration.ofSeconds(5));
        }
    }

    private static StubDestination startStub() {
        try {
            Path directory = Files.createTempDirectory("notify-stub");
            directory.toFile().deleteOnExit();
            return StubDestination.https(directory);
        } catch (Exception failed) {
            throw new IllegalStateException("the stub destination did not start", failed);
        }
    }

    @BeforeEach
    void resetStub() {
        STUB.reset();
        testLimiter.clearAll();
    }

    /** The administrator's switch, as the console flips it. */
    void switchNotificationsOn() {
        jdbc.update("UPDATE instance_settings SET notifications_enabled = true WHERE id = 1");
    }

    String stubServer() {
        return "https://" + StubDestination.HOST + ":" + STUB.port();
    }

    ApiResponse saveNtfy(ApiClient client, String topic, String token) {
        return client.put(
                "/api/notification-settings/destination",
                token == null
                        ? """
                          {"kind":"NTFY","serverUrl":"%s","topic":"%s"}
                          """
                                .formatted(stubServer(), topic)
                        : """
                          {"kind":"NTFY","serverUrl":"%s","topic":"%s","token":"%s"}
                          """
                                .formatted(stubServer(), topic, token));
    }
}
