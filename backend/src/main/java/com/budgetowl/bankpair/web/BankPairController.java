package com.budgetowl.bankpair.web;

import com.budgetowl.auth.service.TransportAuthentication;
import com.budgetowl.bankpair.service.BankPairService;
import com.budgetowl.bankpair.service.PairSuggestions;
import com.budgetowl.bankpair.web.BankPairDtos.AnswerRequest;
import com.budgetowl.bankpair.web.BankPairDtos.AnswerResponse;
import com.budgetowl.bankpair.web.BankPairDtos.DismissRequest;
import com.budgetowl.bankpair.web.BankPairDtos.OverviewResponse;
import com.budgetowl.bankpair.web.BankPairDtos.SuggestionsResponse;
import com.budgetowl.idempotency.web.Idempotent;
import com.budgetowl.transaction.web.TransactionResponses.TransactionResponse;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Card payments and transfers matched between bank-linked accounts (ADR-0082,
 * docs/features/bank-connections.md rule 28c). Any member reads; an {@code OWNER} or {@code MEMBER}
 * writes. Every id is a lookup key resolved through the caller's household.
 */
@RestController
@RequestMapping("/api/bank-pairs")
public class BankPairController {

    private final BankPairService pairs;
    private final PairSuggestions suggestions;

    public BankPairController(BankPairService pairs, PairSuggestions suggestions) {
        this.pairs = pairs;
        this.suggestions = suggestions;
    }

    /**
     * The likely other half of a synced row for the hand pairing's list (rule 12 as amended by
     * ADR-0082, 2026-12-30): equal and opposite synced rows in another account, nearest date first.
     * Suggests only; any member may read; another household's row is {@code 404}.
     */
    @GetMapping("/rows/{transactionId}/suggestions")
    SuggestionsResponse suggestions(
            TransportAuthentication caller, @PathVariable UUID transactionId) {
        return new SuggestionsResponse(
                suggestions.suggestions(caller.userId(), transactionId).stream()
                        .map(TransactionResponse::of)
                        .toList());
    }

    @GetMapping
    OverviewResponse overview(TransportAuthentication caller) {
        return OverviewResponse.of(pairs.overview(caller.userId()));
    }

    @PostMapping("/{id}/undo")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Idempotent
    void undo(TransportAuthentication caller, @PathVariable UUID id) {
        pairs.undo(caller.userId(), id);
    }

    /** Hides the batched "matched" line: every notice it counted, at once. */
    @PostMapping("/dismiss")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void dismiss(TransportAuthentication caller, @Valid @RequestBody DismissRequest body) {
        pairs.dismiss(caller.userId(), body.ids());
    }

    @PostMapping("/rows/{transactionId}/answer")
    @Idempotent
    AnswerResponse answer(
            TransportAuthentication caller,
            @PathVariable UUID transactionId,
            @Valid @RequestBody AnswerRequest body) {
        return AnswerResponse.of(
                pairs.answer(
                        caller.userId(),
                        transactionId,
                        BankPairService.Answer.valueOf(body.answer()),
                        body.withTransactionId()));
    }

    @DeleteMapping("/rows/{transactionId}/answer")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void forget(TransportAuthentication caller, @PathVariable UUID transactionId) {
        pairs.forget(caller.userId(), transactionId);
    }
}
