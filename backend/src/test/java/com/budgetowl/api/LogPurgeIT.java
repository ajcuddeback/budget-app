package com.budgetowl.api;

import static org.assertj.core.api.Assertions.assertThat;

import com.budgetowl.common.jobs.BackgroundJobs;
import com.budgetowl.config.LogsProperties;
import com.budgetowl.logs.persistence.AppLogRepository;
import com.budgetowl.logs.persistence.LogSettingsRepository;
import com.budgetowl.logs.service.LogPurge;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.PlatformTransactionManager;

/**
 * The purge: the retention days first, then the row cap, and two instances purging at once delete
 * each row once between them and neither fails (docs/features/logs.md, Retention).
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class LogPurgeIT extends ApiTestBase {

    private static final Instant NOW = Instant.parse("2026-12-20T09:00:00Z");

    @Autowired private AppLogRepository logs;
    @Autowired private LogSettingsRepository settings;
    @Autowired private PlatformTransactionManager transactions;

    @BeforeEach
    void emptyTheLog() {
        jdbc.execute("TRUNCATE app_logs");
        jdbc.update("UPDATE log_settings SET retention_days = 14, version = 0 WHERE id = 1");
    }

    @Test
    void lines_older_than_the_retention_days_are_deleted_and_the_rest_kept() {
        rows(300, NOW.minus(Duration.ofDays(15)), "old");
        rows(200, NOW.minus(Duration.ofDays(13)), "kept");

        LogPurge.Purged purged = purge(200_000).purge();

        assertThat(purged.expired()).isEqualTo(300);
        assertThat(purged.overCap()).isZero();
        assertThat(count("old")).isZero();
        assertThat(count("kept")).isEqualTo(200);
    }

    @Test
    void a_shorter_retention_deletes_more_on_the_next_run() {
        rows(100, NOW.minus(Duration.ofDays(3)), "three days");
        rows(100, NOW.minus(Duration.ofHours(12)), "today");
        jdbc.update("UPDATE log_settings SET retention_days = 1 WHERE id = 1");

        purge(200_000).purge();

        assertThat(count("three days")).isZero();
        assertThat(count("today")).isEqualTo(100);
    }

    @Test
    void past_the_row_cap_the_oldest_go_first() {
        rows(2_500, NOW.minus(Duration.ofDays(2)), "older");
        rows(10_000, NOW.minus(Duration.ofDays(1)), "newer");

        LogPurge.Purged purged = purge(10_000).purge();

        assertThat(purged.expired()).isZero();
        assertThat(purged.overCap()).isEqualTo(2_500);
        assertThat(count("older")).isZero();
        assertThat(count("newer")).isEqualTo(10_000);
    }

    @Test
    void two_instances_purging_at_once_delete_each_line_once() throws Exception {
        rows(6_000, NOW.minus(Duration.ofDays(20)), "old");
        rows(50, NOW.minus(Duration.ofDays(1)), "kept");
        LogPurge first = purge(200_000);
        LogPurge second = purge(200_000);
        CountDownLatch go = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Callable<LogPurge.Purged> a = () -> awaitThen(go, first);
            Callable<LogPurge.Purged> b = () -> awaitThen(go, second);
            Future<LogPurge.Purged> one = pool.submit(a);
            Future<LogPurge.Purged> two = pool.submit(b);
            go.countDown();

            long deleted =
                    one.get(60, TimeUnit.SECONDS).expired()
                            + two.get(60, TimeUnit.SECONDS).expired();

            assertThat(deleted).isEqualTo(6_000);
            assertThat(count("old")).isZero();
            assertThat(count("kept")).isEqualTo(50);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void the_purge_says_what_it_did_in_the_log() {
        rows(10, NOW.minus(Duration.ofDays(30)), "old");
        try (LogCapture captured = LogCapture.at(ch.qos.logback.classic.Level.INFO)) {
            purge(200_000).purge();
            assertThat(captured.lines())
                    .anySatisfy(
                            line ->
                                    assertThat(line)
                                            .contains(
                                                    "log purge done retentionDays=14 expired=10"));
        }
    }

    private static LogPurge.Purged awaitThen(CountDownLatch go, LogPurge purge) throws Exception {
        go.await();
        return purge.purge();
    }

    /** A purge of its own, on the test's clock, registered with jobs of its own. */
    private LogPurge purge(long maxRows) {
        Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
        return new LogPurge(
                logs,
                settings,
                new LogsProperties(true, false, maxRows),
                transactions,
                clock,
                new BackgroundJobs(clock));
    }

    private void rows(int count, Instant at, String message) {
        jdbc.update(
                """
                INSERT INTO app_logs (id, logged_at, level, area, logger, thread, message)
                SELECT gen_random_uuid(), ?::timestamptz - make_interval(secs => n / 1000.0), 'INFO', 'OTHER',
                       'com.budgetowl.Probe', 'main', ?
                  FROM generate_series(1, ?::int) AS n
                """,
                Timestamp.from(at),
                message,
                count);
    }

    private long count(String message) {
        return jdbc.queryForObject(
                "SELECT count(*) FROM app_logs WHERE message = ?", Long.class, message);
    }
}
