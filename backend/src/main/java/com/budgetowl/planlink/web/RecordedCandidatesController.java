package com.budgetowl.planlink.web;

import com.budgetowl.auth.service.TransportAuthentication;
import com.budgetowl.planlink.service.PlanLinkCandidateService;
import com.budgetowl.planlink.web.PlanLinkResponses.TransactionCandidatesResponse;
import java.time.LocalDate;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * The pickers from the plan's side: which transaction already recorded paid this bill's occurrence
 * (#112), or is this paycheck's deposit (#115). Any member may read. The bill or source, and the
 * account when one is named, are looked up through the caller's household, so another household's
 * is a {@code 404}. Attaching is the occurrence's or paycheck's own {@code PUT}, or {@code POST
 * /api/transactions/{id}/plan-link}.
 */
@RestController
public class RecordedCandidatesController {

    private final PlanLinkCandidateService candidates;

    public RecordedCandidatesController(PlanLinkCandidateService candidates) {
        this.candidates = candidates;
    }

    /**
     * Money-out transactions in the household's currency that nothing in the plan owns, within 14
     * days either side of {@code dueDate}, nearest first, at most 50 ({@code truncated}), the one
     * that looks like the payment marked {@code suggestedBy}. The occurrence need not exist yet.
     * {@code accountId} narrows to one account.
     */
    @GetMapping("/api/bills/{billId}/occurrences/{dueDate}/transaction-candidates")
    TransactionCandidatesResponse transactionCandidates(
            TransportAuthentication caller,
            @PathVariable UUID billId,
            @PathVariable LocalDate dueDate,
            @RequestParam(required = false) UUID accountId) {
        return TransactionCandidatesResponse.of(
                candidates.transactionsFor(caller.userId(), billId, dueDate, accountId));
    }

    /** The same for a paycheck: money in near {@code payDate}, the one named like it marked. */
    @GetMapping("/api/income/{sourceId}/paychecks/{payDate}/deposit-candidates")
    TransactionCandidatesResponse depositCandidates(
            TransportAuthentication caller,
            @PathVariable UUID sourceId,
            @PathVariable LocalDate payDate,
            @RequestParam(required = false) UUID accountId) {
        return TransactionCandidatesResponse.of(
                candidates.depositsFor(caller.userId(), sourceId, payDate, accountId));
    }
}
