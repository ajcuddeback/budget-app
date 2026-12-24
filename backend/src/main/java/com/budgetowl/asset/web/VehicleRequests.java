package com.budgetowl.asset.web;

import com.budgetowl.asset.domain.Asset;
import com.budgetowl.asset.domain.AssetEstimate;
import com.budgetowl.asset.domain.EstimateStart;
import com.budgetowl.common.Change;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;

/**
 * Request bodies for a vehicle's details, its estimate and the VIN lookup (#151). Amounts and the
 * rate are strings (ADR-0006). Unknown properties are refused. Every {@code toString} is redacted:
 * a VIN identifies one car, and so its owner.
 */
public final class VehicleRequests {

    private static final String AMOUNT = "^\\d{1,15}(\\.\\d{1,4})?$";

    /** A percentage with at most one decimal; its range is the service's. */
    private static final String RATE = "^\\d{1,2}(\\.\\d)?$";

    /** Room for spaces around a VIN; whether it is one is checked once they are dropped. */
    private static final int VIN_TYPED_MAX = 40;

    private VehicleRequests() {}

    /**
     * {@code PUT /api/assets/{id}/vehicle}: the details replace what is stored (a missing one is
     * cleared); {@code vin}, {@code yearlyRate}, {@code startFrom} and {@code estimate} are kept
     * when absent. {@code vin} and {@code estimate} are three-way: null clears.
     */
    public static final class UpdateVehicleRequest {

        @Min(1900)
        @Max(2100)
        private Integer modelYear;

        @Size(max = Asset.VEHICLE_TEXT_MAX_LENGTH)
        private String make;

        @Size(max = Asset.VEHICLE_TEXT_MAX_LENGTH)
        private String model;

        @Size(max = Asset.VEHICLE_TEXT_MAX_LENGTH)
        private String trim;

        @Size(max = VIN_TYPED_MAX)
        private String vin;

        private boolean vinMentioned;

        @Pattern(regexp = AMOUNT, message = "must be a decimal with at most 4 decimal places")
        private String purchasePrice;

        private LocalDate purchaseDate;

        private Boolean boughtNew;

        @Pattern(regexp = RATE, message = "must be a percentage with at most one decimal")
        private String yearlyRate;

        private EstimateStart startFrom;

        private AssetEstimate estimate;

        private boolean estimateMentioned;

        @NotNull private Long version;

        public void setModelYear(Integer modelYear) {
            this.modelYear = modelYear;
        }

        public void setMake(String make) {
            this.make = make;
        }

        public void setModel(String model) {
            this.model = model;
        }

        public void setTrim(String trim) {
            this.trim = trim;
        }

        public void setVin(String vin) {
            this.vin = vin;
            this.vinMentioned = true;
        }

        public void setPurchasePrice(String purchasePrice) {
            this.purchasePrice = purchasePrice;
        }

        public void setPurchaseDate(LocalDate purchaseDate) {
            this.purchaseDate = purchaseDate;
        }

        public void setBoughtNew(Boolean boughtNew) {
            this.boughtNew = boughtNew;
        }

        public void setYearlyRate(String yearlyRate) {
            this.yearlyRate = yearlyRate;
        }

        public void setStartFrom(EstimateStart startFrom) {
            this.startFrom = startFrom;
        }

        public void setEstimate(AssetEstimate estimate) {
            this.estimate = estimate;
            this.estimateMentioned = true;
        }

        public void setVersion(Long version) {
            this.version = version;
        }

        public Integer modelYear() {
            return modelYear;
        }

        public String make() {
            return make;
        }

        public String model() {
            return model;
        }

        public String trim() {
            return trim;
        }

        /** A blank VIN is cleared rather than stored. */
        public Change<String> vinChange() {
            if (!vinMentioned) {
                return Change.unchanged();
            }
            return vin == null || vin.isBlank() ? Change.cleared() : Change.setTo(vin);
        }

        public String purchasePrice() {
            return purchasePrice;
        }

        public LocalDate purchaseDate() {
            return purchaseDate;
        }

        public Boolean boughtNew() {
            return boughtNew;
        }

        public String yearlyRate() {
            return yearlyRate;
        }

        public EstimateStart startFrom() {
            return startFrom;
        }

        public Change<AssetEstimate> estimateChange() {
            return Change.of(estimate, estimateMentioned);
        }

        public Long version() {
            return version;
        }

        @Override
        public String toString() {
            return "UpdateVehicleRequest[version=" + version + "]";
        }
    }

    /** {@code POST /api/vin-lookup}: the VIN to decode. Nothing is saved. */
    public record VinLookupRequest(@NotNull @Size(max = VIN_TYPED_MAX) String vin) {

        @Override
        public String toString() {
            return "VinLookupRequest[redacted]";
        }
    }
}
