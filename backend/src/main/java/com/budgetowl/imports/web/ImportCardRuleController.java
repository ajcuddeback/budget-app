package com.budgetowl.imports.web;

import com.budgetowl.auth.service.TransportAuthentication;
import com.budgetowl.common.web.PageResponse;
import com.budgetowl.imports.service.ImportCardRuleService;
import com.budgetowl.imports.service.ImportCardRuleService.RuleView;
import com.budgetowl.imports.web.ImportResponses.CardRuleResponse;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * The card payment rules saved for a card (docs/features/file-import.md rule 13, #65): listed and
 * removable on the card's page. A sub-resource of the card; its id in the path is a lookup key and
 * another household's is a {@code 404}. Rules are made by an import, never here.
 */
@RestController
@RequestMapping("/api/accounts/{accountId}/import-card-rules")
public class ImportCardRuleController {

    private final ImportCardRuleService rules;

    public ImportCardRuleController(ImportCardRuleService rules) {
        this.rules = rules;
    }

    /** Any member, a viewer included. */
    @GetMapping
    PageResponse<CardRuleResponse> list(
            TransportAuthentication caller,
            @PathVariable UUID accountId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "50") int size) {
        List<RuleView> all = rules.list(caller.userId(), accountId);
        return PageResponse.of(all.stream().map(CardRuleResponse::of).toList(), page, size);
    }

    /** {@code OWNER} or {@code MEMBER}. */
    @DeleteMapping("/{ruleId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(
            TransportAuthentication caller,
            @PathVariable UUID accountId,
            @PathVariable UUID ruleId) {
        rules.delete(caller.userId(), accountId, ruleId);
    }
}
