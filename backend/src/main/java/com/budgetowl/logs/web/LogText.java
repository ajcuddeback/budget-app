package com.budgetowl.logs.web;

import com.budgetowl.logs.domain.LogRow;

/**
 * A download as plain text: one line per entry, then its exception summary, one line per cause or
 * frame, each starting with {@link #CONTINUATION}.
 *
 * <p><b>No text can forge a line.</b> Every field is written with its line breaks, tabs and
 * backslashes escaped ({@code \n}, {@code \t}, {@code \\}), so an entry is always exactly one line
 * and nothing it says can begin another. A continuation line starts with a tab, which no escaped
 * field can contain, so a reader (or a script) can always tell an entry from the lines under it: a
 * message that reads like {@code 2026-12-27T09:00:00Z ERROR [AUTH] ...} stays inside its own line.
 */
final class LogText {

    /** What every exception line starts with. A tab: escaped everywhere else. */
    static final String CONTINUATION = "\t| ";

    private LogText() {}

    /** One entry, and its exception's lines under it, each ending in a line break. */
    static String of(LogRow row) {
        StringBuilder out = new StringBuilder(256);
        out.append(row.loggedAt())
                .append(' ')
                .append(String.format("%-5s", row.level().name()))
                .append(" [")
                .append(row.area().name())
                .append("] ")
                .append(escaped(row.logger()))
                .append(" (")
                .append(escaped(row.thread()))
                .append(')');
        if (row.correlationId() != null) {
            out.append(" correlationId=").append(escaped(row.correlationId()));
        }
        out.append(" - ").append(escaped(row.message())).append('\n');
        if (row.exception() != null) {
            // The summary's own line breaks part its causes and frames; each part is escaped too,
            // so a cause's message cannot reach the start of a line.
            for (String line : row.exception().split("\r\n|[\n\r\u0085\u2028\u2029]", -1)) {
                out.append(CONTINUATION).append(escaped(line)).append('\n');
            }
        }
        return out.toString();
    }

    /**
     * {@code text} on one line: a backslash, every line or paragraph break a text viewer honours, a
     * tab and any other control character written as an escape.
     */
    static String escaped(String text) {
        if (text == null) {
            return "";
        }
        StringBuilder out = new StringBuilder(text.length() + 16);
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            switch (c) {
                case '\\' -> out.append("\\\\");
                case '\n' -> out.append("\\n");
                case '\r' -> out.append("\\r");
                case '\t' -> out.append("\\t");
                default -> {
                    if (Character.isISOControl(c) || c == '\u2028' || c == '\u2029') {
                        out.append(String.format("\\u%04x", (int) c));
                    } else {
                        out.append(c);
                    }
                }
            }
        }
        return out.toString();
    }
}
