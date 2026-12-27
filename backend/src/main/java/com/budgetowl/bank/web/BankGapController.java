package com.budgetowl.bank.web;

import com.budgetowl.auth.service.TransportAuthentication;
import com.budgetowl.bank.service.BankGapService;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

/** Why a linked account differs from the bank (rule 32b). Any member; reads only. */
@RestController
public class BankGapController {

    private final BankGapService gaps;

    public BankGapController(BankGapService gaps) {
        this.gaps = gaps;
    }

    @GetMapping("/api/accounts/{id}/bank-gap")
    GapResponse gap(TransportAuthentication caller, @PathVariable UUID id) {
        return GapResponse.of(gaps.gap(caller.userId(), id));
    }

    /** Amounts are decimal strings in {@code currency}, the account's. */
    record GapResponse(
            String currency,
            BigDecimal bankBalance,
            Instant asOf,
            LocalDate asOfDate,
            BigDecimal ledgerBalance,
            BigDecimal difference,
            int openQuestions,
            GroupResponse notAtBank,
            GroupResponse later,
            BigDecimal unexplained,
            PendingGroupResponse pendingAtBank,
            BigDecimal unexplainedAfterPending) {

        static GapResponse of(BankGapService.Gap gap) {
            return new GapResponse(
                    gap.bankBalance().currency().getCurrencyCode(),
                    gap.bankBalance().amount(),
                    gap.asOf(),
                    gap.asOfDate(),
                    gap.ledgerBalance().amount(),
                    gap.difference().amount(),
                    gap.openQuestions(),
                    GroupResponse.of(gap.notAtBank()),
                    GroupResponse.of(gap.later()),
                    gap.unexplained().amount(),
                    PendingGroupResponse.of(gap.pendingAtBank()),
                    gap.unexplainedAfterPending().amount());
        }

        @Override
        public String toString() {
            return "GapResponse[redacted]";
        }
    }

    record GroupResponse(long count, BigDecimal total, List<EntryResponse> entries) {

        static GroupResponse of(BankGapService.Group group) {
            return new GroupResponse(
                    group.count(),
                    group.total().amount(),
                    group.entries().stream().map(EntryResponse::of).toList());
        }

        @Override
        public String toString() {
            return "GroupResponse[" + count + "]";
        }
    }

    record EntryResponse(UUID transactionId, LocalDate date, BigDecimal amount, String payeeName) {

        static EntryResponse of(BankGapService.Entry entry) {
            return new EntryResponse(
                    entry.transactionId(),
                    entry.date(),
                    entry.amount().amount(),
                    entry.payeeName());
        }

        @Override
        public String toString() {
            return "EntryResponse[" + transactionId + "]";
        }
    }

    /** Charges pending at the bank (#184): shown, never counted. Newest first, at most 25. */
    record PendingGroupResponse(long count, BigDecimal total, List<PendingEntryResponse> entries) {

        static PendingGroupResponse of(BankGapService.PendingGroup group) {
            return new PendingGroupResponse(
                    group.count(),
                    group.total().amount(),
                    group.entries().stream().map(PendingEntryResponse::of).toList());
        }

        @Override
        public String toString() {
            return "PendingGroupResponse[" + count + "]";
        }
    }

    record PendingEntryResponse(LocalDate date, BigDecimal amount, String payeeName) {

        static PendingEntryResponse of(BankGapService.PendingEntry entry) {
            return new PendingEntryResponse(
                    entry.date(), entry.amount().amount(), entry.payeeName());
        }

        @Override
        public String toString() {
            return "PendingEntryResponse[redacted]";
        }
    }
}
