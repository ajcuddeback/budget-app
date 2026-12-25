package com.budgetowl.billmatch.service;

import com.budgetowl.checkin.service.ChargeRuleRemembered;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * Keeps each charge rule's statement name with it (ADR-0083, decision 7): the check-in's
 * <i>Always</i>, a link's <i>Remember</i> and "Looks like a bill" all write charge rules, and each
 * becomes an "is exactly" name of its bill too. In the rule's own transaction.
 */
@Component
class ChargeRuleCopies {

    private final StatementNameService names;

    ChargeRuleCopies(StatementNameService names) {
        this.names = names;
    }

    @EventListener
    void onRemembered(ChargeRuleRemembered event) {
        names.copyChargeRule(event.householdId(), event.chargeRuleId());
    }
}
