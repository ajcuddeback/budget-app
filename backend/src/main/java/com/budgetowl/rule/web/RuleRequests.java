package com.budgetowl.rule.web;

import com.budgetowl.checkin.domain.RuleMatchKind;
import com.budgetowl.rule.service.RuleService.RuleInput;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

/**
 * Request bodies for rules (docs/features/transaction-rules.md, API). Validated here at the edge;
 * the service checks again what needs the household (ids) or trimming (text).
 */
public final class RuleRequests {

    private static final String AMOUNT = "^\\d{1,15}(\\.\\d{1,4})?$";
    private static final String AMOUNT_MESSAGE = "must be a decimal with at most 4 decimal places";

    private RuleRequests() {}

    /**
     * A rule, whole. {@code investmentId} (#161) is optional: a client that does not send it makes
     * the rule it always did. The text limits are in code points in the service, after trimming;
     * the {@code @Size} here only stops an absurd body early.
     */
    public record RuleRequest(
            @NotNull RuleMatchKind matchKind,
            @NotNull @Size(min = 1, max = 400) String matchText,
            UUID accountId,
            @Pattern(regexp = AMOUNT, message = AMOUNT_MESSAGE) String amountMin,
            @Pattern(regexp = AMOUNT, message = AMOUNT_MESSAGE) String amountMax,
            UUID categoryId,
            @Size(max = 400) String renameTo,
            UUID investmentId) {

        RuleInput input() {
            return new RuleInput(
                    matchKind,
                    matchText,
                    accountId,
                    amountMin == null ? null : new BigDecimal(amountMin),
                    amountMax == null ? null : new BigDecimal(amountMax),
                    categoryId,
                    renameTo,
                    investmentId);
        }

        @Override
        public String toString() {
            return "RuleRequest[" + matchKind + "]";
        }
    }

    /** {@code PATCH}: every field replaced, and the version the client read. */
    public record ReplaceRuleRequest(
            @NotNull RuleMatchKind matchKind,
            @NotNull @Size(min = 1, max = 400) String matchText,
            UUID accountId,
            @Pattern(regexp = AMOUNT, message = AMOUNT_MESSAGE) String amountMin,
            @Pattern(regexp = AMOUNT, message = AMOUNT_MESSAGE) String amountMax,
            UUID categoryId,
            @Size(max = 400) String renameTo,
            UUID investmentId,
            @NotNull Long version) {

        RuleInput input() {
            return new RuleInput(
                    matchKind,
                    matchText,
                    accountId,
                    amountMin == null ? null : new BigDecimal(amountMin),
                    amountMax == null ? null : new BigDecimal(amountMax),
                    categoryId,
                    renameTo,
                    investmentId);
        }

        @Override
        public String toString() {
            return "ReplaceRuleRequest[" + matchKind + "]";
        }
    }

    /** Every rule's id, in the new order. */
    public record OrderRequest(@NotNull @Size(max = 1_000) List<@NotNull UUID> ids) {}
}
