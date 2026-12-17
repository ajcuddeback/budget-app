package com.budgetowl.debt.web;

import com.budgetowl.auth.service.TransportAuthentication;
import com.budgetowl.debt.service.NewPlannedExtra;
import com.budgetowl.debt.service.PlannedExtraChanges;
import com.budgetowl.debt.service.PlannedExtraService;
import com.budgetowl.debt.web.PlannedExtraRequests.CreatePlannedExtraRequest;
import com.budgetowl.debt.web.PlannedExtraRequests.UpdatePlannedExtraRequest;
import com.budgetowl.debt.web.PlannedExtraResponses.PlannedExtraLimitsResponse;
import com.budgetowl.debt.web.PlannedExtraResponses.PlannedExtraPageResponse;
import com.budgetowl.debt.web.PlannedExtraResponses.PlannedExtraResponse;
import jakarta.validation.Valid;
import java.net.URI;
import java.time.YearMonth;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Extra payments planned for a month (ADR-0057, docs/features/debt-plan.md).
 *
 * <p>Household-scoped by the caller's verified membership and nothing in the request: another
 * household's id is a {@code 404}. A {@code VIEWER} reads and writes nothing, members write, and
 * the session transport's CSRF check applies as everywhere. Not {@code @Validated}, for the reason
 * {@link DebtPlanController} gives.
 */
@RestController
@RequestMapping("/api/debt-plan/planned-extras")
public class PlannedExtraController {

    private final PlannedExtraService plannedExtras;

    public PlannedExtraController(PlannedExtraService plannedExtras) {
        this.plannedExtras = plannedExtras;
    }

    /**
     * The household's planned extras, oldest month first, one page at a time.
     *
     * @param debtId only this debt's rows
     * @param month only this month's, {@code 2026-12}
     * @param from only this month and later
     */
    @GetMapping
    PlannedExtraPageResponse list(
            TransportAuthentication caller,
            @RequestParam(required = false) UUID debtId,
            @RequestParam(required = false) YearMonth month,
            @RequestParam(required = false) YearMonth from,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "50") int size) {
        return PlannedExtraPageResponse.of(
                plannedExtras.list(caller.userId(), debtId, month, from, page, size));
    }

    /**
     * The most a planned extra can be in a month: what the plan projects each debt (and Let the
     * plan decide) can still be paid in it without overpaying (opening balance plus interest, less
     * what the plan already pays). A {@code VIEWER} may read it.
     *
     * @param month {@code 2026-12}; this month or later, else {@code 422}
     * @param excludeId the row being edited, so its own amount is not counted against it
     */
    @GetMapping("/limits")
    PlannedExtraLimitsResponse limits(
            TransportAuthentication caller,
            @RequestParam YearMonth month,
            @RequestParam(required = false) UUID excludeId) {
        return PlannedExtraLimitsResponse.of(
                plannedExtras.limits(caller.userId(), month, excludeId));
    }

    /** Plans an extra for this month or a later one. A past month is {@code 422}. */
    @PostMapping
    ResponseEntity<PlannedExtraResponse> create(
            TransportAuthentication caller, @Valid @RequestBody CreatePlannedExtraRequest body) {
        PlannedExtraResponse created =
                PlannedExtraResponse.of(
                        plannedExtras.create(
                                caller.userId(),
                                new NewPlannedExtra(
                                        body.debtId(), body.month(), body.amount(), body.note())));
        return ResponseEntity.created(URI.create("/api/debt-plan/planned-extras/" + created.id()))
                .body(created);
    }

    /** Changes a planned extra. Requires the version the caller read. */
    @PatchMapping("/{id}")
    PlannedExtraResponse update(
            TransportAuthentication caller,
            @PathVariable UUID id,
            @Valid @RequestBody UpdatePlannedExtraRequest body) {
        return PlannedExtraResponse.of(
                plannedExtras.update(
                        caller.userId(),
                        id,
                        new PlannedExtraChanges(
                                body.month(),
                                body.amount(),
                                body.debtIdChange(),
                                body.noteChange(),
                                body.version())));
    }

    /** Removes a planned extra. The payments linked to it stay, unlinked. */
    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(TransportAuthentication caller, @PathVariable UUID id) {
        plannedExtras.delete(caller.userId(), id);
    }
}
