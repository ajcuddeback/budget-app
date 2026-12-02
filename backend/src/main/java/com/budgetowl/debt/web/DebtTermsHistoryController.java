package com.budgetowl.debt.web;

import com.budgetowl.auth.service.TransportAuthentication;
import com.budgetowl.debt.service.DebtTermsHistoryService;
import com.budgetowl.debt.web.DebtResponses.DebtTermsRowResponse;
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
 * A debt's history of terms (ADR-0056, docs/features/bills-and-income.md): the rows its terms have
 * had, and removing one.
 *
 * <p>No household in any path (ADR-0026): it is resolved from the caller's verified membership in
 * the service, and a debt or a row that is not the household's is a {@code 404}. A {@code VIEWER}
 * may list and may not remove; the service enforces it, never this class. A change is made with
 * {@code PATCH /api/debts/{id}} and its {@code effectiveMonth}.
 *
 * <p>Not {@code @Validated}, for the reason {@link DebtController} gives.
 */
@RestController
@RequestMapping("/api/debts/{id}/terms")
public class DebtTermsHistoryController {

    private final DebtTermsHistoryService terms;

    public DebtTermsHistoryController(DebtTermsHistoryService terms) {
        this.terms = terms;
    }

    /** The rows, oldest first; the first has no month and has always applied. */
    @GetMapping
    List<DebtTermsRowResponse> list(TransportAuthentication caller, @PathVariable UUID id) {
        return terms.list(caller.userId(), id).stream().map(DebtTermsRowResponse::of).toList();
    }

    /** Removes a row; the terms fall back to the row before it. The first row stays. */
    @DeleteMapping("/{termsId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void remove(TransportAuthentication caller, @PathVariable UUID id, @PathVariable UUID termsId) {
        terms.remove(caller.userId(), id, termsId);
    }
}
