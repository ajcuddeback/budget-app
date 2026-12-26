package com.budgetowl.checkin.service;

import java.util.UUID;

/**
 * A charge rule was written, or now pays another bill. Published inside the rule's transaction and
 * heard in it, so the bill's statement name that copies the rule (ADR-0083) is written with it or
 * not at all.
 */
public record ChargeRuleRemembered(UUID householdId, UUID chargeRuleId) {}
