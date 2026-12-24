package com.budgetowl.imports.web;

import com.budgetowl.imports.domain.CsvColumnRole;
import com.budgetowl.imports.domain.ImportFormat;
import com.budgetowl.imports.service.ImportSettings;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Request bodies for file import (docs/features/file-import.md, "Request").
 *
 * <p><b>The file is a base64 string in JSON</b>, never {@code multipart/form-data}: Spring's
 * multipart support spools parts to {@code java.io.tmpdir} by default, and an imported statement
 * must never touch the disk (ADR-0038). <b>There is no file-name field</b> (decision 4), and an
 * unknown property is refused, so a client cannot send one.
 *
 * <p><b>The {@code file} field has no {@code @Size} and no {@code @Pattern}.</b> A constraint
 * violation puts the rejected value into {@code ExceptionHandlerExceptionResolver}'s log line, and
 * a regex over seven megabytes is its own cost. The size is enforced on the body before it is read
 * ({@code ImportBodyLimitFilter}) and again after decoding; decoding uses the strict base64
 * decoder.
 *
 * <p><b>Every {@code toString} is redacted</b> and prints the file's length, never its content:
 * Spring MVC logs the deserialised body at {@code DEBUG}.
 */
public final class ImportRequests {

    private ImportRequests() {}

    /** One character from a fixed set — validated again, as a whole, by the service. */
    private static final String SINGLE = "^.$";

    /**
     * The person's settings. All optional; which apply depends on the format, and the service
     * refuses any that do not rather than ignoring them.
     */
    public record ImportOptionsRequest(
            @Size(max = 32) String charset,
            @Pattern(regexp = "^[,;\\t|]$", message = "must be one of , ; tab |") String delimiter,
            @Min(0) @Max(20) Integer headerRow,
            @Size(max = 16) String dateFormat,
            @Pattern(regexp = "^[.,]$", message = "must be . or ,") String decimalSeparator,
            @Pattern(regexp = SINGLE, message = "must be a single character")
                    String groupingSeparator,
            Boolean invertSign,
            @Size(max = 64)
                    Map<@Pattern(regexp = "^[0-9]{1,2}$") String, @NotNull CsvColumnRole> columns,
            @Size(max = 32) String directionIn,
            @Size(max = 32) String directionOut,
            Boolean saveMapping) {

        ImportSettings settings() {
            return new ImportSettings(
                    charset,
                    delimiter,
                    headerRow,
                    dateFormat,
                    decimalSeparator,
                    groupingSeparator,
                    invertSign,
                    columns,
                    directionIn,
                    directionOut,
                    saveMapping);
        }

        @Override
        public String toString() {
            return "ImportOptionsRequest[columns=" + (columns == null ? 0 : columns.size()) + "]";
        }
    }

    public record PreviewImportRequest(
            @NotNull UUID accountId,
            @NotNull ImportFormat format,
            @NotNull String file,
            @Valid ImportOptionsRequest options) {

        /** The file's length, never the file. */
        @Override
        public String toString() {
            return "PreviewImportRequest[format="
                    + format
                    + ", fileLength="
                    + (file == null ? 0 : file.length())
                    + "]";
        }
    }

    /** What to do with suspected duplicates by default (decision 3: exclude). */
    public enum SuspectedChoice {
        EXCLUDE,
        INCLUDE
    }

    /** One suspected duplicate, flipped from the default. */
    public record OverrideRequest(@NotNull @Min(1) Integer row, @NotNull Boolean include) {}

    /** The answer to "Same one?" for a likely match (rule 13). */
    public enum SameOneChoice {
        /** The recorded row adopts the bank's line. */
        SAME,
        /** Imported as a new row. */
        NEW,
        /** Not imported. */
        SKIP
    }

    /**
     * One likely match answered. Names the row of the file and nothing else: the recorded row it
     * may adopt is the server's own match (ADR-0059), never an id from the client.
     */
    public record AnswerRequest(@NotNull @Min(1) Integer row, @NotNull SameOneChoice sameOne) {}

    /** What a card payment in the statement is (rule 13). */
    public enum CardPaymentKind {
        /** One card, paid as Pay a card pays it. */
        CARD,
        /** Several cards, 2 to 5, paid as one lump sum. */
        SPLIT,
        /** Not a card payment: an ordinary row. */
        NOT_CARD,
        /** The same payment as the card's own recorded row: the two become one transfer. */
        PAIR
    }

