package com.budgetowl.logs.domain;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Scrubs likely secrets and personal data out of a log line <b>before it is stored</b>
 * (docs/features/logs.md rule 6, ADR-0090).
 *
 * <p>The log statements are written not to carry any of this (security-model.md, "Logging and
 * errors"); this is the second line, for what slips. It is deliberately greedy: a redacted word
 * that was harmless costs a little readability, and a stored credential costs the household.
 *
 * <p>Every pattern is bounded (no nested quantifier over the same characters), so a hostile line
 * cannot make a regex run for long, and the input is capped before any pattern sees it.
 */
public final class LogRedactor {

    /** What replaces a scrubbed value. */
    public static final String REDACTED = "[redacted]";

    /** No line longer than this reaches a pattern; the stored caps are shorter still. */
    static final int MAXIMUM_INPUT = 8_000;

    /** A run of this many token characters with a digit in it is treated as a credential. */
    static final int OPAQUE_RUN = 40;

    private record Rule(Pattern pattern, String replacement) {}

    /**
     * Between a key and its value: an optional (escaped) closing quote, then {@code :} or {@code
     * =}.
     */
    private static final String SEPARATOR = "(\\\\?\"?\\s{0,4}[:=]\\s{0,4})";

    /**
     * A value: quoted to its closing quote (plain, escaped or single), else up to a delimiter, the
     * line's end, or the next {@code key=} — so {@code name=Ada Lovelace} loses both words.
     */
    private static final String VALUE =
            "(\\\\?\"[^\"\\\\\\r\\n]{0,4000}(?:\\\\?\")?|'[^'\\r\\n]{0,4000}'?"
                    + "|[^\\s\",;&}\\]\\\\][^,;&}\\]\\r\\n\"\\\\]{0,500}?"
                    + "(?=\\s{1,4}[A-Za-z_][A-Za-z0-9_.-]{0,40}\\s{0,4}[:=]|[,;&}\\]\\r\\n\"\\\\]|$)"
                    // No end in sight within 500: at least the first word goes.
                    + "|[^\\s\",;&}\\]\\\\]{1,500})";

    /**
     * In order. The URL rule runs before the email rule, so {@code https://user:pass@host} loses
     * its user-info rather than being read as an address.
     */
    private static final List<Rule> RULES =
            List.of(
                    // A URL's user-info: a SimpleFIN access URL carries its credential there.
                    new Rule(
                            Pattern.compile("(?i)\\b([a-z][a-z0-9+.-]{0,15}://)[^\\s/?#@]{1,512}@"),
                            "$1" + REDACTED + "@"),
                    // Credential-bearing headers, to the end of the line.
                    new Rule(
                            Pattern.compile(
                                    "(?i)\\b(proxy-authorization|authorization|set-cookie|cookie"
                                            + "|x-xsrf-token|x-csrf-token)(\"?\\s{0,4}[:=]\\s{0,4})"
                                            + "[^\\r\\n]{1,4000}"),
                            "$1$2" + REDACTED),
                    new Rule(
                            Pattern.compile("(?i)\\bbearer\\s{1,4}[A-Za-z0-9._~+/=-]{1,4000}"),
                            "Bearer " + REDACTED),
                    // Anything shaped like a JWT.
                    new Rule(
                            Pattern.compile(
                                    "\\beyJ[A-Za-z0-9_-]{4,4000}\\.[A-Za-z0-9_-]{4,4000}"
                                            + "\\.?[A-Za-z0-9_-]{0,4000}"),
                            REDACTED),
                    // PostgreSQL's "Failing row contains (...)" and any "Detail:" line quote the
                    // row a constraint refused: a password, a token, a name or an amount. The
                    // whole rest of the line goes, before any other rule can leave part of it.
                    new Rule(
                            Pattern.compile(
                                    "(?i)(Failing row contains\\s{0,4})\\([^\\r\\n]{0,4000}"),
                            "$1(" + REDACTED + ")"),
                    new Rule(
                            Pattern.compile("(?i)\\b(Detail:)[^\\r\\n]{0,4000}"), "$1 " + REDACTED),
                    // PostgreSQL's "Key (column)=(value)" quotes the row a constraint refused.
                    new Rule(
                            Pattern.compile("(Key \\([^)]{0,200}\\))=\\([^)]{0,2000}\\)"),
                            "$1=(" + REDACTED + ")"),
                    // key=value, key: value, "key":"value" and \"key\":\"value\" (JSON inside
                    // a string) where the key names a secret, with any prefix or suffix
                    // (newPassword, setupTokenHash). A quoted value goes to its closing quote, an
                    // unquoted one to the next delimiter or the next key=.
                    new Rule(
                            Pattern.compile(
                                    "(?i)(\\b[a-z0-9_.-]{0,40}(?:password|passwd|passphrase"
                                            + "|secret|token|api[_-]?key|access[_-]?key"
                                            + "|private[_-]?key|credential|session[_-]?id"
                                            + "|code[_-]?verifier)[a-z0-9_]{0,20})"
                                            + SEPARATOR
                                            + VALUE),
                            "$1$2" + REDACTED),
                    // Fields that name a person, an account or money, in the same shapes:
                    // amount, amountMinor, payeeName, accountNumber, "name":"Ada Lovelace".
                    new Rule(
                            Pattern.compile(
                                    "(?i)(\\b[a-z0-9_.-]{0,40}(?:amount|balance|payee|description"
                                            + "|memo|email|name|iban|account[_-]?number"
                                            + "|last[_-]?four|routing[_-]?number)[a-z0-9_]{0,20})"
                                            + SEPARATOR
                                            + VALUE),
                            "$1$2" + REDACTED),
                    // Short codes that are secrets only by their exact name.
                    new Rule(
                            Pattern.compile("(?i)(\\b(?:pin|otp|cvv|cvc))" + SEPARATOR + VALUE),
                            "$1$2" + REDACTED),
                    new Rule(
                            Pattern.compile(
                                    "[A-Za-z0-9._%+-]{1,64}@[A-Za-z0-9-]{1,63}"
                                            + "(?:\\.[A-Za-z0-9-]{1,63}){0,8}\\.[A-Za-z]{2,24}"),
                            "[email]"),
                    // An amount after a currency symbol or code, or before a symbol.
                    new Rule(
                            Pattern.compile(
                                    "(?:[$€£¥]|\\b(?:USD|EUR|GBP|CAD|AUD|NZD|CHF|JPY|MXN)\\s?)"
                                            + "\\s?-?\\d[\\d,]{0,20}(?:\\.\\d{1,4})?"),
                            "[amount]"),
                    new Rule(
                            Pattern.compile("-?\\b\\d[\\d,]{0,20}(?:\\.\\d{1,4})?\\s?[€£¥]"),
                            "[amount]"));

    /** A run of token characters long enough to be a key, a setup token or a hash. */
    private static final Pattern OPAQUE =
            Pattern.compile("(?<![A-Za-z0-9+/_-])[A-Za-z0-9+/_-]{" + OPAQUE_RUN + ",8000}={0,2}");

    private LogRedactor() {}

    /**
     * The line with every likely secret replaced. {@code null} stays {@code null}.
     *
     * <p>A line over {@link #MAXIMUM_INPUT} is cut first, which the stored caps would do anyway.
     */
    public static String redact(String line) {
        if (line == null || line.isEmpty()) {
            return line;
        }
        String text = cutBeforeRedacting(line, MAXIMUM_INPUT);
        for (Rule rule : RULES) {
            text = rule.pattern().matcher(text).replaceAll(rule.replacement());
        }
        return redactOpaqueRuns(text);
    }

    /**
     * A run with a digit and a letter in it is a credential, a base64 setup token or a hash. A long
     * word with no digit (a class name) is not, and a UUID or a correlation id is shorter than the
     * run, so the ids a reader needs survive.
     */
    private static String redactOpaqueRuns(String text) {
        Matcher matcher = OPAQUE.matcher(text);
        StringBuilder out = new StringBuilder(text.length());
        while (matcher.find()) {
            String run = matcher.group();
            boolean digit = run.chars().anyMatch(Character::isDigit);
            boolean letter = run.chars().anyMatch(Character::isLetter);
            matcher.appendReplacement(
                    out, Matcher.quoteReplacement(digit && letter ? REDACTED : run));
        }
        matcher.appendTail(out);
        return out.toString();
    }

    /**
     * {@code text} cut to at most {@code maximum} characters <b>for redacting afterwards</b>: the
     * cut goes back to the last whitespace, so no token is left half there. Half a URL or half a
     * key no longer looks like one, and no rule would catch it. With no whitespace at all the whole
     * text is one token, and none of it is kept.
     */
    public static String cutBeforeRedacting(String text, int maximum) {
        if (text == null || text.length() <= maximum) {
            return text;
        }
        int end = maximum;
        while (end > 0 && !Character.isWhitespace(text.charAt(end))) {
            end--;
        }
        return end == 0 ? REDACTED : text.substring(0, end) + " …";
    }

    /** {@code text} cut to {@code maximum} characters, ending in an ellipsis when it was cut. */
    public static String cap(String text, int maximum) {
        if (text == null || text.length() <= maximum) {
            return text;
        }
        int end = maximum - 1;
        // Never split a surrogate pair: half a character is not valid text to store.
        if (Character.isHighSurrogate(text.charAt(end - 1))) {
            end--;
        }
        return text.substring(0, end) + "…";
    }
}
