package com.budgetowl.planner.web;

import com.budgetowl.auth.service.TransportAuthentication;
import com.budgetowl.common.web.PageResponse;
import com.budgetowl.planner.service.ApplyService;
import com.budgetowl.planner.service.ComparisonService;
import com.budgetowl.planner.service.PlannerService;
import com.budgetowl.planner.web.PlannerRequests.ApplyChangeRequest;
import com.budgetowl.planner.web.PlannerRequests.CreateChangeRequest;
import com.budgetowl.planner.web.PlannerRequests.CreateScenarioRequest;
import com.budgetowl.planner.web.PlannerRequests.RenameScenarioRequest;
import com.budgetowl.planner.web.PlannerRequests.ReplaceChangeRequest;
import com.budgetowl.planner.web.PlannerResponses.AppliedResponse;
import com.budgetowl.planner.web.PlannerResponses.ChangeResponse;
import com.budgetowl.planner.web.PlannerResponses.ComparisonResponse;
import com.budgetowl.planner.web.PlannerResponses.RunResponse;
import com.budgetowl.planner.web.PlannerResponses.ScenarioResponse;
import jakarta.validation.Valid;
import java.net.URI;
import java.time.YearMonth;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * The planner: household-shared scenarios, each an overlay of changes on the real plan, and a
 * one-month comparison (ADR-0061, docs/features/planner.md).
 *
 * <p>Authentication, CSRF (session only) and the transport are the security configuration's. The
 * role and the household are the service's: the household is the caller's membership, never a path
 * or body field, and a {@code VIEWER} reads and never writes.
 */
@RestController
@RequestMapping("/api/scenarios")
public class PlannerController {

    private final PlannerService planner;
    private final ComparisonService comparisons;
    private final ApplyService applier;

    public PlannerController(
            PlannerService planner, ComparisonService comparisons, ApplyService applier) {
        this.planner = planner;
        this.comparisons = comparisons;
        this.applier = applier;
    }

    @GetMapping
    PageResponse<ScenarioResponse> list(
            TransportAuthentication caller,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "50") int size) {
        return PageResponse.of(
                planner.list(caller.userId()).stream().map(ScenarioResponse::of).toList(),
                page,
                size);
    }

    @PostMapping
    ResponseEntity<ScenarioResponse> create(
            TransportAuthentication caller, @Valid @RequestBody CreateScenarioRequest body) {
        ScenarioResponse created =
                ScenarioResponse.of(planner.create(caller.userId(), body.name(), body.copyOf()));
        return ResponseEntity.created(URI.create("/api/scenarios/" + created.id())).body(created);
    }

    @GetMapping("/{id}")
    ScenarioResponse one(TransportAuthentication caller, @PathVariable UUID id) {
        return ScenarioResponse.of(planner.get(caller.userId(), id));
    }

    @PatchMapping("/{id}")
    ScenarioResponse rename(
            TransportAuthentication caller,
            @PathVariable UUID id,
            @Valid @RequestBody RenameScenarioRequest body) {
        return ScenarioResponse.of(
                planner.rename(caller.userId(), id, body.name(), body.version()));
    }

    @DeleteMapping("/{id}")
    ResponseEntity<Void> delete(TransportAuthentication caller, @PathVariable UUID id) {
        planner.delete(caller.userId(), id);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/{id}/changes")
    ResponseEntity<ChangeResponse> addChange(
            TransportAuthentication caller,
            @PathVariable UUID id,
            @Valid @RequestBody CreateChangeRequest body) {
        ChangeResponse created =
                ChangeResponse.of(
                        planner.addChange(
                                caller.userId(),
                                id,
                                new PlannerService.NewChange(
                                        body.kind(),
                                        body.targetType(),
                                        body.targetId(),
                                        body.payload())));
        return ResponseEntity.created(
                        URI.create("/api/scenarios/" + id + "/changes/" + created.id()))
                .body(created);
    }

    @PatchMapping("/{id}/changes/{changeId}")
    ChangeResponse replaceChange(
            TransportAuthentication caller,
            @PathVariable UUID id,
            @PathVariable UUID changeId,
            @Valid @RequestBody ReplaceChangeRequest body) {
        return ChangeResponse.of(
                planner.replaceChange(caller.userId(), id, changeId, body.payload()));
    }

    @DeleteMapping("/{id}/changes/{changeId}")
    ResponseEntity<Void> deleteChange(
            TransportAuthentication caller, @PathVariable UUID id, @PathVariable UUID changeId) {
        planner.deleteChange(caller.userId(), id, changeId);
        return ResponseEntity.noContent().build();
    }

    /**
     * One month, real beside scenario.
     *
     * @param month {@code 2027-03}: this month or up to 24 months ahead. Next month when absent
     */
    @GetMapping("/{id}/comparison")
    ComparisonResponse comparison(
            TransportAuthentication caller,
            @PathVariable UUID id,
            @RequestParam(required = false) YearMonth month) {
        return ComparisonResponse.of(comparisons.compare(caller.userId(), id, month));
    }

    /** The next 12 months from next month, real beside scenario (#86). */
    @GetMapping("/{id}/months")
    RunResponse months(TransportAuthentication caller, @PathVariable UUID id) {
        return RunResponse.of(comparisons.run(caller.userId(), id));
    }

    /**
     * Applies this one change to the real plan, through the real write. {@code OWNER} or {@code
     * MEMBER}, enforced in the service and again by the live write. A retry is a {@code 404}: the
     * change is consumed in the same transaction.
     */
    @PostMapping("/{id}/changes/{changeId}/apply")
    AppliedResponse apply(
            TransportAuthentication caller,
            @PathVariable UUID id,
            @PathVariable UUID changeId,
            @Valid @RequestBody(required = false) ApplyChangeRequest body) {
        ApplyService.Applied applied =
                applier.apply(
                        caller.userId(),
                        id,
                        changeId,
                        body == null ? null : body.targetVersion(),
                        body == null ? null : body.today());
        // The write has committed; the scenario is read in a transaction of its own.
        return AppliedResponse.of(applied, planner.readAfterWrite(caller.userId(), id));
    }
}
