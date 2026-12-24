package com.budgetowl.asset.service;

import com.budgetowl.asset.domain.AssetEstimate;
import com.budgetowl.asset.domain.AssetKind;
import com.budgetowl.asset.domain.AssetValuation;
import com.budgetowl.asset.domain.EstimateStart;
import com.budgetowl.asset.domain.MassUnit;
import com.budgetowl.common.Change;
import com.budgetowl.instance.domain.HousePriceArea;
import com.budgetowl.instance.domain.Metal;
import java.time.LocalDate;
import java.util.UUID;

/** What a caller asks the asset service to do. Amounts and quantities are the wire's strings. */
public final class AssetCommands {

    private AssetCommands() {}

    /**
     * @param currency null for the household's base currency; refused for a live-priced holding,
     *     which is in USD
     * @param paid what was paid for a metal holding (#103), or null; the opening entry is then a
     *     purchase with a price, not "owned before"
     * @param paidFromAccountId the account the payment left ("From"), or null for none; needs
     *     {@code paid}
     */
    public record NewAsset(
            String name,
            AssetKind kind,
            AssetValuation valuation,
            String value,
            LocalDate valueAsOf,
            String currency,
            Metal metal,
            String quantity,
            MassUnit unit,
            String purity,
            UUID debtId,
            String note,
            String paid,
            UUID paidFromAccountId) {

        /** Without a purchase: what a client from before #103 sends. */
        public NewAsset(
                String name,
                AssetKind kind,
                AssetValuation valuation,
                String value,
                LocalDate valueAsOf,
                String currency,
                Metal metal,
                String quantity,
                MassUnit unit,
                String purity,
                UUID debtId,
                String note) {
            this(
                    name, kind, valuation, value, valueAsOf, currency, metal, quantity, unit,
                    purity, debtId, note, null, null);
        }

        @Override
        public String toString() {
            return "NewAsset[kind=" + kind + ", valuation=" + valuation + "]";
        }
    }

    /**
     * A partial change. {@code value} and {@code valueAsOf} travel together and add a history row;
     * the four metal facts travel together. {@code debtId}, {@code note} and {@code estimate} are
     * three-way: absent leaves it, null stops it, a value starts it. Starting the house price index
     * estimate takes {@code indexArea} and {@code indexPlaceId} with it (ADR-0072); a vehicle's
     * curve takes its settings from the asset (ADR-0073).
     */
    public record AssetChanges(
            String name,
            AssetValuation valuation,
            String value,
            LocalDate valueAsOf,
            Metal metal,
            String quantity,
            MassUnit unit,
            String purity,
            Change<UUID> debtId,
            Change<String> note,
            long version,
            Change<AssetEstimate> estimate,
            HousePriceArea indexArea,
            String indexPlaceId) {

        /** Without an estimate: what every caller from before #150 and #151 builds. */
        public AssetChanges(
                String name,
                AssetValuation valuation,
                String value,
                LocalDate valueAsOf,
                Metal metal,
                String quantity,
                MassUnit unit,
                String purity,
                Change<UUID> debtId,
                Change<String> note,
                long version) {
            this(
                    name,
                    valuation,
                    value,
                    valueAsOf,
                    metal,
                    quantity,
                    unit,
                    purity,
                    debtId,
                    note,
                    version,
                    Change.unchanged(),
                    null,
                    null);
        }

        @Override
        public String toString() {
            return "AssetChanges[version=" + version + "]";
        }
    }

    /**
     * A vehicle's details and estimate, saved together (#151). The details replace what is stored:
     * a null clears one. The VIN, the yearly rate, the start and the estimate are kept when absent.
     *
     * @param vin three-way: the client only ever sees the last six characters, so absent keeps it
     * @param purchasePrice the wire's string
     * @param yearlyRate percent, the wire's string; null keeps the stored one, or 15
     * @param startFrom null keeps the stored one, or the purchase
     * @param estimate three-way: {@code DEPRECIATION} on, null off, absent as it is
     */
    public record VehicleChanges(
            Integer modelYear,
            String make,
            String model,
            String trim,
            Change<String> vin,
            String purchasePrice,
            LocalDate purchaseDate,
            Boolean boughtNew,
            String yearlyRate,
            EstimateStart startFrom,
            Change<AssetEstimate> estimate,
            long version) {

        @Override
        public String toString() {
            return "VehicleChanges[version=" + version + "]";
        }
    }
}
