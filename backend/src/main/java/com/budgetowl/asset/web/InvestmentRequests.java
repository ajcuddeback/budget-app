package com.budgetowl.asset.web;

import com.budgetowl.asset.domain.InvestmentPosition;
import com.budgetowl.asset.domain.MetalEntryKind;
import com.budgetowl.asset.domain.SecurityType;
import com.budgetowl.common.Change;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;

/**
 * Request bodies for an investment's positions, entries and prices (#99). <b>Entities are never
 * request bodies.</b>
 *
 * <p>Quantities and prices are <b>strings</b> (ADR-0006), shape-checked here so a malformed one is
 * a {@code validation-failed} naming the field; the services check the finer rules (cash at the
 * currency's minor unit, above zero). No household, asset or user in a body: they are the path's
 * lookup keys and the caller's verified membership. Unknown properties are refused. Every {@code
 * toString} is redacted: a ticker and a quantity say what a household holds.
 */
public final class InvestmentRequests {

    /** Up to eight decimals: fractional shares. */
    private static final String QUANTITY = "^\\d{1,9}(\\.\\d{1,8})?$";

    private static final String QUANTITY_MESSAGE =
            "must be a decimal with at most 8 decimal places";

    /** A price per share, up to four decimals. */
    private static final String PRICE = "^\\d{1,6}(\\.\\d{1,4})?$";

    private static final String PRICE_MESSAGE = "must be a decimal with at most 4 decimal places";

    /** Checked in full by the service; this keeps anything long or strange out of the parse. */
    private static final String SYMBOL = "^\\s*[A-Za-z0-9][A-Za-z0-9.\\-]{0,14}\\s*$";

    private InvestmentRequests() {}

    /**
     * A new position, with its first Bought entry.
     *
     * @param symbol a ticker or fund code; absent for cash
     * @param date the first entry's date; absent for today
     * @param price a price per share to value it at; never for cash
     */
    public record CreatePositionRequest(
            @Pattern(regexp = SYMBOL, message = "must be 1-15 letters, digits, dots or dashes")
                    String symbol,
            @Size(max = InvestmentPosition.NAME_MAX_LENGTH) String name,
            @NotNull SecurityType type,
            @NotBlank @Pattern(regexp = QUANTITY, message = QUANTITY_MESSAGE) String quantity,
            LocalDate date,
            @Pattern(regexp = PRICE, message = PRICE_MESSAGE) String price) {

        @Override
        public String toString() {
            return "CreatePositionRequest[type=" + type + "]";
        }
    }

    /**
     * A change to a position's name (absent leaves it, null or blank clears it) and type.
     *
     * <p>A class with setters, because an absent name and a null one are different instructions.
     */
    public static final class UpdatePositionRequest {

        @Size(max = InvestmentPosition.NAME_MAX_LENGTH)
        private String name;

        private boolean nameMentioned;

        private SecurityType type;

        /** Optional: a client that sends it is told when somebody else changed the position. */
        private Long version;

        public void setName(String name) {
            this.name = name;
            this.nameMentioned = true;
        }

        public void setType(SecurityType type) {
            this.type = type;
        }

        public void setVersion(Long version) {
            this.version = version;
        }

        public SecurityType type() {
            return type;
        }

        public Long version() {
            return version;
        }

        public Change<String> nameChange() {
            if (!nameMentioned) {
                return Change.unchanged();
            }
            return name == null || name.isBlank() ? Change.cleared() : Change.setTo(name);
        }

        @Override
        public String toString() {
            return "UpdatePositionRequest[type=" + type + "]";
        }
    }

    /** A Bought or Sold entry. */
    public record CreateInvestmentEntryRequest(
            @NotNull MetalEntryKind kind,
            @NotNull LocalDate date,
            @NotBlank @Pattern(regexp = QUANTITY, message = QUANTITY_MESSAGE) String quantity) {

        @Override
        public String toString() {
            return "CreateInvestmentEntryRequest[kind=" + kind + "]";
        }
    }

    /** A typed price per share for a day. */
    public record CreatePriceRequest(
            @NotNull LocalDate date,
            @NotBlank @Pattern(regexp = PRICE, message = PRICE_MESSAGE) String price) {

        @Override
        public String toString() {
            return "CreatePriceRequest[]";
        }
    }
}
