package com.budgetowl.networth.web;

import com.budgetowl.auth.service.TransportAuthentication;
import com.budgetowl.networth.service.DebtPlanHistoryService;
import com.budgetowl.networth.service.PlanHistoryRange;
import com.budgetowl.networth.web.DebtPlanHistoryResponses.DebtPlanHistoryResponse;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * The debt plan over time (docs/features/debt-plan.md, "Actual progress and the Today line").
 *
 * <p>Read-only. No household in the path or the query (ADR-0026): it is resolved from the caller's
 * verified membership in the service, and a {@code VIEWER} may read. Not {@code @Validated} — see
 * {@code ArchitectureTest.nothing_is_validated_at_class_level}; the range is checked by the
 * service, which answers {@code 400 validation-failed} naming it.
 */
@RestController
@RequestMapping("/api/debt-plan")
public class DebtPlanHistoryController {

    private final DebtPlanHistoryService history;

    DebtPlanHistoryController(DebtPlanHistoryService history) {
        this.history = history;
    }

    /** {@code range} is {@code 1y} or {@code all} (the default). */
    @GetMapping("/history")
    DebtPlanHistoryResponse history(
            TransportAuthentication caller,
            @RequestParam(defaultValue = PlanHistoryRange.DEFAULT) String range) {
        return DebtPlanHistoryResponse.of(history.history(caller.userId(), range));
    }
}
