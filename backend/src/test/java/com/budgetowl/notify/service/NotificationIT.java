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
                .contains("\"notificationsLanHosts\":[]")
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
        assertThat(seen.headers()).containsEntry("title", "Nightjar Budget");
        assertThat(seen.body())
                .isEqualTo("This is a test from Nightjar Budget. Notifications are working.");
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

        java.util.Map<String, String> expected = new java.util.LinkedHashMap<>();
        expected.put("https://127.0.0.1:" + STUB.port() + "/x", "ADDRESS_REFUSED");
        expected.put("https://169.254.169.254/latest/meta-data", "ADDRESS_REFUSED");
        expected.put("https://[::1]:" + STUB.port() + "/x", "ADDRESS_REFUSED");
        // Private and unlisted reads as unreachable, so a test cannot map internal names.
        expected.put("https://10.0.0.5:8443/hook", "UNREACHABLE");
        for (java.util.Map.Entry<String, String> entry : expected.entrySet()) {
            testLimiterReset();
            household
                    .member()
                    .put(
                            "/api/notification-settings/destination",
                            "{\"kind\":\"WEBHOOK\",\"webhookUrl\":\"%s\"}"
                                    .formatted(entry.getKey()));

            ApiResponse test = household.member().post("/api/notification-settings/test", "{}");

            assertThat(test.body())
                    .as(entry.getKey())
                    .contains("\"failure\":\"" + entry.getValue() + "\"");
        }
        assertThat(STUB.requests).isEmpty();
        assertThat(household.member().get("/api/notification-settings").body())
                .contains("\"lastFailure\":\"UNREACHABLE\"")
                .contains("\"retryAfter\":\"");
    }

    private ApiResponse listLanHosts(ApiClient owner, String json) {
        long version = owner.get("/api/admin/settings").numberField("version");
        return owner.patch(
                "/api/admin/settings",
                "{\"notificationsLanHosts\":%s,\"version\":%d}".formatted(json, version));
    }

    private ApiResponse webhookTo(ApiClient member, String url) {
        return member.put(
                "/api/notification-settings/destination",
                "{\"kind\":\"WEBHOOK\",\"webhookUrl\":\"%s\"}".formatted(url));
    }

    @Test
    void plainHttpIsRefusedUnlessTheHostAndPortAreListed() {
        Household household = seedHousehold();
        switchNotificationsOn();

        ApiResponse refused = webhookTo(household.member(), "http://192.168.1.10:8080/hook");
        ApiResponse listed = listLanHosts(household.owner(), "[\"192.168.1.10:8080\"]");
        ApiResponse allowed = webhookTo(household.member(), "http://192.168.1.10:8080/hook");
        ApiResponse otherPort = webhookTo(household.member(), "http://192.168.1.10:8081/hook");

        assertThat(refused.status()).isEqualTo(400);
        assertThat(refused.body())
                .contains("notification-destination-invalid")
                .contains("webhookUrl")
                .doesNotContain("192.168");
        assertThat(listed.body()).contains("\"notificationsLanHosts\":[\"192.168.1.10:8080\"]");
        assertThat(allowed.status()).isEqualTo(200);
        assertThat(otherPort.status()).isEqualTo(400);
    }

    @Test
    void anUnlistedPrivateHostAndASingleLabelNameAreRefused() {
        Household household = seedHousehold();
        switchNotificationsOn();
        listLanHosts(household.owner(), "[\"ntfy.lan\"]");

        ApiResponse singleLabel = webhookTo(household.member(), "https://db:8443/hook");
        webhookTo(household.member(), "https://10.0.0.7:8443/hook");
        long started = System.nanoTime();
        ApiResponse unlisted = household.member().post("/api/notification-settings/test", "{}");
        java.time.Duration took = java.time.Duration.ofNanos(System.nanoTime() - started);

        assertThat(singleLabel.status()).isEqualTo(400);
        assertThat(unlisted.body()).contains("\"failure\":\"UNREACHABLE\"");
        assertThat(took)
                .as("padded like any other unreachable test")
                .isGreaterThanOrEqualTo(java.time.Duration.ofSeconds(1));
        assertThat(STUB.requests).isEmpty();
    }

    @Test
    void theAdministratorCannotListTheDockerGatewayLoopbackOrAPublicAddress() {
        Household household = seedHousehold();

        for (String entry : new String[] {"172.17.0.1:2375", "127.0.0.1", "8.8.8.8", "localhost"}) {
            ApiResponse refused =
                    listLanHosts(household.owner(), "[\"ntfy.lan\",\"%s\"]".formatted(entry));

            assertThat(refused.status()).as(entry).isEqualTo(400);
            assertThat(refused.body()).contains("notificationsLanHosts").doesNotContain(entry);
        }
    }

    @Test
    void onlyTheAdministratorListsHomeNetworkHosts() {
        Household household = seedHousehold();
        long version = household.owner().get("/api/admin/settings").numberField("version");

        ApiResponse member =
                household
                        .member()
                        .patch(
                                "/api/admin/settings",
                                "{\"notificationsLanHosts\":[\"ntfy.lan\"],\"version\":%d}"
                                        .formatted(version));

        assertThat(member.status()).isEqualTo(403);
    }

    @Test
    void aSavedTokenIsNeverKeptFromHttpsToHttpOnTheSameHostAndPort() {
        Household household = seedHousehold();
        switchNotificationsOn();
        listLanHosts(household.owner(), "[\"192.168.1.10:8443\"]");
        household
                .member()
                .put(
                        "/api/notification-settings/destination",
                        "{\"kind\":\"NTFY\",\"serverUrl\":\"https://192.168.1.10:8443\","
                                + "\"topic\":\"a\",\"token\":\"tk_SENTINEL\"}");

        ApiResponse downgraded =
                household
                        .member()
                        .put(
                                "/api/notification-settings/destination",
                                "{\"kind\":\"NTFY\",\"serverUrl\":\"http://192.168.1.10:8443\","
                                        + "\"topic\":\"a\",\"keepToken\":true}");

        assertThat(downgraded.status()).isEqualTo(422);
        assertThat(downgraded.body()).contains("notification-token-host-changed");
    }

    @Test
    void anUnreachableTestAlsoTakesTheFullDeadline() throws Exception {
        Household household = seedHousehold();
        switchNotificationsOn();
        int closed;
        try (java.net.ServerSocket socket =
                new java.net.ServerSocket(0, 1, java.net.InetAddress.getLoopbackAddress())) {
            closed = socket.getLocalPort();
        }
        household
                .member()
                .put(
                        "/api/notification-settings/destination",
                        "{\"kind\":\"NTFY\",\"serverUrl\":\"https://%s:%d\",\"topic\":\"b\"}"
                                .formatted(StubDestination.HOST, closed));

        long started = System.nanoTime();
        ApiResponse test = household.member().post("/api/notification-settings/test", "{}");
        java.time.Duration took = java.time.Duration.ofNanos(System.nanoTime() - started);

        assertThat(test.body()).contains("\"failure\":\"UNREACHABLE\"");
        assertThat(took).isGreaterThanOrEqualTo(java.time.Duration.ofSeconds(1));
    }

    @Test
    void takingAnEntryOffTheListRefusesTheSavedDestinationAtTheNextSend() {
        Household household = seedHousehold();
        switchNotificationsOn();
        listLanHosts(household.owner(), "[\"192.168.1.10:8080\"]");
        assertThat(webhookTo(household.member(), "http://192.168.1.10:8080/hook").status())
                .isEqualTo(200);

        listLanHosts(household.owner(), "[]");
        ApiResponse test = household.member().post("/api/notification-settings/test", "{}");

        assertThat(test.body()).contains("\"failure\":\"ADDRESS_REFUSED\"");
    }

    @Test
    void onlyTheAdministratorIsShownTheList() {
        Household household = seedHousehold();
        switchNotificationsOn();
        listLanHosts(household.owner(), "[\"ntfy.lan\"]");

        assertThat(household.owner().get("/api/notification-settings").body())
                .contains("\"lanHosts\":[\"ntfy.lan\"]");
        assertThat(household.member().get("/api/notification-settings").body())
                .contains("\"lanHosts\":[]")
                .doesNotContain("ntfy.lan");
        assertThat(household.viewer().get("/api/notification-settings").body())
                .doesNotContain("ntfy.lan");
    }

    @Test
    void theAdministratorListsHostsOverTheBearerTransportToo() {
        seedHousehold();
        ApiClient phone = mobile(OWNER_EMAIL, OWNER_SECRET, "Ada's phone");
        long version = phone.get("/api/admin/settings").numberField("version");

        ApiResponse listed =
                phone.patch(
                        "/api/admin/settings",
                        "{\"notificationsLanHosts\":[\"ntfy.lan:2586\"],\"version\":%d}"
                                .formatted(version));

        assertThat(listed.status()).isEqualTo(200);
        assertThat(listed.body()).contains("\"notificationsLanHosts\":[\"ntfy.lan:2586\"]");
    }

    @Test
    void anUnansweredOrRefusedTestAlwaysTakesTheFullDeadline() {
        Household household = seedHousehold();
        switchNotificationsOn();
        saveNtfy(household.member(), "budget", null);
        STUB.answer(new StubDestination.Answer(401, null, java.time.Duration.ZERO, 0));

        long started = System.nanoTime();
        ApiResponse test = household.member().post("/api/notification-settings/test", "{}");
        java.time.Duration took = java.time.Duration.ofNanos(System.nanoTime() - started);

        assertThat(test.body()).contains("\"failure\":\"REJECTED\"");
        assertThat(took).isGreaterThanOrEqualTo(java.time.Duration.ofSeconds(1));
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
