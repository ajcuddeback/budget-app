package com.budgetowl.imports.domain;

import static com.budgetowl.imports.domain.ImportFixtures.GBP;
import static com.budgetowl.imports.domain.ImportFixtures.none;
import static com.budgetowl.imports.domain.ImportFixtures.reader;
import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * A CSV in the owner's bank's export shape (Date, Description, Type, Amount, Current balance,
 * Status) through the real CSV path. Every value is invented. The running balance goes negative on
 * one row, and is not mapped, so it must never be read as an amount.
 */
class RiverbankShapedCsvTest {

    private static final String HEADER = "Date,Description,Type,Amount,Current balance,Status\n";

    private static final String BODY =
            """
            2026-03-12,Coffee Shop,DEBIT_CARD,-4.54,1125.75,Posted
            2026-03-12,ONLINE STORE PMTS,DEBIT_CARD,-5.99,1130.29,Posted
            2026-03-11,Paycheck Employer,DIRECT_DEPOSIT,1500.00,1136.28,Posted
            2026-03-11,CARD PAYMENT,DIRECT_PAY,-146.87,-363.72,Posted
            """;

    private static final String ENDING_IN_BLANK_LINE = HEADER + BODY + "\n";

    private static final String TRAILING_NEWLINE_ONLY = HEADER + BODY;

    @Test
    void readsFourRowsWithExactSignedAmountsDatesAndPayees() {
        FileReading reading = read(TRAILING_NEWLINE_ONLY);

        assertThat(reading.needs()).isEmpty();
        List<ReadRow> rows = reading.rows();
        assertThat(rows).hasSize(4);
        assertThat(rows).allMatch(row -> row.kind() == ReadRow.Kind.READY);
        assertThat(rows.stream().map(ReadRow::date))
                .containsExactly(
                        LocalDate.of(2026, 3, 12),
                        LocalDate.of(2026, 3, 12),
                        LocalDate.of(2026, 3, 11),
                        LocalDate.of(2026, 3, 11));
        assertThat(rows.stream().map(ReadRow::payee))
                .containsExactly(
                        "Coffee Shop", "ONLINE STORE PMTS", "Paycheck Employer", "CARD PAYMENT");
        assertThat(rows.get(0).amount()).isEqualByComparingTo("-4.54");
        assertThat(rows.get(1).amount()).isEqualByComparingTo("-5.99");
        assertThat(rows.get(2).amount()).isEqualByComparingTo("1500.00");
        assertThat(rows.get(3).amount()).isEqualByComparingTo("-146.87");
    }

    @Test
    void keepsTheSignOfDebitsNegativeAndTheDepositPositive() {
        List<ReadRow> rows = read(TRAILING_NEWLINE_ONLY).rows();

        assertThat(rows.get(0).amount().signum()).isEqualTo(-1);
        assertThat(rows.get(1).amount().signum()).isEqualTo(-1);
        assertThat(rows.get(2).amount().signum()).isEqualTo(1);
        assertThat(rows.get(3).amount().signum()).isEqualTo(-1);
    }

    @Test
    void ignoresTheUnmappedBalanceColumnEvenWhenItIsNegative() {
        FileReading reading = read(TRAILING_NEWLINE_ONLY);

        ReadRow cardPayment = reading.rows().get(3);
        assertThat(cardPayment.kind()).isEqualTo(ReadRow.Kind.READY);
        assertThat(cardPayment.problem()).isNull();
        assertThat(cardPayment.amount()).isEqualByComparingTo("-146.87");
        assertThat(reading.rows()).noneMatch(row -> row.kind() == ReadRow.Kind.UNREADABLE);
    }

    @Test
    void readsTheTypeColumnAsTheNoteWhenMapped() {
        List<ReadRow> rows = read(TRAILING_NEWLINE_ONLY).rows();

        assertThat(rows.get(0).note()).isEqualTo("DEBIT_CARD");
        assertThat(rows.get(2).note()).isEqualTo("DIRECT_DEPOSIT");
        assertThat(rows.get(3).note()).isEqualTo("DIRECT_PAY");
    }

    @Test
    void aTrailingBlankLineIsNotARowOrARowError() {
        FileReading reading = read(ENDING_IN_BLANK_LINE);

        assertThat(reading.needs()).isEmpty();
        assertThat(reading.rows()).hasSize(4);
        assertThat(reading.rows()).noneMatch(row -> row.kind() == ReadRow.Kind.UNREADABLE);
        assertThat(reading.rows().get(3).payee()).isEqualTo("CARD PAYMENT");
    }

    @Test
    void aFileWithAndWithoutTheTrailingBlankLineReadsIdentically() {
        List<ReadRow> plain = read(TRAILING_NEWLINE_ONLY).rows();
        List<ReadRow> blank = read(ENDING_IN_BLANK_LINE).rows();

        assertThat(blank).hasSameSizeAs(plain);
        for (int i = 0; i < plain.size(); i++) {
            assertThat(blank.get(i).date()).isEqualTo(plain.get(i).date());
            assertThat(blank.get(i).payee()).isEqualTo(plain.get(i).payee());
            assertThat(blank.get(i).amount()).isEqualByComparingTo(plain.get(i).amount());
        }
    }

    @Test
    void suggestsCommaDelimiterHeaderRowOneIsoDatesAndDotDecimalWithoutApplyingThem() {
        FileReading reading =
                reader().read(utf8(ENDING_IN_BLANK_LINE), ImportFormat.CSV, GBP, none());

        assertThat(reading.needs()).containsExactly(FileReading.Need.MAPPING);
        assertThat(reading.rows()).isNull();
        CsvShape shape = reading.csv();
        assertThat(shape.columnCount()).isEqualTo(6);
        assertThat(shape.headerLabels())
                .containsExactly(
                        "Date", "Description", "Type", "Amount", "Current balance", "Status");
        assertThat(shape.firstRecords()).hasSize(4);
        CsvSuggestion suggested = shape.suggested();
        assertThat(suggested.delimiter()).isEqualTo(',');
        assertThat(suggested.headerRow()).isEqualTo(1);
        assertThat(suggested.dateFormat()).isEqualTo(ImportDateFormat.ISO);
        assertThat(suggested.decimalSeparator()).isEqualTo('.');
        assertThat(suggested.columns())
                .containsEntry(0, CsvColumnRole.DATE)
                .containsEntry(1, CsvColumnRole.PAYEE)
                .containsEntry(3, CsvColumnRole.AMOUNT);
    }

    // ------------------------------------------------------------------------------- internals

    private static FileReading read(String file) {
        return reader().read(utf8(file), ImportFormat.CSV, GBP, csv(riverbankMapping()));
    }

    private static CsvMapping riverbankMapping() {
        return new CsvMapping(
                ',',
                1,
                ImportDateFormat.ISO,
                '.',
                null,
                Map.of(
                        0,
                        CsvColumnRole.DATE,
                        1,
                        CsvColumnRole.PAYEE,
                        2,
                        CsvColumnRole.NOTE,
                        3,
                        CsvColumnRole.AMOUNT),
                null,
                null);
    }

    private static ReadOptions csv(CsvMapping mapping) {
        return new ReadOptions(null, null, false, mapping, null, null, null);
    }

    private static byte[] utf8(String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }
}
