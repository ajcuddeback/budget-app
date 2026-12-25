package com.budgetowl.rule.web;

import com.budgetowl.auth.service.TransportAuthentication;
import com.budgetowl.common.web.PageResponse;
import com.budgetowl.rule.service.RuleService;
import com.budgetowl.rule.service.RuleViews.ApplyPreview;
import com.budgetowl.rule.service.RuleViews.RuleView;
import com.budgetowl.rule.service.RuleViews.RunView;
import com.budgetowl.rule.service.RuleViews.UndoView;
import com.budgetowl.rule.web.RuleRequests.OrderRequest;
import com.budgetowl.rule.web.RuleRequests.ReplaceRuleRequest;
import com.budgetowl.rule.web.RuleRequests.RuleRequest;
import jakarta.validation.Valid;
import java.net.URI;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Rules (#97, docs/features/transaction-rules.md). Every route needs a session or a token; every
 * write needs {@code OWNER} or {@code MEMBER}, checked in the service before any lookup.
 */
@RestController
public class RuleController {

    private final RuleService rules;

    public RuleController(RuleService rules) {
        this.rules = rules;
    }

    /**
     * Every rule, in order, as one page: the cap is the list's size, so a client never pages and
     * the order is never split across pages.
     */
    @GetMapping("/api/rules")
    PageResponse<RuleView> list(TransportAuthentication caller) {
        List<RuleView> all = rules.list(caller.userId());
        return new PageResponse<>(all, 0, Math.max(all.size(), 1), all.size(), 1);
    }

    @PostMapping("/api/rules")
    ResponseEntity<RuleView> create(
            TransportAuthentication caller, @Valid @RequestBody RuleRequest request) {
        RuleView created = rules.create(caller.userId(), request.input());
        return ResponseEntity.created(URI.create("/api/rules/" + created.id())).body(created);
    }

    @PatchMapping("/api/rules/{id}")
    RuleView replace(
            TransportAuthentication caller,
            @PathVariable UUID id,
            @Valid @RequestBody ReplaceRuleRequest request) {
        return rules.replace(
                caller.userId(),
                id,
                request.input(),
                request.investmentIdMentioned(),
                request.version());
    }

    @DeleteMapping("/api/rules/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(TransportAuthentication caller, @PathVariable UUID id) {
        rules.delete(caller.userId(), id);
    }

    @PutMapping("/api/rules/order")
    PageResponse<RuleView> reorder(
            TransportAuthentication caller, @Valid @RequestBody OrderRequest request) {
        List<RuleView> all = rules.reorder(caller.userId(), request.ids());
        return new PageResponse<>(all, 0, Math.max(all.size(), 1), all.size(), 1);
    }

    /** {@code POST} although it writes nothing: it is an action's preview, never cached. */
    @PostMapping("/api/rules/{id}/apply-preview")
    ApplyPreview previewApply(TransportAuthentication caller, @PathVariable UUID id) {
        return rules.previewApply(caller.userId(), id);
    }

    @PostMapping("/api/rules/{id}/apply")
    RunView apply(TransportAuthentication caller, @PathVariable UUID id) {
        return rules.apply(caller.userId(), id);
    }

    @PostMapping("/api/rule-runs/{id}/undo")
    UndoView undo(TransportAuthentication caller, @PathVariable UUID id) {
        return rules.undo(caller.userId(), id);
    }
}
