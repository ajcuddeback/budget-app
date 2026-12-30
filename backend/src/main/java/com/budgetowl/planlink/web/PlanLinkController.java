package com.budgetowl.planlink.web;

import com.budgetowl.auth.service.TransportAuthentication;
import com.budgetowl.planlink.service.PlanLinkCandidateService;
import com.budgetowl.planlink.service.PlanLinkService;
import com.budgetowl.planlink.service.PlanLinkViews.Attached;
import com.budgetowl.planlink.web.PlanLinkRequests.AttachToPlanRequest;
import com.budgetowl.planlink.web.PlanLinkResponses.PlanCandidatesResponse;
import com.budgetowl.planlink.web.PlanLinkResponses.PlanLinkResponse;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Settling an existing transaction against the bill or paycheck it paid (#112).
 *
 * <p>No household anywhere in a path or body: it is the caller's verified membership, resolved in
 * the service, and a transaction, bill or source of another household is a {@code 404}. Reading
 * candidates is open to any member; attaching and detaching are not for a {@code VIEWER}. Both
 * credential transports see the same endpoints and the same checks.
 */
@RestController
@RequestMapping("/api/transactions/{id}")
public class PlanLinkController {

    private final PlanLinkCandidateService candidates;
    private final PlanLinkService links;

    public PlanLinkController(PlanLinkCandidateService candidates, PlanLinkService links) {
        this.candidates = candidates;
        this.links = links;
    }

    /**
     * The unpaid bill occurrences (money out) or expected paychecks (money in) this transaction
     * could settle, from its month and the month either side, with at most one marked suggested. A
     * transaction that cannot be attached (a transfer, another currency, already owned) gets {@code
     * kind: NONE} and a {@code reason}, not an error.
     *
     * <p>{@code wider=true} (0.10.2), for money in: every active source's open paychecks over
     * months either side, when nothing near the date is the one. An older server ignores it.
     */
    @GetMapping("/plan-candidates")
    PlanCandidatesResponse candidates(
            TransportAuthentication caller,
            @PathVariable UUID id,
            @RequestParam(name = "wider", required = false, defaultValue = "false") boolean wider) {
        return PlanCandidatesResponse.of(candidates.candidates(caller.userId(), id, wider));
    }

    /**
     * Attaches the transaction: the occurrence becomes {@code PAID} for the transaction's amount
     * and date, or the paycheck received. Writes no transaction and moves no balance. A second
     * attach, or an occurrence already settled, is a {@code 409}.
     */
    @PostMapping("/plan-link")
    PlanLinkResponse attach(
            TransportAuthentication caller,
            @PathVariable UUID id,
            @Valid @RequestBody AttachToPlanRequest body) {
        Attached attached =
                body.billId() != null
                        ? links.attachToBill(
                                caller.userId(),
                                id,
                                body.billId(),
                                body.dueDate(),
                                body.remembers(),
                                body.recordDebtPayment(),
                                Boolean.TRUE.equals(body.secondDebtPayment()))
                        : body.replacesRecordedDeposit()
                                ? links.replaceRecordedDeposit(
                                        caller.userId(), id, body.incomeSourceId(), body.payDate())
                                : links.attachToIncome(
                                        caller.userId(), id, body.incomeSourceId(), body.payDate());
        return PlanLinkResponse.of(attached);
    }

    /**
     * Undo: the occurrence goes back to {@code DUE} (or the paycheck to expected) and the
     * transaction stays in the ledger, unplanned again. {@code 404} when nothing is attached.
     */
    @DeleteMapping("/plan-link")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void detach(TransportAuthentication caller, @PathVariable UUID id) {
        links.detach(caller.userId(), id);
    }
}
