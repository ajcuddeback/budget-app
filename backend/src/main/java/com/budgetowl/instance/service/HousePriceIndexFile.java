package com.budgetowl.instance.service;

import com.budgetowl.instance.domain.HousePriceArea;
import com.budgetowl.instance.domain.HousePriceSeries;
import com.budgetowl.instance.domain.IndexQuarter;
import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.regex.Pattern;

/**
 * FHFA's House Price Index master file, read as it arrives (ADR-0072).
 *
 * <p>The file is one CSV, {@code hpi_master.csv}, with a header row naming {@code hpi_type,
 * hpi_flavor, frequency, level, place_name, place_id, yr, period, index_nsa, index_sa}. Every
 * series FHFA publishes is in it: purchase-only, all-transactions and expanded-data, monthly and
 * quarterly, for the nation, census divisions, states and metro areas. <b>Only what a home can
 * follow is kept</b>: the {@code traditional}, {@code quarterly} purchase-only and all-transactions
 * series for {@code State} and {@code MSA}, not seasonally adjusted. Monthly purchase-only exists
 * for the nation and the census divisions only, so quarterly is the one frequency that covers both
 * kinds of area.
 *
 * <p><b>Everything is distrusted, and anything unexpected refuses the whole file</b> rather than
 * keep part of it: a missing column, a line past {@link #MAXIMUM_LINE_LENGTH}, more than {@link
 * #MAXIMUM_LINES} lines, a line with the wrong number of fields or an unclosed quote, bytes that
 * are not UTF-8, a kept row whose id, name, year, quarter or index is not the shape it must be, or
 * the same quarter twice in one series. An index is read from its text, plain decimal only, before
 * any {@link BigDecimal} exists. Rows that are not kept are split into fields and counted, nothing
 * more.
 *
 * <p>Fed bytes in pieces ({@link #accept}), so the download never holds the file in memory; one
 * instance reads one file, from one thread at a time (the HTTP client's subscriber contract).
 */
public final class HousePriceIndexFile {

    /** The longest real line is about 80 bytes. */
    static final int MAXIMUM_LINE_LENGTH = 512;

    /** The real file has about 130,000 lines. */
    static final int MAXIMUM_LINES = 2_000_000;

    /**
     * An index as plain decimal text: up to 5 whole digits and 6 decimals, no sign, no exponent.
     */
    static final Pattern PLAIN_INDEX = Pattern.compile("^\\d{1,5}(\\.\\d{1,6})?$");

    static final Pattern YEAR = Pattern.compile("^\\d{4}$");

    static final Pattern PERIOD = Pattern.compile("^[1-4]$");

    static final int MAXIMUM_NAME_LENGTH = 100;

    private static final List<String> REQUIRED =
            List.of(
                    "hpi_type",
                    "hpi_flavor",
                    "frequency",
                    "level",
                    "place_name",
                    "place_id",
                    "yr",
                    "period",
                    "index_nsa");

    /** A place the file covers. */
    public record Place(HousePriceArea area, String placeId) {

        public Place {
            Objects.requireNonNull(area, "area");
            if (!area.isPlaceId(placeId)) {
                throw new IllegalArgumentException("not a place id for " + area);
            }
        }
    }

    /** One place's index under one series. */
    public record Series(Place place, HousePriceSeries series) {

        public Series {
            Objects.requireNonNull(place, "place");
            Objects.requireNonNull(series, "series");
        }
    }

    /**
     * What a file held: each kept place's name, and each kept series' index by quarter, oldest
     * first.
     */
    public record Contents(
            Map<Place, String> names, Map<Series, TreeMap<IndexQuarter, BigDecimal>> series) {

        public Contents {
            names = Map.copyOf(names);
            Map<Series, TreeMap<IndexQuarter, BigDecimal>> copy = new HashMap<>();
            series.forEach((key, points) -> copy.put(key, new TreeMap<>(points)));
            series = Map.copyOf(copy);
        }

        /** How many series of an area the file held. */
        public long count(HousePriceArea area) {
            return series.keySet().stream().filter(key -> key.place().area() == area).count();
        }
    }

