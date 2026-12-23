package com.budgetowl.card.web;

import com.budgetowl.auth.service.TransportAuthentication;
import com.budgetowl.card.service.CardPaymentService;
import com.budgetowl.card.service.LumpSumView;
import com.budgetowl.card.service.NewLumpSum;
import com.budgetowl.card.web.CardRequests.PayCardsRequest;
import com.budgetowl.card.web.CardResponses.LumpSumResponse;
import com.budgetowl.common.DeclinedBankRows;
import com.budgetowl.idempotency.web.Idempotent;
import jakarta.validation.Valid;
import java.net.URI;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * <b>Pay a card</b>: one account's money into one to five cards at once (docs/features/
 * money-flow.md, "Pay a card"). Undoing a card's payment is {@code DELETE /api/transfers/{id}}.
 *
 * <p>Thin, as every controller here: the household, the role and every id are the service's to
 * resolve, and nothing in a body names a household or a user.
 */
@RestController
@RequestMapping("/api/card-payments")
public class CardPaymentController {

    private final CardPaymentService payments;

    public CardPaymentController(CardPaymentService payments) {
        this.payments = payments;
    }

    /** {@code OWNER} or {@code MEMBER}, enforced in the service. */
    @PostMapping
    @Idempotent
    ResponseEntity<LumpSumResponse> pay(
            TransportAuthentication caller, @Valid @RequestBody PayCardsRequest body) {
        DeclinedBankRows.declare(body.bankRowsDeclined());
        LumpSumView paid =
                payments.pay(
                        caller.userId(),
                        new NewLumpSum(
                                body.fromAccountId(),
                                body.date(),
                                body.note(),
                                body.cards().stream()
                                        .map(
                                                card ->
                                                        new NewLumpSum.Line(
                                                                card.accountId(), card.amount()))
                                        .toList(),
                                null,
                                body.bankMatchTokens()));
        // A lump sum has no address of its own; each card's payment is a transfer.
        URI location = URI.create("/api/transfers/" + paid.payments().getFirst().transferGroupId());
        return ResponseEntity.created(location).body(LumpSumResponse.of(paid));
    }
}
