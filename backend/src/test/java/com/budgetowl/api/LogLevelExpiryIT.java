package com.budgetowl.api;

import static org.assertj.core.api.Assertions.assertThat;

import com.budgetowl.admin.service.AdministratorAccess;
import com.budgetowl.common.AuditLog;
import com.budgetowl.config.LogsProperties;
import com.budgetowl.logs.domain.LevelScope;
import com.budgetowl.logs.domain.Severity;
import com.budgetowl.logs.persistence.AdminAuditRepository;
import com.budgetowl.logs.persistence.AppLogRepository;
import com.budgetowl.logs.persistence.LogSettingsRepository;
import com.budgetowl.logs.service.LogLevelControl;
import com.budgetowl.logs.service.LogSettingsService;
import com.budgetowl.logs.service.capture.LogCaptureInstaller;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.logging.LoggingSystem;

/**
 * A raised level under a clock the test moves: it ends by itself, falls back to Info, survives a
 * restart while it lasts, and is gone after one once it has ended (docs/features/logs.md, Levels).
 *
 * <p>"A restart" is a new {@link LogLevelControl} and service over the same database, which is what
 * a start-up builds; the stored row is the only thing that carries over.
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class LogLevelExpiryIT extends ApiTestBase {

    private static final String BANK_LOGGER = "com.budgetowl.bank.service.ExpiryProbe";

    @Autowired private AdministratorAccess administrator;
    @Autowired private LogSettingsRepository settings;
    @Autowired private AppLogRepository logs;
    @Autowired private AdminAuditRepository audit;
    @Autowired private LogsProperties properties;
    @Autowired private ObjectProvider<LogCaptureInstaller> capture;
    @Autowired private LogSettingsService live;

    /**
     * The one built at start-up, which knows the configured levels. A control built later takes the
     * loggers as it finds them for configured, so only this one can put them back.
     */
    @Autowired private LogLevelControl liveControl;

    private final MovableClock clock = new MovableClock(Instant.parse("2026-12-20T09:00:00Z"));
    private UUID admin;

    @BeforeEach
    void start() {
        jdbc.update("DELETE FROM log_levels");
        seedHousehold();
        admin = userIdOf(OWNER_EMAIL);
    }

    @AfterEach
    void putTheLevelsBack() {
        jdbc.update("DELETE FROM log_levels");
        live.reconcile();
    }

    @Test
    void a_debug_level_ends_by_itself_and_falls_back_to_info() {
        LogSettingsService service = restart();

        service.setLevel(admin, LevelScope.BANK_SYNC, Severity.DEBUG, 1);
        assertThat(debugOn()).isTrue();

        clock.advance(Duration.ofMinutes(59));
        service.reconcile();
        assertThat(debugOn()).isTrue();

        clock.advance(Duration.ofMinutes(1));
        service.reconcile();
        assertThat(debugOn()).isFalse();
        assertThat(LoggerFactory.getLogger(BANK_LOGGER).isInfoEnabled()).isTrue();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM log_levels", Long.class)).isZero();
    }

    @Test
    void a_level_that_has_ended_reads_as_info_before_the_check_has_run() {
        LogSettingsService service = restart();
        service.setLevel(admin, LevelScope.AUTH, Severity.TRACE, 2);

        clock.advance(Duration.ofHours(3));

        assertThat(service.settings(admin).levels())
                .filteredOn(level -> level.scope() == LevelScope.AUTH)
                .singleElement()
                .satisfies(
                        level -> {
                            assertThat(level.level()).isEqualTo(Severity.INFO);
                            assertThat(level.expiresAt()).isNull();
                        });
    }

    @Test
    void a_level_still_running_is_put_back_after_a_restart() {
        restart().setLevel(admin, LevelScope.BANK_SYNC, Severity.DEBUG, 4);
        restart().setLevel(admin, LevelScope.DEBT, Severity.TRACE, 4);
        // What a crashed process leaves behind: the loggers back at their configured levels.
        liveControl.apply(java.util.Map.of());
        assertThat(debugOn()).isFalse();

        clock.advance(Duration.ofHours(1));
        restart().reconcile();

        assertThat(debugOn()).isTrue();
        assertThat(LoggerFactory.getLogger("com.budgetowl.debt.service.X").isTraceEnabled())
                .isTrue();
    }

    @Test
    void a_level_that_ended_while_the_server_was_down_is_not_put_back() {
        restart().setLevel(admin, LevelScope.BANK_SYNC, Severity.DEBUG, 1);
        liveControl.apply(java.util.Map.of());

        clock.advance(Duration.ofHours(2));
        restart().reconcile();

        assertThat(debugOn()).isFalse();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM log_levels", Long.class)).isZero();
    }

    @Test
    void a_level_ends_on_time_from_memory_when_the_database_cannot_be_read() {
        LogSettingsService service = restart();
        service.setLevel(admin, LevelScope.BANK_SYNC, Severity.DEBUG, 1);

        clock.advance(Duration.ofMinutes(30));
        service.expireFromMemory();
        assertThat(debugOn()).isTrue();

        clock.advance(Duration.ofMinutes(31));
        // What the level check does when reconcile() fails: no database read at all.
        service.expireFromMemory();

        assertThat(debugOn()).isFalse();
        // The row goes at the next check that reaches the database.
        assertThat(jdbc.queryForObject("SELECT count(*) FROM log_levels", Long.class)).isOne();
        service.reconcile();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM log_levels", Long.class)).isZero();
    }

    @Test
    void the_app_level_raises_every_area_and_an_area_can_still_be_quieter() {
        LogSettingsService service = restart();

        service.setLevel(admin, LevelScope.APP, Severity.TRACE, 1);
        service.setLevel(admin, LevelScope.IMPORTS, Severity.DEBUG, 1);

        assertThat(LoggerFactory.getLogger(BANK_LOGGER).isTraceEnabled()).isTrue();
        assertThat(LoggerFactory.getLogger("com.budgetowl.imports.service.X").isTraceEnabled())
                .isFalse();
        assertThat(LoggerFactory.getLogger("com.budgetowl.imports.service.X").isDebugEnabled())
                .isTrue();
        // Raising the whole app never reaches a library's logger.
        assertThat(LoggerFactory.getLogger("org.apache.hc.client5.http.wire").isDebugEnabled())
                .isFalse();
        assertThat(LoggerFactory.getLogger("org.springframework.security").isDebugEnabled())
                .isFalse();
    }

    @Test
    void the_audit_trail_stays_at_info_whatever_the_app_is_raised_to_and_after_it_ends() {
        LogSettingsService service = restart();

        service.setLevel(admin, LevelScope.APP, Severity.TRACE, 1);

        assertThat(LoggerFactory.getLogger("com.budgetowl.debt.service.X").isTraceEnabled())
                .isTrue();
        assertThat(AuditLog.LOG.isDebugEnabled()).isFalse();
        assertThat(AuditLog.LOG.isInfoEnabled()).isTrue();

        clock.advance(Duration.ofHours(2));
        service.reconcile();

        assertThat(AuditLog.LOG.isInfoEnabled()).isTrue();
        assertThat(AuditLog.LOG.isDebugEnabled()).isFalse();
    }

    @Test
    void a_level_quieter_than_info_is_refused_and_nothing_is_stored() {
        LogSettingsService service = restart();

        for (Severity quiet : new Severity[] {Severity.WARN, Severity.ERROR}) {
            org.assertj.core.api.Assertions.assertThatThrownBy(
                            () -> service.setLevel(admin, LevelScope.APP, quiet, null))
                    .isInstanceOf(com.budgetowl.common.InvalidRequestException.class);
        }

        assertThat(jdbc.queryForObject("SELECT count(*) FROM log_levels", Long.class)).isZero();
        assertThat(LoggerFactory.getLogger(BANK_LOGGER).isInfoEnabled()).isTrue();
    }

    private boolean debugOn() {
        return LoggerFactory.getLogger(BANK_LOGGER).isDebugEnabled();
    }

    /** What a start-up builds: fresh loggers control and service over the same tables. */
    private LogSettingsService restart() {
        LogLevelControl control =
                new LogLevelControl(LoggingSystem.get(getClass().getClassLoader()));
        return new LogSettingsService(
                administrator, settings, logs, audit, control, properties, capture, clock);
    }

    private static final class MovableClock extends Clock {

        private volatile Instant instant;

        MovableClock(Instant start) {
            this.instant = start;
        }

        void advance(Duration by) {
            instant = instant.plus(by);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return instant;
        }
    }
}
