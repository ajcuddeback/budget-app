package com.budgetowl.networth.web;

import com.budgetowl.auth.service.TransportAuthentication;
import com.budgetowl.networth.service.HistoryRange;
import com.budgetowl.networth.service.NetWorthHistoryService;
import com.budgetowl.networth.web.NetWorthHistoryResponses.NetWorthHistoryResponse;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Net worth over time (docs/features/net-worth-history.md).
 *
 * <p>Read-only. No household in the path or the query (ADR-0026): it is resolved from the caller's
 * verified membership in the service, and a {@code VIEWER} may read. Not {@code @Validated} — see
 * {@code ArchitectureTest.nothing_is_validated_at_class_level}; the range is checked by the
 * service, which answers {@code 400 validation-failed} naming it.
 */
@RestController
@RequestMapping("/api/net-worth")
public class NetWorthHistoryController {

    private final NetWorthHistoryService history;

    NetWorthHistoryController(NetWorthHistoryService history) {
        this.history = history;
    }

    /** {@code range} is {@code 3m}, {@code 1y} (the default) or {@code all}. */
    @GetMapping("/history")
    NetWorthHistoryResponse history(
            TransportAuthentication caller,
            @RequestParam(defaultValue = HistoryRange.DEFAULT) String range) {
        return NetWorthHistoryResponse.of(history.history(caller.userId(), range));
    }
}
