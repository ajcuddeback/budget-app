package com.budgetowl.notify.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.budgetowl.api.ApiClient;
import com.budgetowl.api.ApiResponse;
import org.junit.jupiter.api.Test;

/** The member's notification settings over HTTP (docs/features/notifications.md). */
class NotificationIT extends NotificationTestBase {

    private static final String TOPIC = "SENTINELTOPIC";
    private static final String TOKEN = "tk_SENTINELTOKEN";

    @Test
    void anUnauthenticatedCallerGets401OnEveryRoute() {
        ApiClient stranger = browser();

        assertThat(stranger.get("/api/notification-settings").status()).isEqualTo(401);
        assertThat(stranger.patch("/api/notification-settings", "{\"version\":0}").status())
                .isEqualTo(401);
        assertThat(stranger.put("/api/notification-settings/destination", "{}").status())
                .isEqualTo(401);
        assertThat(stranger.delete("/api/notification-settings/destination").status())
                .isEqualTo(401);
        assertThat(stranger.post("/api/notification-settings/test", "{}").status()).isEqualTo(401);
    }

    @Test
    void offUntilTheAdministratorSwitchesItOn() {
        Household household = seedHousehold();

        ApiResponse read = household.member().get("/api/notification-settings");
        ApiResponse save = saveNtfy(household.member(), TOPIC, null);

        assertThat(read.status()).isEqualTo(200);
        assertThat(read.body()).contains("\"available\":false").contains("\"destination\":null");
        assertThat(save.status()).isEqualTo(422);
        assertThat(save.body()).contains("notifications-off");
        assertThat(STUB.requests).isEmpty();
    }

    @Test
    void theAdministratorSwitchesItOnInTheConsole() {
        Household household = seedHousehold();
        long version = household.owner().get("/api/admin/settings").numberField("version");

        ApiResponse on =
                household
                        .owner()
                        .patch(
                                "/api/admin/settings",
                                "{\"notificationsEnabled\":true,\"version\":%d}"
                                        .formatted(version));

        assertThat(on.status()).isEqualTo(200);
        assertThat(on.body())
                .contains("\"notificationsEnabled\":true")
                .contains("\"notificationsLanAllowed\":false")
                .contains("\"notificationsConfigured\":true");
        assertThat(household.member().get("/api/notification-settings").body())
                .contains("\"available\":true");
    }

    @Test
    void aViewerMaySetUpTheirOwnAndNeverSeesTheUrlTopicOrTokenAgain() {
        Household household = seedHousehold();
        switchNotificationsOn();

        ApiResponse saved = saveNtfy(household.viewer(), TOPIC, TOKEN);
        ApiResponse read = household.viewer().get("/api/notification-settings");

        assertThat(saved.status()).isEqualTo(200);
        for (ApiResponse response : new ApiResponse[] {saved, read}) {
            assertThat(response.body())
                    .contains("\"kind\":\"NTFY\"")
                    .contains("\"host\":\"" + StubDestination.HOST + ":" + STUB.port() + "\"")
                    .contains("\"tokenSaved\":true")
                    .doesNotContain(TOPIC)
                    .doesNotContain("SENTINELTOKEN");
        }
        assertThat(read.body()).contains("\"billsDue\":true").contains("\"systemHealth\":false");
    }

    @Test
    void theDestinationIsStoredOnlySealed() {
        Household household = seedHousehold();
        switchNotificationsOn();

        saveNtfy(household.member(), TOPIC, TOKEN);

        String row =
                jdbc.queryForObject(
                        "SELECT row_to_json(s)::text FROM notification_settings s", String.class);
        assertThat(row).doesNotContain(TOPIC).doesNotContain("SENTINELTOKEN");
    }

    @Test
    void oneMembersSettingsAreInvisibleToAnother() {
        Household household = seedHousehold();
        switchNotificationsOn();

        saveNtfy(household.member(), TOPIC, TOKEN);

        assertThat(household.viewer().get("/api/notification-settings").body())
                .contains("\"destination\":null");
        assertThat(household.owner().post("/api/notification-settings/test", "{}").status())
                .as("nothing to test: the owner has no destination of their own")
                .isEqualTo(409);
    }

