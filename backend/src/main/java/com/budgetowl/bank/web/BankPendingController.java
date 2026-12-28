package com.budgetowl.bank.web;

import com.budgetowl.auth.service.TransportAuthentication;
import com.budgetowl.bank.service.BankPendingService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Pending at the bank (rule 18d) and "New" rows (rule 33d), #184. Any member: pending rows are read
 * only, and the seen mark is the caller's own.
 */
@RestController
public class BankPendingController {

    private final BankPendingService service;

    public BankPendingController(BankPendingService service) {
        this.service = service;
    }

    /** Newest first, at most 50; {@code count} covers all of them. */
    @GetMapping("/api/bank-pending")
    PendingResponse list(
            TransportAuthentication caller, @RequestParam(required = false) UUID accountId) {
        return PendingResponse.of(service.list(caller.userId(), accountId));
    }

    /** {@code 204}. Moves the caller's own mark forward only, and never past now. */
    @PutMapping("/api/bank-rows/seen")
    ResponseEntity<Void> seen(
            TransportAuthentication caller, @Valid @RequestBody SeenRequest body) {
        service.markSeen(caller.userId(), body.through());
        return ResponseEntity.noContent().build();
    }

    record SeenRequest(@NotNull Instant through) {

        @AssertTrue(message = "through must be from 1970-01-01 to 9999-12-31")
        boolean isThroughInRange() {
            return through == null || BankPendingService.isMarkable(through);
        }
    }

    /**
     * @param currency and {@code total}: only when one account was asked for
     */
    record PendingResponse(
            int count, BigDecimal total, String currency, List<EntryResponse> entries) {

        static PendingResponse of(BankPendingService.Pending found) {
            return new PendingResponse(
                    found.count(),
                    found.total() == null ? null : found.total().amount(),
                    found.total() == null ? null : found.total().currency().getCurrencyCode(),
                    found.entries().stream().map(EntryResponse::of).toList());
        }

        @Override
        public String toString() {
            return "PendingResponse[" + count + "]";
        }
    }

    record EntryResponse(
            UUID id,
            UUID accountId,
            String accountName,
            LocalDate date,
            BigDecimal amount,
            String currency,
            String payeeName,
            String description) {

        static EntryResponse of(BankPendingService.Entry entry) {
            return new EntryResponse(
                    entry.id(),
                    entry.accountId(),
                    entry.accountName(),
                    entry.date(),
                    entry.amount().amount(),
                    entry.amount().currency().getCurrencyCode(),
                    entry.payeeName(),
                    entry.description());
        }

        @Override
        public String toString() {
            return "EntryResponse[" + id + "]";
        }
    }
}
