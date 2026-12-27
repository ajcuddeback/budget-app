package com.budgetowl.logs.service.capture;

import static org.assertj.core.api.Assertions.assertThat;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.spi.LoggingEvent;
import ch.qos.logback.classic.util.LogbackMDCAdapter;
import com.budgetowl.common.AuditLog;
import com.budgetowl.logs.domain.CorrelationIds;
import com.budgetowl.logs.domain.LogArea;
import com.budgetowl.logs.domain.LogRow;
import com.budgetowl.logs.domain.Severity;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;

/** Batching, the caps, dropping under load and redaction (docs/features/logs.md rule 3). */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class DatabaseLogAppenderTest {

    private final LoggerContext context = withMdc(new LoggerContext());
    private final Logger logger = context.getLogger("com.budgetowl.bank.service.BankSyncWriter");
    private final List<List<LogRow>> batches = Collections.synchronizedList(new ArrayList<>());
    private final AtomicLong now = new AtomicLong(0);
    private DatabaseLogAppender appender;

    /** A bare context has no MDC adapter, which the application's own always has. */
    private static LoggerContext withMdc(LoggerContext context) {
        context.setMDCAdapter(new LogbackMDCAdapter());
        return context;
    }

    @AfterEach
    void stop() {
        if (appender != null) {
            appender.stop();
        }
    }

    private DatabaseLogAppender started(LogSink sink, int capacity) {
        appender = new DatabaseLogAppender(sink, now::get, capacity, 20);
        appender.setContext(context);
        appender.start();
        return appender;
    }

    private LoggingEvent event(String message) {
        LoggingEvent event =
                new LoggingEvent("x", logger, Level.INFO, message, null, new Object[0]);
        event.setThreadName("bank-sync-1");
        return event;
    }

    private List<LogRow> stored() {
        List<LogRow> all = new ArrayList<>();
        synchronized (batches) {
            batches.forEach(all::addAll);
        }
        return all;
    }

    private void awaitStored(int count) throws InterruptedException {
        long deadline = System.nanoTime() + Duration.ofSeconds(10).toNanos();
        while (stored().size() < count && System.nanoTime() < deadline) {
            Thread.sleep(10);
        }
    }

    @Test
    void events_are_written_in_batches_off_the_calling_thread() throws InterruptedException {
        started(rows -> batches.add(List.copyOf(rows)), 5_000);

        for (int i = 0; i < 120; i++) {
            appender.doAppend(event("bank sync link done fetched=" + i));
        }
        awaitStored(120);

        assertThat(stored()).hasSize(120);
        assertThat(batches.size()).isLessThan(120);
        assertThat(batches).allSatisfy(batch -> assertThat(batch).hasSizeLessThanOrEqualTo(500));
        assertThat(stored().getFirst().area()).isEqualTo(LogArea.BANK_SYNC);
        assertThat(stored().getFirst().level()).isEqualTo(Severity.INFO);
        assertThat(stored().getFirst().thread()).isEqualTo("bank-sync-1");
    }

    @Test
    void a_message_is_redacted_and_capped_before_it_is_stored() throws InterruptedException {
        started(rows -> batches.add(List.copyOf(rows)), 5_000);

        appender.doAppend(event("asked https://u:secret-pass@bridge.example.org/x"));
        appender.doAppend(event("yes ".repeat(2_500)));
        awaitStored(2);

        assertThat(stored().get(0).message())
                .isEqualTo("asked https://[redacted]@bridge.example.org/x");
        assertThat(stored().get(1).message()).hasSize(LogRow.MAXIMUM_MESSAGE).endsWith("…");
    }

    @Test
    void an_exception_is_stored_as_a_redacted_summary() throws InterruptedException {
        started(rows -> batches.add(List.copyOf(rows)), 5_000);
        IllegalStateException thrown =
                new IllegalStateException(
                        "refused",
                        new RuntimeException("Key (email)=(ada@example.com) already exists"));

        appender.doAppend(
                new LoggingEvent("x", logger, Level.ERROR, "request failed", thrown, null));
        awaitStored(1);

        String exception = stored().getFirst().exception();
        assertThat(exception)
                .startsWith("java.lang.IllegalStateException: refused")
                .contains("Caused by: java.lang.RuntimeException")
                .doesNotContain("ada@example.com")
                .hasSizeLessThanOrEqualTo(LogRow.MAXIMUM_EXCEPTION);
        // Our own frames only: this test class lives under com.budgetowl.
        assertThat(exception)
                .contains("at com.budgetowl.logs.service.capture.DatabaseLogAppenderTest");
        assertThat(exception).doesNotContain("org.junit");
    }

    @Test
    void the_correlation_and_household_ids_are_taken_from_mdc_and_checked()
            throws InterruptedException {
        started(rows -> batches.add(List.copyOf(rows)), 5_000);
        LoggingEvent good = event("a");
        good.setMDCPropertyMap(
                Map.of(
                        CorrelationIds.MDC_KEY,
                        "0f9c2d1e4b5a6978a1b2c3d4e5f60718",
                        CorrelationIds.HOUSEHOLD_MDC_KEY,
                        "3f2504e0-4f89-11d3-9a0c-0305e82c3301"));
        LoggingEvent forged = event("b");
        forged.setMDCPropertyMap(
                Map.of(
                        CorrelationIds.MDC_KEY,
                        "x'; DROP TABLE app_logs; --",
                        CorrelationIds.HOUSEHOLD_MDC_KEY,
                        "not-a-uuid"));

        appender.doAppend(good);
        appender.doAppend(forged);
        awaitStored(2);

        assertThat(stored().get(0).correlationId()).isEqualTo("0f9c2d1e4b5a6978a1b2c3d4e5f60718");
        assertThat(stored().get(0).householdId())
                .hasToString("3f2504e0-4f89-11d3-9a0c-0305e82c3301");
        assertThat(stored().get(1).correlationId()).isNull();
        assertThat(stored().get(1).householdId()).isNull();
    }

    @Test
    void a_full_queue_drops_and_counts_and_never_blocks_the_caller() throws InterruptedException {
        CountDownLatch release = new CountDownLatch(1);
        // A database that never answers: the writer holds its first batch and the queue fills.
        started(
                rows -> {
                    try {
                        release.await(10, TimeUnit.SECONDS);
                    } catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                    }
                    batches.add(List.copyOf(rows));
                },
                10);
        long started = System.nanoTime();

        for (int i = 0; i < 150; i++) {
            // Inside the rate cap, so only the queue can drop.
            appender.doAppend(event("line " + i));
        }

        assertThat(Duration.ofNanos(System.nanoTime() - started)).isLessThan(Duration.ofSeconds(2));
        assertThat(appender.droppedSinceStart()).isGreaterThan(100);
        release.countDown();
    }

    @Test
    void past_the_rate_cap_events_are_dropped_and_counted() throws InterruptedException {
        started(rows -> batches.add(List.copyOf(rows)), 5_000);

        for (int i = 0; i < DatabaseLogAppender.EVENTS_PER_SECOND + 50; i++) {
            appender.doAppend(event("burst " + i));
        }
        awaitStored(DatabaseLogAppender.EVENTS_PER_SECOND);
        Thread.sleep(100);

        assertThat(stored()).hasSize(DatabaseLogAppender.EVENTS_PER_SECOND);
        assertThat(appender.droppedSinceStart()).isEqualTo(50);

        // A second later the window opens again.
        now.addAndGet(TimeUnit.SECONDS.toNanos(1));
        appender.doAppend(event("after the window"));
        awaitStored(DatabaseLogAppender.EVENTS_PER_SECOND + 1);
        assertThat(stored()).hasSize(DatabaseLogAppender.EVENTS_PER_SECOND + 1);
    }

    @Test
    void a_flood_of_warnings_never_crowds_out_the_audit_lines_or_the_info_ones()
            throws InterruptedException {
        started(rows -> batches.add(List.copyOf(rows)), 5_000);
        ch.qos.logback.classic.Logger audit = context.getLogger(AuditLog.NAME);

        for (int i = 0; i < DatabaseLogAppender.EVENTS_PER_SECOND + 100; i++) {
            appender.doAppend(
                    new LoggingEvent("x", logger, Level.WARN, "refused " + i, null, null));
        }
        appender.doAppend(
                new LoggingEvent("x", audit, Level.INFO, "log level changed area=APP", null, null));
        appender.doAppend(event("an ordinary line"));
        awaitStored(DatabaseLogAppender.EVENTS_PER_SECOND + 2);
        Thread.sleep(100);

        assertThat(stored()).hasSize(DatabaseLogAppender.EVENTS_PER_SECOND + 2);
        assertThat(stored())
                .extracting(LogRow::message)
                .contains("log level changed area=APP", "an ordinary line");
        assertThat(appender.droppedSinceStart()).isEqualTo(100);
    }

    @Test
    void a_long_message_is_cut_at_a_word_so_a_secret_on_the_cut_is_not_half_kept()
            throws InterruptedException {
        started(rows -> batches.add(List.copyOf(rows)), 5_000);
        String padding = "word ".repeat((DatabaseLogAppender.RAW_MESSAGE_CAP - 20) / 5);
        String line = padding + "https://user1:s3cr3t-example-value@bridge.example.org/simplefin";

        appender.doAppend(event(line));
        awaitStored(1);

        assertThat(stored().getFirst().message()).doesNotContain("s3cr3t").doesNotContain("user1");
    }

    @Test
    void a_database_exception_keeps_its_constraint_and_never_its_row() throws InterruptedException {
        started(rows -> batches.add(List.copyOf(rows)), 5_000);
        java.sql.SQLException refused =
                new java.sql.SQLException(
                        "ERROR: new row for relation \"users\" violates check constraint"
                                + " \"ck_users_password_hash_encoded\"\n  Detail: Failing row"
                                + " contains (0b5e, Ada Lovelace, hunter2 horse staple, -45.0000).");
        RuntimeException thrown =
                new org.springframework.dao.DataIntegrityViolationException(
                        "could not execute statement; Failing row contains (Ada, hunter2)",
                        refused);

        appender.doAppend(new LoggingEvent("x", logger, Level.ERROR, "save failed", thrown, null));
        awaitStored(1);

        String exception = stored().getFirst().exception();
        assertThat(exception)
                .contains("java.sql.SQLException: constraint ck_users_password_hash_encoded")
                .doesNotContain("hunter2")
                .doesNotContain("Lovelace")
                .doesNotContain("45.0000");
    }

    @Test
    void a_batch_the_database_refuses_is_dropped_and_counted() throws InterruptedException {
        AtomicLong attempts = new AtomicLong();
        started(
                rows -> {
                    attempts.incrementAndGet();
                    throw new IllegalStateException("database is down");
                },
                5_000);

        appender.doAppend(event("one"));
        appender.doAppend(event("two"));
        long deadline = System.nanoTime() + Duration.ofSeconds(10).toNanos();
        while (appender.droppedSinceStart() < 2 && System.nanoTime() < deadline) {
            Thread.sleep(10);
        }

        assertThat(appender.droppedSinceStart()).isEqualTo(2);
        assertThat(appender.storedSinceStart()).isZero();
        assertThat(attempts.get()).isPositive();
    }

    @Test
    void the_writers_own_events_are_never_captured() throws InterruptedException {
        // The sink logs through the same context, as the JDBC driver or the pool would.
        started(
                rows -> {
                    batches.add(List.copyOf(rows));
                    logger.info("the driver says something");
                },
                5_000);
        logger.addAppender(appender);

        logger.info("from a request");
        awaitStored(1);
        Thread.sleep(200);

        assertThat(stored()).extracting(LogRow::message).containsExactly("from a request");
    }

    @Test
    void stopping_writes_what_is_queued() throws InterruptedException {
        CountDownLatch first = new CountDownLatch(1);
        started(
                rows -> {
                    batches.add(List.copyOf(rows));
                    first.countDown();
                },
                5_000);

        for (int i = 0; i < 30; i++) {
            appender.doAppend(event("queued " + i));
        }
        appender.stop();

        assertThat(stored()).hasSize(30);
        assertThat(first.getCount()).isZero();
    }

    @Test
    void an_event_logged_after_stopping_is_ignored() {
        started(rows -> batches.add(List.copyOf(rows)), 5_000);
        appender.stop();

        appender.doAppend(event("late"));

        assertThat(stored()).isEmpty();
        assertThat(appender.droppedSinceStart()).isZero();
    }

    // ------------------------------------------------- the security review (ADR-0090)

    @Test
    void below_info_nothing_from_anyone_elses_code_is_stored_whatever_it_is_set_to()
            throws InterruptedException {
        started(rows -> batches.add(List.copyOf(rows)), 5_000);
        String[][] quiet = {
            {"org.hibernate.SQL", "DEBUG", "select u.email from users u where u.id=?"},
            {"org.hibernate.orm.jdbc.bind", "TRACE", "binding parameter (1:VARCHAR) <- [hunter2]"},
            {"org.hibernate.type.descriptor.sql", "TRACE", "binding [hunter2]"},
            {"org.springframework.web.servlet.DispatcherServlet", "DEBUG", "GET /api/x"},
            {"org.apache.coyote.http11.Http11InputBuffer", "DEBUG", "Cookie: s=1"},
            {"org.apache.tomcat.util.http.Rfc6265CookieProcessor", "TRACE", "s=1"},
            {"com.zaxxer.hikari.pool.HikariPool", "DEBUG", "pool stats"},
        };
        for (String[] line : quiet) {
            appender.doAppend(
                    new LoggingEvent(
                            "x",
                            context.getLogger(line[0]),
                            Level.toLevel(line[1]),
                            line[2],
                            null,
                            null));
        }
        // Hibernate's SQL and bind loggers are never stored, even at Info or above.
        appender.doAppend(
                new LoggingEvent(
                        "x",
                        context.getLogger("org.hibernate.SQL"),
                        Level.INFO,
                        "insert into users values (?)",
                        null,
                        null));
        appender.doAppend(
                new LoggingEvent(
                        "x",
                        context.getLogger("org.hibernate.orm.jdbc.bind"),
                        Level.WARN,
                        "binding parameter (1:VARCHAR) <- [hunter2]",
                        null,
                        null));
        // What is kept: anyone's Info and above, and our own Debug.
        appender.doAppend(
                new LoggingEvent(
                        "x",
                        context.getLogger("org.springframework.web.servlet.DispatcherServlet"),
                        Level.WARN,
                        "kept framework warning",
                        null,
                        null));
        LoggingEvent ownDebug =
                new LoggingEvent("x", logger, Level.DEBUG, "kept own debug", null, null);
        appender.doAppend(ownDebug);
        awaitStored(2);
        Thread.sleep(100);

        assertThat(stored())
                .extracting(LogRow::message)
                .containsExactlyInAnyOrder("kept framework warning", "kept own debug");
        assertThat(appender.droppedSinceStart()).as("not stored is not dropped").isZero();
    }

    @Test
    void the_audit_trail_has_a_budget_of_its_own_that_no_flood_can_spend()
            throws InterruptedException {
        started(rows -> batches.add(List.copyOf(rows)), 5_000);
        Logger audit = context.getLogger(AuditLog.NAME);

        for (int i = 0; i < DatabaseLogAppender.EVENTS_PER_SECOND + 50; i++) {
            appender.doAppend(event("ordinary " + i));
            appender.doAppend(new LoggingEvent("x", logger, Level.WARN, "warn " + i, null, null));
        }
        appender.doAppend(
                new LoggingEvent(
                        "x", audit, Level.INFO, "authentication succeeded userId=x", null, null));
        appender.doAppend(
                new LoggingEvent(
                        "x", audit, Level.INFO, "logs downloaded byUserId=x rows=3", null, null));
        awaitStored(2 * DatabaseLogAppender.EVENTS_PER_SECOND + 2);
        Thread.sleep(100);

        assertThat(stored())
                .extracting(LogRow::message)
                .contains("authentication succeeded userId=x", "logs downloaded byUserId=x rows=3");
    }

    @Test
    void the_audit_trails_own_budget_is_bounded_too() throws InterruptedException {
        started(rows -> batches.add(List.copyOf(rows)), 5_000);
        Logger audit = context.getLogger(AuditLog.NAME);

        for (int i = 0; i < DatabaseLogAppender.EVENTS_PER_SECOND + 30; i++) {
            appender.doAppend(
                    new LoggingEvent(
                            "x", audit, Level.INFO, "authentication failed " + i, null, null));
        }
        awaitStored(DatabaseLogAppender.EVENTS_PER_SECOND);
        Thread.sleep(100);

        assertThat(stored()).hasSize(DatabaseLogAppender.EVENTS_PER_SECOND);
        assertThat(appender.droppedSinceStart()).isEqualTo(30);
    }

    @Test
    void a_database_exception_anywhere_in_the_chain_keeps_no_message() throws InterruptedException {
        started(rows -> batches.add(List.copyOf(rows)), 5_000);
        RuntimeException[] thrown = {
            new IllegalStateException(
                    "outer says hunter2",
                    new org.springframework.orm.jpa.JpaSystemException(
                            new jakarta.persistence.PersistenceException("inner says hunter2"))),
            new org.springframework.dao.CannotAcquireLockException(
                    "could not lock row for ada@example.com hunter2",
                    new java.sql.SQLException("deadlock on hunter2")),
            new RuntimeException(
                    "wrapped hunter2",
                    new org.hibernate.exception.LockAcquisitionException(
                            "lock hunter2", new java.sql.SQLException("x hunter2"))),
        };

        for (RuntimeException exception : thrown) {
            appender.doAppend(
                    new LoggingEvent("x", logger, Level.ERROR, "failed", exception, null));
        }
        awaitStored(thrown.length);

        assertThat(stored())
                .extracting(LogRow::exception)
                .allSatisfy(
                        exception ->
                                assertThat(exception)
                                        .doesNotContain("hunter2")
                                        .doesNotContain("says")
                                        .doesNotContain("ada@"));
        assertThat(stored().getFirst().exception())
                .startsWith("java.lang.IllegalStateException")
                .contains("Caused by: org.springframework.orm.jpa.JpaSystemException");
    }
}
