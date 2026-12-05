package com.budgetowl.asset.service;

import com.budgetowl.asset.domain.AssetKind;
import com.budgetowl.asset.domain.AssetValuation;
import com.budgetowl.asset.domain.MassUnit;
import com.budgetowl.common.Change;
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
     * the four metal facts travel together. {@code debtId} and {@code note} are three-way.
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
            long version) {

        @Override
        public String toString() {
            return "AssetChanges[version=" + version + "]";
        }
    }
}