    @Test
    void sendATestDeliversToTheDestinationWithTheTokenAndNoHouseholdData() {
        Household household = seedHousehold();
        switchNotificationsOn();
        saveNtfy(household.member(), TOPIC, TOKEN);

        ApiResponse test = household.member().post("/api/notification-settings/test", "{}");

        assertThat(test.status()).isEqualTo(200);
        assertThat(test.body()).contains("\"delivered\":true");
        StubDestination.Seen seen = STUB.requests.getFirst();
        assertThat(seen.path()).isEqualTo("/" + TOPIC);
        assertThat(seen.headers()).containsEntry("authorization", "Bearer " + TOKEN);
        assertThat(seen.headers()).containsEntry("title", "Budget Owl");
        assertThat(seen.body())
                .isEqualTo("This is a test from Budget Owl. Notifications are working.");
        assertThat(household.member().get("/api/notification-settings").body())
                .contains("\"lastSuccessAt\":\"");
    }

    @Test
    void aWebhookGetsJson() {
        Household household = seedHousehold();
        switchNotificationsOn();
        household
                .member()
                .put(
                        "/api/notification-settings/destination",
                        "{\"kind\":\"WEBHOOK\",\"webhookUrl\":\"%s/hook?key=abc\"}"
                                .formatted(stubServer()));

        household.member().post("/api/notification-settings/test", "{}");

        StubDestination.Seen seen = STUB.requests.getFirst();
        assertThat(seen.path()).isEqualTo("/hook?key=abc");
        assertThat(seen.headers().get("content-type")).startsWith("application/json");
        assertThat(seen.body())
                .contains("\"source\":\"budget-owl\"")
                .contains("\"event\":\"TEST\"")
                .doesNotContain("authorization");
    }

    @Test
    void aSecondTestWithinTenSecondsIsRateLimited() {
        Household household = seedHousehold();
        switchNotificationsOn();
        saveNtfy(household.member(), TOPIC, null);

        household.member().post("/api/notification-settings/test", "{}");
        ApiResponse second = household.member().post("/api/notification-settings/test", "{}");

        assertThat(second.status()).isEqualTo(429);
        assertThat(STUB.requests).hasSize(1);
    }

    @Test
    void aWebhookOnLoopbackOrMetadataOrThePrivateNetworkIsRefusedAndNothingIsSent() {
        Household household = seedHousehold();
        switchNotificationsOn();

        for (String url :
                new String[] {
                    "https://127.0.0.1:" + STUB.port() + "/x",
                    "https://169.254.169.254/latest/meta-data",
                    "https://10.0.0.5:8443/hook",
                    "https://[::1]:" + STUB.port() + "/x"
                }) {
            testLimiterReset();
            household
                    .member()
                    .put(
                            "/api/notification-settings/destination",
                            "{\"kind\":\"WEBHOOK\",\"webhookUrl\":\"%s\"}".formatted(url));

            ApiResponse test = household.member().post("/api/notification-settings/test", "{}");

            assertThat(test.body()).as(url).contains("\"failure\":\"ADDRESS_REFUSED\"");
        }
        assertThat(STUB.requests).isEmpty();
        assertThat(household.member().get("/api/notification-settings").body())
                .contains("\"lastFailure\":\"ADDRESS_REFUSED\"")
                .contains("\"retryAfter\":\"");
    }

    @Test
    void plainHttpIsRefusedUnlessTheHomeNetworkIsAllowed() {
        Household household = seedHousehold();
        switchNotificationsOn();

        ApiResponse refused =
                household
                        .member()
                        .put(
                                "/api/notification-settings/destination",
                                "{\"kind\":\"NTFY\",\"serverUrl\":\"http://192.168.1.10\","
                                        + "\"topic\":\"a\"}");
        jdbc.update("UPDATE instance_settings SET notifications_lan_allowed = true WHERE id = 1");
        ApiResponse allowed =
                household
                        .member()
                        .put(
                                "/api/notification-settings/destination",
                                "{\"kind\":\"NTFY\",\"serverUrl\":\"http://192.168.1.10\","
                                        + "\"topic\":\"a\"}");

        assertThat(refused.status()).isEqualTo(400);
        assertThat(refused.body())
                .contains("notification-destination-invalid")
                .contains("serverUrl")
                .doesNotContain("192.168");
        assertThat(allowed.status()).isEqualTo(200);
    }

    @Test
    void aSavedTokenIsKeptOnlyForTheSameServer() {
        Household household = seedHousehold();
        switchNotificationsOn();
        saveNtfy(household.member(), TOPIC, TOKEN);

        ApiResponse sameServer =
                household
                        .member()
                        .put(
                                "/api/notification-settings/destination",
                                "{\"kind\":\"NTFY\",\"serverUrl\":\"%s\",\"topic\":\"other\","
                                                .formatted(stubServer())
                                        + "\"keepToken\":true}");
        ApiResponse elsewhere =
                household
                        .member()
                        .put(
                                "/api/notification-settings/destination",
                                "{\"kind\":\"NTFY\",\"serverUrl\":\"https://evil.example.org\","
                                        + "\"topic\":\"other\",\"keepToken\":true}");

        assertThat(sameServer.status()).isEqualTo(200);
        assertThat(sameServer.body()).contains("\"tokenSaved\":true");
        assertThat(elsewhere.status()).isEqualTo(422);
        assertThat(elsewhere.body()).contains("notification-token-host-changed");
    }

