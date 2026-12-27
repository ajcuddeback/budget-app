package com.budgetowl.logs.service;

import com.budgetowl.admin.service.AdministratorAccess;
import com.budgetowl.common.NotFoundException;
import com.budgetowl.common.web.PageResponse;
import com.budgetowl.logs.domain.LogFilter;
import com.budgetowl.logs.domain.LogRow;
import com.budgetowl.logs.persistence.AppLogRepository;
import java.util.List;
import java.util.UUID;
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

    /** The rows of a download, and whether there were more than it holds. */
    public record LogExport(List<LogRow> rows, boolean truncated) {}

    private final AdministratorAccess administrator;
    private final AppLogRepository logs;

    public LogViewService(AdministratorAccess administrator, AppLogRepository logs) {
        this.administrator = administrator;
        this.logs = logs;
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

    @Transactional(readOnly = true)
    public LogExport export(UUID actorId, LogFilter filter) {
        administrator.requireAdministrator(actorId);
        logs.limitStatementTime();
        List<LogRow> rows = logs.search(filter, 0, MAXIMUM_EXPORT + 1);
        boolean truncated = rows.size() > MAXIMUM_EXPORT;
        return new LogExport(truncated ? rows.subList(0, MAXIMUM_EXPORT) : rows, truncated);
    }
}
