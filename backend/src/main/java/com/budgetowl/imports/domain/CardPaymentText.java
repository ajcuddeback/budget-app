package com.budgetowl.imports.domain;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * How a statement line is recognised as a card payment (docs/features/file-import.md rule 13, #65).
 * Pure text rules, no ledger: {@code ImportCardMatcher} decides what to do with the answers.
 *
 * <p>Everything is compared as <b>upper-cased words</b>: punctuation becomes a space and runs of
 * space collapse, so {@code CARD-PMT} and {@code Card Pmt} are the same phrase, and a word is only
 * found when it is not part of a longer run of letters or digits — which is what keeps a card's
 * last four digits from being found inside an account number or a reference.
 *
 * <p><b>Nothing here is a decision.</b> A recognised line is asked about; it is never changed.
 */
public final class CardPaymentText {

    /** The longest rule pattern kept ({@code ck_import_card_rules_pattern}). */
    public static final int PATTERN_LIMIT = 200;

    /** Phrases that say a line pays a card. */
    static final List<String> PHRASES =
            List.of(
                    "EPAYMENT",
                    "AUTOPAY",
                    "CARD PMT",
                    "CRCARDPMT",
                    "PAYMENT THANK YOU",
                    "CREDIT CARD");

    /**
     * Issuer words, grouped by what they name: {@code AMEX} and {@code AMERICAN EXPRESS} are one
     * issuer, so a card named either way is found by a line that says the other.
     */
    static final List<List<String>> ISSUERS =
            List.of(
                    List.of("AMEX", "AMERICAN EXPRESS"),
                    List.of("CHASE"),
                    List.of("CITI"),
                    List.of("DISCOVER"),
                    List.of("CAPITAL ONE"),
                    List.of("BARCLAYCARD"),
                    List.of("SYNCHRONY"),
                    List.of("WELLS FARGO CARD"),
                    List.of("US BANK"));

    private static final Pattern NOT_A_WORD = Pattern.compile("[^\\p{L}\\p{N}]+");
    private static final Pattern LONG_NUMBER = Pattern.compile("\\p{N}{5,}");

    private CardPaymentText() {}

    /**
     * The words of a line, upper-cased, as {@link #containsWords} reads them.
     *
     * @param parts the payee text and the note; nulls are skipped
     */
    public static String words(String... parts) {
        StringBuilder joined = new StringBuilder();
        for (String part : parts) {
            if (part != null) {
                joined.append(' ').append(part);
            }
        }
        return NOT_A_WORD
                .matcher(joined.toString().toUpperCase(Locale.ROOT))
                .replaceAll(" ")
                .strip();
    }

    /**
     * The key a card payment rule is saved and matched under: the payee text with digit runs of
     * five or more (references, dates, account numbers) and punctuation removed, upper-cased.
     *
     * @return null when nothing is left to remember
     */
    public static String normalise(String payee) {
        if (payee == null) {
            return null;
        }
        String upper = payee.toUpperCase(Locale.ROOT);
        String withoutNumbers = LONG_NUMBER.matcher(upper).replaceAll(" ");
        String key = NOT_A_WORD.matcher(withoutNumbers).replaceAll(" ").strip();
        if (key.isEmpty()) {
            return null;
        }
        return key.length() > PATTERN_LIMIT ? key.substring(0, PATTERN_LIMIT).strip() : key;
    }

    /**
     * Whether {@code word} (itself already in {@link #words} form) is in {@code text} as a whole
     * word: not inside a longer run of letters or digits.
     */
    public static boolean containsWords(String text, String word) {
        if (text == null || word == null || word.isEmpty()) {
            return false;
        }
        int from = 0;
        while (true) {
            int at = text.indexOf(word, from);
            if (at < 0) {
                return false;
            }
            int end = at + word.length();
            boolean startsWord = at == 0 || text.charAt(at - 1) == ' ';
            boolean endsWord = end == text.length() || text.charAt(end) == ' ';
            if (startsWord && endsWord) {
                return true;
            }
            from = at + 1;
        }
    }

    /** Whether a card's last four digits are in the line as a word of their own. */
    public static boolean containsLastFour(String text, String lastFour) {
        return lastFour != null && lastFour.length() == 4 && containsWords(text, lastFour);
    }

    /** Whether the line carries a known card-payment phrase. */
    public static boolean hasPhrase(String text) {
        return PHRASES.stream().anyMatch(phrase -> containsWords(text, phrase));
    }

    /** The issuers the line names, each as the group of words that name it. */
    public static Set<List<String>> issuersIn(String text) {
        Set<List<String>> found = new LinkedHashSet<>();
        for (List<String> issuer : ISSUERS) {
            if (issuer.stream().anyMatch(word -> containsWords(text, word))) {
                found.add(issuer);
            }
        }
        return found;
    }

    /** Whether a card's name says it is this issuer's. */
    public static boolean nameIs(String cardName, List<String> issuer) {
        String name = words(cardName);
        return issuer.stream().anyMatch(word -> containsWords(name, word));
    }
}
