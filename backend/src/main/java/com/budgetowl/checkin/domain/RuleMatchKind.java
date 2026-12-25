package com.budgetowl.checkin.domain;

/**
 * How a rule's text is compared with a row's payee: always case-insensitively, never as a pattern
 * (docs/features/transaction-rules.md, rule 1). A plain comparison, so no rule can be a ReDoS.
 */
public enum RuleMatchKind {
    CONTAINS,
    STARTS_WITH,
    EXACT
}
