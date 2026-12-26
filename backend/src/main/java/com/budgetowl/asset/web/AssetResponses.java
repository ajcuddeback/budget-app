package com.budgetowl.asset.web;

import com.budgetowl.asset.domain.AssetEstimate;
import com.budgetowl.asset.domain.AssetKind;
import com.budgetowl.asset.domain.AssetValuation;
import com.budgetowl.asset.domain.AssetValueSource;
import com.budgetowl.asset.domain.EstimateStart;
import com.budgetowl.asset.domain.MassUnit;
import com.budgetowl.asset.service.AssetSaleService.SaleView;
import com.budgetowl.asset.service.AssetViews.AssetView;
import com.budgetowl.asset.service.AssetViews.EquityReason;
import com.budgetowl.asset.service.AssetViews.HomeIndexView;
import com.budgetowl.asset.service.AssetViews.KindTotal;
import com.budgetowl.asset.service.AssetViews.NetWorthView;
import com.budgetowl.asset.service.AssetViews.NotInTotal;
import com.budgetowl.asset.service.AssetViews.Part;
import com.budgetowl.asset.service.AssetViews.SpotPrice;
import com.budgetowl.asset.service.AssetViews.TrendPoint;
import com.budgetowl.asset.service.AssetViews.ValueView;
import com.budgetowl.asset.service.AssetViews.VehicleView;
import com.budgetowl.common.BankCheck;
import com.budgetowl.common.Money;
import com.budgetowl.instance.domain.HousePriceArea;
import com.budgetowl.instance.domain.HousePriceSeries;
import com.budgetowl.instance.domain.Metal;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * Response bodies for assets and net worth. Entities are never response bodies.
 *
 * <p>Amounts are strings (ADR-0006) and travel beside their currency. {@code equityReason} is a
 * stable lower-case code the client renders into a sentence. Every {@code toString} is redacted.
 */
public final class AssetResponses {

    private AssetResponses() {}

    /**
     * The house price index area a home follows, or followed (ADR-0072). {@code period} is the
     * quarter its current value was estimated from, {@code 2026-Q3}, or null when that value is not
     * an estimate; {@code placeName} is null once no stored index covers the area.
     */
    public record HomeIndexResponse(
            HousePriceArea area,
            String placeId,
            String placeName,
            HousePriceSeries series,
            String period,
            boolean heldBack) {

        static HomeIndexResponse of(HomeIndexView view) {
            return view == null
                    ? null
                    : new HomeIndexResponse(
                            view.area(),
                            view.placeId(),
                            view.placeName(),
                            view.series(),
                            view.period() == null ? null : view.period().toString(),
                            view.heldBack());
        }
    }

    /**
     * A bank-valued investment's connection (#174): its last successful sync, and whether it is
     * failing to reach the bank now. Null for anything a bank does not value.
     */
    public record BankCheckResponse(Instant checkedAt, boolean failing) {

        static BankCheckResponse of(BankCheck check) {
            return check == null ? null : new BankCheckResponse(check.checkedAt(), check.failing());
        }
    }

    /** A spot price per troy ounce, and when it was true. */
    public record PriceResponse(BigDecimal price, String currency, Instant takenAt) {

        static PriceResponse of(SpotPrice price) {
            return price == null
                    ? null
                    : new PriceResponse(
                            price.price().amount(),
                            price.price().currency().getCurrencyCode(),
                            price.takenAt());
        }
    }

    /** One asset, the same shape on every route that returns one. */
    public record AssetResponse(
            UUID id,
            String name,
            AssetKind kind,
            String currency,
            AssetValuation valuation,
            BigDecimal value,
            LocalDate valueAsOf,
            Metal metal,
            BigDecimal quantity,
            MassUnit unit,
            BigDecimal purity,
            PriceResponse price,
            UUID debtId,
            String debtName,
            BigDecimal debtBalance,
            String debtCurrency,
            BigDecimal equity,
            String equityReason,
            String note,
            Instant createdAt,
            Instant updatedAt,
            long version,
            boolean sold,
            LocalDate soldOn,
            BigDecimal soldAmount,
            UUID soldTransactionId,
            UUID soldAccountId,
            AssetValueSource valueSource,
            Integer positionCount,
            Integer unpricedPositions,
            Boolean bankLinked,
            BankCheckResponse bankCheck,
            AssetEstimate estimate,
            HomeIndexResponse homeIndex,
            VehicleResponse vehicle) {

        static AssetResponse of(AssetView view) {
            return new AssetResponse(
                    view.id(),
                    view.name(),
                    view.kind(),
                    view.currency(),
                    view.valuation(),
                    amount(view.value()),
                    view.valueAsOf(),
                    view.metal(),
                    view.quantity(),
                    view.unit(),
                    view.purity(),
                    PriceResponse.of(view.price()),
                    view.debtId(),
                    view.debtName(),
                    amount(view.debtBalance()),
                    view.debtBalance() == null
                            ? null
                            : view.debtBalance().currency().getCurrencyCode(),
                    amount(view.equity()),
                    code(view.equityReason()),
                    view.note(),
                    view.createdAt(),
                    view.updatedAt(),
                    view.version(),
                    view.sold(),
                    view.soldOn(),
                    amount(view.soldAmount()),
                    view.soldTransactionId(),
                    view.soldAccountId(),
                    view.valueSource(),
                    view.positionCount(),
                    view.unpricedPositions(),
                    view.kind() == AssetKind.INVESTMENT ? view.bankLinked() : null,
                    BankCheckResponse.of(view.bankCheck()),
                    view.estimate(),
                    HomeIndexResponse.of(view.homeIndex()),
                    VehicleResponse.of(view.vehicle()));
        }

        @Override
        public String toString() {
            return "AssetResponse[id=" + id + ", version=" + version + "]";
        }
    }

