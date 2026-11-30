package com.budgetowl.asset.web;

import com.budgetowl.asset.domain.AssetKind;
import com.budgetowl.asset.domain.AssetValuation;
import com.budgetowl.asset.domain.MassUnit;
import com.budgetowl.asset.service.AssetViews.AssetView;
import com.budgetowl.asset.service.AssetViews.EquityReason;
import com.budgetowl.asset.service.AssetViews.KindTotal;
import com.budgetowl.asset.service.AssetViews.NetWorthView;
import com.budgetowl.asset.service.AssetViews.NotInTotal;
import com.budgetowl.asset.service.AssetViews.Part;
import com.budgetowl.asset.service.AssetViews.SpotPrice;
import com.budgetowl.asset.service.AssetViews.TrendPoint;
import com.budgetowl.asset.service.AssetViews.ValueView;
import com.budgetowl.common.Money;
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
            long version) {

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
                    view.version());
        }

        @Override
        public String toString() {
            return "AssetResponse[id=" + id + ", version=" + version + "]";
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