    /** One card's share of a split. */
    public record CardPartRequest(
            @NotNull UUID cardAccountId,
            @NotNull @Pattern(regexp = AMOUNT, message = AMOUNT_MESSAGE) String amount) {

        @Override
        public String toString() {
            return "CardPartRequest[cardAccountId=" + cardAccountId + "]";
        }
    }

    /**
     * One card payment answered. A card is an id the preview listed for the row, resolved through
     * the household; the transaction it pairs with is the server's own match.
     *
     * @param cardAccountId for {@code CARD}, and for {@code PAIR} on a bank line; not for the
     *     others
     * @param parts for {@code SPLIT}: two to five, adding up to the row exactly
     */
    public record CardPaymentRequest(
            @NotNull @Min(1) Integer row,
            @NotNull CardPaymentKind kind,
            UUID cardAccountId,
            @Size(max = 5) List<@Valid @NotNull CardPartRequest> parts) {

        @Override
        public String toString() {
            return "CardPaymentRequest[row=" + row + ", kind=" + kind + "]";
        }
    }

    private static final String AMOUNT = "^\\d{1,15}(\\.\\d{1,4})?$";
    private static final String AMOUNT_MESSAGE = "must be a positive decimal such as 12.50";

    /**
     * The same file and options again, plus the decisions and the digest of the preview the person
     * saw (ADR-0037).
     *
     * @param overrides at most the row cap, and only for suspected rows — naming an exact duplicate
     *     or an unreadable row is {@code 400}. {@code include} means "New one" (rule 13)
     * @param answers "Same one?" per likely match; a likely match left unanswered is skipped
     * @param cardPayments the card question per recognised card payment; one left unanswered is an
     *     ordinary row
     */
    public record CommitImportRequest(
            @NotNull UUID accountId,
            @NotNull ImportFormat format,
            @NotNull String file,
            @Valid ImportOptionsRequest options,
            @NotNull
                    @Pattern(
                            regexp = "^[0-9a-f]{64}$",
                            message = "must be 64 lowercase hex characters")
                    String previewDigest,
            SuspectedChoice suspectedDuplicates,
            @Size(max = 10_000) List<@Valid @NotNull OverrideRequest> overrides,
            @Size(max = 10_000) List<@Valid @NotNull AnswerRequest> answers,
            @Size(max = 10_000) List<@Valid @NotNull CardPaymentRequest> cardPayments,
            /**
             * Rows to save as the file has them, with no rule applied (#97, transaction-rules.md
             * rule 6). Optional: absent, every rule applies.
             */
            @Size(max = 10_000) List<@NotNull @Min(1) Integer> skipRules) {

        @Override
        public String toString() {
            return "CommitImportRequest[format="
                    + format
                    + ", fileLength="
                    + (file == null ? 0 : file.length())
                    + ", overrides="
                    + (overrides == null ? 0 : overrides.size())
                    + ", answers="
                    + (answers == null ? 0 : answers.size())
                    + ", cardPayments="
                    + (cardPayments == null ? 0 : cardPayments.size())
                    + "]";
        }
    }

    /**
     * A saved mapping, replaced whole.
     *
     * @param headerLabels the file's header, so the next import can tell whether the bank changed
     *     its export format
     * @param version required when replacing an existing mapping
     */
    public record SaveMappingRequest(
            @Size(max = 32) String charset,
            @NotNull @Pattern(regexp = "^[,;\\t|]$", message = "must be one of , ; tab |")
                    String delimiter,
            @NotNull @Min(0) @Max(20) Integer headerRow,
            @NotNull @Size(max = 16) String dateFormat,
            @NotNull @Pattern(regexp = "^[.,]$", message = "must be . or ,")
                    String decimalSeparator,
            @Pattern(regexp = SINGLE, message = "must be a single character")
                    String groupingSeparator,
            Boolean invertSign,
            @NotNull @Size(max = 64)
                    Map<@Pattern(regexp = "^[0-9]{1,2}$") String, @NotNull CsvColumnRole> columns,
            @Size(max = 32) String directionIn,
            @Size(max = 32) String directionOut,
            @Size(max = 64) List<@NotNull @Size(max = 256) String> headerLabels,
            Long version) {

        ImportSettings settings() {
            return new ImportSettings(
                    charset,
                    delimiter,
                    headerRow,
                    dateFormat,
                    decimalSeparator,
                    groupingSeparator,
                    invertSign,
                    columns,
                    directionIn,
                    directionOut,
                    null);
        }

        @Override
        public String toString() {
            return "SaveMappingRequest[version=" + version + "]";
        }
    }
}
