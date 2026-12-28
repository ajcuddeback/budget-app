package com.budgetowl.bank.service;

import com.budgetowl.asset.domain.InvestmentPosition;
import com.budgetowl.bank.domain.ProviderAccount;
import com.budgetowl.bank.domain.ProviderAccounts;
import com.budgetowl.bank.domain.ProviderHolding;
import com.budgetowl.bank.domain.ProviderTransaction;
import com.budgetowl.bank.domain.RejectedRow;
import com.budgetowl.common.Money;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Currency;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import tools.jackson.core.JacksonException;
import tools.jackson.core.StreamReadConstraints;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.core.json.JsonFactory;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Reads a SimpleFIN {@code /accounts} answer and trusts none of it (controls C9, C14, C15).
 *
 * <p>A bad row is rejected and counted, never repaired. A pending row is kept apart (rule 18d).
 * Text is the exception: it is display text, so control and direction characters are removed and it
 * is cut to a length.
 */
final class SimpleFinParser {

    static final int MAXIMUM_ACCOUNTS = 100;
    static final int MAXIMUM_ROWS = 10_000;
    static final int MAXIMUM_MESSAGES = 10;
    static final int MAXIMUM_MESSAGE_LENGTH = 300;
    static final int MAXIMUM_ID_LENGTH = 255;
    static final int MAXIMUM_NAME_LENGTH = 100;
    static final int MAXIMUM_TEXT_LENGTH = 500;

    /**
     * Pending rows kept per account (rule 18d): enough for any card's week, and a bound on what a
     * bank can make us store. The rest are left out; they arrive anyway once they post.
     */
    static final int MAXIMUM_PENDING = 200;

    /** A brokerage's holdings read per account (#99); the rest are counted as skipped. */
    static final int MAXIMUM_HOLDINGS = 200;

    /** A holding's name, as a position's. */
    static final int MAXIMUM_HOLDING_NAME_LENGTH = 100;

    /**
     * Shares and market value: plain decimal text (or a JSON number written plainly), not negative,
     * at most 15 whole digits and 8 decimals. Checked before any BigDecimal exists.
     */
    private static final Pattern PLAIN_QUANTITY = Pattern.compile("^\\d{1,15}(\\.\\d{1,8})?$");

    /**
     * How far ahead a posted date may be (rule 18a). Banks date rows ahead: a Friday purchase posts
     * on Monday, later still over a holiday weekend, and SimpleFIN's own demo dates rows a day and
     * a half ahead. A week covers a long holiday weekend with room to spare; a date further ahead
     * is not a posting date anyone believes, so the row is listed as unreadable (rule 17).
     */
    static final Duration FUTURE_TOLERANCE = Duration.ofDays(7);

    /** The typed-entry limit. Checked before any BigDecimal exists (ADR-0050 says why). */
    private static final Pattern PLAIN_AMOUNT = Pattern.compile("^[+-]?\\d{1,15}(\\.\\d{1,4})?$");

    private static final Pattern CURRENCY_CODE = Pattern.compile("^[A-Z]{3}$");

    private static final JsonMapper JSON =
            JsonMapper.builder(
                            JsonFactory.builder()
                                    .streamReadConstraints(
                                            StreamReadConstraints.builder()
                                                    .maxNestingDepth(16)
                                                    .maxStringLength(10_000)
                                                    .maxNumberLength(40)
                                                    .maxNameLength(200)
                                                    .maxTokenCount(1_500_000)
                                                    .build())
                                    .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
                                    .build())
                    .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
                    // A JSON number is kept as its decimal text, never a double: only a holding's
                    // shares and value read numbers, and they must be exact (ADR-0006).
                    .enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
                    .build();

    private final Clock clock;

    SimpleFinParser(Clock clock) {
        this.clock = clock;
    }

