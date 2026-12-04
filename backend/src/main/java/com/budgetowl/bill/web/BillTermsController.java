package com.budgetowl.bill.web;

import com.budgetowl.auth.service.TransportAuthentication;
import com.budgetowl.bill.service.BillTermsHistoryService;
import com.budgetowl.bill.web.BillResponses.BillTermsResponse;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * A bill's amount history (ADR-0056, docs/features/bills-and-income.md): the rows its amount has
 * had, and removing one.
 *
 * <p>No household in any path (ADR-0026): it is resolved from the caller's verified membership in
 * the service, and a bill or a row that is not the household's is a {@code 404}. A {@code VIEWER}
 * may list and may not remove; the service enforces it, never this class. A change is made with
 * {@code PATCH /api/bills/{id}} and its {@code effectiveFrom}.
 */
@RestController
@RequestMapping("/api/bills/{id}/terms")
public class BillTermsController {

    private final BillTermsHistoryService terms;

    public BillTermsController(BillTermsHistoryService terms) {
        this.terms = terms;
    }

    /** The rows, oldest first; the first has no date and has always applied. */
    @GetMapping
    List<BillTermsResponse> list(TransportAuthentication caller, @PathVariable UUID id) {
        return terms.list(caller.userId(), id).stream().map(BillTermsResponse::of).toList();
    }

    /** Removes a row; the amount falls back to the row before it. The first row stays. */
    @DeleteMapping("/{termsId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void remove(TransportAuthentication caller, @PathVariable UUID id, @PathVariable UUID termsId) {
        terms.remove(caller.userId(), id, termsId);
    }
}
