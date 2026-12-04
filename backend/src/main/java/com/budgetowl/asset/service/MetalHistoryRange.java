package com.budgetowl.asset.service;

import com.budgetowl.common.ErrorCode;
import com.budgetowl.common.InvalidRequestException;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.Map;

/**
 * How far back {@code GET /api/assets/metals/history} reaches. A closed set: any other value is a
 * {@code 400} naming the field rather than a guess.
 */
public enum MetalHistoryRange {
    ONE_WEEK("1w"),
    ONE_MONTH("1m"),
    THREE_MONTHS("3m"),
    ONE_YEAR("1y"),
    ALL("all");

    /** What the query parameter is when it is not given. */
    public static final String DEFAULT = "1m";

    private final String text;

    MetalHistoryRange(String text) {
        this.text = text;
    }

    public String text() {
        return text;
    }

    /**
     * @param text exactly {@code 1w}, {@code 1m}, {@code 3m}, {@code 1y} or {@code all}
     * @throws InvalidRequestException {@code validation-failed}, field {@code range}
     */
    public static MetalHistoryRange parse(String text) {
        for (MetalHistoryRange range : values()) {
            if (range.text.equals(text)) {
                return range;
            }
        }
        throw new InvalidRequestException(
                ErrorCode.VALIDATION_FAILED,
                "range is one of 1w, 1m, 3m, 1y, all",
                Map.of("field", "range"));
    }

    /** The earliest instant the range includes; for {@link #ALL}, the start of time. */
    public Instant from(Instant now, ZoneId zone) {
        ZonedDateTime at = now.atZone(zone);
        return switch (this) {
            case ONE_WEEK -> at.minusDays(7).toInstant();
            case ONE_MONTH -> at.minusMonths(1).toInstant();
            case THREE_MONTHS -> at.minusMonths(3).toInstant();
            case ONE_YEAR -> at.minusYears(1).toInstant();
            case ALL -> Instant.EPOCH;
        };
    }
}
