package com.budgetowl.logs.service;

import com.budgetowl.admin.service.AdministratorAccess;
import com.budgetowl.common.AuditLog;
import com.budgetowl.common.NotFoundException;
import com.budgetowl.common.web.PageResponse;
import com.budgetowl.logs.domain.AdminAuditEvent;
import com.budgetowl.logs.domain.LogExportFormat;
import com.budgetowl.logs.domain.LogFilter;
import com.budgetowl.logs.domain.LogRow;
import com.budgetowl.logs.persistence.AdminAuditRepository;
import com.budgetowl.logs.persistence.AppLogRepository;
import java.time.Clock;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Reading the stored log (docs/features/logs.md, API). The instance administrator only, checked
 * here on every call; every query is bounded by the filter's window, the page size and a statement
 * timeout.
 */
@Service
public class LogViewService {

    /** The most one download holds, newest first. */
    public static final int MAXIMUM_EXPORT = 5_000;

    /** A page of rows and the envelope's figures. */
    public record LogPage(List<LogRow> content, int page, int size, long total) {

        public int totalPages() {
            return (int) ((total + size - 1) / size);
        }
    }

    /** How many rows a download will hold, and whether there were more than it holds. */
    public record LogExport(int rows, boolean truncated) {}

    private final AdministratorAccess administrator;
    private final AppLogRepository logs;
    private final AdminAuditRepository audit;
    private final Clock clock;

    public LogViewService(
            AdministratorAccess administrator,
            AppLogRepository logs,
            AdminAuditRepository audit,
            Clock clock) {
        this.administrator = administrator;
        this.logs = logs;
        this.audit = audit;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public LogPage search(UUID actorId, LogFilter filter, int page, int size) {
        administrator.requireAdministrator(actorId);
        PageRequest request = PageResponse.request(page, size);
        logs.limitStatementTime();
        long total = logs.count(filter);
        List<LogRow> rows = logs.search(filter, request.getOffset(), request.getPageSize());
        return new LogPage(rows, request.getPageNumber(), request.getPageSize(), total);
    }

    @Transactional(readOnly = true)
    public LogRow entry(UUID actorId, UUID id) {
        administrator.requireAdministrator(actorId);
        return logs.findById(id).orElseThrow(() -> new NotFoundException("no such log entry"));
    }

    /**
     * The instance administrator, or {@code 403 not-instance-admin}. The download asks this before
     * it takes the one-at-a-time pass, so nobody else can hold the pass or learn it is held.
     */
    @Transactional(readOnly = true)
    public void requireAdministrator(UUID actorId) {
        administrator.requireAdministrator(actorId);
    }

    /**
     * Starts a download: checks the administrator, counts what it will hold, and records it, as a
     * row in {@code admin_audit_events} and a line on the audit trail. The fact and the size, never
     * the filters: a search term is the administrator's own text. {@link #streamExport} then writes
     * the rows.
     */
    @Transactional
    public LogExport beginExport(UUID actorId, LogFilter filter, LogExportFormat format) {
        administrator.requireAdministrator(actorId);
        logs.limitStatementTime();
        long matched = logs.countUpTo(filter, MAXIMUM_EXPORT + 1);
        boolean truncated = matched > MAXIMUM_EXPORT;
        int rows = (int) Math.min(matched, MAXIMUM_EXPORT);
        audit.insert(AdminAuditEvent.downloaded(actorId, clock.instant(), format, rows, truncated));
        AuditLog.LOG.info(
                "logs downloaded byUserId={} format={} rows={} truncated={}",
                actorId,
                format,
                rows,
                truncated);
        return new LogExport(rows, truncated);
    }

    /**
     * The download's rows, newest first and at most {@value #MAXIMUM_EXPORT}, handed to {@code
     * each} as the database returns them. Run while the response body is written, after {@link
     * #beginExport}; the administrator is checked again, as every call here is.
     */
    @Transactional(readOnly = true)
    public void streamExport(UUID actorId, LogFilter filter, Consumer<LogRow> each) {
        administrator.requireAdministrator(actorId);
        logs.limitStatementTime();
        logs.stream(filter, MAXIMUM_EXPORT, each);
    }
}