    /**
     * A vehicle's details and its estimate's settings (#151); null for anything else. {@code
     * vinEnding} is the last six characters of a saved VIN, never the whole of it. {@code
     * estimateRate} is a percentage a year; {@code newCarFirstYear} says whether the curve's first
     * year is a new car's bigger drop. {@code estimateShowsFrom} is the day the estimate takes over
     * from a typed value shown until then, while it is on; null otherwise.
     */
    public record VehicleResponse(
            Integer modelYear,
            String make,
            String model,
            String trim,
            String vinEnding,
            BigDecimal purchasePrice,
            LocalDate purchaseDate,
            Boolean boughtNew,
            boolean newCarFirstYear,
            BigDecimal estimateRate,
            EstimateStart estimateFrom,
            BigDecimal estimateStartValue,
            LocalDate estimateStartDate,
            LocalDate estimateShowsFrom) {

        static VehicleResponse of(VehicleView view) {
            return view == null
                    ? null
                    : new VehicleResponse(
                            view.modelYear(),
                            view.make(),
                            view.model(),
                            view.trim(),
                            view.vinEnding(),
                            amount(view.purchasePrice()),
                            view.purchaseDate(),
                            view.boughtNew(),
                            view.newCarFirstYear(),
                            view.estimateRate(),
                            view.estimateFrom(),
                            amount(view.estimateStartValue()),
                            view.estimateStartDate(),
                            view.estimateShowsFrom());
        }

        @Override
        public String toString() {
            return "VehicleResponse[redacted]";
        }
    }

    /**
     * A sale just recorded (#103). {@code received} is what was received, in {@code currency}.
     * {@code transactionId} and {@code accountId} are null when no account was named and so no
     * money moved. A metal sale carries {@code entryId}, {@code quantity} sold and {@code
     * holdingQuantity} left; a whole sale of another asset carries none of them. {@code costBasis}
     * and {@code gain} are information only and null unless the cost is known.
     */
    public record SaleResponse(
            UUID assetId,
            AssetKind kind,
            LocalDate date,
            BigDecimal received,
            String currency,
            UUID entryId,
            BigDecimal quantity,
            BigDecimal holdingQuantity,
            boolean soldOut,
            UUID transactionId,
            UUID accountId,
            BigDecimal costBasis,
            BigDecimal gain,
            long version) {

        static SaleResponse of(SaleView sale) {
            return new SaleResponse(
                    sale.assetId(),
                    sale.kind(),
                    sale.date(),
                    sale.received().amount(),
                    sale.received().currency().getCurrencyCode(),
                    sale.entryId(),
                    sale.quantity(),
                    sale.holdingQuantity(),
                    sale.soldOut(),
                    sale.transactionId(),
                    sale.accountId(),
                    sale.costBasis(),
                    sale.gain(),
                    sale.version());
        }

        @Override
        public String toString() {
            return "SaleResponse[assetId=" + assetId + "]";
        }
    }

    /** One typed value. */
    public record ValueResponse(BigDecimal value, LocalDate valueAsOf, Instant createdAt) {

        static ValueResponse of(ValueView view) {
            return new ValueResponse(view.value().amount(), view.valueAsOf(), view.createdAt());
        }

        @Override
        public String toString() {
            return "ValueResponse[valueAsOf=" + valueAsOf + "]";
        }
    }

    public record KindTotalResponse(AssetKind kind, BigDecimal total, int count) {

        static KindTotalResponse of(KindTotal total) {
            return new KindTotalResponse(total.kind(), total.total().amount(), total.count());
        }
    }

    /** Something in another currency, with its own amount, not added to the total. */
    public record NotInTotalResponse(
            Part part, UUID id, String name, BigDecimal amount, String currency) {

        static NotInTotalResponse of(NotInTotal item) {
            return new NotInTotalResponse(
                    item.part(),
                    item.id(),
                    item.name(),
                    item.amount().amount(),
                    item.amount().currency().getCurrencyCode());
        }

        @Override
        public String toString() {
            return "NotInTotalResponse[part=" + part + ", id=" + id + "]";
        }
    }

    public record TrendPointResponse(String month, LocalDate asOf, BigDecimal assets) {

        static TrendPointResponse of(TrendPoint point) {
            return new TrendPointResponse(
                    point.month().toString(), point.asOf(), point.assets().amount());
        }
    }

    /** Net worth in the household's base currency, and its parts. */
    public record NetWorthResponse(
            String currency,
            BigDecimal netWorth,
            BigDecimal assets,
            BigDecimal accounts,
            BigDecimal debts,
            List<KindTotalResponse> assetsByKind,
            List<NotInTotalResponse> notInTotal,
            List<TrendPointResponse> trend,
            int assetCount) {

        static NetWorthResponse of(NetWorthView view) {
            return new NetWorthResponse(
                    view.currency(),
                    view.netWorth().amount(),
                    view.assets().amount(),
                    view.accounts().amount(),
                    view.debts().amount(),
                    view.assetsByKind().stream().map(KindTotalResponse::of).toList(),
                    view.notInTotal().stream().map(NotInTotalResponse::of).toList(),
                    view.trend().stream().map(TrendPointResponse::of).toList(),
                    view.assetCount());
        }

        @Override
        public String toString() {
            return "NetWorthResponse[assetCount=" + assetCount + "]";
        }
    }

    private static BigDecimal amount(Money money) {
        return money == null ? null : money.amount();
    }

    private static String code(EquityReason reason) {
        return reason == null ? null : reason.name().toLowerCase(Locale.ROOT).replace('_', '-');
    }
}
