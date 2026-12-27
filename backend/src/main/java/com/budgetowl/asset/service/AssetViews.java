package com.budgetowl.asset.service;

import com.budgetowl.asset.domain.AssetEstimate;
import com.budgetowl.asset.domain.AssetKind;
import com.budgetowl.asset.domain.AssetValuation;
import com.budgetowl.asset.domain.AssetValueSource;
import com.budgetowl.asset.domain.EstimateStart;
import com.budgetowl.asset.domain.MassUnit;
import com.budgetowl.common.BankCheck;
import com.budgetowl.common.Money;
import com.budgetowl.instance.domain.HousePriceArea;
import com.budgetowl.instance.domain.HousePriceSeries;
import com.budgetowl.instance.domain.IndexQuarter;
import com.budgetowl.instance.domain.Metal;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.UUID;

/** What the asset and net-worth services report. Every {@code toString} is redacted. */
public final class AssetViews {

    private AssetViews() {}

    /** Why an asset has no equity. */
    public enum EquityReason {
        NO_DEBT,
        NO_VALUE,
        CURRENCY_DIFFERS
    }

    /** A spot price per troy ounce, and when the provider said it was true. */
    public record SpotPrice(Money price, Instant takenAt) {}

    /**
     * One asset as a surface sees it.
     *
     * @param value null for a live-priced holding with no stored price yet — not zero
     * @param valueAsOf the day a manual value was true; null for a live price, whose date is the
     *     price's {@code takenAt}
     * @param price the spot price a live value was computed from
     * @param sold a sale is on record, or a metal holding has nothing left (#103)
     * @param soldOn the day of the sale; null for a holding at nothing with no sale on record
     * @param soldAmount what a whole sale of a non-metal asset was for; a metal's is on its entry
     * @param soldTransactionId the money-in transaction a whole sale recorded, while it exists
     * @param soldAccountId the account that transaction is in
     * @param debtBalance the secured debt's current balance, as its own page shows it
     * @param equity {@code value − debtBalance}; null with {@code equityReason} otherwise
     * @param valueSource where the value entry it is worth came from ({@code MANUAL} or {@code
     *     BANK}); null for a value that is not an entry
     * @param positionCount an investment's positions, cash included (#99); null for anything else
     * @param unpricedPositions an investment valued from its holdings: positions held with no
     *     price, which add nothing; null for anything else
     * @param bankLinked an investment a bank connection values (rule 32a)
     * @param bankCheck for such an investment, when its connection last reached the bank and
     *     whether it is failing to now (#174); null for anything else
     * @param estimate the automatic estimate adding value entries to it, or null (V77, V78)
     * @param homeIndex the house price index area a home follows or last followed, or null
     * @param vehicle what a vehicle is and how its value is estimated; null for anything else
     */
    public record AssetView(
            UUID id,
            String name,
            AssetKind kind,
            String currency,
            AssetValuation valuation,
            Money value,
            LocalDate valueAsOf,
            Metal metal,
            BigDecimal quantity,
            MassUnit unit,
            BigDecimal purity,
            SpotPrice price,
            UUID debtId,
            String debtName,
            Money debtBalance,
            Money equity,
            EquityReason equityReason,
            String note,
            Instant createdAt,
            Instant updatedAt,
            long version,
            boolean sold,
            LocalDate soldOn,
            Money soldAmount,
            UUID soldTransactionId,
            UUID soldAccountId,
            AssetValueSource valueSource,
            Integer positionCount,
            Integer unpricedPositions,
            boolean bankLinked,
            BankCheck bankCheck,
            AssetEstimate estimate,
            HomeIndexView homeIndex,
            VehicleView vehicle) {

        @Override
        public String toString() {
            return "AssetView[id=" + id + ", kind=" + kind + "]";
        }
    }

    /**
     * The house price index area a home follows, or followed (ADR-0072).
     *
     * @param placeName FHFA's name for it, or null once no stored index covers it
     * @param period the quarter the home's current value was estimated from; null when its value is
     *     not an estimate
     * @param heldBack the last refresh moved further than the sanity bound, so the earlier
     *     estimates were kept
     */
    public record HomeIndexView(
            HousePriceArea area,
            String placeId,
            String placeName,
            HousePriceSeries series,
            IndexQuarter period,
            boolean heldBack) {}

    /**
     * A vehicle's details and its estimate's settings (#151). The VIN is never here, only its last
     * six characters.
     *
     * @param boughtNew what the household said; null when it did not say
     * @param newCarFirstYear whether the curve's first year is a new car's bigger drop, as worked
     *     out from {@code boughtNew} or the model year
     * @param estimateRate the yearly drop in percent; kept when the estimate is off
     * @param estimateFrom, estimateStartValue, estimateStartDate where the curve starts
     * @param estimateShowsFrom while the estimate is on but the value shown is still a typed one,
     *     the day of the curve's next point, when the estimate takes over; null otherwise
     */
    public record VehicleView(
            Integer modelYear,
            String make,
            String model,
            String trim,
            String vinEnding,
            Money purchasePrice,
            LocalDate purchaseDate,
            Boolean boughtNew,
            boolean newCarFirstYear,
            BigDecimal estimateRate,
            EstimateStart estimateFrom,
            Money estimateStartValue,
            LocalDate estimateStartDate,
            LocalDate estimateShowsFrom) {

        @Override
        public String toString() {
            return "VehicleView[redacted]";
        }
    }

    /** One value a household typed. */
    public record ValueView(Money value, LocalDate valueAsOf, Instant createdAt) {

        @Override
        public String toString() {
            return "ValueView[valueAsOf=" + valueAsOf + "]";
        }
    }

    public record Page<T>(List<T> content, int page, int size, long totalElements, int totalPages) {

        public Page {
            content = List.copyOf(content);
        }
    }

    /** What one kind of asset adds up to, in the base currency. */
    public record KindTotal(AssetKind kind, Money total, int count) {}

    /** Which part of net worth a figure left out of the total belongs to. */
    public enum Part {
        ASSET,
        ACCOUNT,
        DEBT
    }

    /** Something in another currency, listed with its own amount and not added in (ADR-0022). */
    public record NotInTotal(Part part, UUID id, String name, Money amount) {

        @Override
        public String toString() {
            return "NotInTotal[part=" + part + ", id=" + id + "]";
        }
    }

    /** What the base-currency assets were worth at a month's end (today, for this month). */
    public record TrendPoint(YearMonth month, LocalDate asOf, Money assets) {}

    /**
     * Net worth in the household's base currency.
     *
     * @param accounts every open account's balance; a card's negative balance counts against
     * @param debts every unsettled, unarchived debt's balance, except one an open account carries
     */
    public record NetWorthView(
            String currency,
            Money netWorth,
            Money assets,
            Money accounts,
            Money debts,
            List<KindTotal> assetsByKind,
            List<NotInTotal> notInTotal,
            List<TrendPoint> trend,
            int assetCount) {

        public NetWorthView {
            assetsByKind = List.copyOf(assetsByKind);
            notInTotal = List.copyOf(notInTotal);
            trend = List.copyOf(trend);
        }

        @Override
        public String toString() {
            return "NetWorthView[assetCount=" + assetCount + "]";
        }
    }
}