    ProviderAccounts parse(byte[] body) throws ProviderException {
        JsonNode root;
        try {
            root = JSON.readTree(body);
        } catch (JacksonException malformed) {
            // Not chained: Jackson quotes the text it choked on.
            throw unreadable();
        }
        if (root == null || !root.isObject()) {
            throw unreadable();
        }
        Map<String, String> connections = connections(root.path("connections"));
        List<String> messages = messages(root, connections);
        JsonNode list = root.path("accounts");
        if (!list.isArray()) {
            // No list, but SimpleFIN said why: nothing to link yet, and its words to show.
            if ((list.isMissingNode() || list.isNull()) && !messages.isEmpty()) {
                return new ProviderAccounts(messages, List.of(), 0);
            }
            throw unreadable();
        }
        if (list.size() > MAXIMUM_ACCOUNTS) {
            throw unreadable();
        }
        List<ProviderAccount> accounts = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        Instant latest = clock.instant().plus(FUTURE_TOLERANCE);
        int unreadableAccounts = 0;
        for (JsonNode node : list) {
            Optional<String> id = id(node.path("id"));
            // Rows that are not a list are not "no rows": leaving the account out keeps a
            // watermark from moving past rows nobody read.
            JsonNode rows = node.path("transactions");
            boolean rowsReadable = rows.isMissingNode() || rows.isNull() || rows.isArray();
            if (id.isEmpty() || !rowsReadable || !seen.add(id.get())) {
                unreadableAccounts++;
                continue;
            }
            accounts.add(account(id.get(), node, latest, connections));
        }
        return new ProviderAccounts(messages, accounts, unreadableAccounts);
    }

    /**
     * Version 2's {@code connections}: each bank connection at SimpleFIN, by its {@code conn_id},
     * with a display name. Read defensively; anything that is not a usable pair is left out.
     */
    private static Map<String, String> connections(JsonNode node) {
        Map<String, String> names = new HashMap<>();
        if (!node.isArray()) {
            return names;
        }
        for (JsonNode connection : node) {
            if (names.size() == MAXIMUM_ACCOUNTS) {
                break;
            }
            Optional<String> id = id(connection.path("conn_id"));
            String name = text(connection.path("name"), MAXIMUM_NAME_LENGTH);
            if (name.isEmpty()) {
                name = text(connection.path("org_name"), MAXIMUM_NAME_LENGTH);
            }
            if (id.isPresent() && !name.isEmpty()) {
                names.putIfAbsent(id.get(), name);
            }
        }
        return names;
    }

    private static ProviderException unreadable() {
        return ProviderException.of(ProviderException.Kind.PROVIDER_DOWN, "unreadable");
    }

    /**
     * SimpleFIN's own words, which its guide says to always show: version 2's structured {@code
     * errlist} ({@code {code, msg, conn_id, account_id}}), named by connection when it says which,
     * then version 1's {@code errors} strings. At most {@link #MAXIMUM_MESSAGES}, each cleaned and
     * cut like any display text.
     */
    private static List<String> messages(JsonNode root, Map<String, String> connections) {
        List<String> messages = new ArrayList<>();
        JsonNode structured = root.path("errlist");
        if (structured.isArray()) {
            for (JsonNode error : structured) {
                if (messages.size() == MAXIMUM_MESSAGES) {
                    return messages;
                }
                String text =
                        error.isObject()
                                ? text(error.path("msg"), MAXIMUM_MESSAGE_LENGTH)
                                : text(error, MAXIMUM_MESSAGE_LENGTH);
                if (text.isEmpty()) {
                    continue;
                }
                String connection =
                        error.isObject()
                                ? id(error.path("conn_id")).map(connections::get).orElse(null)
                                : null;
                messages.add(
                        connection == null
                                ? text
                                : cut(connection + ": " + text, MAXIMUM_MESSAGE_LENGTH));
            }
        }
        JsonNode errors = root.path("errors");
        if (errors.isArray()) {
            for (JsonNode error : errors) {
                if (messages.size() == MAXIMUM_MESSAGES) {
                    break;
                }
                String text = text(error, MAXIMUM_MESSAGE_LENGTH);
                if (!text.isEmpty()) {
                    messages.add(text);
                }
            }
        }
        return messages;
    }

    /** Cut to {@code maximum} characters without splitting a surrogate pair. */
    private static String cut(String text, int maximum) {
        if (text.codePointCount(0, text.length()) <= maximum) {
            return text;
        }
        return text.substring(0, text.offsetByCodePoints(0, maximum));
    }

