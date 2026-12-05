package com.budgetowl.asset.service;

import com.budgetowl.asset.persistence.AssetValueRow;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;

/**
 * The pure half of the value history (#102): what an asset was worth on each day its value changed,
 * from its entries. No database, no clock.
 *
 * <p>A value is a step: it holds from its date until the next entry. So a series needs a point only
 * where it changes, at the start of the range (the value then in effect) and at the end (today). On
 * a day with several entries the one created last is in effect.
 */
final class AssetValueHistoryCalculator {

    private AssetValueHistoryCalculator() {}

    /** One value on one day. */
    record Step(LocalDate day, BigDecimal value) {}

    /**
     * An asset's value as a step function of the day.
     *
     * @param steps one per day that has an entry, oldest first, the day's last-created entry's
     *     value
     */
    record Timeline(List<Step> steps) {

        Timeline {
            steps = List.copyOf(steps);
        }

        /** The value in effect on {@code day}, or null before the first entry. */
        BigDecimal on(LocalDate day) {
            BigDecimal found = null;
            for (Step step : steps) {
                if (step.day().isAfter(day)) {
                    break;
                }
                found = step.value();
            }
            return found;
        }

        LocalDate firstDay() {
            return steps.isEmpty() ? null : steps.getFirst().day();
        }
    }

    /**
     * @param entries one asset's entries, oldest first, ties by created (the repository's order)
     */
    static Timeline timeline(List<AssetValueRow> entries) {
        List<Step> steps = new ArrayList<>();
        for (AssetValueRow entry : entries) {
            if (!steps.isEmpty() && steps.getLast().day().equals(entry.day())) {
                steps.set(steps.size() - 1, new Step(entry.day(), entry.value()));
            } else {
                steps.add(new Step(entry.day(), entry.value()));
            }
        }
        return new Timeline(steps);
    }

    /**
     * The timeline of an asset sold on {@code soldOn}: its values up to the day before, then worth
     * nothing from the day it was sold (#103). Its history before is untouched.
     */
    static Timeline closedOn(Timeline timeline, LocalDate soldOn) {
        List<Step> steps = new ArrayList<>();
        for (Step step : timeline.steps()) {
            if (step.day().isBefore(soldOn)) {
                steps.add(step);
            }
        }
        steps.add(new Step(soldOn, BigDecimal.ZERO));
        return new Timeline(steps);
    }

    /**
     * The days a series has a point on: the range's start if a value is already in effect then,
     * every change inside the range, and {@code end}. Days before the first entry are absent, not
     * zero. Days after {@code end} are not drawn.
     *
     * @param from the first day of the range, or null for all of it
     * @param end the last day: today
     */
    static List<Step> points(Timeline timeline, LocalDate from, LocalDate end) {
        return points(List.of(timeline), from, end);
    }

    /** The same for several assets added together: a day an asset has no value yet adds nothing. */
    static List<Step> points(List<Timeline> timelines, LocalDate from, LocalDate end) {
        TreeSet<LocalDate> days = new TreeSet<>();
        for (Timeline timeline : timelines) {
            for (Step step : timeline.steps()) {
                boolean inside =
                        !step.day().isAfter(end) && (from == null || !step.day().isBefore(from));
                if (inside) {
                    days.add(step.day());
                }
            }
        }
        if (from != null) {
            days.add(from);
        }
        days.add(end);

        List<Step> points = new ArrayList<>();
        for (LocalDate day : days) {
            BigDecimal sum = null;
            for (Timeline timeline : timelines) {
                BigDecimal value = timeline.on(day);
                if (value != null) {
                    sum = sum == null ? value : sum.add(value);
                }
            }
            if (sum != null) {
                points.add(new Step(day, sum));
            }
        }
        return List.copyOf(points);
    }
}
