package com.budgetowl.asset.web;

import com.budgetowl.asset.domain.Asset;
import com.budgetowl.asset.domain.AssetEstimate;
import com.budgetowl.asset.domain.AssetKind;
import com.budgetowl.asset.domain.AssetValuation;
import com.budgetowl.asset.domain.MassUnit;
import com.budgetowl.common.Change;
import com.budgetowl.instance.domain.HousePriceArea;
import com.budgetowl.instance.domain.Metal;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.util.UUID;

/**
 * Request bodies for the asset endpoints. <b>Entities are never request bodies.</b>
 *
 * <p>Amounts, quantities and purities are <b>strings</b> (ADR-0006), shape-checked here so a
 * malformed one is a {@code validation-failed} naming the field; a JSON number is refused outright
 * by {@code CoreConfig}'s coercion config. No household and no user: both come from the caller's
 * verified membership. Unknown properties are refused.
 *
 * <p>Every {@code toString} is redacted: Spring MVC logs a body at {@code DEBUG}, and these carry
 * what a household owns and what it is worth.
 */
public final class AssetRequests {

    private static final String AMOUNT = "^\\d{1,15}(\\.\\d{1,4})?$";

    private static final String AMOUNT_MESSAGE = "must be a decimal with at most 4 decimal places";

    /** Up to six decimals, so grams to the milligram fit. */
    private static final String QUANTITY = "^\\d{1,9}(\\.\\d{1,6})?$";

    private static final String QUANTITY_MESSAGE =
            "must be a decimal with at most 6 decimal places";

    /** A fraction: 1, 0.9999, 0.925. */
    private static final String PURITY = "^(0(\\.\\d{1,4})?|1(\\.0{1,4})?)$";

    private static final String PURITY_MESSAGE = "must be a fraction from 0 to 1, e.g. 0.999";

    private static final String CURRENCY = "^[A-Za-z]{3}$";

    /** At least one non-whitespace character, Unicode-aware — see {@code GoalRequests}. */
    private static final String NOT_BLANK = "(?U).*\\S.*";

    private AssetRequests() {}

    /**
     * An asset to create.
     *
     * @param value and {@code valueAsOf}: required for {@code MANUAL}, refused for {@code
     *     LIVE_PRICE}
     * @param currency a manual asset's; null for the household's base currency
     * @param paid what was paid for a metal holding (#103), optional; the opening entry then
     *     carries it, as a purchase
     * @param paidFromAccountId the account the payment left ("From"), optional; needs {@code paid}
     */
    public record CreateAssetRequest(
            @NotBlank
                    @Size(max = Asset.NAME_MAX_LENGTH)
                    @Pattern(
                            regexp = NOT_BLANK,
                            flags = Pattern.Flag.DOTALL,
                            message = "must not be blank")
                    String name,
            @NotNull AssetKind kind,
            @NotNull AssetValuation valuation,
            @Pattern(regexp = AMOUNT, message = AMOUNT_MESSAGE) String value,
            LocalDate valueAsOf,
            @Pattern(regexp = CURRENCY, message = "must be a three-letter currency code")
                    String currency,
            Metal metal,
            @Pattern(regexp = QUANTITY, message = QUANTITY_MESSAGE) String quantity,
            MassUnit unit,
            @Pattern(regexp = PURITY, message = PURITY_MESSAGE) String purity,
            UUID debtId,
            @Size(max = Asset.NOTE_MAX_LENGTH) String note,
            @Pattern(regexp = AMOUNT, message = AMOUNT_MESSAGE) String paid,
            UUID paidFromAccountId) {

        @Override
        public String toString() {
            return "CreateAssetRequest[kind=" + kind + ", valuation=" + valuation + "]";
        }
    }

    /**
     * A sale of an asset (#103).
     *
     * @param date the day it happened: not in the future, not before 1900
     * @param quantity a metal holding's, part or all, in its unit; absent for all. Refused for
     *     anything else, which is sold whole
     * @param amount what was received, not negative; an account needs more than zero
     * @param intoAccountId the account the money arrived in ("Into"); absent records the sale alone
     *     and no money moves
     */
    public record SellAssetRequest(
            @NotNull LocalDate date,
            @Pattern(regexp = QUANTITY, message = QUANTITY_MESSAGE) String quantity,
            @NotBlank @Pattern(regexp = AMOUNT, message = AMOUNT_MESSAGE) String amount,
            UUID intoAccountId) {

        @Override
        public String toString() {
            return "SellAssetRequest[]";
        }
    }

