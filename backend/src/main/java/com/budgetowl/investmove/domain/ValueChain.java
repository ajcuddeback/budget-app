package com.budgetowl.investmove.domain;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * The value entries money moved adds to an investment typed by hand (#161, ADR-0079, {@link
 * ValueRule#VALUE_ENTRY}).
 *
 * <p>An investment's entries are read in order, by date and then by when each was written, as every
 * reader of value history reads them. A typed, bank or other entry says what the investment was
 * worth; an entry a move owns says <em>the entry before it, plus or minus the money</em>. So a move
 * entry's value is never typed: it follows from the entries before it, and is worked out again
 * whenever one of them is added or removed. That keeps three things true at once:
 *
 * <ul>
 *   <li>undoing a move takes its money out of every later move entry, not only its own;
 *   <li>a move dated before another adds to the later one too;
 *   <li>a value typed for a day between two moves becomes the new starting point for the moves
 *       after it, because a typed value is what the person says it was worth then.
 * </ul>
 *
 * <p>A value is never below zero ({@code ck_asset_values_value}): a withdrawal larger than the
 * value before it leaves zero, and the next entry builds from there.
 *
 * <p>Plain Java: no database, no clock. {@code ValueChainTest} exercises it on its own.
 */
public final class ValueChain {

    private ValueChain() {}

    /**
     * One value entry.
     *
     * @param moved what a move added (positive) or took out (negative); null for an entry no move
     *     owns, whose value stands as it is
     */
    public record Entry(
            UUID id, LocalDate date, Instant createdAt, BigDecimal value, BigDecimal moved) {

        public Entry {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(date, "date");
            Objects.requireNonNull(createdAt, "createdAt");
            Objects.requireNonNull(value, "value");
        }

        public boolean ownedByAMove() {
            return moved != null;
        }

        /** Ids only: a value is somebody's money. */
        @Override
        public String toString() {
            return "Entry[id=" + id + "]";
        }
    }

    /** The order every reader reads entries in: by day, then by when each was written. */
    public static final Comparator<Entry> ORDER =
            Comparator.comparing(Entry::date)
                    .thenComparing(Entry::createdAt)
                    .thenComparing(Entry::id);

    /**
     * What each move entry should be worth, given every entry of one investment.
     *
     * @param entries in any order
     * @return each move entry whose value should change, by id, with its value; entries already
     *     right are left out, so a caller writes only what changed
     */
    public static Map<UUID, BigDecimal> rebuild(List<Entry> entries) {
        List<Entry> ordered = new ArrayList<>(entries);
        ordered.sort(ORDER);
        Map<UUID, BigDecimal> changed = new LinkedHashMap<>();
        BigDecimal running = null;
        for (Entry entry : ordered) {
            if (!entry.ownedByAMove()) {
                running = entry.value();
                continue;
            }
            BigDecimal base = running == null ? BigDecimal.ZERO : running;
            BigDecimal value = base.add(entry.moved());
            if (value.signum() < 0) {
                value = BigDecimal.ZERO;
            }
            if (value.compareTo(entry.value()) != 0) {
                changed.put(entry.id(), value);
            }
            running = value;
        }
        return changed;
    }
}
