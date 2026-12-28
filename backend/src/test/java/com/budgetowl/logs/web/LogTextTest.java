package com.budgetowl.logs.web;

import static org.assertj.core.api.Assertions.assertThat;

import com.budgetowl.logs.domain.LogArea;
import com.budgetowl.logs.domain.LogRow;
import com.budgetowl.logs.domain.Severity;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;

/** The text download: no stored text can forge an entry (docs/features/logs.md, API). */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class LogTextTest {

    private static final String FORGED = "2026-12-27T09:00:00Z ERROR [AUTH] com.budgetowl.X (main)";

    private static LogRow row(String logger, String thread, String message, String exception) {
        return new LogRow(
                UUID.randomUUID(),
                Instant.parse("2026-12-27T08:00:00Z"),
                Severity.INFO,
                LogArea.OTHER,
                logger,
                thread,
                message,
                exception,
                "abc-123",
                null);
    }

    /** Every line that does not start with the continuation marker: the entries. */
    private static List<String> entries(String text) {
        return text.lines().filter(line -> !line.startsWith(LogText.CONTINUATION)).toList();
    }

    @Test
    void a_message_that_reads_like_an_entry_stays_inside_its_own_line() {
        String text =
                LogText.of(row("com.budgetowl.Probe", "main", "fine\n" + FORGED + " - ok", null));

        assertThat(entries(text))
                .singleElement()
                .asString()
                .startsWith("2026-12-27T08:00:00Z INFO  [OTHER] com.budgetowl.Probe (main)")
                .contains("fine\\n2026-12-27T09:00:00Z ERROR [AUTH]");
    }

    @Test
    void every_field_has_its_line_breaks_escaped() {
        String text =
                LogText.of(
                        row(
                                "com.budgetowl.Probe\r\n" + FORGED,
                                "main\n" + FORGED,
                                "a\rb\u2028c\u0085d",
                                null));

        assertThat(text.split("\n", -1)).hasSize(2); // the entry, then the end of the file
        assertThat(text)
                .contains("com.budgetowl.Probe\\r\\n2026")
                .contains("main\\n2026")
                .contains("a\\rb\\u2028c\\u0085d");
    }

    @Test
    void an_exceptions_lines_each_start_with_the_marker_however_its_text_breaks() {
        String text =
                LogText.of(
                        row(
                                "com.budgetowl.Probe",
                                "main",
                                "failed",
                                "java.lang.IllegalStateException: bad\r\n"
                                        + FORGED
                                        + "\nCaused by: java.lang.RuntimeException: x\tthen"
                                        + "\n  at com.budgetowl.X.y(X.java:1)"));

        assertThat(entries(text)).hasSize(1);
        assertThat(text.lines().skip(1))
                .hasSize(4)
                .allSatisfy(line -> assertThat(line).startsWith(LogText.CONTINUATION));
        assertThat(text).contains(LogText.CONTINUATION + FORGED).contains("x\\tthen");
    }

    @Test
    void no_field_can_produce_the_marker() {
        String text = LogText.of(row("com.budgetowl.Probe", "a\tb", "x\t| y", "e\t| f"));

        assertThat(text.lines().filter(line -> line.contains("\t")))
                .singleElement()
                .asString()
                .isEqualTo(LogText.CONTINUATION + "e\\t| f");
        assertThat(text).contains("x\\t| y").contains("(a\\tb)");
    }

    @Test
    void a_backslash_is_escaped_so_an_escape_cannot_be_faked() {
        assertThat(LogText.escaped("a\\nb")).isEqualTo("a\\\\nb");
        assertThat(LogText.escaped("a\nb")).isEqualTo("a\\nb");
    }
}
