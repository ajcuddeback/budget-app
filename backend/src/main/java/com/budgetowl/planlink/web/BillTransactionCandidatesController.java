package com.budgetowl.planlink.web;

import com.budgetowl.auth.service.TransportAuthentication;
import com.budgetowl.planlink.service.PlanLinkCandidateService;
import com.budgetowl.planlink.web.PlanLinkResponses.BillTransactionCandidatesResponse;
import java.time.LocalDate;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * The picker from the bill's side (#112): which existing transaction paid this occurrence. Any
 * member may read. The bill, and the account when one is named, are looked up through the caller's
 * household, so another household's is a {@code 404}. Attaching is {@code POST
 * /api/transactions/{id}/plan-link}.
 */
@RestController
@RequestMapping("/api/bills/{billId}/occurrences/{dueDate}")
public class BillTransactionCandidatesController {

    private final PlanLinkCandidateService candidates;

    public BillTransactionCandidatesController(PlanLinkCandidateService candidates) {
        this.candidates = candidates;
    }

    /**
     * Money-out transactions in the household's currency that nothing in the plan owns, within 14
     * days either side of {@code dueDate}, nearest first, at most 50 ({@code truncated}). The
     * occurrence need not exist yet. {@code accountId} narrows to one account.
     */
    @GetMapping("/transaction-candidates")
    BillTransactionCandidatesResponse transactionCandidates(
            TransportAuthentication caller,
            @PathVariable UUID billId,
            @PathVariable LocalDate dueDate,
            @RequestParam(required = false) UUID accountId) {
        return BillTransactionCandidatesResponse.of(
                candidates.transactionsFor(caller.userId(), billId, dueDate, accountId));
    }
}
