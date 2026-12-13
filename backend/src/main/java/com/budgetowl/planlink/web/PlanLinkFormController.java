package com.budgetowl.planlink.web;

import com.budgetowl.auth.service.TransportAuthentication;
import com.budgetowl.payee.domain.Payee;
import com.budgetowl.planlink.service.PlanLinkFormService;
import com.budgetowl.planlink.service.PlanLinkViews.Direction;
import com.budgetowl.planlink.service.PlanLinkViews.FormQuery;
import com.budgetowl.planlink.web.PlanLinkResponses.PlanCandidatesResponse;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.util.UUID;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * The choices behind the transaction form's "Pays a bill" and "Paycheck" fields, asked before the
 * transaction exists (#115).
 *
 * <p>A {@code GET} with typed query parameters: it reads and writes nothing, and a payee typed but
 * not yet saved is not created by asking. No household anywhere in it (it is the caller's verified
 * membership, resolved in the service); an account or payee that is not the household's is a {@code
 * 404}. Open to any member, a {@code VIEWER} included, and identical under both credential
 * transports. Not {@code @Validated}: Spring validates constrained parameters natively.
 */
@RestController
@RequestMapping("/api/plan-candidates")
public class PlanLinkFormController {

    private static final String AMOUNT = "^[+-]?\\d{1,15}(\\.\\d{1,4})?$";

    private final PlanLinkFormService form;

    public PlanLinkFormController(PlanLinkFormService form) {
        this.form = form;
    }

    /**
     * The unpaid bill occurrences (money out) or expected paychecks (money in) due within a week of
     * {@code date}, nearest first, and at most one marked suggested: a charge rule for the payee
     * and account, or a payee whose name is the bill's. Never the amount alone.
     *
     * <p>The answer has the shape of {@code GET /api/transactions/{id}/plan-candidates}, with no
     * {@code transactionId}.
     *
     * @param date the transaction's date
     * @param direction {@code OUT} for a bill, {@code IN} for a paycheck
     * @param amount optional; its sign is ignored. Only feeds the informational {@code
     *     amountMatches}
     * @param accountId optional; with a payee it finds the charge rule
     * @param payeeId an existing payee; wins over {@code payeeName}
     * @param payeeName what was typed, for a payee not yet saved
     * @param currency the account's, when known; one other than the household's is offered nothing
     */
    @GetMapping
    PlanCandidatesResponse candidates(
            TransportAuthentication caller,
            @RequestParam @NotNull @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
            @RequestParam @NotNull Direction direction,
            @RequestParam(required = false)
                    @Pattern(regexp = AMOUNT, message = "must be a signed decimal")
                    String amount,
            @RequestParam(required = false) UUID accountId,
            @RequestParam(required = false) UUID payeeId,
            @RequestParam(required = false) @Size(max = Payee.NAME_MAX_LENGTH) String payeeName,
            @RequestParam(required = false) @Pattern(regexp = "^[A-Z]{3}$") String currency) {
        return PlanCandidatesResponse.of(
                form.candidates(
                        caller.userId(),
                        new FormQuery(
                                date, direction, amount, accountId, payeeId, payeeName, currency)));
    }
}