    /**
     * A partial update.
     *
     * <p>A class with setters, because <b>an absent field and an explicit null are different
     * instructions</b> for {@code debtId} and {@code note}: absent leaves it alone, null clears it.
     */
    public static final class UpdateAssetRequest {

        @Size(max = Asset.NAME_MAX_LENGTH)
        @Pattern(regexp = NOT_BLANK, flags = Pattern.Flag.DOTALL, message = "must not be blank")
        private String name;

        private AssetValuation valuation;

        @Pattern(regexp = AMOUNT, message = AMOUNT_MESSAGE)
        private String value;

        private LocalDate valueAsOf;

        private Metal metal;

        @Pattern(regexp = QUANTITY, message = QUANTITY_MESSAGE)
        private String quantity;

        private MassUnit unit;

        @Pattern(regexp = PURITY, message = PURITY_MESSAGE)
        private String purity;

        private UUID debtId;

        private boolean debtMentioned;

        @Size(max = Asset.NOTE_MAX_LENGTH)
        private String note;

        private boolean noteMentioned;

        /** Three-way, as debtId: absent leaves it, null stops it, a value starts it (ADR-0072). */
        private AssetEstimate estimate;

        private boolean estimateMentioned;

        /** With {@code estimate} {@code HOUSE_PRICE_INDEX}: a state or a metro area. */
        private HousePriceArea indexArea;

        /** A state's postal code or a metro area's five-digit code. */
        @Pattern(regexp = "^([A-Z]{2}|[0-9]{5})$", message = "must be a state or metro area code")
        private String indexPlaceId;

        /** Required: optimistic locking only works if the caller says which version it read. */
        @NotNull private Long version;

        public void setName(String name) {
            this.name = name;
        }

        public void setValuation(AssetValuation valuation) {
            this.valuation = valuation;
        }

        public void setValue(String value) {
            this.value = value;
        }

        public void setValueAsOf(LocalDate valueAsOf) {
            this.valueAsOf = valueAsOf;
        }

        public void setMetal(Metal metal) {
            this.metal = metal;
        }

        public void setQuantity(String quantity) {
            this.quantity = quantity;
        }

        public void setUnit(MassUnit unit) {
            this.unit = unit;
        }

        public void setPurity(String purity) {
            this.purity = purity;
        }

        public void setDebtId(UUID debtId) {
            this.debtId = debtId;
            this.debtMentioned = true;
        }

        public void setNote(String note) {
            this.note = note;
            this.noteMentioned = true;
        }

        public void setEstimate(AssetEstimate estimate) {
            this.estimate = estimate;
            this.estimateMentioned = true;
        }

        public void setIndexArea(HousePriceArea indexArea) {
            this.indexArea = indexArea;
        }

        public void setIndexPlaceId(String indexPlaceId) {
            this.indexPlaceId = indexPlaceId;
        }

        public Change<AssetEstimate> estimateChange() {
            return Change.of(estimate, estimateMentioned);
        }

        public HousePriceArea indexArea() {
            return indexArea;
        }

        public String indexPlaceId() {
            return indexPlaceId;
        }

        public void setVersion(Long version) {
            this.version = version;
        }

        public String name() {
            return name;
        }

        public AssetValuation valuation() {
            return valuation;
        }

        public String value() {
            return value;
        }

        public LocalDate valueAsOf() {
            return valueAsOf;
        }

        public Metal metal() {
            return metal;
        }

        public String quantity() {
            return quantity;
        }

        public MassUnit unit() {
            return unit;
        }

        public String purity() {
            return purity;
        }

        public Long version() {
            return version;
        }

        public Change<UUID> debtIdChange() {
            return Change.of(debtId, debtMentioned);
        }

        /** A blank note is cleared rather than stored. */
        public Change<String> noteChange() {
            if (!noteMentioned) {
                return Change.unchanged();
            }
            return note == null || note.isBlank() ? Change.cleared() : Change.setTo(note);
        }

        @Override
        public String toString() {
            return "UpdateAssetRequest[version=" + version + "]";
        }
    }
}
