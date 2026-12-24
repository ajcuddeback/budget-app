package com.budgetowl.bill.web;

import com.budgetowl.auth.service.TransportAuthentication;
import com.budgetowl.bill.service.BillSuggestionService;
import com.budgetowl.bill.service.BillSuggestionService.Suggestion;
import com.budgetowl.common.web.PageResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * "Looks like a bill" (#98, docs/features/bills-and-income.md). Any member reads; answering needs
 * {@code OWNER} or {@code MEMBER}, checked in the service before any lookup.
 */
@RestController
public class BillSuggestionController {

    private final BillSuggestionService suggestions;

    public BillSuggestionController(BillSuggestionService suggestions) {
        this.suggestions = suggestions;
    }

    /** "Not a bill". */
    public record DismissRequest(@NotNull UUID payeeId) {}

    /** "Already have it": this payee's charges on this account pay that bill. */
    public record LinkRequest(
            @NotNull UUID payeeId, @NotNull UUID accountId, @NotNull UUID billId) {}

    /** At most twenty, so one page. */
    @GetMapping("/api/bill-suggestions")
    PageResponse<Suggestion> list(
            TransportAuthentication caller, @RequestParam(required = false) LocalDate today) {
        List<Suggestion> found = suggestions.list(caller.userId(), today);
        return new PageResponse<>(found, 0, Math.max(found.size(), 1), found.size(), 1);
    }

    @PostMapping("/api/bill-suggestions/dismissals")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void dismiss(TransportAuthentication caller, @Valid @RequestBody DismissRequest request) {
        suggestions.dismiss(caller.userId(), request.payeeId());
    }

    @DeleteMapping("/api/bill-suggestions/dismissals/{payeeId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void undismiss(TransportAuthentication caller, @PathVariable UUID payeeId) {
        suggestions.undismiss(caller.userId(), payeeId);
    }

    @PostMapping("/api/bill-suggestions/links")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void link(TransportAuthentication caller, @Valid @RequestBody LinkRequest request) {
        suggestions.link(caller.userId(), request.payeeId(), request.accountId(), request.billId());
    }
}
