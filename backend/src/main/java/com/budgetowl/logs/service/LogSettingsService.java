package com.budgetowl.logs.service;

import com.budgetowl.admin.service.AdministratorAccess;
import com.budgetowl.common.AuditLog;
import com.budgetowl.common.ConflictException;
import com.budgetowl.common.ErrorCode;
import com.budgetowl.common.InvalidRequestException;
import com.budgetowl.config.LogsProperties;
import com.budgetowl.logs.domain.AdminAuditEntry;
import com.budgetowl.logs.domain.AdminAuditEvent;
import com.budgetowl.logs.domain.LevelScope;
import com.budgetowl.logs.domain.Severity;
import com.budgetowl.logs.domain.StoredLevel;
import com.budgetowl.logs.persistence.AdminAuditRepository;
import com.budgetowl.logs.persistence.AppLogRepository;
import com.budgetowl.logs.persistence.LogSettingsRepository;
import com.budgetowl.logs.service.capture.LogCaptureInstaller;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Admin → Logs' settings: the levels, the retention and the storage (docs/features/logs.md rules 5
 * and 9). Every public method that a request reaches checks the instance administrator first.
 *
 * <p><b>Stored first, applied after commit.</b> A level is applied to the running loggers only once
 * its row is committed, so a refused or rolled-back change never leaves the server logging at a
 * level nothing records. {@link #reconcile} applies the stored levels every minute, on every
 * instance, and removes the ones whose time has passed.
 *
 * <p><b>Never quieter than Info.</b> A level is raised to Debug or Trace for a while, or put back;
 * Warn and Error are refused, so nobody can quieten the lines that say what they did (ADR-0090).
 *
 * <p><b>Audited twice</b>, in the same transaction as the change: a row in {@code
 * admin_audit_events}, which the log's own retention and row cap never touch, and one {@code INFO}
 * line on the audit trail ({@link AuditLog}), which no level set here reaches. No value here is a
 * secret.
 */
@Service
public class LogSettingsService {

    public static final int MINIMUM_RETENTION_DAYS = 1;
    public static final int MAXIMUM_RETENTION_DAYS = 90;

    /** What the clients offer for Debug and Trace. */
    public static final List<Integer> DEBUG_DURATIONS_HOURS = List.of(1, 4, 24);

    public static final int DEFAULT_DEBUG_HOURS = 24;
    public static final int MAXIMUM_DEBUG_HOURS = 72;

    /** The level a scope runs at when nothing is stored, and the quietest it can be set to. */
    public static final Severity DEFAULT_LEVEL = Severity.INFO;

    /** How many of the newest changes to logging the page lists. */
    public static final int CHANGES_SHOWN = 10;

    /** One scope's level as the page shows it. */
    public record LevelView(
            LevelScope scope,
            Severity level,
            Severity defaultLevel,
            Instant expiresAt,
            Instant changedAt) {}

    /** How much is stored now. */
    public record StorageView(
            long rows, Instant oldestAt, long bytes, long maxRows, long droppedSinceStart) {}

    /** Everything the settings block shows, and the newest changes to logging. */
    public record SettingsView(
            int retentionDays,
            long version,
            List<LevelView> levels,
            StorageView storage,
            List<AdminAuditEntry> changes) {}

    private final AdministratorAccess administrator;
    private final LogSettingsRepository settings;
    private final AppLogRepository logs;
    private final AdminAuditRepository audit;
    private final LogLevelControl control;
    private final LogsProperties properties;
    private final ObjectProvider<LogCaptureInstaller> capture;
    private final Clock clock;

    /** The levels this instance last applied, so they can end even when the database cannot. */
    private volatile List<StoredLevel> applied = List.of();

    public LogSettingsService(
            AdministratorAccess administrator,
            LogSettingsRepository settings,
            AppLogRepository logs,
            AdminAuditRepository audit,
            LogLevelControl control,
            LogsProperties properties,
            ObjectProvider<LogCaptureInstaller> capture,
            Clock clock) {
        this.administrator = administrator;
        this.settings = settings;
        this.logs = logs;
        this.audit = audit;
        this.control = control;
        this.properties = properties;
        this.capture = capture;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public SettingsView settings(UUID actorId) {
        administrator.requireAdministrator(actorId);
        return view();
    }

    /**
     * Sets how many days logs are kept.
     *
     * @throws InvalidRequestException outside {@value #MINIMUM_RETENTION_DAYS} to {@value
     *     #MAXIMUM_RETENTION_DAYS}
     * @throws ConflictException {@code stale-version} when someone else changed it first
     */
    @Transactional
    public SettingsView updateRetention(UUID actorId, int days, long expectedVersion) {
        administrator.requireAdministrator(actorId);
        if (days < MINIMUM_RETENTION_DAYS || days > MAXIMUM_RETENTION_DAYS) {
            throw new InvalidRequestException(
                    ErrorCode.VALIDATION_FAILED,
                    "retention is 1 to 90 days",
                    Map.of("field", "retentionDays"));
        }
        Instant now = clock.instant();
        if (!settings.updateRetention(days, expectedVersion, actorId, now)) {
            throw new ConflictException(
                    ErrorCode.STALE_VERSION, "the log settings changed since they were read");
        }
        audit.insert(AdminAuditEvent.retentionChanged(actorId, now, days));
        AuditLog.LOG.info(
                "log settings changed byUserId={} fields=[retentionDays] retentionDays={}",
                actorId,
                days);
        return view();
    }

    /**
     * Sets one scope's level. Info, the default, removes the stored row; Debug and Trace end after
     * {@code durationHours} (24 when null).
     *
     * @throws InvalidRequestException for Warn or Error, which would quieten the scope below its
     *     default, and for a duration outside 1 to {@value #MAXIMUM_DEBUG_HOURS}
     */
    @Transactional
    public SettingsView setLevel(
            UUID actorId, LevelScope scope, Severity level, Integer durationHours) {
        administrator.requireAdministrator(actorId);
        if (level.isQuieterThan(DEFAULT_LEVEL)) {
            throw new InvalidRequestException(
                    ErrorCode.VALIDATION_FAILED,
                    "a level is Info, Debug or Trace: never quieter than Info",
                    Map.of("field", "level"));
        }
        Instant now = clock.instant();
        Instant expiresAt = null;
        if (level.expires()) {
            int hours = durationHours == null ? DEFAULT_DEBUG_HOURS : durationHours;
            if (hours < 1 || hours > MAXIMUM_DEBUG_HOURS) {
                throw new InvalidRequestException(
                        ErrorCode.VALIDATION_FAILED,
                        "a Debug or Trace level lasts 1 to 72 hours",
                        Map.of("field", "durationHours"));
            }
            expiresAt = now.plus(Duration.ofHours(hours));
        }
        if (level == DEFAULT_LEVEL) {
            settings.deleteLevel(scope);
        } else {
            settings.saveLevel(new StoredLevel(scope, level, expiresAt, now, actorId));
        }
        audit.insert(AdminAuditEvent.levelChanged(actorId, now, scope, level, expiresAt));
        AuditLog.LOG.info(
                "log level changed byUserId={} area={} level={} expiresAt={}",
                actorId,
                scope,
                level,
                expiresAt);
        applyAfterCommit();
        return view();
    }

    /**
     * Removes the levels whose time has passed and applies what is stored to this instance's
     * loggers. Run every minute on every instance, and once at start-up, so a second instance
     * follows a change within a minute and an expiry is never missed for long.
     */
    @Transactional
    public void reconcile() {
        for (LevelScope expired : settings.deleteExpired(clock.instant())) {
            AuditLog.LOG.info("log level expired area={} level={}", expired, DEFAULT_LEVEL);
        }
        applyAfterCommit();
    }

    private void applyAfterCommit() {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(
                    new TransactionSynchronization() {
                        @Override
                        public void afterCommit() {
                            applyStored();
                        }
                    });
        } else {
            applyStored();
        }
    }

    /** Reads what is stored, now committed, and sets the loggers to it. */
    private void applyStored() {
        Instant now = clock.instant();
        List<StoredLevel> running = new ArrayList<>();
        for (StoredLevel stored : settings.levels()) {
            if (!stored.expiredAt(now)) {
                running.add(stored);
            }
        }
        applyInMemory(running);
    }

    private synchronized void applyInMemory(List<StoredLevel> running) {
        Map<LevelScope, Severity> levels = new EnumMap<>(LevelScope.class);
        for (StoredLevel stored : running) {
            levels.put(stored.scope(), stored.level());
        }
        control.apply(levels);
        applied = List.copyOf(running);
    }

    /**
     * Ends, from what this instance last applied, every level whose time has passed, with no
     * database at all. The level check calls it when {@link #reconcile} fails, so Debug left on
     * never outlasts its time because the database was down (ADR-0090). The stored row is removed
     * by the next check that reaches the database.
     */
    public synchronized void expireFromMemory() {
        Instant now = clock.instant();
        List<StoredLevel> running =
                applied.stream().filter(level -> !level.expiredAt(now)).toList();
        if (running.size() == applied.size()) {
            return;
        }
        for (StoredLevel ended : applied) {
            if (ended.expiredAt(now)) {
                AuditLog.LOG.warn(
                        "log level expired without the database area={} level={}",
                        ended.scope(),
                        DEFAULT_LEVEL);
            }
        }
        applyInMemory(running);
    }

    private SettingsView view() {
        LogSettingsRepository.Retention retention = settings.retention();
        Instant now = clock.instant();
        Map<LevelScope, StoredLevel> stored = new EnumMap<>(LevelScope.class);
        for (StoredLevel level : settings.levels()) {
            if (!level.expiredAt(now)) {
                stored.put(level.scope(), level);
            }
        }
        List<LevelView> levels =
                Arrays.stream(LevelScope.values())
                        .map(
                                scope ->
                                        Optional.ofNullable(stored.get(scope))
                                                .map(
                                                        level ->
                                                                new LevelView(
                                                                        scope,
                                                                        level.level(),
                                                                        DEFAULT_LEVEL,
                                                                        level.expiresAt(),
                                                                        level.changedAt()))
                                                .orElseGet(
                                                        () ->
                                                                new LevelView(
                                                                        scope,
                                                                        DEFAULT_LEVEL,
                                                                        DEFAULT_LEVEL,
                                                                        null,
                                                                        null)))
                        .toList();
        logs.limitStatementTime();
        LogCaptureInstaller installer = capture.getIfAvailable();
        AppLogRepository.Storage storage = logs.storage();
        return new SettingsView(
                retention.days(),
                retention.version(),
                levels,
                new StorageView(
                        storage.rows(),
                        storage.oldestAt(),
                        storage.bytes(),
                        properties.maxRows(),
                        installer == null ? 0 : installer.droppedSinceStart()),
                audit.newest(CHANGES_SHOWN));
    }
}
