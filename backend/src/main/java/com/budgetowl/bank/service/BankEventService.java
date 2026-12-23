package com.budgetowl.bank.service;

import com.budgetowl.admin.service.AdministratorAccess;
import com.budgetowl.bank.persistence.BankRecords;
import com.budgetowl.common.web.PageResponse;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** The connection events for the admin console: the instance administrator only, counts only. */
@Service
public class BankEventService {

    private final AdministratorAccess administrators;
    private final BankRecords records;

    public BankEventService(AdministratorAccess administrators, BankRecords records) {
        this.administrators = administrators;
        this.records = records;
    }

    /** One event: ids, an actor (null for the schedule) and counts. */
    public record Event(
            long id,
            UUID householdId,
            UUID connectionId,
            UUID actorUserId,
            String event,
            Instant occurredAt,
            int written,
            int skipped,
            int held,
            int rejected) {}

    public record Events(
            List<Event> content, int page, int size, long totalElements, int totalPages) {}

    @Transactional(readOnly = true)
    public Events events(UUID actorId, int page, int size) {
        administrators.requireAdministrator(actorId);
        int clamped =
                Math.clamp(
                        size <= 0 ? PageResponse.DEFAULT_SIZE : size, 1, PageResponse.MAXIMUM_SIZE);
        int at = Math.max(page, 0);
        long total = records.eventCount();
        return new Events(
                records.events(clamped, (long) at * clamped).stream()
                        .map(BankEventService::event)
                        .toList(),
                at,
                clamped,
                total,
                (int) ((total + clamped - 1) / clamped));
    }

    private static Event event(BankRecords.Event row) {
        return new Event(
                row.id(),
                row.householdId(),
                row.connectionId(),
                row.actorUserId(),
                row.event(),
                row.occurredAt(),
                row.written(),
                row.skipped(),
                row.held(),
                row.rejected());
    }
}