    private static ProviderAccount account(
            String id, JsonNode node, Instant latest, Map<String, String> connections) {
        // Version 2 names the bank through the account's connection; version 1 through org.
        String bank = id(node.path("conn_id")).map(connections::get).orElse("");
        if (bank.isEmpty()) {
            bank = text(node.path("org").path("name"), MAXIMUM_NAME_LENGTH);
        }
        if (bank.isEmpty()) {
            bank = text(node.path("org").path("domain"), MAXIMUM_NAME_LENGTH);
        }
        String name = text(node.path("name"), MAXIMUM_NAME_LENGTH);
        Optional<Currency> currency = currency(node.path("currency"));
        if (currency.isEmpty()) {
            return new ProviderAccount(
                    id,
                    bank,
                    name,
                    currency,
                    Optional.empty(),
                    Optional.empty(),
                    List.of(),
                    List.of(),
                    false);
        }
        Holdings holdings = holdings(node.path("holdings"), currency.get());
        Optional<Instant> balanceAt = instant(node.path("balance-date"), latest);
        Optional<Money> balance =
                amount(node.path("balance"))
                        .filter(any -> balanceAt.isPresent())
                        .map(value -> Money.of(value, currency.get()));
        List<ProviderTransaction> rows = new ArrayList<>();
        List<RejectedRow> rejected = new ArrayList<>();
        List<ProviderTransaction> pending = new ArrayList<>();
        boolean tooMany = false;
        JsonNode list = node.path("transactions");
        if (list.size() > MAXIMUM_ROWS) {
            tooMany = true;
        } else {
            Set<String> seen = new HashSet<>();
            Set<String> seenPending = new HashSet<>();
            for (JsonNode row : list) {
                if (isPending(row, latest)) {
                    readPending(row, currency.get(), latest, seenPending, pending);
                } else {
                    read(row, currency.get(), latest, seen, rows, rejected);
                }
            }
            // A row the same answer also sends as posted has posted (rule 18d).
            Set<String> posted = new HashSet<>();
            rows.forEach(row -> posted.add(row.id()));
            pending.removeIf(row -> posted.contains(row.id()));
        }
        return new ProviderAccount(
                id,
                bank,
                name,
                currency,
                balance,
                balance.isPresent() ? balanceAt : Optional.empty(),
                rows,
                rejected,
                tooMany,
                holdings.read(),
                holdings.skipped(),
                tooMany ? List.of() : pending);
    }

    private record Holdings(Optional<List<ProviderHolding>> read, int skipped) {}

    /**
     * A brokerage's holdings (#99, rule 32a). SimpleFIN Bridge is reported to send them as {@code
     * holdings: [{id, symbol, description, shares, market_value, currency, cost_basis, ...}]}; this
     * is unverified, so it is read defensively and <b>nothing here can fail the account</b>. No
     * {@code holdings} key, or one that is not a list, is no list. Within a list, a holding is used
     * only with a ticker that passes the position rule, shares and a market value written plainly
     * and not negative, and a currency, if it says one, equal to the account's. Anything else is
     * skipped and counted. Cost basis and purchase price are ignored.
     */
    private static Holdings holdings(JsonNode node, Currency currency) {
        if (!node.isArray()) {
            return new Holdings(Optional.empty(), 0);
        }
        List<ProviderHolding> read = new ArrayList<>();
        int skipped = 0;
        for (JsonNode holding : node) {
            if (read.size() == MAXIMUM_HOLDINGS) {
                skipped++;
                continue;
            }
            Optional<ProviderHolding> one = holding(holding, currency);
            if (one.isPresent()) {
                read.add(one.get());
            } else {
                skipped++;
            }
        }
        return new Holdings(Optional.of(read), skipped);
    }

    private static Optional<ProviderHolding> holding(JsonNode node, Currency currency) {
        if (!node.isObject()) {
            return Optional.empty();
        }
        JsonNode symbol = node.path("symbol");
        if (!symbol.isString()) {
            return Optional.empty();
        }
        Optional<String> ticker = InvestmentPosition.normalise(symbol.stringValue());
        if (ticker.isEmpty()) {
            return Optional.empty();
        }
        JsonNode stated = node.path("currency");
        if (!(stated.isMissingNode() || stated.isNull())
                && !(stated.isString()
                        && currency.getCurrencyCode().equals(stated.stringValue()))) {
            return Optional.empty();
        }
        Optional<BigDecimal> shares = plainQuantity(node.path("shares"));
        Optional<BigDecimal> value = plainQuantity(node.path("market_value"));
        if (shares.isEmpty() || value.isEmpty()) {
            return Optional.empty();
        }
        String description = text(node.path("description"), MAXIMUM_HOLDING_NAME_LENGTH);
        return Optional.of(
                new ProviderHolding(
                        ticker.get(),
                        description.isEmpty() ? null : description,
                        shares.get(),
                        value.get()));
    }

