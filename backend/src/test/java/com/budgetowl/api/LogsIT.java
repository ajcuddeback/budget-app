package com.budgetowl.api;

import static org.assertj.core.api.Assertions.assertThat;

import com.budgetowl.common.web.CorrelationIdFilter;
import com.budgetowl.logs.service.capture.LogCaptureInstaller;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * Admin → Logs over real HTTP (docs/features/logs.md): who may, what the filters accept, what a
 * download holds, the settings, and that a line logged by the server is stored redacted and found.
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class LogsIT extends ApiTestBase {

    @Autowired private LogCaptureInstaller capture;

    private final Instant now = Instant.now().truncatedTo(ChronoUnit.MICROS);

    @BeforeEach
    void emptyTheLog() {
        // This context's capture, whichever context attached one last (the suite caches several).
        capture.install();
        jdbc.execute("TRUNCATE app_logs");
        jdbc.update("DELETE FROM log_levels");
        jdbc.update("UPDATE log_settings SET retention_days = 14, version = 0 WHERE id = 1");
    }

    @AfterEach
    void levelsBackToNormal() {
        jdbc.update("DELETE FROM log_levels");
    }

    /** A list rather than a sample: a route added without adding it here is the failure mode. */
    static List<Endpoint> everyRoute() {
        return List.of(
                new Endpoint("GET", "/api/admin/logs", null),
                new Endpoint("GET", "/api/admin/logs/" + UUID.randomUUID(), null),
                new Endpoint("GET", "/api/admin/logs/export", null),
                new Endpoint("GET", "/api/admin/logs/settings", null),
                new Endpoint(
                        "PATCH",
                        "/api/admin/logs/settings",
                        "{\"retentionDays\":30,\"version\":0}"),
                new Endpoint(
                        "PUT",
                        "/api/admin/logs/levels/BANK_SYNC",
                        "{\"level\":\"DEBUG\",\"durationHours\":1}"));
    }

    // ---------------------------------------------------------------------------- who may

    @Test
    void a_household_owner_who_is_not_the_administrator_is_refused_everywhere() {
        Household household = seedHousehold();
        // A SECOND owner: the seeded one is also the administrator and would pass for the wrong
        // reason.
        acceptInvitation(
                invite(household.owner(), "second@example.com", "OWNER"),
                "Bea",
                "bea-example-passphrase");
        ApiClient secondOwner = signIn("second@example.com", "bea-example-passphrase");

        for (Endpoint endpoint : everyRoute()) {
            ApiResponse response = endpoint.callWith(secondOwner);
            assertThat(response.status()).as(endpoint.toString()).isEqualTo(403);
            assertThat(response.stringField("code")).isEqualTo("not-instance-admin");
        }
        assertThat(jdbc.queryForObject("SELECT count(*) FROM log_levels", Long.class)).isZero();
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("everyRoute")
    void a_member_and_a_viewer_are_refused_too(Endpoint endpoint) {
        Household household = seedHousehold();

        assertThat(endpoint.callWith(household.member()).status()).isEqualTo(403);
        assertThat(endpoint.callWith(household.viewer()).status()).isEqualTo(403);
    }

    @Test
    void a_phone_token_is_refused_for_anybody_but_the_administrator_and_works_for_them() {
        seedHousehold();
        ApiClient viewerPhone = mobile(VIEWER_EMAIL, VIEWER_SECRET, "Alan's phone");
        ApiClient adminPhone = mobile(OWNER_EMAIL, OWNER_SECRET, "Ada's phone");

        for (Endpoint endpoint : everyRoute()) {
            assertThat(endpoint.callWith(viewerPhone).status())
                    .as(endpoint.toString())
                    .isEqualTo(403);
        }
        assertThat(adminPhone.get("/api/admin/logs/settings").status()).isEqualTo(200);
        assertThat(adminPhone.get("/api/admin/logs").status()).isEqualTo(200);
        assertThat(
                        adminPhone
                                .put("/api/admin/logs/levels/IMPORTS", "{\"level\":\"WARN\"}")
                                .status())
                .isEqualTo(200);
    }

    @Test
    void a_write_without_the_csrf_token_is_refused() {
        Household household = seedHousehold();
        ApiClient forged = household.owner().withoutCsrfToken();

        assertThat(
                        forged.patch(
                                        "/api/admin/logs/settings",
                                        "{\"retentionDays\":30,\"version\":0}")
                                .status())
                .isEqualTo(403);
        assertThat(forged.put("/api/admin/logs/levels/APP", "{\"level\":\"DEBUG\"}").status())
                .isEqualTo(403);
        assertThat(jdbc.queryForObject("SELECT retention_days FROM log_settings", Integer.class))
                .isEqualTo(14);
    }

    // ---------------------------------------------------------------------------- reading

    @Test
    void the_list_defaults_to_the_last_14_days_newest_first() {
        Household household = seedHousehold();
        row(now.minus(Duration.ofDays(20)), "INFO", "BANK_SYNC", "too old to show", null);
        row(now.minus(Duration.ofDays(2)), "INFO", "BANK_SYNC", "two days ago", null);
        row(now.minus(Duration.ofMinutes(5)), "WARN", "IMPORTS", "five minutes ago", null);

        ApiResponse page = household.owner().get("/api/admin/logs?q=ago");

        assertThat(page.status()).isEqualTo(200);
        assertThat(page.numberField("totalElements")).isEqualTo(2);
        assertThat(page.body()).doesNotContain("too old to show");
        assertThat(page.body().indexOf("five minutes ago"))
                .isLessThan(page.body().indexOf("two days ago"));
        Instant from = Instant.parse(page.stringField("from"));
        Instant to = Instant.parse(page.stringField("to"));
        assertThat(Duration.between(from, to)).isEqualTo(Duration.ofDays(14));
    }

    @Test
    void the_level_filter_shows_that_level_and_worse() {
        Household household = seedHousehold();
        row(now.minusSeconds(30), "DEBUG", "DEBT", "probe detail", null);
        row(now.minusSeconds(20), "WARN", "DEBT", "probe warning", null);
        row(now.minusSeconds(10), "ERROR", "DEBT", "probe error", null);

        ApiResponse page = household.owner().get("/api/admin/logs?level=WARN&q=probe");

        assertThat(page.numberField("totalElements")).isEqualTo(2);
        assertThat(page.body()).contains("probe warning", "probe error").doesNotContain("detail");
    }

    @Test
    void the_area_and_time_filters_narrow_the_list() {
        Household household = seedHousehold();
        row(now.minus(Duration.ofHours(3)), "INFO", "BANK_SYNC", "sync three hours ago", null);
        row(now.minus(Duration.ofMinutes(10)), "INFO", "BANK_SYNC", "sync ten minutes ago", null);
        row(now.minus(Duration.ofMinutes(10)), "INFO", "PLANNER", "planner ten minutes ago", null);

        ApiResponse page =
                household
                        .owner()
                        .get(
                                "/api/admin/logs?area=BANK_SYNC&from="
                                        + now.minus(Duration.ofHours(1))
                                        + "&to="
                                        + now.plusSeconds(1));

        assertThat(page.numberField("totalElements")).isEqualTo(1);
        assertThat(page.body()).contains("sync ten minutes ago");
    }

    @Test
    void a_search_is_matched_as_text_never_as_a_pattern() {
        Household household = seedHousehold();
        row(now.minusSeconds(20), "INFO", "OTHER", "progress 100% done", null);
        row(now.minusSeconds(10), "INFO", "OTHER", "progress 1000 done", null);
        row(now.minusSeconds(5), "INFO", "OTHER", "file_name and filexname", null);

        ApiResponse percent = household.owner().get("/api/admin/logs?q=100%25");
        ApiResponse underscore = household.owner().get("/api/admin/logs?q=file_name");
        ApiResponse wildcard = household.owner().get("/api/admin/logs?q=%25");

        assertThat(percent.numberField("totalElements")).isEqualTo(1);
        assertThat(percent.body()).contains("100% done");
        assertThat(underscore.numberField("totalElements")).isEqualTo(1);
        assertThat(wildcard.numberField("totalElements")).isEqualTo(1);
    }

    @Test
    void the_list_is_paged_and_a_size_over_200_is_clamped() {
        Household household = seedHousehold();
        for (int i = 0; i < 205; i++) {
            row(now.minusSeconds(300 - i), "INFO", "OTHER", "paged line " + i, null);
        }

        ApiResponse clamped = household.owner().get("/api/admin/logs?q=paged&size=500");
        ApiResponse second = household.owner().get("/api/admin/logs?q=paged&size=50&page=4");
        ApiResponse past = household.owner().get("/api/admin/logs?q=paged&page=99999999");

        assertThat(clamped.numberField("size")).isEqualTo(200);
        assertThat(clamped.numberField("totalElements")).isEqualTo(205);
        assertThat(clamped.numberField("totalPages")).isEqualTo(2);
        assertThat(second.body()).contains("paged line 4\"").doesNotContain("paged line 5\"");
        assertThat(past.status()).isEqualTo(200);
        assertThat(past.body()).contains("\"content\":[]");
    }

    @Test
    void one_requests_lines_are_found_by_its_correlation_id() {
        Household household = seedHousehold();
        row(now.minusSeconds(30), "INFO", "WEB_REQUESTS", "first of the request", "abc-123");
        row(now.minusSeconds(20), "ERROR", "OTHER", "end of the request", "abc-123");
        row(now.minusSeconds(10), "INFO", "OTHER", "another request", "def-456");

        ApiResponse page = household.owner().get("/api/admin/logs?correlationId=abc-123");

        assertThat(page.numberField("totalElements")).isEqualTo(2);
        assertThat(page.body()).doesNotContain("another request");
    }

    @Test
    void an_entry_is_read_in_full_and_an_unknown_one_is_not_found() {
        Household household = seedHousehold();
        UUID id = row(now.minusSeconds(5), "ERROR", "BANK_SYNC", "with an exception", null);
        jdbc.update(
                "UPDATE app_logs SET exception = 'java.lang.IllegalStateException: boom' WHERE id = ?",
                id);

        ApiResponse entry = household.owner().get("/api/admin/logs/" + id);
        ApiResponse list = household.owner().get("/api/admin/logs?q=with%20an");
        ApiResponse missing = household.owner().get("/api/admin/logs/" + UUID.randomUUID());

        assertThat(entry.status()).isEqualTo(200);
        assertThat(entry.stringField("exception")).contains("boom");
        assertThat(entry.body()).contains("\"hasException\":true");
        // The list says there is one, and leaves it for the entry.
        assertThat(list.body()).contains("\"hasException\":true").doesNotContain("boom");
        assertThat(missing.status()).isEqualTo(404);
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "level=LOUD",
                "area=NOWHERE",
                "correlationId=has%20space",
                "correlationId=x'%3B--",
                "from=yesterday",
                "from=2026-01-01T00:00:00Z&to=2026-12-01T00:00:00Z",
                "from=2026-12-02T00:00:00Z&to=2026-12-01T00:00:00Z",
                "q=%20%20",
            })
    void a_filter_out_of_bounds_is_refused(String query) {
        Household household = seedHousehold();

        ApiResponse response = household.owner().get("/api/admin/logs?" + query);

        assertThat(response.status()).as(response.body()).isEqualTo(400);
        assertThat(response.stringField("code")).isEqualTo("validation-failed");
    }

    @Test
    void a_search_longer_than_100_characters_is_refused() {
        Household household = seedHousehold();

        assertThat(household.owner().get("/api/admin/logs?q=" + "a".repeat(101)).status())
                .isEqualTo(400);
        assertThat(household.owner().get("/api/admin/logs?q=" + "a".repeat(100)).status())
                .isEqualTo(200);
    }

    // ---------------------------------------------------------------------------- download

    @Test
    void a_download_holds_what_the_filters_show_as_text_or_json() {
        Household household = seedHousehold();
        row(now.minusSeconds(20), "WARN", "BANK_SYNC", "download me", "abc-123");
        row(now.minusSeconds(10), "INFO", "BANK_SYNC", "leave me out", null);

        ApiResponse text = household.owner().get("/api/admin/logs/export?level=WARN");
        ApiResponse json = household.owner().get("/api/admin/logs/export?level=WARN&format=JSON");

        assertThat(text.status()).isEqualTo(200);
        assertThat(text.header("Content-Type").orElseThrow()).startsWith("text/plain");
        assertThat(text.header("Content-Disposition").orElseThrow())
                .startsWith("attachment")
                .contains(".txt");
        assertThat(text.header("X-Log-Export-Truncated")).contains("false");
        assertThat(text.body())
                .contains("WARN  [BANK_SYNC]", "correlationId=abc-123", "download me")
                .doesNotContain("leave me out");
        assertThat(json.header("Content-Type").orElseThrow()).startsWith("application/json");
        assertThat(json.body()).startsWith("[").contains("\"message\":\"download me\"");
    }

    @Test
    void a_download_says_when_it_was_cut_short() {
        Household household = seedHousehold();
        jdbc.update(
                """
                INSERT INTO app_logs (id, logged_at, level, area, logger, thread, message)
                SELECT gen_random_uuid(), ?::timestamptz - make_interval(secs => n), 'INFO', 'OTHER',
                       'com.budgetowl.Probe', 'main', 'bulk ' || n
                  FROM generate_series(1, 5001) AS n
                """,
                Timestamp.from(now));

        ApiResponse text = household.owner().get("/api/admin/logs/export?q=bulk");

        assertThat(text.header("X-Log-Export-Truncated")).contains("true");
        assertThat(text.body().lines().count()).isEqualTo(5_000);
    }

    // ---------------------------------------------------------------------------- settings

    @Test
    void the_settings_start_at_14_days_and_info_everywhere() {
        Household household = seedHousehold();

        ApiResponse settings = household.owner().get("/api/admin/logs/settings");

        assertThat(settings.status()).isEqualTo(200);
        assertThat(settings.numberField("retentionDays")).isEqualTo(14);
        assertThat(settings.numberField("minRetentionDays")).isEqualTo(1);
        assertThat(settings.numberField("maxRetentionDays")).isEqualTo(90);
        assertThat(settings.numberField("defaultDebugDurationHours")).isEqualTo(24);
        assertThat(settings.body())
                .contains(
                        "\"area\":\"APP\",\"level\":\"INFO\"",
                        "\"area\":\"WEB_REQUESTS\",\"level\":\"INFO\"",
                        "\"debugDurationsHours\":[1,4,24]",
                        "\"maxRows\":200000");
        assertThat(settings.body().indexOf("\"APP\""))
                .isLessThan(settings.body().indexOf("\"BANK_SYNC\""));
    }

    @Test
    void retention_is_saved_bounded_and_refused_when_stale() {
        Household household = seedHousehold();

        ApiResponse saved =
                household
                        .owner()
                        .patch("/api/admin/logs/settings", "{\"retentionDays\":30,\"version\":0}");
        ApiResponse stale =
                household
                        .owner()
                        .patch("/api/admin/logs/settings", "{\"retentionDays\":7,\"version\":0}");
        ApiResponse tooLong =
                household
                        .owner()
                        .patch("/api/admin/logs/settings", "{\"retentionDays\":91,\"version\":1}");
        ApiResponse tooShort =
                household
                        .owner()
                        .patch("/api/admin/logs/settings", "{\"retentionDays\":0,\"version\":1}");
        ApiResponse unknown =
                household
                        .owner()
                        .patch(
                                "/api/admin/logs/settings",
                                "{\"retentionDays\":20,\"version\":1,\"maxRows\":5}");

        assertThat(saved.status()).isEqualTo(200);
        assertThat(saved.numberField("retentionDays")).isEqualTo(30);
        assertThat(saved.numberField("version")).isEqualTo(1);
        assertThat(stale.status()).isEqualTo(409);
        assertThat(stale.stringField("code")).isEqualTo("stale-version");
        assertThat(tooLong.status()).isEqualTo(400);
        assertThat(tooShort.status()).isEqualTo(400);
        assertThat(unknown.status()).isEqualTo(400);
        assertThat(jdbc.queryForObject("SELECT retention_days FROM log_settings", Integer.class))
                .isEqualTo(30);
    }

    @Test
    void a_debug_level_is_applied_stored_and_ends_by_itself() {
        Household household = seedHousehold();

        ApiResponse raised =
                household
                        .owner()
                        .put(
                                "/api/admin/logs/levels/BANK_SYNC",
                                "{\"level\":\"DEBUG\",\"durationHours\":4}");

        assertThat(raised.status()).as(raised.body()).isEqualTo(200);
        assertThat(LoggerFactory.getLogger("com.budgetowl.bank.service.X").isDebugEnabled())
                .isTrue();
        assertThat(LoggerFactory.getLogger("com.budgetowl.debt.service.X").isDebugEnabled())
                .isFalse();
        Timestamp expires =
                jdbc.queryForObject(
                        "SELECT expires_at FROM log_levels WHERE area = 'BANK_SYNC'",
                        Timestamp.class);
        assertThat(Duration.between(now, expires.toInstant()))
                .isBetween(Duration.ofHours(4).minusMinutes(1), Duration.ofHours(4).plusMinutes(1));

        ApiResponse normal =
                household.owner().put("/api/admin/logs/levels/BANK_SYNC", "{\"level\":\"INFO\"}");

        assertThat(normal.status()).isEqualTo(200);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM log_levels", Long.class)).isZero();
        assertThat(LoggerFactory.getLogger("com.budgetowl.bank.service.X").isDebugEnabled())
                .isFalse();
    }

    @Test
    void a_debug_level_without_a_duration_lasts_24_hours_and_a_quiet_one_never_ends() {
        Household household = seedHousehold();

        household.owner().put("/api/admin/logs/levels/APP", "{\"level\":\"DEBUG\"}");
        household
                .owner()
                .put("/api/admin/logs/levels/IMPORTS", "{\"level\":\"WARN\",\"durationHours\":2}");

        Timestamp app =
                jdbc.queryForObject(
                        "SELECT expires_at FROM log_levels WHERE area = 'APP'", Timestamp.class);
        assertThat(Duration.between(now, app.toInstant()))
                .isBetween(
                        Duration.ofHours(24).minusMinutes(1), Duration.ofHours(24).plusMinutes(1));
        assertThat(
                        jdbc.queryForObject(
                                "SELECT expires_at FROM log_levels WHERE area = 'IMPORTS'",
                                Timestamp.class))
                .isNull();
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "ROOT|{\"level\":\"DEBUG\"}",
                "OTHER|{\"level\":\"DEBUG\"}",
                "org.apache.hc.client5.http.wire|{\"level\":\"TRACE\"}",
                "BANK_SYNC|{\"level\":\"LOUD\"}",
                "BANK_SYNC|{\"level\":\"DEBUG\",\"durationHours\":0}",
                "BANK_SYNC|{\"level\":\"DEBUG\",\"durationHours\":73}",
                "BANK_SYNC|{}",
                "BANK_SYNC|{\"level\":\"DEBUG\",\"logger\":\"org.hibernate.SQL\"}"
            })
    void a_level_out_of_bounds_is_refused(String areaAndBody) {
        Household household = seedHousehold();
        String[] parts = areaAndBody.split("\\|", 2);

        ApiResponse response =
                household.owner().put("/api/admin/logs/levels/" + parts[0], parts[1]);

        assertThat(response.status()).as(response.body()).isIn(400, 404);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM log_levels", Long.class)).isZero();
        assertThat(LoggerFactory.getLogger("org.apache.hc.client5.http.wire").isDebugEnabled())
                .isFalse();
        assertThat(LoggerFactory.getLogger("org.hibernate.SQL").isDebugEnabled()).isFalse();
    }

    // ---------------------------------------------------------------------------- capture

    @Test
    void a_line_the_server_logs_is_stored_redacted_with_its_area() {
        Household household = seedHousehold();
        String marker = "probe-" + UUID.randomUUID().toString().substring(0, 8);

        LoggerFactory.getLogger("com.budgetowl.bank.service.LogsItProbe")
                .info(
                        "{} asked https://user:pass-example@bridge.example.org/simplefin for"
                                + " ada@example.com",
                        marker);

        ApiResponse found = awaitLine(household.owner(), marker);
        assertThat(found.body())
                .contains("https://[redacted]@bridge.example.org/simplefin", "[email]")
                .contains("\"area\":\"BANK_SYNC\"")
                .doesNotContain("pass-example")
                .doesNotContain("ada@example.com");
    }

    @Test
    void a_constraint_failure_a_library_logs_is_stored_without_the_row_it_refused() {
        Household household = seedHousehold();
        String marker = "probe-" + UUID.randomUUID().toString().substring(0, 8);
        RuntimeException refused = null;
        try {
            // A plaintext password where a hash belongs: the row PostgreSQL quotes holds it.
            jdbc.update(
                    "INSERT INTO users (id, email, display_name, password_hash)"
                            + " VALUES (gen_random_uuid(), 'grace@example.org', 'Grace Lovelace',"
                            + " 'correct horse battery staple 42')");
        } catch (RuntimeException failure) {
            refused = failure;
        }
        assertThat(refused).as("the constraint refused the row").isNotNull();

        // What Hibernate's SqlExceptionHelper and a servlet container's error log write.
        LoggerFactory.getLogger("org.hibernate.orm.jdbc.error")
                .warn("{} {}", marker, refused.getCause().getMessage());
        LoggerFactory.getLogger("org.apache.catalina.core.StandardWrapperValve")
                .error(marker + " servlet failed", refused);

        ApiResponse found = awaitLine(household.owner(), marker);
        awaitCount(household.owner(), marker, 2);
        ApiResponse list = household.owner().get("/api/admin/logs?q=" + marker);
        assertThat(list.body()).doesNotContain("horse").doesNotContain("Lovelace");
        for (String id : ids(list.body())) {
            assertThat(household.owner().get("/api/admin/logs/" + id).body())
                    .doesNotContain("horse")
                    .doesNotContain("staple")
                    .doesNotContain("Lovelace")
                    .doesNotContain("grace@example.org");
        }
        assertThat(found.status()).isEqualTo(200);
    }

    @Test
    void a_changed_level_and_retention_are_in_the_log_with_who_changed_them() {
        Household household = seedHousehold();

        household.owner().put("/api/admin/logs/levels/DEBT", "{\"level\":\"WARN\"}");
        household.owner().patch("/api/admin/logs/settings", "{\"retentionDays\":21,\"version\":0}");

        ApiResponse level = awaitLine(household.owner(), "log%20level%20changed");
        ApiResponse retention = awaitLine(household.owner(), "log%20settings%20changed");
        String adminId =
                jdbc.queryForObject(
                        "SELECT id::text FROM users WHERE email = ?", String.class, OWNER_EMAIL);
        assertThat(level.body()).contains("byUserId=" + adminId, "area=DEBT", "level=WARN");
        assertThat(retention.body()).contains("byUserId=" + adminId, "retentionDays=21");
    }

    @Test
    void an_error_responses_correlation_id_finds_that_requests_lines() {
        Household household = seedHousehold();

        ApiResponse missing = household.owner().get("/api/admin/logs/" + UUID.randomUUID());

        String id = missing.stringField("correlationId");
        assertThat(missing.header(CorrelationIdFilter.HEADER)).contains(id);
        ApiResponse lines = awaitLine(household.owner(), "request%20refused&correlationId=" + id);
        assertThat(lines.body()).contains("code=not-found", "\"correlationId\":\"" + id + "\"");
    }

    @Test
    void a_correlation_id_the_client_sends_is_never_used() {
        Household household = seedHousehold();

        ApiResponse response =
                household
                        .owner()
                        .send(
                                "GET",
                                "/api/admin/logs/" + UUID.randomUUID(),
                                null,
                                java.util.Map.of(CorrelationIdFilter.HEADER, "chosen-by-caller"));

        assertThat(response.stringField("correlationId")).isNotEqualTo("chosen-by-caller");
        assertThat(response.header(CorrelationIdFilter.HEADER).orElseThrow())
                .isNotEqualTo("chosen-by-caller");
    }

    // ---------------------------------------------------------------------------- internals

    /** Polls until the writer, which flushes every second, has stored a line matching {@code q}. */
    private ApiResponse awaitLine(ApiClient admin, String q) {
        long deadline = System.nanoTime() + Duration.ofSeconds(15).toNanos();
        ApiResponse last = null;
        while (System.nanoTime() < deadline) {
            last = admin.get("/api/admin/logs?q=" + q);
            if (last.status() == 200 && last.numberField("totalElements") > 0) {
                return last;
            }
            try {
                Thread.sleep(200);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        throw new AssertionError("no stored line matched " + q + ": " + last);
    }

    private void awaitCount(ApiClient admin, String q, long count) {
        long deadline = System.nanoTime() + Duration.ofSeconds(15).toNanos();
        while (System.nanoTime() < deadline) {
            ApiResponse page = admin.get("/api/admin/logs?q=" + q);
            if (page.status() == 200 && page.numberField("totalElements") >= count) {
                return;
            }
            try {
                Thread.sleep(200);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                return;
            }
        }
        throw new AssertionError("fewer than " + count + " lines matched " + q);
    }

    private static List<String> ids(String body) {
        java.util.regex.Matcher matcher =
                java.util.regex.Pattern.compile("\"id\":\"([0-9a-f-]{36})\"").matcher(body);
        List<String> ids = new java.util.ArrayList<>();
        while (matcher.find()) {
            ids.add(matcher.group(1));
        }
        return ids;
    }

    private UUID row(Instant at, String level, String area, String message, String correlationId) {
        UUID id = UUID.randomUUID();
        jdbc.update(
                "INSERT INTO app_logs (id, logged_at, level, area, logger, thread, message,"
                        + " correlation_id) VALUES (?, ?, ?, ?, 'com.budgetowl.Probe', 'main', ?, ?)",
                id,
                Timestamp.from(at),
                level,
                area,
                message,
                correlationId);
        return id;
    }
}
