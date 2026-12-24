package com.budgetowl.calendar.service;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Objects;

/**
 * Writes an iCalendar document (RFC 5545) of all-day events.
 *
 * <p><b>A pure function of what it is given.</b> No clock, no database, no household: the feed's
 * content is decided elsewhere ({@link CalendarFeedService}), and this only has to get the format
 * right, which is where the security lives for a document assembled from names people typed.
 *
 * <ul>
 *   <li><b>Every {@code TEXT} value is escaped</b> (RFC 5545 §3.3.11): backslash, semicolon, comma
 *       and newline. A bill named {@code "Rent\nEND:VEVENT\nBEGIN:VEVENT"} must stay one summary
 *       rather than becoming a second event, and a comma must not split a value. Any other control
 *       character is dropped: the format has no escape for one, and a calendar app's parser is not
 *       somewhere to find out what a raw {@code \r} or {@code \0} does.
 *   <li><b>Lines are folded at 75 octets</b> (§3.1), counted in UTF-8 bytes rather than Java chars,
 *       and never inside a multi-byte character: a fold through the middle of "é" leaves two halves
 *       that are not UTF-8, and strict parsers reject the whole feed.
 *   <li><b>{@code CRLF}</b> ends every line, the last included.
 * </ul>
 */
public final class IcsWriter {

    /** The most octets on one line, not counting its {@code CRLF} (RFC 5545 §3.1). */
    static final int MAXIMUM_LINE_OCTETS = 75;

    private static final String CRLF = "\r\n";

    private static final DateTimeFormatter DATE = DateTimeFormatter.BASIC_ISO_DATE;

    private static final DateTimeFormatter STAMP =
            DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'").withZone(ZoneOffset.UTC);

    private IcsWriter() {}

    /**
     * One all-day event.
     *
     * @param uid stable for the occurrence, so a calendar updates rather than duplicates it
     * @param date the day it falls on
     * @param summary the title, as a person reads it; escaped here
     */
    public record Event(String uid, LocalDate date, String summary) {

        public Event {
            Objects.requireNonNull(uid, "uid");
            Objects.requireNonNull(date, "date");
            Objects.requireNonNull(summary, "summary");
        }

        /** Redacted: a summary can carry an amount. */
        @Override
        public String toString() {
            return "Event[date=" + date + "]";
        }
    }

    /**
     * @param calendarName what a calendar app lists the subscription as
     * @param stamp when this document was produced, for every event's {@code DTSTAMP}
     */
    public static String write(String calendarName, Instant stamp, List<Event> events) {
        StringBuilder out = new StringBuilder(256 + events.size() * 160);
        line(out, "BEGIN:VCALENDAR");
        line(out, "VERSION:2.0");
        line(out, "PRODID:-//Budget Owl//Calendar feed//EN");
        line(out, "CALSCALE:GREGORIAN");
        line(out, "METHOD:PUBLISH");
        line(out, "X-WR-CALNAME:" + escapeText(calendarName));
        // How often a calendar app should come back: Apple reads the first, Outlook the second.
        line(out, "REFRESH-INTERVAL;VALUE=DURATION:PT6H");
        line(out, "X-PUBLISHED-TTL:PT6H");
        String stamped = STAMP.format(stamp);
        for (Event event : events) {
            line(out, "BEGIN:VEVENT");
            line(out, "UID:" + escapeText(event.uid()));
            line(out, "DTSTAMP:" + stamped);
            line(out, "DTSTART;VALUE=DATE:" + DATE.format(event.date()));
            // DTEND is exclusive, so an all-day event ends the day after it starts.
            line(out, "DTEND;VALUE=DATE:" + DATE.format(event.date().plusDays(1)));
            line(out, "SUMMARY:" + escapeText(event.summary()));
            line(out, "TRANSP:TRANSPARENT");
            line(out, "END:VEVENT");
        }
        line(out, "END:VCALENDAR");
        return out.toString();
    }

    /**
     * Escapes a {@code TEXT} value (RFC 5545 §3.3.11) and drops control characters it has no escape
     * for. A {@code CRLF} or a lone {@code CR} becomes one escaped newline.
     */
    static String escapeText(String value) {
        StringBuilder escaped = new StringBuilder(value.length() + 8);
        for (int index = 0; index < value.length(); index++) {
            char c = value.charAt(index);
            switch (c) {
                case '\\' -> escaped.append("\\\\");
                case ';' -> escaped.append("\\;");
                case ',' -> escaped.append("\\,");
                case '\n' -> escaped.append("\\n");
                case '\r' -> {
                    escaped.append("\\n");
                    if (index + 1 < value.length() && value.charAt(index + 1) == '\n') {
                        index++;
                    }
                }
                default -> {
                    if (!Character.isISOControl(c)) {
                        escaped.append(c);
                    }
                }
            }
        }
        return escaped.toString();
    }

    /** Appends one content line, folded at 75 octets, and its {@code CRLF}. */
    private static void line(StringBuilder out, String content) {
        out.append(fold(content)).append(CRLF);
    }

    /**
     * Splits a content line into physical lines of at most 75 octets, each continuation starting
     * with one space (which counts towards its 75). Never splits a character: a surrogate pair or a
     * multi-byte UTF-8 sequence stays on one line.
     */
    static String fold(String content) {
        if (content.getBytes(StandardCharsets.UTF_8).length <= MAXIMUM_LINE_OCTETS) {
            return content;
        }
        StringBuilder folded = new StringBuilder(content.length() + content.length() / 70 * 3);
        int octetsOnLine = 0;
        int index = 0;
        while (index < content.length()) {
            int codePoint = content.codePointAt(index);
            int width = Character.charCount(codePoint);
            int octets = utf8Length(codePoint);
            if (octetsOnLine + octets > MAXIMUM_LINE_OCTETS) {
                folded.append(CRLF).append(' ');
                octetsOnLine = 1;
            }
            folded.append(content, index, index + width);
            octetsOnLine += octets;
            index += width;
        }
        return folded.toString();
    }

    private static int utf8Length(int codePoint) {
        if (codePoint < 0x80) {
            return 1;
        }
        if (codePoint < 0x800) {
            return 2;
        }
        return codePoint < 0x10000 ? 3 : 4;
    }
}
