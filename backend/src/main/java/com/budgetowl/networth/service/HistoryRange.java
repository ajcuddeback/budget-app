package com.budgetowl.networth.service;

import com.budgetowl.common.ErrorCode;
import com.budgetowl.common.InvalidRequestException;
import java.util.Map;

/**
 * How far back {@code GET /api/net-worth/history} reaches. A closed set: any other value is a
 * {@code 400} naming the field rather than a guess.
 */
public enum HistoryRange {
    /** The last three months, every day. */
    THREE_MONTHS("3m"),
    /** The last year, every day. */
    ONE_YEAR("1y"),
    /** All of it, one point per month, and today. */
    ALL("all");

    /** What the query parameter is when it is not given. */
    public static final String DEFAULT = "1y";

    private final String text;

    HistoryRange(String text) {
        this.text = text;
    }

    /**
     * @param text exactly {@code 3m}, {@code 1y} or {@code all}
     * @throws InvalidRequestException {@code validation-failed}, field {@code range}
     */
    public static HistoryRange parse(String text) {
        for (HistoryRange range : values()) {
            if (range.text.equals(text)) {
                return range;
            }
        }
        throw new InvalidRequestException(
                ErrorCode.VALIDATION_FAILED,
                "range is one of 3m, 1y, all",
                Map.of("field", "range"));
    }
}
