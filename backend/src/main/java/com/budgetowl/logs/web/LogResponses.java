package com.budgetowl.logs.web;

import com.budgetowl.logs.domain.AdminAuditAction;
import com.budgetowl.logs.domain.AdminAuditEntry;
import com.budgetowl.logs.domain.AdminAuditEvent;
import com.budgetowl.logs.domain.LevelScope;
import com.budgetowl.logs.domain.LogArea;
import com.budgetowl.logs.domain.LogExportFormat;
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

    /**
     * One change to logging, for "Changes to logging" (rule 10): who, what and when. Each action
     * fills its own fields and leaves the others null.
     *
     * @param actorName the account's display name, or null once the account is gone
     * @param byYou whether the caller made it, so the page can say "You"
     */
    record LogChangeResponse(
            Instant occurredAt,
            AdminAuditAction action,
            String actorName,
            boolean byYou,
            LevelScope area,
            Severity level,
            Instant expiresAt,
            Integer retentionDays,
            LogExportFormat format) {

        static LogChangeResponse of(AdminAuditEntry entry, UUID callerId) {
            AdminAuditEvent event = entry.event();
            return new LogChangeResponse(
                    event.occurredAt(),
                    event.action(),
                    entry.actorName(),
                    event.actorUserId().equals(callerId),
                    event.area(),
                    event.level(),
                    event.expiresAt(),
                    event.retentionDays(),
                    event.format());
        }
    }

    record LogSettingsResponse(
            int retentionDays,
            int minRetentionDays,
            int maxRetentionDays,
            List<LevelResponse> levels,
            List<Integer> debugDurationsHours,
            int defaultDebugDurationHours,
            int maxDebugDurationHours,
            StorageResponse storage,
            long version,
            List<LogChangeResponse> changes) {

        static LogSettingsResponse of(SettingsView view, UUID callerId) {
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
                    view.version(),
                    view.changes().stream()
                            .map(change -> LogChangeResponse.of(change, callerId))
                            .toList());
        }
    }
}
