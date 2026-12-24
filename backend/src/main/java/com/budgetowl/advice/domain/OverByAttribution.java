package com.budgetowl.advice.domain;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Where a month's <b>Over by</b> came from, account by account (docs/features/money-flow.md, "Over
 * by"; the owner's decision 2: it follows the account each charge was paid from).
 *
 * <p>The month is over by {@code −left}. The part of that made of spending past the plan is covered
 * by the <b>latest</b> such charges: what was spent once the plan had run out. So the charges past
 * the plan (unplanned outflows, and each envelope's entries past its allocation) are taken newest
 * first until the amount is covered, and summed by the account each was in. An envelope entry with
 * no transaction is money spent without an account, and is reported as that.
 *
 * <p>Plain arithmetic: no database and no clock, so {@code OverByAttributionTest} covers it alone.
 */
public final class OverByAttribution {

    private OverByAttribution() {}

    /**
     * Spending past the plan on one day in one account.
     *
     * @param accountId null when an envelope entry records no transaction
     * @param amount positive
     */
    public record Piece(UUID accountId, LocalDate date, BigDecimal amount) {

        public Piece {
            Objects.requireNonNull(date, "date");
            Objects.requireNonNull(amount, "amount");
        }

        @Override
        public String toString() {
            return "Piece[date=" + date + "]";
        }
    }

    /** One envelope's spend on one day in one account, from its entries. */
    public record EntryGroup(UUID envelopeId, UUID accountId, LocalDate date, BigDecimal amount) {

        @Override
        public String toString() {
            return "EntryGroup[envelopeId=" + envelopeId + ", date=" + date + "]";
        }
    }

    /**
     * Where the amount came from.
     *
     * @param byAccount each account's share, largest first; every share is positive
     * @param notFromAnAccount what envelope entries with no transaction cover, zero or positive
     */
    public record Shares(Map<UUID, BigDecimal> byAccount, BigDecimal notFromAnAccount) {

        public Shares {
            byAccount = Collections.unmodifiableMap(new LinkedHashMap<>(byAccount));
        }

        @Override
        public String toString() {
            return "Shares[accounts=" + byAccount.size() + "]";
        }
    }

    /** Newest first; on one day the larger first, then by account, so the answer is stable. */
    private static final Comparator<Piece> NEWEST_FIRST =
            Comparator.comparing(Piece::date)
                    .reversed()
                    .thenComparing(Piece::amount, Comparator.reverseOrder())
                    .thenComparing(
                            piece -> piece.accountId() == null ? "" : piece.accountId().toString());

    /**
     * An envelope's part past its allocation, as pieces: its latest entries, newest first, until
     * {@code over} is covered. The money spent once the envelope had run out.
     *
     * @param over each envelope's amount past its allocation (all of it for an archived one)
     */
    public static List<Piece> envelopePieces(
            Map<UUID, BigDecimal> over, Collection<EntryGroup> entries) {
        Map<UUID, List<EntryGroup>> byEnvelope = new HashMap<>();
        for (EntryGroup entry : entries) {
            if (entry.amount().signum() > 0) {
                byEnvelope.computeIfAbsent(entry.envelopeId(), id -> new ArrayList<>()).add(entry);
            }
        }
        List<Piece> pieces = new ArrayList<>();
        for (Map.Entry<UUID, BigDecimal> envelope : over.entrySet()) {
            BigDecimal remaining = envelope.getValue();
            List<Piece> own = new ArrayList<>();
            for (EntryGroup entry : byEnvelope.getOrDefault(envelope.getKey(), List.of())) {
                own.add(new Piece(entry.accountId(), entry.date(), entry.amount()));
            }
            own.sort(NEWEST_FIRST);
            for (Piece piece : own) {
                if (remaining.signum() <= 0) {
                    break;
                }
                BigDecimal taken = piece.amount().min(remaining);
                pieces.add(new Piece(piece.accountId(), piece.date(), taken));
                remaining = remaining.subtract(taken);
            }
        }
        return List.copyOf(pieces);
    }

    /**
     * {@code amount} taken from the pieces newest first, summed by account.
     *
     * @param amount zero or positive; more than the pieces hold takes all of them
     */
    public static Shares attribute(BigDecimal amount, Collection<Piece> pieces) {
        List<Piece> ordered = new ArrayList<>(pieces);
        ordered.removeIf(piece -> piece.amount().signum() <= 0);
        ordered.sort(NEWEST_FIRST);
        Map<UUID, BigDecimal> byAccount = new HashMap<>();
        BigDecimal unaccounted = BigDecimal.ZERO;
        BigDecimal remaining = amount;
        for (Piece piece : ordered) {
            if (remaining.signum() <= 0) {
                break;
            }
            BigDecimal taken = piece.amount().min(remaining);
            if (piece.accountId() == null) {
                unaccounted = unaccounted.add(taken);
            } else {
                byAccount.merge(piece.accountId(), taken, BigDecimal::add);
            }
            remaining = remaining.subtract(taken);
        }
        List<Map.Entry<UUID, BigDecimal>> sorted = new ArrayList<>(byAccount.entrySet());
        sorted.sort(
                Map.Entry.<UUID, BigDecimal>comparingByValue()
                        .reversed()
                        .thenComparing(entry -> entry.getKey().toString()));
        Map<UUID, BigDecimal> largestFirst = new LinkedHashMap<>();
        for (Map.Entry<UUID, BigDecimal> entry : sorted) {
            largestFirst.put(entry.getKey(), entry.getValue());
        }
        return new Shares(largestFirst, unaccounted);
    }
}