    /** A string, or a JSON number whose own text is plain: the same rule either way. */
    private static Optional<BigDecimal> plainQuantity(JsonNode node) {
        String text;
        if (node.isString()) {
            text = node.stringValue().strip();
        } else if (node.isNumber()) {
            text = node.asString();
        } else {
            return Optional.empty();
        }
        return PLAIN_QUANTITY.matcher(text).matches()
                ? Optional.of(new BigDecimal(text))
                : Optional.empty();
    }

    /**
     * Whether a row is still pending at the bank (rule 18d, ADR-0087). {@code pending: true} says
     * so. SimpleFIN's {@code pending} is optional and false when left out, so a row without it (or
     * with null) is posted, as the protocol says, and is checked like any posted row. The one
     * exception is the protocol's other sign of a pending row: no {@code posted} date (missing,
     * null or 0) but a usable {@code transacted_at}. Such a row is pending, never listed as {@code
     * BAD_DATE} for somebody to type by hand. A {@code pending} value that is not a boolean is
     * never pending: {@link #read} lists it as {@code BAD_PENDING}.
     */
    private static boolean isPending(JsonNode row, Instant latest) {
        JsonNode flag = row.path("pending");
        if (flag.isBoolean() && flag.booleanValue()) {
            return true;
        }
        boolean flagSaysPosted = flag.isMissingNode() || flag.isNull() || flag.isBoolean();
        JsonNode posted = row.path("posted");
        boolean noPostedDate =
                posted.isMissingNode()
                        || posted.isNull()
                        || (posted.isIntegralNumber()
                                && posted.canConvertToLong()
                                && posted.longValue() == 0);
        return row.isObject()
                && flagSaysPosted
                && noPostedDate
                && instant(row.path("transacted_at"), latest).isPresent();
    }

    private static void read(
            JsonNode row,
            Currency currency,
            Instant latest,
            Set<String> seen,
            List<ProviderTransaction> rows,
            List<RejectedRow> rejected) {
        if (!row.isObject()) {
            rejected.add(new RejectedRow("", RejectedRow.Reason.NOT_A_ROW));
            return;
        }
        JsonNode pending = row.path("pending");
        Optional<String> id = id(row.path("id"));
        if (id.isEmpty()) {
            rejected.add(new RejectedRow("", RejectedRow.Reason.BAD_ID));
            return;
        }
        if (!seen.add(id.get())) {
            rejected.add(new RejectedRow(id.get(), RejectedRow.Reason.DUPLICATE_ID));
            return;
        }
        // Neither yes nor no: it may or may not have posted, so it is not written or ignored.
        if (!(pending.isMissingNode() || pending.isNull() || pending.isBoolean())) {
            rejected.add(new RejectedRow(id.get(), RejectedRow.Reason.BAD_PENDING));
            return;
        }
        Optional<BigDecimal> amount = amount(row.path("amount"));
        if (amount.isEmpty()) {
            rejected.add(new RejectedRow(id.get(), RejectedRow.Reason.BAD_AMOUNT));
            return;
        }
        if (amount.get().signum() == 0) {
            rejected.add(new RejectedRow(id.get(), RejectedRow.Reason.ZERO_AMOUNT));
            return;
        }
        JsonNode posted = row.path("posted");
        Optional<Instant> postedAt = instant(posted, latest);
        if (postedAt.isEmpty()) {
            boolean future =
                    posted.isIntegralNumber()
                            && posted.canConvertToLong()
                            && posted.longValue() > latest.getEpochSecond();
            rejected.add(
                    new RejectedRow(
                            id.get(),
                            future ? RejectedRow.Reason.FUTURE_DATE : RejectedRow.Reason.BAD_DATE));
            return;
        }
        rows.add(
                new ProviderTransaction(
                        id.get(),
                        postedAt.get(),
                        Money.of(amount.get(), currency),
                        text(row.path("payee"), MAXIMUM_TEXT_LENGTH),
                        text(row.path("description"), MAXIMUM_TEXT_LENGTH),
                        text(row.path("memo"), MAXIMUM_TEXT_LENGTH)));
    }

