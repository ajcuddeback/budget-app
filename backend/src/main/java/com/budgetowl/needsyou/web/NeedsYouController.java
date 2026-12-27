package com.budgetowl.needsyou.web;

import com.budgetowl.auth.service.TransportAuthentication;
import com.budgetowl.needsyou.service.NeedsYouService;
import com.budgetowl.needsyou.service.NeedsYouSummary;
import java.time.LocalDate;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * "Needs you"'s counts (0.9.0, docs/features/bank-connections.md, "Needs you summary"). Any member
 * reads; there is nothing to write. The household comes from the caller's membership, in the
 * services.
 */
@RestController
public class NeedsYouController {

    private final NeedsYouService needsYou;

    public NeedsYouController(NeedsYouService needsYou) {
        this.needsYou = needsYou;
    }

    /**
     * Counts only, never amounts or names.
     *
     * @param today the device's date, passed on to "Looks like a bill" as {@code GET
     *     /api/bill-suggestions} takes it; omitted for the server's
     */
    @GetMapping("/api/needs-you/summary")
    SummaryResponse summary(
            TransportAuthentication caller,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
                    LocalDate today) {
        return SummaryResponse.of(needsYou.summary(caller.userId(), today));
    }

    /** The counts; see {@link NeedsYouSummary} for where each comes from. */
    public record SummaryResponse(
            int billAsks,
            int cardExtraAsks,
            int cardPaymentAsks,
            int claimAsks,
            int heldAsks,
            long sameOne,
            int pairQuestions,
            int paidFromOutside,
            int billSuggestions,
            long uncategorised,
            long total) {

        static SummaryResponse of(NeedsYouSummary summary) {
            return new SummaryResponse(
                    summary.billAsks(),
                    summary.cardExtraAsks(),
                    summary.cardPaymentAsks(),
                    summary.claimAsks(),
                    summary.heldAsks(),
                    summary.sameOne(),
                    summary.pairQuestions(),
                    summary.paidFromOutside(),
                    summary.billSuggestions(),
                    summary.uncategorised(),
                    summary.total());
        }
    }
}