    /**
     * The file cannot be used. The reason is a fixed word, safe to log; it never holds file text.
     */
    public static final class Refused extends Exception {

        private static final long serialVersionUID = 1L;

        private final String reason;

        Refused(String reason) {
            super(reason);
            this.reason = reason;
        }

        public String reason() {
            return reason;
        }
    }

    private final ByteArrayOutputStream line = new ByteArrayOutputStream(128);
    private final Map<Place, String> names = new HashMap<>();
    private final Map<Series, TreeMap<IndexQuarter, BigDecimal>> series = new HashMap<>();
    private Map<String, Integer> columns;
    private int width;
    private int lines;
    private Refused refused;

    /** Reads the next piece of the file. After a refusal, the rest is ignored. */
    public void accept(ByteBuffer bytes) {
        while (refused == null && bytes.hasRemaining()) {
            byte next = bytes.get();
            if (next == '\n') {
                endLine();
            } else if (line.size() >= MAXIMUM_LINE_LENGTH) {
                refused = new Refused("line-too-long");
            } else {
                line.write(next);
            }
        }
    }

    /** Why the file has been refused so far, or null: a reader can stop downloading at once. */
    public String refusal() {
        return refused == null ? null : refused.reason();
    }

    /**
     * The end of the file: what it held, or why it cannot be used.
     *
     * @throws Refused for anything the class comment lists, or a file with no header
     */
    public Contents finish() throws Refused {
        if (refused == null && line.size() > 0) {
            endLine();
        }
        if (refused != null) {
            throw refused;
        }
        if (columns == null) {
            throw new Refused("empty");
        }
        return new Contents(names, series);
    }

    /** Reads a whole file at once: what a test, or a caller with the bytes already, does. */
    public static Contents read(byte[] file) throws Refused {
        HousePriceIndexFile reader = new HousePriceIndexFile();
        reader.accept(ByteBuffer.wrap(file));
        return reader.finish();
    }

    private void endLine() {
        byte[] raw = line.toByteArray();
        line.reset();
        int length = raw.length;
        if (length > 0 && raw[length - 1] == '\r') {
            length--;
        }
        if (++lines > MAXIMUM_LINES) {
            refused = new Refused("too-many-lines");
            return;
        }
        if (length == 0) {
            return;
        }
        try {
            String text =
                    StandardCharsets.UTF_8
                            .newDecoder()
                            .onMalformedInput(CodingErrorAction.REPORT)
                            .onUnmappableCharacter(CodingErrorAction.REPORT)
                            .decode(ByteBuffer.wrap(raw, 0, length))
                            .toString();
            List<String> fields = fields(text);
            if (columns == null) {
                header(fields);
            } else {
                row(fields);
            }
        } catch (CharacterCodingException notUtf8) {
            refused = new Refused("not-utf-8");
        } catch (Refused refusal) {
            refused = refusal;
        }
    }

    private void header(List<String> fields) throws Refused {
        Map<String, Integer> found = new HashMap<>();
        for (int i = 0; i < fields.size(); i++) {
            // A byte-order mark on the first name is tolerated; nothing else about the header is.
            String name = fields.get(i).replace("\uFEFF", "").strip().toLowerCase(Locale.ROOT);
            if (found.putIfAbsent(name, i) != null) {
                throw new Refused("duplicate-column");
            }
        }
        for (String required : REQUIRED) {
            if (!found.containsKey(required)) {
                throw new Refused("missing-column");
            }
        }
        columns = found;
        width = fields.size();
    }

