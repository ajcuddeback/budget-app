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

    /**
     * {@code PATCH}: every field replaced, and the version the client read, except {@code
     * investmentId} (#161), which a client a release behind does not know: left out, the rule keeps
     * the investment it has (unless the request files it under a category instead); sent as null,
     * it is cleared. A class rather than a record so it can tell the two apart.
     */
    public static final class ReplaceRuleRequest {

        @NotNull private RuleMatchKind matchKind;

        @NotNull
        @Size(min = 1, max = 400)
        private String matchText;

        private UUID accountId;

        @Pattern(regexp = AMOUNT, message = AMOUNT_MESSAGE)
        private String amountMin;

        @Pattern(regexp = AMOUNT, message = AMOUNT_MESSAGE)
        private String amountMax;

        private UUID categoryId;

        @Size(max = 400)
        private String renameTo;

        private UUID investmentId;

        private boolean investmentIdMentioned;

        @NotNull private Long version;

        public void setMatchKind(RuleMatchKind matchKind) {
            this.matchKind = matchKind;
        }

        public void setMatchText(String matchText) {
            this.matchText = matchText;
        }

        public void setAccountId(UUID accountId) {
            this.accountId = accountId;
        }

        public void setAmountMin(String amountMin) {
            this.amountMin = amountMin;
        }

        public void setAmountMax(String amountMax) {
            this.amountMax = amountMax;
        }

        public void setCategoryId(UUID categoryId) {
            this.categoryId = categoryId;
        }

        public void setRenameTo(String renameTo) {
            this.renameTo = renameTo;
        }

        public void setInvestmentId(UUID investmentId) {
            this.investmentId = investmentId;
            this.investmentIdMentioned = true;
        }

        public void setVersion(Long version) {
            this.version = version;
        }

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

        /** Whether the body named {@code investmentId} at all, null included. */
        boolean investmentIdMentioned() {
            return investmentIdMentioned;
        }

        Long version() {
            return version;
        }

        @Override
        public String toString() {
            return "ReplaceRuleRequest[" + matchKind + "]";
        }
    }

    /** Every rule's id, in the new order. */
    public record OrderRequest(@NotNull @Size(max = 1_000) List<@NotNull UUID> ids) {}
}
