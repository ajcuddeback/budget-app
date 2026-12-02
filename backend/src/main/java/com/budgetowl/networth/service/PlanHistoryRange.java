package com.budgetowl.networth.service;

import com.budgetowl.common.ErrorCode;
import com.budgetowl.common.InvalidRequestException;
import java.util.Map;

/**
 * How far back {@code GET /api/debt-plan/history} reaches. A closed set: any other value is a
 * {@code 400} naming the field rather than a guess.
 */
public enum PlanHistoryRange {
    /** The last year, every day. */
    ONE_YEAR("1y"),
    /** All of it: every day of the last year, and each month's last day before that. */
    ALL("all");

    /** What the query parameter is when it is not given. */
    public static final String DEFAULT = "all";

    private final String text;

    PlanHistoryRange(String text) {
        this.text = text;
    }

    /**
     * @param text exactly {@code 1y} or {@code all}
     * @throws InvalidRequestException {@code validation-failed}, field {@code range}
     */
    public static PlanHistoryRange parse(String text) {
        for (PlanHistoryRange range : values()) {
            if (range.text.equals(text)) {
                return range;
            }
        }
        throw new InvalidRequestException(
                ErrorCode.VALIDATION_FAILED, "range is one of 1y, all", Map.of("field", "range"));
    }
}
