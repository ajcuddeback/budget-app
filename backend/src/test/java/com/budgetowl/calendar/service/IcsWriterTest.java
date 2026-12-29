package com.budgetowl.calendar.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;

/** RFC 5545 text escaping and line folding, which is where a typed bill name meets a parser. */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class IcsWriterTest {

    private static final Instant STAMP = Instant.parse("2026-12-24T10:15:30Z");

    @Test
    void escapes_backslash_semicolon_comma_and_newline() {
        assertThat(IcsWriter.escapeText("a\\b;c,d\ne")).isEqualTo("a\\\\b\\;c\\,d\\ne");
    }

    @Test
    void a_crlf_or_a_lone_cr_is_one_escaped_newline() {
        assertThat(IcsWriter.escapeText("a\r\nb\rc")).isEqualTo("a\\nb\\nc");
    }

    @Test
    void drops_control_characters_the_format_cannot_escape() {
        assertThat(IcsWriter.escapeText("Re\u0000nt\u0007\u001b")).isEqualTo("Rent");
    }

    @Test
    void a_name_cannot_close_its_event_and_open_another() {
        String ics =
                IcsWriter.write(
                        "Nightjar Budget",
                        STAMP,
                        List.of(
                                new IcsWriter.Event(
                                        "bill-1@budget-owl",
                                        LocalDate.of(2027, 1, 1),
                                        "Rent\r\nEND:VEVENT\r\nBEGIN:VEVENT\r\nSUMMARY:Owned")));

        assertThat(ics.split("\r\n")).filteredOn("BEGIN:VEVENT"::equals).hasSize(1);
        assertThat(ics).contains("SUMMARY:Rent\\nEND:VEVENT\\nBEGIN:VEVENT\\nSUMMARY:Owned");
    }

    @Test
    void every_line_ends_with_crlf_and_none_has_a_bare_newline() {
        String ics = IcsWriter.write("Nightjar Budget", STAMP, List.of(event("Rent due")));

        assertThat(ics).endsWith("END:VCALENDAR\r\n");
        assertThat(ics.replace("\r\n", "")).doesNotContain("\n").doesNotContain("\r");
    }

    @Test
    void writes_an_all_day_event_that_ends_the_next_day() {
        String ics = IcsWriter.write("Nightjar Budget", STAMP, List.of(event("Rent due")));

        assertThat(ics)
                .contains("BEGIN:VCALENDAR\r\nVERSION:2.0\r\n")
                .contains("UID:bill-x-20270131@budget-owl\r\n")
                .contains("DTSTAMP:20261224T101530Z\r\n")
                .contains("DTSTART;VALUE=DATE:20270131\r\n")
                .contains("DTEND;VALUE=DATE:20270201\r\n")
                .contains("SUMMARY:Rent due\r\n");
    }

    @Test
    void folds_a_long_line_at_75_octets_with_a_leading_space() {
        String folded = IcsWriter.fold("SUMMARY:" + "x".repeat(200));

        String[] lines = folded.split("\r\n");
        assertThat(lines).hasSizeGreaterThan(2);
        for (int index = 0; index < lines.length; index++) {
            assertThat(lines[index].getBytes(StandardCharsets.UTF_8).length)
                    .isLessThanOrEqualTo(75);
            if (index > 0) {
                assertThat(lines[index]).startsWith(" ");
            }
        }
        assertThat(lines[0]).hasSize(75);
        assertThat(unfold(folded)).isEqualTo("SUMMARY:" + "x".repeat(200));
    }

    @Test
    void counts_octets_not_characters_and_never_splits_a_character() {
        // "é" is two octets and "🏠" four (a surrogate pair in Java): a fold counted in chars would
        // run past 75 octets, and one placed by octet alone would cut a character in half.
        String content = "SUMMARY:" + "é🏠".repeat(40);

        String folded = IcsWriter.fold(content);

        for (String line : folded.split("\r\n")) {
            byte[] bytes = line.getBytes(StandardCharsets.UTF_8);
            assertThat(bytes.length).isLessThanOrEqualTo(75);
            assertThat(new String(bytes, StandardCharsets.UTF_8)).isEqualTo(line);
            assertThat(Character.isLowSurrogate(line.charAt(line.startsWith(" ") ? 1 : 0)))
                    .as("no line starts in the middle of a surrogate pair")
                    .isFalse();
        }
        assertThat(unfold(folded)).isEqualTo(content);
    }

    @Test
    void leaves_a_short_line_alone() {
        assertThat(IcsWriter.fold("SUMMARY:Rent due")).isEqualTo("SUMMARY:Rent due");
        assertThat(IcsWriter.fold("X".repeat(75))).isEqualTo("X".repeat(75));
    }

    @Test
    void a_whole_document_has_no_line_longer_than_75_octets() {
        String ics =
                IcsWriter.write(
                        "Nightjar Budget",
                        STAMP,
                        List.of(
                                event(
                                        "A very long bill name, with commas; and semicolons "
                                                + "é".repeat(60))));

        assertThat(Arrays.stream(ics.split("\r\n")))
                .allSatisfy(
                        line ->
                                assertThat(line.getBytes(StandardCharsets.UTF_8).length)
                                        .isLessThanOrEqualTo(75));
    }

    private static IcsWriter.Event event(String summary) {
        return new IcsWriter.Event(
                "bill-x-20270131@budget-owl", LocalDate.of(2027, 1, 31), summary);
    }

    private static String unfold(String folded) {
        return folded.replace("\r\n ", "");
    }
}
