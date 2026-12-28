package com.budgetowl.api;

import static org.assertj.core.api.Assertions.assertThat;

import com.budgetowl.common.AuditLog;
import com.budgetowl.common.jobs.BackgroundJobs;
import com.budgetowl.config.LogsProperties;
import com.budgetowl.logs.persistence.AdminAuditRepository;
import com.budgetowl.logs.persistence.AppLogRepository;
import com.budgetowl.logs.persistence.LogSettingsRepository;
import com.budgetowl.logs.service.LogPurge;
import com.budgetowl.logs.service.LogSettingsService;
import com.budgetowl.logs.service.capture.LogCaptureInstaller;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.PlatformTransactionManager;

/**
 * The audit trail cannot be silenced or erased by the person it records (ADR-0090, docs/features
 * /logs.md rule 10): with the whole app raised to Debug and then ended, and with a flood that fills
 * the row cap, the sign-in and the download are still in the stored log, and the changes to logging
 * are still listed.
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class LogAuditTrailIT extends ApiTestBase {

    @Autowired private LogCaptureInstaller capture;
    @Autowired private LogSettingsService live;
    @Autowired private AppLogRepository logs;
    @Autowired private AdminAuditRepository audit;
    @Autowired private LogSettingsRepository settings;
    @Autowired private PlatformTransactionManager transactions;

    @BeforeEach
    void emptyTheLog() {
        capture.install();
        jdbc.execute("TRUNCATE app_logs, admin_audit_events");
        jdbc.update("DELETE FROM log_levels");
        jdbc.update("UPDATE log_settings SET retention_days = 14, version = 0 WHERE id = 1");
    }

    @AfterEach
    void levelsBackToNormal() {
        jdbc.update("DELETE FROM log_levels");
        live.reconcile();
    }

    @Test
    void a_raised_level_that_ended_and_a_flood_past_the_cap_leave_the_audit_trail_whole() {
        Household household = seedHousehold();
        ApiClient admin = signIn(OWNER_EMAIL, OWNER_SECRET);

        // The administrator raises the whole app to Debug, downloads, and the level ends.
        assertThat(
                        admin.put(
                                        "/api/admin/logs/levels/APP",
                                        "{\"level\":\"DEBUG\",\"durationHours\":1}")
                                .status())
                .isEqualTo(200);
        assertThat(AuditLog.LOG.isDebugEnabled()).as("the audit trail is not raised").isFalse();
        assertThat(admin.post("/api/admin/logs/export", null).status()).isEqualTo(200);
        jdbc.update("UPDATE log_levels SET expires_at = now() - interval '1 second'");
        live.reconcile();
        assertThat(LoggerFactory.getLogger("com.budgetowl.bank.service.X").isDebugEnabled())
                .isFalse();
        assertThat(AuditLog.LOG.isInfoEnabled()).isTrue();
        awaitStored("authentication succeeded", 1);
        awaitStored("logs downloaded", 1);
        awaitStored("log level expired", 1);

        // A flood, all of it newer than the audit lines, fills the cap.
        Instant after = Instant.now().plusSeconds(1);
        jdbc.update(
                """
                INSERT INTO app_logs (id, logged_at, level, area, logger, thread, message)
                SELECT gen_random_uuid(), ?::timestamptz + make_interval(secs => n / 1000.0),
                       'WARN', 'WEB_REQUESTS', 'com.budgetowl.common.web.Flood', 'main', 'refused'
                  FROM generate_series(1, 12000) AS n
                """,
                Timestamp.from(after));
        LogPurge.Purged purged = purge(10_000).purge();

        assertThat(purged.overCap()).isPositive();
        assertThat(storedCount("authentication succeeded")).isPositive();
        assertThat(storedCount("logs downloaded")).isOne();
        assertThat(storedCount("log level changed")).isOne();
        assertThat(storedCount("log level expired")).isOne();
        assertThat(
                        jdbc.queryForList(
                                "SELECT action FROM admin_audit_events ORDER BY occurred_at",
                                String.class))
                .containsExactly("LOG_LEVEL_CHANGED", "LOGS_DOWNLOADED");
        assertThat(household.owner().get("/api/admin/logs/settings").body())
                .contains("\"action\":\"LOGS_DOWNLOADED\"", "\"action\":\"LOG_LEVEL_CHANGED\"");
    }

    @Test
    void a_sign_in_that_failed_is_on_the_audit_trail() {
        seedHousehold();

        assertThat(browser().post("/api/auth/login", loginBody("wrong-example-secret")).status())
                .isEqualTo(401);

        awaitStored("authentication failed", 1);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT logger FROM app_logs WHERE message LIKE"
                                        + " 'authentication failed%' LIMIT 1",
                                String.class))
                .isEqualTo(AuditLog.NAME);
    }

    private String loginBody(String secret) {
        return "{\"email\":\"%s\",\"password\":\"%s\"}".formatted(OWNER_EMAIL, secret);
    }

    /** A purge of its own, with a small cap, on the real clock. */
    private LogPurge purge(long maxRows) {
        Clock clock = Clock.offset(Clock.system(ZoneOffset.UTC), Duration.ofMinutes(1));
        return new LogPurge(
                logs,
                audit,
                settings,
                new LogsProperties(true, false, maxRows),
                transactions,
                clock,
                new BackgroundJobs(clock));
    }

    private long storedCount(String prefix) {
        return jdbc.queryForObject(
                "SELECT count(*) FROM app_logs WHERE logger = ? AND message LIKE ?",
                Long.class,
                AuditLog.NAME,
                prefix + "%");
    }

    /** Polls until the writer, which flushes every second, has stored the audit line. */
    private void awaitStored(String prefix, long count) {
        long deadline = System.nanoTime() + Duration.ofSeconds(15).toNanos();
        while (System.nanoTime() < deadline) {
            if (storedCount(prefix) >= count) {
                return;
            }
            try {
                Thread.sleep(200);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                return;
            }
        }
        throw new AssertionError("no stored audit line began " + prefix);
    }
}
