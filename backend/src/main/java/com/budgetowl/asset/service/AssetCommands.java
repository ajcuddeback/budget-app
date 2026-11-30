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
            String note) {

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