    /**
     * A row the bank still marks pending (rule 18d): the same checks as a posted row, but one that
     * fails them is dropped, not listed as unreadable. Nobody should type a pending charge by hand;
     * it is checked again when it posts. Its date is {@code posted} when the bank gives one (many
     * send 0 while pending), else {@code transacted_at}; neither is a row with no date, dropped.
     */
    private static void readPending(
            JsonNode row,
            Currency currency,
            Instant latest,
            Set<String> seen,
            List<ProviderTransaction> pending) {
        if (pending.size() == MAXIMUM_PENDING) {
            return;
        }
        Optional<String> id = id(row.path("id"));
        if (id.isEmpty() || !seen.add(id.get())) {
            return;
        }
        Optional<BigDecimal> amount = amount(row.path("amount"));
        if (amount.isEmpty() || amount.get().signum() == 0) {
            return;
        }
        Optional<Instant> at =
                instant(row.path("posted"), latest)
                        .or(() -> instant(row.path("transacted_at"), latest));
        if (at.isEmpty()) {
            return;
        }
        pending.add(
                new ProviderTransaction(
                        id.get(),
                        at.get(),
                        Money.of(amount.get(), currency),
                        text(row.path("payee"), MAXIMUM_TEXT_LENGTH),
                        text(row.path("description"), MAXIMUM_TEXT_LENGTH),
                        text(row.path("memo"), MAXIMUM_TEXT_LENGTH)));
    }

    private static Optional<BigDecimal> amount(JsonNode node) {
        if (!node.isString() || !PLAIN_AMOUNT.matcher(node.stringValue()).matches()) {
            return Optional.empty();
        }
        return Optional.of(new BigDecimal(node.stringValue()));
    }

    /** Seconds since 1970: a positive whole number, not after {@code latest}. */
    private static Optional<Instant> instant(JsonNode node, Instant latest) {
        if (!node.isIntegralNumber() || !node.canConvertToLong()) {
            return Optional.empty();
        }
        long seconds = node.longValue();
        return seconds > 0 && seconds <= latest.getEpochSecond()
                ? Optional.of(Instant.ofEpochSecond(seconds))
                : Optional.empty();
    }

    /** ISO 4217 only. SimpleFIN's custom currencies are URLs, and are never fetched. */
    private static Optional<Currency> currency(JsonNode node) {
        if (!node.isString() || !CURRENCY_CODE.matcher(node.stringValue()).matches()) {
            return Optional.empty();
        }
        try {
            Currency currency = Currency.getInstance(node.stringValue());
            // XXX, XAU and the like are not money an account can hold.
            return currency.getDefaultFractionDigits() < 0
                    ? Optional.empty()
                    : Optional.of(currency);
        } catch (IllegalArgumentException unknown) {
            return Optional.empty();
        }
    }

    /** An id is used as it is or not at all: cutting or cleaning one could merge two. */
    private static Optional<String> id(JsonNode node) {
        if (!node.isString()) {
            return Optional.empty();
        }
        String id = node.stringValue();
        return !id.isBlank()
                        && id.length() <= MAXIMUM_ID_LENGTH
                        && id.codePoints().noneMatch(SimpleFinParser::isUnprintable)
                ? Optional.of(id)
                : Optional.empty();
    }

    /**
     * Display text: whitespace runs become one space, control, format (bidirectional overrides
     * included) and unpaired surrogate characters go, and it is cut to {@code maximum} characters.
     */
    static String text(JsonNode node, int maximum) {
        if (!node.isString()) {
            return "";
        }
        StringBuilder out = new StringBuilder();
        boolean space = false;
        int kept = 0;
        for (int codePoint : node.stringValue().codePoints().toArray()) {
            if (Character.isWhitespace(codePoint) || Character.isSpaceChar(codePoint)) {
                space = kept > 0;
            } else if (!isUnprintable(codePoint)) {
                if (kept + (space ? 2 : 1) > maximum) {
                    break;
                }
                if (space) {
                    out.append(' ');
                    kept++;
                    space = false;
                }
                out.appendCodePoint(codePoint);
                kept++;
            }
        }
        return out.toString();
    }

    private static boolean isUnprintable(int codePoint) {
        int type = Character.getType(codePoint);
        return type == Character.CONTROL
                || type == Character.FORMAT
                || type == Character.SURROGATE
                || type == Character.PRIVATE_USE
                || type == Character.LINE_SEPARATOR
                || type == Character.PARAGRAPH_SEPARATOR;
    }
}
