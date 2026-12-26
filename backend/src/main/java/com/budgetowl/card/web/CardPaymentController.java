package com.budgetowl.card.web;

import com.budgetowl.auth.service.TransportAuthentication;
import com.budgetowl.bankpair.service.CardPaymentQuestions;
import com.budgetowl.card.service.CardPaymentExtras;
import com.budgetowl.card.service.CardPaymentService;
import com.budgetowl.card.service.LumpSumView;
import com.budgetowl.card.service.NewLumpSum;
import com.budgetowl.card.web.CardRequests.PayCardsRequest;
import com.budgetowl.card.web.CardResponses.LumpSumResponse;
import com.budgetowl.common.DeclinedBankRows;
import com.budgetowl.idempotency.web.Idempotent;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import java.math.BigDecimal;
import java.net.URI;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * <b>Pay a card</b>: one account's money into one to five cards at once (docs/features/
 * money-flow.md, "Pay a card"). Undoing a card's payment is {@code DELETE /api/transfers/{id}}.
 * Whether a payment counts toward the month's planned extra (#172) is answered here too.
 *
 * <p>Thin, as every controller here: the household, the role and every id are the service's to
 * resolve, and nothing in a body names a household or a user.
 */
@RestController
@RequestMapping("/api/card-payments")
public class CardPaymentController {

    private final CardPaymentService payments;
    private final CardPaymentExtras extras;
    private final CardPaymentQuestions questions;

    public CardPaymentController(
            CardPaymentService payments, CardPaymentExtras extras, CardPaymentQuestions questions) {
        this.payments = payments;
        this.extras = extras;
        this.questions = questions;
    }

    /** Yes to "Was this a payment to {card}?": the card it paid. */
    public record FromRowRequest(@NotNull UUID cardId) {}

    /**
     * Yes to Needs you's "Was this a payment to {card}?" (#176, G11): the bank's row is recorded as
     * Pay a card records a payment, with the row as the money that left (rule 30). Undo is {@code
     * DELETE /api/transfers/{id}}, which leaves the row. {@code OWNER} or {@code MEMBER}; {@code
     * 409 conflict} when the row is no longer asked about or the card is not one it offers.
     */
    @PostMapping("/from-row/{transactionId}")
    @Idempotent
    ResponseEntity<LumpSumResponse> payFromRow(
            TransportAuthentication caller,
            @PathVariable UUID transactionId,
            @Valid @RequestBody FromRowRequest body) {
        LumpSumView paid = questions.pay(caller.userId(), transactionId, body.cardId());
        URI location = URI.create("/api/transfers/" + paid.payments().getFirst().transferGroupId());
        return ResponseEntity.created(location).body(LumpSumResponse.of(paid));
    }

    /** No to "Was this a payment to {card}?": never asked about, or paired, again. */
    @PostMapping("/from-row/{transactionId}/not-a-card-payment")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void notACardPayment(TransportAuthentication caller, @PathVariable UUID transactionId) {
        questions.notACardPayment(caller.userId(), transactionId);
    }

    /**
     * The answer to "Count the extra $X toward {Month}'s planned extra?" (#172): the planned extra
     * and the amount the question offered, and Yes ({@code count} true) or No.
     */
    public record CountExtraRequest(
            @NotNull Boolean count,
            @NotNull UUID plannedExtraId,
            @NotBlank @Pattern(regexp = AMOUNT, message = AMOUNT_MESSAGE) String amount) {

        @Override
        public String toString() {
            return "CountExtraRequest[" + plannedExtraId + "]";
        }
    }

    private static final String AMOUNT = "[0-9]{1,15}(\\.[0-9]{1,4})?";

    private static final String AMOUNT_MESSAGE =
            "must be a positive decimal amount with at most 15 integer digits and 4 decimal places";

    /**
     * Answers Needs you's question about a card payment. A planning figure: no money moves. {@code
     * OWNER} or {@code MEMBER}, enforced in the service; {@code 409 conflict} when the question has
     * gone or changed since it was read.
     */
    @PostMapping("/{transferGroupId}/count-extra")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void countExtra(
            TransportAuthentication caller,
            @PathVariable UUID transferGroupId,
            @Valid @RequestBody CountExtraRequest body) {
        extras.answer(
                caller.userId(),
                transferGroupId,
                body.count(),
                body.plannedExtraId(),
                new BigDecimal(body.amount()));
    }

    /** Stop counting this: the card payment counts toward no planned extra. Nothing moves. */
    @DeleteMapping("/{transferGroupId}/count-extra")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void stopCounting(TransportAuthentication caller, @PathVariable UUID transferGroupId) {
        extras.stopCounting(caller.userId(), transferGroupId);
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
                                                                card.accountId(),
                                                                card.amount(),
                                                                card.plannedExtraId(),
                                                                card.plannedExtraPart(),
                                                                card.countExtra()))
                                        .toList(),
                                null,
                                body.bankMatchTokens()));
        // A lump sum has no address of its own; each card's payment is a transfer.
        URI location = URI.create("/api/transfers/" + paid.payments().getFirst().transferGroupId());
        return ResponseEntity.created(location).body(LumpSumResponse.of(paid));
    }
}
