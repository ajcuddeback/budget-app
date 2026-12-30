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

    /**
     * Phrases that say a row leaving a bank account pays a card, beyond {@link #PAYMENT_WORDS}: a
     * bank's own line for a card payment often names only the card ({@code ACH: NORTHBANK CREDIT
     * CRD}). Read only on the leaving side, never on money arriving on a card (amended 2026-12-30).
     */
    private static final List<String> LEAVING_CARD_PHRASES =
            List.of("CREDIT CARD", "CREDIT CRD", "CRCARDPMT", "CARDPMT", "CC PYMT");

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
                    "STATEMENT CREDIT",
                    "INTEREST",
                    "DIVIDEND",
                    "BONUS",
                    "ADJUSTMENT");

    private static final Pattern NOT_A_WORD = Pattern.compile("[^\\p{L}\\p{N}]+");

    private static final Pattern FOUR_DIGITS = Pattern.compile("[0-9]{4}");

    private static final Pattern WHITESPACE = Pattern.compile("\\s+");

    private static final Pattern ALL_DIGITS = Pattern.compile("[0-9]+");

    /**
     * Words a leaving line must carry before a last four may override a category: it says money
     * moved, not that something was bought (amended 2026-12-30).
     */
    private static final List<String> TRANSFER_WORDS =
            List.of("TRANSFER", "TRANSFERS", "XFER", "XFR", "OVERDRAFT");

    /**
     * {@code TO} and {@code FROM} are on nearly every merchant line, so they say money moved only
     * when the next word names an account, or is an account's masked number.
     */
    private static final List<String> ACCOUNT_WORDS =
            List.of(
                    "ACCOUNT",
                    "ACCT",
                    "CHECKING",
                    "CHK",
                    "CHQ",
                    "SAVINGS",
                    "SAVING",
                    "SAV",
                    "SAVER",
                    "CURRENT");

    /** A masked or bare account number after {@code TO} or {@code FROM}. */
    private static final Pattern MASKED_NUMBER =
            Pattern.compile("(?i)(?:x+|\\*+|•+|…|\\.{2,})?[0-9]{4}");

    /** A line about a loan or the rent is never the bank's side of a card payment. */
    private static final List<String> LOAN_WORDS =
            List.of("LOAN", "MORTGAGE", "MTG", "AUTO", "STUDENT", "LEASE", "RENT");

    /**
     * Words that say nothing about which card: a card's name made only of these is no evidence (a
     * card the bank calls "Card" would otherwise hold every "CARD PAYMENT TO …").
     */
    private static final Set<String> GENERIC_NAME_WORDS =
            Set.of(
                    "CARD",
                    "CARDS",
                    "CREDIT",
                    "DEBIT",
                    "VISA",
                    "MASTERCARD",
                    "AMEX",
                    "BANK",
                    "ACCOUNT",
                    "ACCT",
                    "CHECKING",
                    "SAVINGS",
                    "CRD",
                    "CC",
                    "CARDPMT",
                    "CRCARDPMT",
                    "PAYMENT",
                    "PAYMENTS",
                    "PYMT",
                    "PMT",
                    "AUTOPAY",
                    "EPAYMENT",
                    "THANK",
                    "YOU",
                    "THE",
                    "MY",
                    "OUR",
                    "JOINT");

    private PairMatcher() {}

    /**
     * One synced row that may take part.
     *
     * @param card whether its account is a credit card
     * @param amount signed, in the account's currency
     * @param text the payee and note, for telling a card payment from a refund; may be null
     * @param categorised whether a person or a rule has filed it under a category
     * @param lastFour its account's last four digits, only when no other linked account of the
     *     household has the same four; null otherwise
     */
    public record Row(
            UUID id,
            UUID accountId,
            boolean card,
            String currency,
            BigDecimal amount,
            LocalDate date,
            String text,
            boolean categorised,
            String lastFour) {

        /** A row whose account's last four are not known. */
        public Row(
                UUID id,
                UUID accountId,
                boolean card,
                String currency,
                BigDecimal amount,
                LocalDate date,
                String text,
                boolean categorised) {
            this(id, accountId, card, currency, amount, date, text, categorised, null);
        }

        /** A row with no category. */
        public Row(
                UUID id,
                UUID accountId,
                boolean card,
                String currency,
                BigDecimal amount,
                LocalDate date,
                String text) {
            this(id, accountId, card, currency, amount, date, text, false, null);
        }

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

    /**
     * A row with more than one partner, and the partners, closest date first; or, with {@code
     * transfer}, a row leaving a bank account with one partner in another bank account that was not
     * clearly one movement: <em>"Transfer to {account}?"</em> (amended 2026-12-30).
     */
    public record Question(Row row, List<Row> candidates, boolean transfer) {

        public Question {
            candidates = List.copyOf(candidates);
        }

        public Question(Row row, List<Row> candidates) {
            this(row, candidates, false);
        }
    }

    /**
     * A card payment with no partner yet: the card's arriving side waiting for the bank's, or
     * (amended 2026-12-30) the bank's leaving side waiting for a linked card's, which is never
     * asked about once the window passes.
     */
    public enum Waiting {
        /** The window has not passed: the bank's side may still arrive. */
        WAITING,
        /** It has: ask whether it was paid from an account Nightjar Budget doesn't track. */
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
        return match(rows, refused, today, List.of());
    }

    /**
     * One open bank-linked card of the household, as a bank's own line may name it (amended
     * 2026-12-30): its names (the card's account name and the bank's name for that account; never
     * the bank's own name) and its last four, or null.
     */
    public record LinkedCard(String currency, List<String> names, String lastFour) {

        public LinkedCard {
            Objects.requireNonNull(currency, "currency");
            names = List.copyOf(names);
        }

        @Override
        public String toString() {
            return "LinkedCard[" + currency + "]";
        }
    }

    /**
     * @param rows every row that may take part; each once
     * @param refused pairs never to make or offer
     * @param today the household's today, for whether a card payment is still waiting
     * @param linkedCards the household's open bank-linked cards: a bank row waits for a card's side
     *     only when it plainly pays one of them ({@link #paysALinkedCard})
     */
    public static Outcome match(
            Collection<Row> rows,
            Set<RowPair> refused,
            LocalDate today,
            List<LinkedCard> linkedCards) {
        // Money arriving on a card that says it is a refund, a reward, cash back or interest is
        // never a movement between accounts: never paired, never offered, never asked about.
        List<Row> ordered =
                rows.stream()
                        .filter(
                                row ->
                                        !(row.card()
                                                && row.arriving()
                                                && mentionsNonPayment(row.text())))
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
                // Mutual and unique; decided once, from the leaving side. Made only when it is
                // clearly
                // one movement; otherwise asked, with the one candidate shown.
                if (back.size() == 1 && back.getFirst().id().equals(row.id()) && !row.arriving()) {
                    if (clearlyOneMovement(row, other)) {
                        automatic.add(new Pair(row, other));
                    } else if (!row.card() && !other.card()) {
                        // Between two bank accounts the money that left is what reads as
                        // spending, so the question is about it: "Transfer to {other}?"
                        questions.add(new Question(row, List.of(other), true));
                    } else {
                        questions.add(new Question(other, List.of(row)));
                    }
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
            } else if (found.isEmpty()
                    && !row.card()
                    && !row.arriving()
                    && !row.categorised()
                    && !today.isAfter(row.date().plusDays(WINDOW_DAYS))
                    && paysALinkedCard(
                            row.text(),
                            linkedCards.stream()
                                    .filter(card -> card.currency().equals(row.currency()))
                                    .toList())) {
                // The bank's side of a card payment, before the card's side has synced: said so,
                // never asked. Past the window it is an ordinary row again (or "Was this a payment
                // to {card}?" for a card kept by hand).
                waiting.add(new Unmatched(row, Waiting.WAITING));
            }
        }
        return new Outcome(List.copyOf(automatic), List.copyOf(questions), List.copyOf(waiting));
    }

    /**
     * Whether a mutual, unique pair is clearly one movement, and so may be made without asking
     * (ADR-0082). Into a card: the card's own line reads as a card payment, and the bank's row is
     * either uncategorised or itself reads as a card payment, so a line that merely says
     * <em>payment</em> never takes a row somebody filed as something else. Between two bank
     * accounts: nobody, person or rule, has filed either row under a category; or (amended
     * 2026-12-30) one row's line names the other's account by its last four digits, which no other
     * linked account shares, and neither names a refund, a reward or interest. A category a rule
     * gave either row is then kept aside with its payee ({@code V69}), so Undo puts it back.
     */
    public static boolean clearlyOneMovement(Row out, Row in) {
        if (in.card()) {
            return looksLikeCardPayment(in.text())
                    && (!out.categorised() || looksLikeCardPaymentLeaving(out.text()));
        }
        if (out.card()) {
            return !out.categorised() && !in.categorised();
        }
        return (!out.categorised() && !in.categorised()) || namesTheOther(out, in);
    }

    /**
     * Whether a mutual, unique pair between two bank accounts is one movement whatever category it
     * has (amended 2026-12-30): the leaving line says it moved money ({@link #TRANSFER_WORDS}), one
     * line names the other row's account by its last four digits as a token of its own ({@link
     * #namesLastFour}), and neither line names a refund, a reward or interest.
     */
    public static boolean namesTheOther(Row out, Row in) {
        if (mentionsNonPayment(out.text()) || mentionsNonPayment(in.text())) {
            return false;
        }
        if (!saysMoneyMoved(out.text())) {
            return false;
        }
        return namesLastFour(out.text(), in.lastFour()) || namesLastFour(in.text(), out.lastFour());
    }

    /**
     * Whether a leaving line says money moved between accounts: {@code TRANSFER}, {@code XFER},
     * {@code XFR} or {@code OVERDRAFT}; or {@code TO} / {@code FROM} straight before an account
     * word ({@code CHECKING}, {@code SAVINGS}, {@code ACCT}, …) or a masked account number.
     */
    static boolean saysMoneyMoved(String text) {
        String words = words(text);
        if (words == null) {
            return false;
        }
        if (TRANSFER_WORDS.stream().anyMatch(word -> words.contains(" " + word + " "))) {
            return true;
        }
        String[] tokens = WHITESPACE.split(text.strip().toUpperCase(Locale.ROOT));
        for (int i = 0; i + 1 < tokens.length; i++) {
            String here = tokens[i].replaceAll("[^\\p{L}]", "");
            if (!here.equals("TO") && !here.equals("FROM")) {
                continue;
            }
            String next = bare(tokens[i + 1]);
            if (ACCOUNT_WORDS.contains(next.replaceAll("[^\\p{L}]", ""))
                    || MASKED_NUMBER.matcher(next).matches()) {
                return true;
            }
        }
        return false;
    }

    /** A token without one opening bracket before it and one closing mark after it. */
    private static String bare(String raw) {
        String word = raw;
        if (word.startsWith("(")) {
            word = word.substring(1);
        }
        if (!word.isEmpty() && ").,;:".indexOf(word.charAt(word.length() - 1)) >= 0) {
            word = word.substring(0, word.length() - 1);
        }
        return word;
    }

    /**
     * Whether {@code text} names these four digits as an account number: one whitespace-separated
     * token that is the four digits exactly, optionally after a mask ({@code x}, {@code *}, {@code
     * •}, {@code …} or two or more dots), with at most an opening bracket before it and a closing
     * bracket, comma, semicolon or full stop that ends the token after it. So {@code To Joint
     * Checking 4412}, {@code x4412}, {@code •4412} and {@code acct ending 4412} name it; {@code
     * IB0A4412CD}, {@code 4412.00}, {@code 12/28/4412}, {@code 800-555-4412}, {@code 94103-4412},
     * {@code REF:4412}, a store or check number {@code #4412} and the last group of {@code 800 555
     * 4412} never do.
     */
    static boolean namesLastFour(String text, String lastFour) {
        if (text == null || lastFour == null || !FOUR_DIGITS.matcher(lastFour).matches()) {
            return false;
        }
        // No '#': "#4412" is a store or check number, not an account's mask.
        Pattern token = Pattern.compile("(?i)(?:x+|\\*+|•+|…|\\.{2,})?" + lastFour);
        String[] tokens = WHITESPACE.split(text.strip());
        for (int i = 0; i < tokens.length; i++) {
            String word = tokens[i];
            if (word.startsWith("(")) {
                word = word.substring(1);
            }
            if (!word.isEmpty() && ").,;".indexOf(word.charAt(word.length() - 1)) >= 0) {
                word = word.substring(0, word.length() - 1);
            }
            // "800 555 4412": the last group of a number written in parts is not an account.
            boolean afterDigits =
                    i > 0 && ALL_DIGITS.matcher(tokens[i - 1].replaceAll("[()]", "")).matches();
            if (token.matcher(word).matches() && !afterDigits) {
                return true;
            }
        }
        return false;
    }

    /**
     * Whether a row leaving a bank account plainly pays one of these linked cards, and so may wait
     * for the card's side (amended 2026-12-30). A payment word alone is not enough: a utility, the
     * rent or a loan says <em>payment</em> too. It needs a card phrase ({@code CREDIT CARD}, {@code
     * CREDIT CRD}, {@code CARDPMT}, …), or a payment word and the line naming one of the cards: one
     * of its names as whole words, when that name has two words or more and one beyond generic card
     * vocabulary, or its last four as a token, as {@link #namesLastFour} reads one. Never a refund,
     * a reward or interest, and never a line about a loan, a mortgage, a lease or the rent.
     */
    public static boolean paysALinkedCard(String text, List<LinkedCard> cards) {
        String words = autopayAsOneWord(words(text));
        if (words == null || cards.isEmpty() || mentionsNonPayment(text)) {
            return false;
        }
        if (LOAN_WORDS.stream().anyMatch(word -> words.contains(" " + word + " "))) {
            return false;
        }
        if (LEAVING_CARD_PHRASES.stream().anyMatch(phrase -> words.contains(" " + phrase + " "))) {
            return true;
        }
        if (PAYMENT_WORDS.stream().noneMatch(word -> words.contains(" " + word + " "))) {
            return false;
        }
        for (LinkedCard card : cards) {
            if (namesLastFour(text, card.lastFour())) {
                return true;
            }
            for (String name : card.names()) {
                String named = words(name);
                if (named != null && evidentName(named) && words.contains(named)) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * Whether a card's name, in {@link #words} form, is evidence on its own: at least two words,
     * one of them beyond generic vocabulary. A one-word name ("Tesco", "Apple") is also a shop's,
     * so a purchase there would read as paying the card.
     */
    private static boolean evidentName(String named) {
        return WHITESPACE.split(named.strip()).length >= 2 && distinctive(named);
    }

    /**
     * "AUTO PAY" / "AUTO PMT" / "AUTO PYMT" read as the one payment word {@code AUTOPAY}, so the
     * loan word {@code AUTO} does not stop "CREDIT CARD AUTO PAY" (security re-check, Low 3).
     */
    private static String autopayAsOneWord(String words) {
        return words == null
                ? null
                : words.replace(" AUTO PAY ", " AUTOPAY ")
                        .replace(" AUTO PMT ", " AUTOPAY ")
                        .replace(" AUTO PYMT ", " AUTOPAY ");
    }

    /** Whether a card's name, in {@link #words} form, has a word that is not generic vocabulary. */
    private static boolean distinctive(String named) {
        for (String word : WHITESPACE.split(named.strip())) {
            if (!word.isEmpty() && !GENERIC_NAME_WORDS.contains(word)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Whether a row leaving a bank account reads as a card payment: {@link #looksLikeCardPayment},
     * or a phrase a bank's own line uses for one ({@code CREDIT CRD}, {@code CREDIT CARD}), and
     * nothing that names a refund, a reward or interest (amended 2026-12-30).
     */
    public static boolean looksLikeCardPaymentLeaving(String text) {
        if (looksLikeCardPayment(text)) {
            return true;
        }
        String words = words(text);
        return words != null
                && LEAVING_CARD_PHRASES.stream()
                        .anyMatch(phrase -> words.contains(" " + phrase + " "))
                && !mentionsNonPayment(text);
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
        String words = words(text);
        return words != null
                && PAYMENT_WORDS.stream().anyMatch(word -> words.contains(" " + word + " "))
                && !mentionsNonPayment(text);
    }

    /** Whether a line names a refund, a reward, cash back or interest, as a whole word. */
    public static boolean mentionsNonPayment(String text) {
        String words = words(text);
        return words != null
                && NOT_PAYMENT_WORDS.stream().anyMatch(word -> words.contains(" " + word + " "));
    }

    private static String words(String text) {
        return text == null
                ? null
                : " "
                        + NOT_A_WORD.matcher(text.toUpperCase(Locale.ROOT)).replaceAll(" ").strip()
                        + " ";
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
