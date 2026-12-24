package com.budgetowl.bank.web;

import com.budgetowl.auth.service.TransportAuthentication;
import com.budgetowl.bank.service.BankMatchService;
import com.budgetowl.bank.service.BankViews;
import com.budgetowl.bank.web.BankRequests.AnswerRequest;
import com.budgetowl.bank.web.BankResponses.AnswerResponse;
import com.budgetowl.bank.web.BankResponses.QuestionResponse;
import com.budgetowl.common.web.PageResponse;
import com.budgetowl.idempotency.web.Idempotent;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** "Same one?" (rules 22 to 25). */
@RestController
@RequestMapping("/api/bank-matches")
public class BankMatchController {

    private final BankMatchService matches;

    public BankMatchController(BankMatchService matches) {
        this.matches = matches;
    }

    @GetMapping
    PageResponse<QuestionResponse> list(
            TransportAuthentication caller,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "50") int size) {
        BankViews.Questions found = matches.list(caller.userId(), page, size);
        return new PageResponse<>(
                found.content().stream().map(QuestionResponse::of).toList(),
                found.page(),
                found.size(),
                found.totalElements(),
                found.totalPages());
    }

    @PostMapping("/{id}/answer")
    @Idempotent
    AnswerResponse answer(
            TransportAuthentication caller,
            @PathVariable UUID id,
            @Valid @RequestBody AnswerRequest body) {
        UUID row =
                matches.answer(
                        caller.userId(),
                        id,
                        BankMatchService.Answer.valueOf(body.answer()),
                        body.matchToken());
        return new AnswerResponse(body.answer(), row);
    }
}
