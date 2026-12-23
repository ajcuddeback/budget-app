package com.budgetowl.card.web;

import com.budgetowl.auth.service.TransportAuthentication;
import com.budgetowl.card.service.CardUsageService;
import com.budgetowl.card.web.CardUsageRequests.ThresholdsRequest;
import com.budgetowl.card.web.CardUsageResponses.HouseholdUsageResponse;
import com.budgetowl.card.web.CardUsageResponses.ThresholdsResponse;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * The household's credit usage and the thresholds its notes use (docs/features/money-flow.md,
 * "Credit limits and usage"). No id in either path: the household is the caller's.
 */
@RestController
@RequestMapping("/api/card-usage")
public class CardUsageController {

    private final CardUsageService usage;

    public CardUsageController(CardUsageService usage) {
        this.usage = usage;
    }

    /** Any member. */
    @GetMapping
    HouseholdUsageResponse household(TransportAuthentication caller) {
        return HouseholdUsageResponse.of(usage.household(caller.userId()));
    }

    /** {@code OWNER} or {@code MEMBER}, enforced in the service. */
    @PutMapping("/thresholds")
    ThresholdsResponse setThresholds(
            TransportAuthentication caller, @Valid @RequestBody ThresholdsRequest body) {
        return ThresholdsResponse.of(
                usage.setThresholds(
                        caller.userId(),
                        body.warningsOn(),
                        body.notePercent(),
                        body.warningPercent(),
                        body.highPercent()));
    }
}
