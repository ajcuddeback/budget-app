package com.budgetowl.debt.web;

import com.budgetowl.auth.service.TransportAuthentication;
import com.budgetowl.debt.service.DebtService;
import com.budgetowl.debt.web.DebtRequests.AddCardRequest;
import com.budgetowl.debt.web.DebtResponses.DebtDetailResponse;
import com.budgetowl.idempotency.web.Idempotent;
import jakarta.validation.Valid;
import java.net.URI;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * <b>Add to debt plan</b>, pressed on a card (docs/features/money-flow.md, "Cards and the debt
 * plan"). A sub-resource of the card, answered with the debt exactly as {@code POST /api/debts}
 * answers. Not {@code @Validated}, for the reason {@code DebtController} gives.
 */
@RestController
public class CardDebtController {

    private final DebtService debts;

    public CardDebtController(DebtService debts) {
        this.debts = debts;
    }

    /** {@code OWNER} or {@code MEMBER}, enforced in the service. */
    @PostMapping("/api/accounts/{id}/debt")
    @Idempotent
    ResponseEntity<DebtDetailResponse> addCard(
            TransportAuthentication caller,
            @PathVariable UUID id,
            @Valid @RequestBody AddCardRequest body) {
        DebtDetailResponse created =
                DebtDetailResponse.of(
                        debts.addCard(caller.userId(), id, body.minimumPayment(), body.apr()));
        return ResponseEntity.created(URI.create("/api/debts/" + created.debt().id()))
                .body(created);
    }
}
