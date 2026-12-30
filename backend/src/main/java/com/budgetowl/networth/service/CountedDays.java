package com.budgetowl.networth.service;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * The days a debt is counted on in net worth's history and the plan's history (ADR-0092): every day
 * before it left the plan, except the days a card-backed debt that took it over was counted in its
 * place.
 *
 * <p>A takeover is a span, not a stop day. A debt followed, whose follower was later removed from
 * the plan and the debt put back, is counted before the card's ledger starts, not while the
 * follower was in the plan, and again from the day the follower left. So the live figure and the
 * history agree, and no day counts both.
 *
 * @param leftOn the first day it is no longer counted because it left the plan, or null when it is
 *     in the plan or left before V101 recorded the day
 * @param takenOver the spans a card-backed debt that took it over was counted instead
 */
public record CountedDays(LocalDate leftOn, List<Span> takenOver) {

    /** Counted on every day it is known, as every debt was before V101. */
    public static final CountedDays EVERY_DAY = new CountedDays(null, List.of());

    /**
     * Days a follower was counted in its place: from {@code from}, up to but not including {@code
     * until}.
     *
     * @param until the day the follower left the plan, or null while it is still in it
     */
    public record Span(LocalDate from, LocalDate until) {

        public Span {
            Objects.requireNonNull(from, "from");
            if (until != null && !until.isAfter(from)) {
                throw new IllegalArgumentException("a span ends after it starts");
            }
        }

        boolean covers(LocalDate day) {
            return !day.isBefore(from) && (until == null || day.isBefore(until));
        }
    }

    public CountedDays {
        takenOver = List.copyOf(takenOver);
    }

    /** Counted on the days before {@code leftOn}, or every day when it is null. */
    public static CountedDays until(LocalDate leftOn) {
        return new CountedDays(leftOn, List.of());
    }

    /**
     * The same days, less those from {@code from} up to {@code until}. A span that ends on or
     * before it starts covers no day and is not kept: a follower that left the plan the day its
     * card's ledger started took over nothing.
     *
     * @param until null while the follower is still in the plan
     */
    public CountedDays takenOverBetween(LocalDate from, LocalDate until) {
        Objects.requireNonNull(from, "from");
        if (until != null && !until.isAfter(from)) {
            return this;
        }
        List<Span> spans = new ArrayList<>(takenOver);
        spans.add(new Span(from, until));
        return new CountedDays(leftOn, spans);
    }

    /** Whether the debt is counted on {@code day}. */
    public boolean countsOn(LocalDate day) {
        if (leftOn != null && !day.isBefore(leftOn)) {
            return false;
        }
        for (Span span : takenOver) {
            if (span.covers(day)) {
                return false;
            }
        }
        return true;
    }
}
