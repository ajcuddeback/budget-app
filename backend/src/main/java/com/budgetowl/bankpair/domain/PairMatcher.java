package com.budgetowl.bankpair.domain;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Which synced rows are one movement between two of the household's bank-linked accounts (ADR-0082,
 * docs/features/bank-connections.md rule 28c). Pure: the service decides which rows may take part
 * and does the pairing; this only reads amounts, dates and accounts.
 *
 * <p><b>Two rows are partners</b> when they are in different accounts of one currency, their
 * amounts are equal and opposite ({@code compareTo}, so {@code 500.00} and {@code -500.0000}
 * agree), their dates are at most {@link #WINDOW_DAYS} apart either way, and the pair was never
 * refused. <b>A pair is made automatically only when it is mutual and unique</b>: each row has
 * exactly one partner and it is the other. Anything else is never guessed: a row with two or more
 * partners is a question, and a card payment with none is waiting.
 */
public final class PairMatcher {

    /**
     * How far apart the two sides' dates may be, either way. A payment made from a bank usually
     * posts on the card first and leaves the bank one to three business days later; a weekend and a
     * holiday stretch that to five calendar days, which is also the overlap SimpleFIN advises
     * between fetches. Wider would match unrelated rows of a common amount.
     */
    public static final int WINDOW_DAYS = 5;

    /** The most candidates one question lists. */
    public static final int MAXIMUM_CANDIDATES = 10;

    /** Words that say an arriving row on a card is a payment of it. */
    private static final List<String> PAYMENT_WORDS =
            List.of("PAYMENT", "PAYMENTS", "PYMT", "PMT", "AUTOPAY", "EPAYMENT", "THANK YOU");

    /** Words that say it is something else that arrives on a card. */
    private static final List<String> NOT_PAYMENT_WORDS =
            List.of(
                    "REFUND",
                    "RETURN",
                    "REVERSAL",
                    "REWARD",
                    "REWARDS",
                    "CASHBACK",
                    "CASH BACK",
                    "STATEMENT CREDIT");

    private static final Pattern NOT_A_WORD = Pattern.compile("[^\\p{L}\\p{N}]+");

    private PairMatcher() {}

    /**
     * One synced row that may take part.
     *
     * @param card whether its account is a credit card
     * @param amount signed, in the account's currency
     * @param text the payee and note, for telling a card payment from a refund; may be null
     */
    public record Row(
            UUID id,
            UUID accountId,
            boolean card,
            String currency,
            BigDecimal amount,
            LocalDate date,
            String text) {

        public Row {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(accountId, "accountId");
            Objects.requireNonNull(currency, "currency");
            Objects.requireNonNull(amount, "amount");
            Objects.requireNonNull(date, "date");
        }

        public boolean arriving() {
            return amount.signum() > 0;
        }

        @Override
        public String toString() {
            return "Row[id=" + id + "]";
        }
    }

    /** Two rows, in either order, as one key. */
    public record RowPair(UUID first, UUID second) {

        public static RowPair of(UUID one, UUID other) {
            return one.compareTo(other) <= 0 ? new RowPair(one, other) : new RowPair(other, one);
        }
    }

    /** A pair to make: the row money left and the row it arrived in. */
    public record Pair(Row out, Row in) {

        public RowPair key() {
            return RowPair.of(out.id(), in.id());
        }
    }

    /** A row with more than one partner, and the partners, closest date first. */
    public record Question(Row row, List<Row> candidates) {

        public Question {
            candidates = List.copyOf(candidates);
        }
    }

    /** A card payment with no partner yet. */
    public enum Waiting {
        /** The window has not passed: the bank's side may still arrive. */
        WAITING,
        /** It has: ask whether it was paid from an account Budget Owl doesn't track. */
        ASK
    }

    public record Unmatched(Row row, Waiting state) {}

    public record Outcome(List<Pair> automatic, List<Question> questions, List<Unmatched> waiting) {

        public Outcome {
            automatic = List.copyOf(automatic);
            questions = List.copyOf(questions);
            waiting = List.copyOf(waiting);
        }

        /** The automatic pair that takes this row, if any. */
        public boolean pairs(RowPair key) {
            return automatic.stream().anyMatch(pair -> pair.key().equals(key));
        }

        /** The question about this row, if there is one. */
        public java.util.Optional<Question> questionAbout(UUID rowId) {
            return questions.stream().filter(q -> q.row().id().equals(rowId)).findFirst();
        }

        public java.util.Optional<Unmatched> waitingFor(UUID rowId) {
            return waiting.stream().filter(w -> w.row().id().equals(rowId)).findFirst();
        }
    }

    /** Whether two rows could be one movement, before any refusal is considered. */
    public static boolean partners(Row one, Row other) {
        return !one.id().equals(other.id())
                && !one.accountId().equals(other.accountId())
                && one.currency().equals(other.currency())
                && one.amount().signum() != 0
                && one.amount().compareTo(other.amount().negate()) == 0
                && daysApart(one.date(), other.date()) <= WINDOW_DAYS;
    }

    /**
     * @param rows every row that may take part; each once
     * @param refused pairs never to make or offer
     * @param today the household's today, for whether a card payment is still waiting
     */
    public static Outcome match(Collection<Row> rows, Set<RowPair> refused, LocalDate today) {
        List<Row> ordered =
                rows.stream()
                        .sorted(Comparator.comparing(Row::date).thenComparing(Row::id))
                        .toList();
        Map<String, List<Row>> bySize = new HashMap<>();
        for (Row row : ordered) {
            bySize.computeIfAbsent(size(row), key -> new ArrayList<>()).add(row);
        }
        Map<UUID, List<Row>> partnersOf = new HashMap<>();
        for (Row row : ordered) {
            List<Row> found = new ArrayList<>();
            for (Row other : bySize.getOrDefault(size(row), List.of())) {
                if (partners(row, other) && !refused.contains(RowPair.of(row.id(), other.id()))) {
                    found.add(other);
                }
            }
            found.sort(closestTo(row));
            partnersOf.put(row.id(), found);
        }

        List<Pair> automatic = new ArrayList<>();
        List<Question> questions = new ArrayList<>();
        List<Unmatched> waiting = new ArrayList<>();
        for (Row row : ordered) {
            List<Row> found = partnersOf.get(row.id());
            if (found.size() == 1) {
                Row other = found.getFirst();
                List<Row> back = partnersOf.get(other.id());
                // Mutual and unique; made once, from the leaving side.
                if (back.size() == 1 && back.getFirst().id().equals(row.id()) && !row.arriving()) {
                    automatic.add(new Pair(row, other));
                }
            } else if (found.size() > 1 && asked(row, found, partnersOf)) {
                questions.add(
                        new Question(
                                row,
                                List.copyOf(
                                        found.subList(
                                                0, Math.min(found.size(), MAXIMUM_CANDIDATES)))));
            } else if (found.isEmpty()
                    && row.card()
                    && row.arriving()
                    && looksLikeCardPayment(row.text())) {
                waiting.add(
                        new Unmatched(
                                row,
                                today.isAfter(row.date().plusDays(WINDOW_DAYS))
                                        ? Waiting.ASK
                                        : Waiting.WAITING));
            }
        }
        return new Outcome(List.copyOf(automatic), List.copyOf(questions), List.copyOf(waiting));
    }

    /**
     * Whether an ambiguous row carries the question. The question is about the money that arrived
     * ("Which account paid this?"); a leaving row asks only when the doubt is its own, so the same
     * doubt is not asked twice from both ends.
     */
    private static boolean asked(Row row, List<Row> found, Map<UUID, List<Row>> partnersOf) {
        if (row.arriving()) {
            return true;
        }
        return !found.stream().allMatch(other -> partnersOf.get(other.id()).size() > 1);
    }

    /**
     * Whether an arriving row on a card reads as a payment of it, not a refund or a reward: one of
     * the payment words, and none of the others, each as a whole word.
     */
    public static boolean looksLikeCardPayment(String text) {
        if (text == null) {
            return false;
        }
        String words =
                " "
                        + NOT_A_WORD.matcher(text.toUpperCase(Locale.ROOT)).replaceAll(" ").strip()
                        + " ";
        return PAYMENT_WORDS.stream().anyMatch(word -> words.contains(" " + word + " "))
                && NOT_PAYMENT_WORDS.stream().noneMatch(word -> words.contains(" " + word + " "));
    }

    private static Comparator<Row> closestTo(Row row) {
        return Comparator.comparingLong((Row other) -> daysApart(row.date(), other.date()))
                .thenComparing(Row::date)
                .thenComparing(Row::id);
    }

    /** The magnitude, in a form equal amounts share however they were scaled. */
    private static String size(Row row) {
        return row.currency() + ":" + row.amount().abs().stripTrailingZeros().toPlainString();
    }

    private static long daysApart(LocalDate one, LocalDate other) {
        return Math.abs(ChronoUnit.DAYS.between(one, other));
    }
}
