package com.budgetowl.rule.web;

import com.budgetowl.auth.service.TransportAuthentication;
import com.budgetowl.rule.service.RuleOverviewService;
import com.budgetowl.rule.service.RuleOverviewViews.Overview;
import com.budgetowl.rule.service.RuleOverviewViews.Summary;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * The Rules page's two reads (#196, docs/features/rules.md). Both need a session or a token, any
 * member may read them, and neither takes a parameter: the household is the caller's own.
 *
 * <p>Additive: every write a rule has stays on its own kind's route ({@code /api/rules}, a bill's
 * statement names, a bank row's answer).
 */
@RestController
public class RuleOverviewController {

    private final RuleOverviewService overview;

    public RuleOverviewController(RuleOverviewService overview) {
        this.overview = overview;
    }

    /** Whether More lists Rules, and how many rules of every kind; cheap enough for the shell. */
    @GetMapping("/api/rules/summary")
    Summary summary(TransportAuthentication caller) {
        return overview.summary(caller.userId());
    }

    /** Every rule of every kind, with what each matched recently. Bounded, so one response. */
    @GetMapping("/api/rules/overview")
    Overview overview(TransportAuthentication caller) {
        return overview.overview(caller.userId());
    }
}
