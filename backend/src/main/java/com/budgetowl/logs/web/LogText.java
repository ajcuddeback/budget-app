package com.budgetowl.logs.web;

import com.budgetowl.logs.domain.LogRow;
import java.util.List;

/** A download as plain text: one line per entry, its exception summary indented under it. */
final class LogText {

    private LogText() {}

    static String of(List<LogRow> rows) {
        StringBuilder out = new StringBuilder();
        for (LogRow row : rows) {
            out.append(row.loggedAt())
                    .append(' ')
                    .append(String.format("%-5s", row.level().name()))
                    .append(" [")
                    .append(row.area().name())
                    .append("] ")
                    .append(row.logger())
                    .append(" (")
                    .append(row.thread())
                    .append(')');
            if (row.correlationId() != null) {
                out.append(" correlationId=").append(row.correlationId());
            }
            out.append(" - ").append(oneLine(row.message())).append('\n');
            if (row.exception() != null) {
                for (String line : row.exception().split("\n", -1)) {
                    out.append("    ").append(line).append('\n');
                }
            }
        }
        return out.toString();
    }

    /** A message's own line breaks would read as separate entries. */
    private static String oneLine(String message) {
        return message.replace("\r", "\\r").replace("\n", "\\n");
    }
}
