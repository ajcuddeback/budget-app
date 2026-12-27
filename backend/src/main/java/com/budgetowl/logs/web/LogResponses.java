package com.budgetowl.logs.web;

import com.budgetowl.logs.domain.LevelScope;
import com.budgetowl.logs.domain.LogArea;
import com.budgetowl.logs.domain.LogRow;
import com.budgetowl.logs.domain.Severity;
import com.budgetowl.logs.service.LogSettingsService;
import com.budgetowl.logs.service.LogSettingsService.SettingsView;
import com.budgetowl.logs.service.LogViewService.LogPage;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Response bodies for Admin → Logs (docs/features/logs.md, API). Never an entity. */
final class LogResponses {

    private LogResponses() {}

    /** One row in the list: everything but the exception and the household. */
    record LogEntrySummary(
            UUID id,
            Instant loggedAt,
            Severity level,
            LogArea area,
            String logger,
            String thread,
            String message,
            boolean hasException,
            String correlationId) {

        static LogEntrySummary of(LogRow row) {
            return new LogEntrySummary(
                    row.id(),
                    row.loggedAt(),
                    row.level(),
                    row.area(),
                    row.logger(),
                    row.thread(),
                    row.message(),
                    row.exception() != null,
                    row.correlationId());
        }
    }

    /** The page envelope, with the window it applied so the client can say which it showed. */
    record LogPageResponse(
            List<LogEntrySummary> content,
            int page,
            int size,
            long totalElements,
            int totalPages,
            Instant from,
            Instant to) {

        static LogPageResponse of(LogPage page, Instant from, Instant to) {
            return new LogPageResponse(
                    page.content().stream().map(LogEntrySummary::of).toList(),
                    page.page(),
                    page.size(),
                    page.total(),
                    page.totalPages(),
                    from,
                    to);
        }
    }

    /** One entry in full. Also the shape of each element of a JSON download. */
    record LogEntryResponse(
            UUID id,
            Instant loggedAt,
            Severity level,
            LogArea area,
            String logger,
            String thread,
            String message,
            boolean hasException,
            String correlationId,
            String exception,
            UUID householdId) {

        static LogEntryResponse of(LogRow row) {
            return new LogEntryResponse(
                    row.id(),
                    row.loggedAt(),
                    row.level(),
                    row.area(),
                    row.logger(),
                    row.thread(),
                    row.message(),
                    row.exception() != null,
                    row.correlationId(),
                    row.exception(),
                    row.householdId());
        }
    }

    record LevelResponse(
            LevelScope area,
            Severity level,
            Severity defaultLevel,
            Instant expiresAt,
            Instant changedAt) {}

    record StorageResponse(
            long rows, Instant oldestAt, long bytes, long maxRows, long droppedSinceStart) {}

    record LogSettingsResponse(
            int retentionDays,
            int minRetentionDays,
            int maxRetentionDays,
            List<LevelResponse> levels,
            List<Integer> debugDurationsHours,
            int defaultDebugDurationHours,
            int maxDebugDurationHours,
            StorageResponse storage,
            long version) {

        static LogSettingsResponse of(SettingsView view) {
            return new LogSettingsResponse(
                    view.retentionDays(),
                    LogSettingsService.MINIMUM_RETENTION_DAYS,
                    LogSettingsService.MAXIMUM_RETENTION_DAYS,
                    view.levels().stream()
                            .map(
                                    level ->
                                            new LevelResponse(
                                                    level.scope(),
                                                    level.level(),
                                                    level.defaultLevel(),
                                                    level.expiresAt(),
                                                    level.changedAt()))
                            .toList(),
                    LogSettingsService.DEBUG_DURATIONS_HOURS,
                    LogSettingsService.DEFAULT_DEBUG_HOURS,
                    LogSettingsService.MAXIMUM_DEBUG_HOURS,
                    new StorageResponse(
                            view.storage().rows(),
                            view.storage().oldestAt(),
                            view.storage().bytes(),
                            view.storage().maxRows(),
                            view.storage().droppedSinceStart()),
                    view.version());
        }
    }
}
