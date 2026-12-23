package com.budgetowl.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import com.budgetowl.config.HealthProperties;
import com.budgetowl.instance.service.InstanceTimeZone;
import com.budgetowl.networth.service.NetWorthHistoryJob;
import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.Environment;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

/**
 * {@code GET /api/admin/health} over real HTTP against real PostgreSQL (ADR-0070).
 *
 * <p>Three things matter here: only the administrator reads it; it says what it can see and says so
 * when it cannot; and nothing in it names the machine — asserted against the response
 * <em>text</em>, because a DTO with no field for a host proves nothing about an error body or a
 * serialiser.
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class SystemHealthIT extends ApiTestBase {

    private static final String HEALTH = "/api/admin/health";
    private static final ObjectMapper JSON = JsonMapper.builder().build();

    /** An OIDC client credential typed into the console, which must never come back out. */
    private static final String TYPED_IN = "health-client-credential-nobody-sees";

    @Autowired private HealthProperties properties;
    @Autowired private Environment environment;
    @Autowired private NetWorthHistoryJob netWorthHistory;

    private Path record;

    @BeforeEach
    void noRecordYet() throws IOException {
        record = properties.backupStatusFile();
        Files.createDirectories(record.getParent());
        Files.deleteIfExists(record);
    }

    @Autowired private InstanceTimeZone timeZone;

    @AfterEach
    void removeRecordAndRestoreTheClock() throws IOException {
        Files.deleteIfExists(record);
        // The clock's zone belongs to the whole application; the tests after this one expect UTC.
        timeZone.use("UTC");
    }

    private static JsonNode json(ApiResponse response) {
        return JSON.readTree(response.body());
    }

    private void writeRecord(Instant finished, long databaseFree, long backupFree)
            throws IOException {
        Files.writeString(
                record,
                """
                # Written by deploy/backup.sh after each good backup.
                format=1
                finished_at=%s
                size_bytes=48213
                encrypted=yes
                label=
                database_disk_free_bytes=%d
                database_disk_total_bytes=1000
                backup_disk_free_bytes=%d
                backup_disk_total_bytes=1000
                """
                        .formatted(
                                finished.truncatedTo(ChronoUnit.SECONDS),
                                databaseFree,
                                backupFree));
    }

    private static List<String> warningCodes(JsonNode health) {
        List<String> codes = new ArrayList<>();
        health.get("warnings").forEach(w -> codes.add(w.get("code").asString()));
        return codes;
    }

    // ------------------------------------------------------------------------- who may read it

    @Test
    void the_administrator_reads_it_and_everybody_else_is_refused() {
        Household household = seedHousehold();
        // A SECOND owner: the seeded one is also the administrator and would pass for the wrong
        // reason (security-model.md).
        acceptInvitation(
                invite(household.owner(), "second@example.com", "OWNER"),
                "Bea",
                "bea-example-passphrase");
        ApiClient secondOwner = signIn("second@example.com", "bea-example-passphrase");

        assertThat(household.owner().get(HEALTH).status()).isEqualTo(200);
        for (ApiClient refused : List.of(secondOwner, household.member(), household.viewer())) {
            ApiResponse response = refused.get(HEALTH);
            assertThat(response.status()).isEqualTo(403);
            assertThat(response.stringField("code")).isEqualTo("not-instance-admin");
        }
        assertThat(anonymous().get(HEALTH).status()).isEqualTo(401);
        assertThat(browser().get(HEALTH).status()).isEqualTo(401);
    }

    @Test
    void a_query_string_steers_nothing() {
        Household household = seedHousehold();

        ApiResponse steered =
                household.owner().get(HEALTH + "?table=users&sql=DELETE%20FROM%20users");

        assertThat(steered.status()).isEqualTo(200);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM users", Integer.class)).isEqualTo(3);
    }

    // ----------------------------------------------------------------------------- what it says

    @Test
    void it_reports_the_server_the_schema_and_the_database() {
        Household household = seedHousehold();

        JsonNode health = json(household.owner().get(HEALTH));

        assertThat(health.get("version").asString()).isNotBlank();
        assertThat(health.get("timeZone").asString()).isEqualTo("UTC");
        assertThat(health.get("timeZoneChosen").asBoolean()).isFalse();
        assertThat(health.get("uptimeSeconds").asLong()).isNotNegative();
        assertThat(Instant.parse(health.get("checkedAt").asString()))
                .isCloseTo(Instant.now(), within(1, ChronoUnit.MINUTES));
        // Flyway's last migration, as it left it at start-up: the runtime cannot read the history.
        assertThat(health.get("schema").get("version").asString()).matches("[0-9]+");
        assertThat(health.get("schema").get("description").asString()).isNotBlank();

        JsonNode database = health.get("database");
        assertThat(database.get("sizeBytes").asLong()).isPositive();
        assertThat(database.get("postgresVersion").asString()).startsWith("16.");
        assertThat(database.get("largestTables")).hasSize(5);
        assertThat(database.get("largestTables").get(0).get("sizeBytes").asLong()).isPositive();
        List<String> counted = new ArrayList<>();
        database.get("rowCounts").forEach(c -> counted.add(c.get("table").asString()));
        assertThat(counted)
                .containsExactly(
                        "TRANSACTIONS",
                        "DEBT_PAYMENTS",
                        "NET_WORTH_POINTS",
                        "METAL_PRICE_READINGS",
                        "WEB_SESSIONS",
                        "PHONE_SIGN_INS");
        // The api cannot see the database's disk, and says so rather than guess.
        assertThat(health.get("databaseDiskVisible").asBoolean()).isFalse();
        assertThat(health.get("thresholds").get("backupStaleAfterHours").asLong()).isEqualTo(48);
        assertThat(health.get("thresholds").get("diskFreeWarningPercent").asInt()).isEqualTo(10);
    }

    @Test
    void the_counts_are_the_tables_rows() {
        Household household = seedHousehold();

        JsonNode health = json(household.owner().get(HEALTH));

        long sessions = jdbc.queryForObject("SELECT count(*) FROM spring_session", Long.class);
        for (JsonNode count : health.get("database").get("rowCounts")) {
            if ("WEB_SESSIONS".equals(count.get("table").asString())) {
                assertThat(count.get("rows").asLong()).isEqualTo(sessions).isPositive();
            }
        }
    }

    @Test
    void a_chosen_time_zone_is_named_as_chosen() {
        Household household = seedHousehold();
        long version = household.owner().get("/api/admin/settings").numberField("version");
        household
                .owner()
                .patch(
                        "/api/admin/settings",
                        "{\"timeZone\":\"Europe/London\",\"version\":%d}".formatted(version));

        JsonNode health = json(household.owner().get(HEALTH));

        assertThat(health.get("timeZone").asString()).isEqualTo("Europe/London");
        assertThat(health.get("timeZoneChosen").asBoolean()).isTrue();
    }

    @Test
    void without_a_backup_record_it_says_no_backup_record() {
        Household household = seedHousehold();

        JsonNode health = json(household.owner().get(HEALTH));

        assertThat(health.get("backup").get("state").asString()).isEqualTo("NONE");
        assertThat(health.get("backup").get("finishedAt").isNull()).isTrue();
        assertThat(warningCodes(health)).contains("NO_BACKUP_RECORD");
    }

    @Test
    void a_recent_backup_on_roomy_disks_is_reported_without_a_cue() throws IOException {
        Household household = seedHousehold();
        writeRecord(Instant.now().minus(Duration.ofHours(3)), 400, 300);

        JsonNode health = json(household.owner().get(HEALTH));

        JsonNode backup = health.get("backup");
        assertThat(backup.get("state").asString()).isEqualTo("RECORDED");
        assertThat(backup.get("sizeBytes").asLong()).isEqualTo(48213);
        assertThat(backup.get("encrypted").asBoolean()).isTrue();
        assertThat(backup.get("databaseDisk").get("freePercent").asInt()).isEqualTo(40);
        assertThat(backup.get("backupDisk").get("freePercent").asInt()).isEqualTo(30);
        assertThat(warningCodes(health))
                .doesNotContain(
                        "NO_BACKUP_RECORD", "BACKUP_OLD", "DATABASE_DISK_LOW", "BACKUP_DISK_LOW");
    }

    @Test
    void an_old_backup_and_a_full_disk_are_pointed_at() throws IOException {
        Household household = seedHousehold();
        writeRecord(Instant.now().minus(Duration.ofDays(3)), 50, 99);

        JsonNode health = json(household.owner().get(HEALTH));

        assertThat(warningCodes(health))
                .contains("BACKUP_OLD", "DATABASE_DISK_LOW", "BACKUP_DISK_LOW");
    }

    @Test
    void a_record_the_server_cannot_read_is_named_and_none_of_it_is_repeated() throws IOException {
        Household household = seedHousehold();
        String url = environment.getProperty("spring.datasource.url");
        Files.writeString(record, "format=1\nconnection=" + url + "\n");

        ApiResponse response = household.owner().get(HEALTH);

        assertThat(json(response).get("backup").get("state").asString()).isEqualTo("UNREADABLE");
        assertThat(warningCodes(json(response))).contains("BACKUP_UNREADABLE");
        assertThat(response.body()).doesNotContain(url).doesNotContain("connection");
    }

    @Test
    void every_background_job_is_listed_with_its_last_run() {
        Household household = seedHousehold();
        netWorthHistory.runDueWork();

        JsonNode health = json(household.owner().get(HEALTH));

        List<String> keys = new ArrayList<>();
        JsonNode netWorth = null;
        for (JsonNode job : health.get("jobs")) {
            keys.add(job.get("key").asString());
            if ("NET_WORTH_HISTORY".equals(job.get("key").asString())) {
                netWorth = job;
            }
        }
        assertThat(keys)
                .contains(
                        "IDEMPOTENCY_PURGE",
                        "METAL_PRICES",
                        "METAL_PRICE_COMPRESSION",
                        "NET_WORTH_HISTORY");
        assertThat(netWorth).isNotNull();
        assertThat(netWorth.get("lastResult").asString()).isEqualTo("SUCCEEDED");
        assertThat(netWorth.get("everySeconds").asLong()).isEqualTo(180);
        assertThat(netWorth.get("lastFinishedAt").asString()).isNotBlank();
    }

    // -------------------------------------------------------------------- what it never says

    @Test
    void nothing_in_it_names_the_machine_a_secret_or_anybodys_money() throws IOException {
        Household household = seedHousehold();
        createAccount(household.owner(), "Current", "4321");
        writeRecord(Instant.now(), 400, 300);
        long version = household.owner().get("/api/admin/settings").numberField("version");
        household
                .owner()
                .patch(
                        "/api/admin/settings",
                        """
                        {"oidcEnabled":true,"oidcIssuerUri":"https://login.example.com",
                         "oidcClientId":"budget-owl","oidcClientSecret":"%s","version":%d}
                        """
                                .formatted(TYPED_IN, version));

        String body = household.owner().get(HEALTH).body();

        URI database = URI.create(environment.getProperty("spring.datasource.url").substring(5));
        assertThat(body)
                .doesNotContain("jdbc:")
                .doesNotContain("postgresql://")
                .doesNotContain(database.getHost() + ":" + database.getPort())
                .doesNotContain("\"" + environment.getProperty("spring.datasource.username") + "\"")
                .doesNotContain(environment.getProperty("spring.datasource.password"))
                .doesNotContain(TYPED_IN)
                .doesNotContain(record.toString())
                .doesNotContain(record.getParent().toString())
                .doesNotContain("/var/lib")
                .doesNotContain("DB_")
                // No money and no account: storage figures only.
                .doesNotContain("Current")
                .doesNotContain("\"4321\"")
                .doesNotContain("balance")
                .doesNotContain(OWNER_EMAIL);
    }
}
