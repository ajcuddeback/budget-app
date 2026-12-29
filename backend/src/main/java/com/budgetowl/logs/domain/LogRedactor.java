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
 * <p><b>Linear time.</b> The input is cut to {@link #MAXIMUM_INPUT} before any pattern sees it, and
 * no pattern can backtrack far: each is anchored on a literal, a lookbehind that lets it start only
 * at the beginning of a run, or a possessive run, and none nests a quantifier over the same
 * characters. {@code key=value} pairs are not one pattern per key list: the scan finds each {@code
 * =} or {@code :} once and reads the key back from it ({@link #redactKeyValues}), so a line of
 * {@code a.a.a.a…} costs the same as any other. {@code LogRedactorTest} times hostile lines.
 */
public final class LogRedactor {

    /** What replaces a scrubbed value. */
    public static final String REDACTED = "[redacted]";

    /** {@link #REDACTED} without its closing bracket. */
    private static final String OPEN_REDACTED = REDACTED.substring(0, REDACTED.length() - 1);

    /** No line longer than this reaches a pattern; the stored caps are shorter still. */
    static final int MAXIMUM_INPUT = 8_000;

    /** A run of this many token characters with a digit in it is treated as a credential. */
    static final int OPAQUE_RUN = 40;

    /** The longest key read back from a separator. A longer word is read by its last part. */
    static final int MAXIMUM_KEY = 80;

    private record Rule(Pattern pattern, String replacement) {}

    /**
     * A bracketed value up to the {@code ]} that ends it (one followed by {@code ;}, {@code ,},
     * {@code )}, a space or the line's end), else to the line's end: a value holding {@code ]} goes
     * whole.
     */
    private static final String BRACKETED =
            "\\[(?:[^\\r\\n]{0,4000}?\\](?=[;,)\\s]|$)|[^\\r\\n]{0,4000})";

    /**
     * Between a key and its value: an optional (escaped) closing quote, double or single, then
     * {@code :} or {@code =}.
     */
    private static final Pattern SEPARATOR = Pattern.compile("\\\\?[\"']?\\s{0,4}[:=]\\s{0,4}");

    /**
     * A value, read from just after its separator: quoted to its closing quote (plain, escaped or
     * single), else up to a delimiter, the line's end, or the next {@code key=} — so {@code
     * name=Ada Lovelace} loses both words.
     */
    private static final Pattern VALUE =
            Pattern.compile(
                    "\\\\?\"[^\"\\\\\\r\\n]{0,4000}(?:\\\\?\")?|'[^'\\r\\n]{0,4000}'?"
                            + "|[^\\s\",;&}\\]\\\\][^,;&}\\]\\r\\n\"\\\\]{0,500}?"
                            + "(?=\\s{1,4}[A-Za-z_][A-Za-z0-9_.-]{0,40}\\s{0,4}[:=]"
                            + "|[,;&}\\]\\r\\n\"\\\\]|$)"
                            // No end in sight within 500: at least the first word goes.
                            + "|[^\\s\",;&}\\]\\\\]{1,500}");

    /**
     * A key whose value goes, anywhere in it and in any case: one that names a secret (so {@code
     * newPassword}, {@code setupTokenHash}, {@code clientSecret}, {@code BUDGETOWL_SESSION}), or a
     * person, an account or money (so {@code amountMinor}, {@code payeeName}, {@code lastFour}).
     */
    private static final Pattern REDACTED_KEY =
            Pattern.compile(
                    "(?i)password|passwd|passphrase|pwd|secret|token|api[_-]?key|access[_-]?key"
                            + "|private[_-]?key|credential|session|code[_-]?verifier"
                            + "|remember[_-]?me|xsrf|csrf"
                            + "|amount|balance|payee|description|memo|email|name|iban"
                            + "|account[_-]?number|last[_-]?four|routing[_-]?number");

    /**
     * Keys that are secrets only as a whole word, alone or after {@code _ . -}: {@code pin}, {@code
     * otp}, {@code cvv}, {@code cvc}, {@code pass} ({@code db_pass}, never {@code bypass}).
     */
    private static final Pattern EXACT_KEY =
            Pattern.compile("(?i)(?:^|[_.-])(?:pin|otp|cvv|cvc|pass)$");

    /**
     * A row id the audit trail names, {@code tokenId=<uuid>}: a key ending in {@code Id} whose
     * value is exactly a UUID. A token's or a device's row id is not the credential, and the audit
     * trail needs it. Checked before {@link #REDACTED_KEY}, so {@code tokenId} is not read as a
     * token.
     */
    private static final Pattern ID_KEY = Pattern.compile("[A-Za-z0-9_.-]{0,78}Id");

    /**
     * Never kept by the id allowance, even with a UUID value: a Spring Session id <em>is</em> a
     * UUID, and is the cookie's credential.
     */
    private static final Pattern NEVER_AN_ID =
            Pattern.compile("(?i)session|secret|password|credential|csrf|xsrf|remember");

    private static final Pattern UUID_VALUE =
            Pattern.compile(
                    "[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}"
                            + "(?![A-Za-z0-9_-])");

    /**
     * Before the {@code key=value} scan, so a whole line or a bracketed value has gone before a key
     * in it could leave part. The URL rule runs before the email rule (below), so {@code
     * https://user:pass@host} loses its user-info rather than being read as an address.
     */
    private static final List<Rule> FIRST =
            List.of(
                    // A URL's user-info: a SimpleFIN access URL carries its credential there.
                    new Rule(
                            Pattern.compile("(?i)\\b([a-z][a-z0-9+.-]{0,15}://)[^\\s/?#@]{1,512}@"),
                            "$1" + REDACTED + "@"),
                    // A user-info with a space in it is no longer a URL the rule above can read:
                    // "https://user:pass with space@host". A user and a colon, then anything but
                    // a port, up to a space, goes.
                    new Rule(
                            Pattern.compile(
                                    "(?i)\\b([a-z][a-z0-9+.-]{0,15}://)[^\\s/?#@:]{1,256}:"
                                            + "(?![0-9]{1,5}(?:[/?#\\s]|$))[^\\s/?#@]{1,512}(?=\\s)"),
                            "$1" + REDACTED),
                    // Credential-bearing headers, to the end of the line.
                    new Rule(
                            Pattern.compile(
                                    "(?i)\\b(proxy-authorization|authorization|set-cookie|cookie"
                                            + "|x-xsrf-token|x-csrf-token)(\"?\\s{0,4}[:=]\\s{0,4})"
                                            + "[^\\r\\n]{1,4000}"),
                            "$1$2" + REDACTED),
                    // A bearer credential: one with a digit or a symbol in it, or 20 letters or
                    // more. Not the plain word after "bearer" in "bearer token issued", the audit
                    // trail's own line.
                    new Rule(
                            Pattern.compile(
                                    "(?i)\\bbearer\\s{1,4}"
                                            + "(?=[A-Za-z]{0,4000}[0-9._~+/=-]|[A-Za-z]{20})"
                                            + "[A-Za-z0-9._~+/=-]{1,4000}"),
                            "Bearer " + REDACTED),
                    // Basic credentials outside a header, as a URL-encoded value can print them.
                    new Rule(
                            Pattern.compile(
                                    "(?i)\\b(basic)(?:\\s{1,4}|%20)"
                                            + "(?=[A-Za-z0-9+/]{0,4000}[0-9+/=%])"
                                            + "[A-Za-z0-9+/]{4,4000}(?:%3D|=){0,2}"),
                            "$1 " + REDACTED),
                    // Anything shaped like a JWT.
                    new Rule(
                            Pattern.compile(
                                    "\\beyJ[A-Za-z0-9_-]{4,4000}\\.[A-Za-z0-9_-]{4,4000}"
                                            + "\\.?[A-Za-z0-9_-]{0,4000}"),
                            REDACTED),
                    // A Nightjar Budget-shaped token (bo_…), however long.
                    new Rule(
                            Pattern.compile("(?<![A-Za-z0-9_-])bo_[A-Za-z0-9_-]{13,4000}"),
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
                            Pattern.compile("(Key \\([^)]{0,200}+\\))=\\([^)]{0,2000}+\\)"),
                            "$1=(" + REDACTED + ")"),
                    // Bean Validation's "rejected value [...]": whatever was typed into the field,
                    // a password or the last four digits of a card.
                    new Rule(
                            Pattern.compile("(?i)(rejected value\\s{0,4})" + BRACKETED),
                            "$1" + REDACTED),
                    // Hibernate's bind lines: "binding parameter (1:VARCHAR) <- [value]" and the
                    // older "binding parameter [1] as [VARCHAR] - [value]".
                    new Rule(Pattern.compile("(<-\\s{0,4})" + BRACKETED), "$1" + REDACTED),
                    new Rule(
                            Pattern.compile(
                                    "(?i)(binding parameter \\[\\d{1,5}\\] as \\[[A-Za-z_]{1,40}\\]"
                                            + "\\s{0,4}-\\s{0,4})"
                                            + BRACKETED),
                            "$1" + REDACTED));

    /** After the {@code key=value} scan: values with a shape of their own, wherever they are. */
    private static final List<Rule> THEN =
            List.of(
                    // An email address. Starts only where its local part does, and takes that
                    // part whole, so a long run cannot be tried at every one of its characters.
                    new Rule(
                            Pattern.compile(
                                    "(?<![A-Za-z0-9._%+-])[A-Za-z0-9._%+-]++@[A-Za-z0-9-]{1,63}"
                                            + "(?:\\.[A-Za-z0-9-]{1,63}){0,8}\\.[A-Za-z]{2,24}"),
                            "[email]"),
                    // An amount after a currency symbol or code, or before a symbol.
                    new Rule(
                            Pattern.compile(
                                    "(?:[$€£¥]|\\b(?:USD|EUR|GBP|CAD|AUD|NZD|CHF|JPY|MXN)\\s?)"
                                            + "\\s?-?\\d[\\d,]{0,20}(?:\\.\\d{1,4})?"),
                            "[amount]"),
                    new Rule(
                            Pattern.compile(
                                    "(?<![\\d,.])-?\\d[\\d,]{0,20}(?:\\.\\d{1,4})?\\s?[€£¥]"),
                            "[amount]"),
                    // An IBAN, with or without its groups' spaces: DE89 3704 0044 0532 0130 00.
                    new Rule(
                            Pattern.compile(
                                    "\\b[A-Z]{2}\\d{2}(?: ?[A-Z0-9]{4}){2,7}(?: ?[A-Z0-9]{1,3})?\\b"),
                            REDACTED),
                    // A card number in groups: 4111 1111 1111 1111, 4111-1111-1111-1111.
                    new Rule(
                            Pattern.compile(
                                    "(?<![\\w-])\\d{4}(?:[ -]\\d{4}){3}(?:[ -]?\\d{1,3})?(?![\\w-])"),
                            REDACTED),
                    // A run of 8 or more digits on its own: an account or routing number, a card.
                    // Not inside a word or a UUID (a dash on either side), so ids survive.
                    new Rule(Pattern.compile("(?<![\\w-])\\d{8,}+(?![\\w-])"), REDACTED));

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
        for (Rule rule : FIRST) {
            text = rule.pattern().matcher(text).replaceAll(rule.replacement());
        }
        text = redactKeyValues(text);
        for (Rule rule : THEN) {
            text = rule.pattern().matcher(text).replaceAll(rule.replacement());
        }
        return redactOpaqueRuns(text);
    }

    /**
     * {@code key=value}, {@code key: value}, {@code "key":"value"}, {@code 'key': value} and
     * escaped {@code \"key\":\"value\"} where the key names a secret, a person, an account or
     * money. Each separator is found once and its key read back from it, at most {@link
     * #MAXIMUM_KEY} characters, so the scan is linear in the line.
     */
    static String redactKeyValues(String text) {
        Matcher separator = SEPARATOR.matcher(text);
        Matcher value = VALUE.matcher(text);
        StringBuilder out = null;
        int copied = 0;
        int from = 0;
        while (from < text.length() && separator.find(from)) {
            int keyEnd = separator.start();
            int keyStart = keyEnd;
            while (keyStart > 0
                    && keyEnd - keyStart < MAXIMUM_KEY
                    && isKeyCharacter(text.charAt(keyStart - 1))) {
                keyStart--;
            }
            from = separator.end();
            if (keyStart == keyEnd || from >= text.length() || text.startsWith(REDACTED, from)) {
                continue;
            }
            String key = text.substring(keyStart, keyEnd);
            if (isRowId(key, text, from) || !redactable(key)) {
                continue;
            }
            value.region(from, text.length());
            if (!value.lookingAt()) {
                continue;
            }
            if (out == null) {
                out = new StringBuilder(text.length());
            }
            int end = value.end();
            // A value an earlier rule already scrubbed inside brackets ("rejected value
            // [redacted]") stops at its closing bracket; take that too, or it reads "]]".
            if (text.startsWith("]", end)
                    && text.startsWith(OPEN_REDACTED, end - OPEN_REDACTED.length())) {
                end++;
            }
            out.append(text, copied, from).append(REDACTED);
            copied = end;
            from = end;
        }
        if (out == null) {
            return text;
        }
        return out.append(text, copied, text.length()).toString();
    }

    private static boolean isKeyCharacter(char c) {
        return c >= 'a' && c <= 'z'
                || c >= 'A' && c <= 'Z'
                || c >= '0' && c <= '9'
                || c == '_'
                || c == '.'
                || c == '-';
    }

    /** {@code tokenId=<uuid>}: a row id, kept; see {@link #ID_KEY}. */
    private static boolean isRowId(String key, String text, int valueStart) {
        return ID_KEY.matcher(key).matches()
                && !NEVER_AN_ID.matcher(key).find()
                && UUID_VALUE.matcher(text).region(valueStart, text.length()).lookingAt();
    }

    private static boolean redactable(String key) {
        return REDACTED_KEY.matcher(key).find() || EXACT_KEY.matcher(key).find();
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
