package com.budgetowl.card.web;

import com.budgetowl.auth.service.TransportAuthentication;
import com.budgetowl.card.service.CardPaymentResult;
import com.budgetowl.card.service.CardService;
import com.budgetowl.card.service.NewCardPayment;
import com.budgetowl.card.web.CardRequests.CardChargeRequest;
import com.budgetowl.card.web.CardRequests.PayCardRequest;
import com.budgetowl.card.web.CardResponses.CardResponse;
import com.budgetowl.card.web.CardResponses.PaidCardResponse;
import com.budgetowl.common.DeclinedBankRows;
import com.budgetowl.idempotency.web.Idempotent;
import com.budgetowl.transaction.service.TransactionView;
import com.budgetowl.transaction.web.TransactionResponses.TransactionResponse;
import jakarta.validation.Valid;
import java.net.URI;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * A credit card's page and its two writes (docs/features/money-flow.md, "Card items"). Undoing a
 * payment is {@code DELETE /api/transfers/{id}}: the payment is that transfer.
 *
 * <p>Thin, as every controller here: the household, the role and every id are the service's to
 * resolve, and nothing in a body names a household or a user.
 */
@RestController
@RequestMapping("/api/accounts/{id}")
public class CardController {

    private final CardService cards;

    public CardController(CardService cards) {
        this.cards = cards;
    }

    @GetMapping("/card")
    CardResponse card(TransportAuthentication caller, @PathVariable UUID id) {
        return CardResponse.of(cards.card(caller.userId(), id));
    }

    /** {@code OWNER} or {@code MEMBER}, enforced in the service. */
    @PostMapping("/card-payments")
    @Idempotent
    ResponseEntity<PaidCardResponse> pay(
            TransportAuthentication caller,
            @PathVariable UUID id,
            @Valid @RequestBody PayCardRequest body) {
        DeclinedBankRows.declare(body.bankRowsDeclined());
        CardPaymentResult payment =
                cards.pay(
                        caller.userId(),
                        id,
                        new NewCardPayment(
                                body.fromAccountId(),
                                body.amount(),
                                body.date(),
                                body.itemIds(),
                                body.note(),
                                body.bankMatchTokens()));
        return ResponseEntity.created(
                        URI.create("/api/transfers/" + payment.payment().transferGroupId()))
                .body(PaidCardResponse.of(payment));
    }

    /** {@code OWNER} or {@code MEMBER}, enforced in the service. */
    @PostMapping("/card-charges")
    @Idempotent
    ResponseEntity<TransactionResponse> charge(
            TransportAuthentication caller,
            @PathVariable UUID id,
            @Valid @RequestBody CardChargeRequest body) {
        TransactionView charged =
                cards.charge(caller.userId(), id, body.kind(), body.amount(), body.date());
        return ResponseEntity.created(URI.create("/api/transactions/" + charged.id()))
                .body(TransactionResponse.of(charged));
    }
}