    @Test
    void invalidInputNamesTheFieldAndNeverRepeatsTheValue() {
        Household household = seedHousehold();
        switchNotificationsOn();

        ApiResponse badTopic =
                household
                        .member()
                        .put(
                                "/api/notification-settings/destination",
                                "{\"kind\":\"NTFY\",\"serverUrl\":\"%s\",\"topic\":\"no/SENTINEL\"}"
                                        .formatted(stubServer()));
        ApiResponse badKind =
                household
                        .member()
                        .put("/api/notification-settings/destination", "{\"kind\":\"EMAIL\"}");
        ApiResponse badLead =
                household
                        .member()
                        .patch("/api/notification-settings", "{\"leadDays\":2,\"version\":0}");

        assertThat(badTopic.status()).isEqualTo(400);
        assertThat(badTopic.body()).contains("topic").doesNotContain("SENTINEL");
        assertThat(badKind.status()).isEqualTo(400);
        assertThat(badLead.status()).isEqualTo(400);
    }

    @Test
    void onlyTheAdministratorMaySubscribeToSystemHealth() {
        Household household = seedHousehold();
        switchNotificationsOn();
        saveNtfy(household.member(), TOPIC, null);
        long version = household.member().get("/api/notification-settings").numberField("version");

        ApiResponse member =
                household
                        .member()
                        .patch(
                                "/api/notification-settings",
                                "{\"systemHealth\":true,\"version\":%d}".formatted(version));
        saveNtfy(household.owner(), TOPIC, null);
        ApiResponse administrator =
                household
                        .owner()
                        .patch(
                                "/api/notification-settings",
                                "{\"systemHealth\":true,\"includeDetails\":true,\"leadDays\":3,"
                                        + "\"version\":%d}"
                                                .formatted(
                                                        household
                                                                .owner()
                                                                .get("/api/notification-settings")
                                                                .numberField("version")));

        assertThat(member.status()).isEqualTo(403);
        assertThat(member.body()).contains("not-instance-admin");
        assertThat(administrator.status()).isEqualTo(200);
        assertThat(administrator.body())
                .contains("\"systemHealth\":true")
                .contains("\"includeDetails\":true")
                .contains("\"leadDays\":3");
    }

    @Test
    void aStaleVersionIsAConflict() {
        Household household = seedHousehold();
        switchNotificationsOn();
        saveNtfy(household.member(), TOPIC, null);

        ApiResponse stale =
                household
                        .member()
                        .patch("/api/notification-settings", "{\"billsDue\":false,\"version\":99}");

        assertThat(stale.status()).isEqualTo(409);
    }

    @Test
    void removingTheDestinationForgetsItAndIsAllowedWithTheSwitchOff() {
        Household household = seedHousehold();
        switchNotificationsOn();
        saveNtfy(household.member(), TOPIC, TOKEN);
        jdbc.update("UPDATE instance_settings SET notifications_enabled = false WHERE id = 1");

        ApiResponse removed = household.member().delete("/api/notification-settings/destination");

        assertThat(removed.status()).isEqualTo(200);
        assertThat(removed.body()).contains("\"destination\":null");
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM notification_settings"
                                        + " WHERE target_secret IS NOT NULL OR token_secret IS NOT NULL",
                                Integer.class))
                .isZero();
    }

    @Test
    void aMissingCsrfTokenIsRefused() {
        Household household = seedHousehold();
        switchNotificationsOn();

        ApiResponse forged = saveNtfy(household.member().withoutCsrfToken(), TOPIC, null);

        assertThat(forged.status()).isEqualTo(403);
    }

    @Test
    void theBearerTransportBehavesAsTheSessionDoes() {
        seedHousehold();
        switchNotificationsOn();
        ApiClient phone = mobile(VIEWER_EMAIL, VIEWER_SECRET, "Alan's phone");

        ApiResponse saved = saveNtfy(phone, TOPIC, null);
        ApiResponse read = phone.get("/api/notification-settings");

        assertThat(saved.status()).isEqualTo(200);
        assertThat(read.body()).contains("\"kind\":\"NTFY\"");
    }

    private void testLimiterReset() {
        resetStub();
    }
}