    private void row(List<String> fields) throws Refused {
        if (fields.size() != width) {
            throw new Refused("wrong-field-count");
        }
        if (!"traditional".equalsIgnoreCase(field(fields, "hpi_type"))
                || !"quarterly".equalsIgnoreCase(field(fields, "frequency"))) {
            return;
        }
        HousePriceSeries kind =
                switch (field(fields, "hpi_flavor").toLowerCase(Locale.ROOT)) {
                    case "purchase-only" -> HousePriceSeries.PURCHASE_ONLY;
                    case "all-transactions" -> HousePriceSeries.ALL_TRANSACTIONS;
                    default -> null;
                };
        HousePriceArea area =
                switch (field(fields, "level").toLowerCase(Locale.ROOT)) {
                    case "state" -> HousePriceArea.STATE;
                    case "msa" -> HousePriceArea.METRO;
                    default -> null;
                };
        if (kind == null || area == null) {
            return;
        }
        String index = field(fields, "index_nsa");
        if (index.isEmpty()) {
            // A quarter FHFA has no index for, early in a small area's series. Not a refusal.
            return;
        }
        String placeId = field(fields, "place_id");
        if (!area.isPlaceId(placeId)) {
            throw new Refused("bad-place-id");
        }
        String name = field(fields, "place_name");
        if (name.isEmpty()
                || name.length() > MAXIMUM_NAME_LENGTH
                || name.codePoints().anyMatch(Character::isISOControl)) {
            throw new Refused("bad-place-name");
        }
        String year = field(fields, "yr");
        String period = field(fields, "period");
        if (!YEAR.matcher(year).matches() || !PERIOD.matcher(period).matches()) {
            throw new Refused("bad-period");
        }
        IndexQuarter quarter;
        try {
            quarter = new IndexQuarter(Integer.parseInt(year), Integer.parseInt(period));
        } catch (IllegalArgumentException outOfRange) {
            throw new Refused("bad-period");
        }
        // Digits only, checked before any arithmetic: an exponent is a short token that can cost
        // minutes to expand.
        if (!PLAIN_INDEX.matcher(index).matches()) {
            throw new Refused("bad-index");
        }
        BigDecimal value = new BigDecimal(index).setScale(4, RoundingMode.HALF_EVEN);
        if (value.signum() <= 0) {
            throw new Refused("bad-index");
        }
        Place place = new Place(area, placeId);
        String known = names.putIfAbsent(place, name);
        if (known != null && !known.equals(name)) {
            throw new Refused("place-renamed-within-file");
        }
        TreeMap<IndexQuarter, BigDecimal> points =
                series.computeIfAbsent(new Series(place, kind), key -> new TreeMap<>());
        if (points.put(quarter, value) != null) {
            throw new Refused("duplicate-quarter");
        }
    }

    private String field(List<String> fields, String name) {
        return fields.get(columns.get(name)).strip();
    }

    /**
     * One line split by RFC 4180's rules: commas separate, a field may be quoted, and {@code ""}
     * inside quotes is one quote. A quote that does not close on the line refuses it: the file has
     * no line breaks inside a field.
     */
    static List<String> fields(String text) throws Refused {
        List<String> fields = new ArrayList<>();
        StringBuilder field = new StringBuilder();
        boolean quoted = false;
        boolean wasQuoted = false;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (quoted) {
                if (c == '"') {
                    if (i + 1 < text.length() && text.charAt(i + 1) == '"') {
                        field.append('"');
                        i++;
                    } else {
                        quoted = false;
                    }
                } else {
                    field.append(c);
                }
            } else if (c == ',') {
                fields.add(field.toString());
                field.setLength(0);
                wasQuoted = false;
            } else if (c == '"') {
                if (wasQuoted || !field.toString().isBlank()) {
                    throw new Refused("bad-quote");
                }
                field.setLength(0);
                quoted = true;
                wasQuoted = true;
            } else {
                if (wasQuoted && !Character.isWhitespace(c)) {
                    throw new Refused("bad-quote");
                }
                field.append(c);
            }
        }
        if (quoted) {
            throw new Refused("bad-quote");
        }
        fields.add(field.toString());
        return fields;
    }
}
