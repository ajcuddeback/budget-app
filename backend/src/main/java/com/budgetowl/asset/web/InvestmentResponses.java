package com.budgetowl.asset.web;

import com.budgetowl.asset.domain.InvestmentBook;
import com.budgetowl.asset.domain.InvestmentSource;
import com.budgetowl.asset.domain.MetalEntryKind;
import com.budgetowl.asset.domain.SecurityType;
import com.budgetowl.asset.service.InvestmentService.AllocationView;
import com.budgetowl.asset.service.InvestmentService.EntryView;
import com.budgetowl.asset.service.InvestmentService.HoldingsView;
import com.budgetowl.asset.service.InvestmentService.PositionView;
import com.budgetowl.asset.service.InvestmentService.PriceView;
import com.budgetowl.asset.service.InvestmentService.Recorded;
import com.budgetowl.common.Money;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * Response bodies for an investment's holdings (#99). Amounts, quantities and prices are strings on
 * the wire (ADR-0006); every {@code toString} is redacted.
 */
public final class InvestmentResponses {

    private InvestmentResponses() {}

    /**
     * A price per share, its day and where it came from: {@code MANUAL}, {@code BANK}, {@code
     * FEED}.
     */
    public record PriceResponse(
            BigDecimal price, String currency, LocalDate date, InvestmentBook.PriceSource source) {

        static PriceResponse of(PriceView view) {
            return view == null
                    ? null
                    : new PriceResponse(
                            view.price().amount(),
                            view.price().currency().getCurrencyCode(),
                            view.date(),
                            view.source());
        }
    }

    public record PositionResponse(
            UUID id,
            String symbol,
            String name,
            SecurityType type,
            InvestmentSource source,
            BigDecimal quantity,
            PriceResponse price,
            BigDecimal value,
            BigDecimal change,
            boolean priced,
            long version) {

        static PositionResponse of(PositionView view) {
            return view == null
                    ? null
                    : new PositionResponse(
                            view.id(),
                            view.symbol(),
                            view.name(),
                            view.type(),
                            view.source(),
                            view.quantity(),
                            PriceResponse.of(view.price()),
                            amount(view.value()),
                            amount(view.change()),
                            view.priced(),
                            view.version());
        }

        @Override
        public String toString() {
            return "PositionResponse[id=" + id + "]";
        }
    }

    public record AllocationResponse(SecurityType type, BigDecimal value, BigDecimal share) {

        static AllocationResponse of(AllocationView view) {
            return new AllocationResponse(view.type(), view.value().amount(), view.share());
        }
    }

    public record HoldingsResponse(
            UUID assetId,
            String currency,
            String range,
            List<PositionResponse> positions,
            PositionResponse cash,
            List<AllocationResponse> allocation,
            BigDecimal total,
            int unpriced,
            boolean bankLinked) {

        static HoldingsResponse of(HoldingsView view) {
            return new HoldingsResponse(
                    view.assetId(),
                    view.currency(),
                    view.range(),
                    view.positions().stream().map(PositionResponse::of).toList(),
                    PositionResponse.of(view.cash()),
                    view.allocation().stream().map(AllocationResponse::of).toList(),
                    view.total().amount(),
                    view.unpriced(),
                    view.bankLinked());
        }

        @Override
        public String toString() {
            return "HoldingsResponse[assetId=" + assetId + "]";
        }
    }

    public record InvestmentEntryResponse(
            UUID id,
            MetalEntryKind kind,
            LocalDate date,
            BigDecimal quantity,
            InvestmentSource source,
            boolean opening,
            Instant createdAt) {

        static InvestmentEntryResponse of(EntryView view) {
            return new InvestmentEntryResponse(
                    view.id(),
                    view.kind(),
                    view.date(),
                    view.quantity(),
                    view.source(),
                    view.opening(),
                    view.createdAt());
        }

        @Override
        public String toString() {
            return "InvestmentEntryResponse[id=" + id + "]";
        }
    }

    /** An entry just recorded, and the position's quantity after it. */
    public record RecordedInvestmentEntryResponse(
            InvestmentEntryResponse entry, BigDecimal positionQuantity) {

        static RecordedInvestmentEntryResponse of(Recorded recorded) {
            return new RecordedInvestmentEntryResponse(
                    InvestmentEntryResponse.of(recorded.entry()), recorded.positionQuantity());
        }

        @Override
        public String toString() {
            return "RecordedInvestmentEntryResponse[]";
        }
    }

    private static BigDecimal amount(Money money) {
        return money == null ? null : money.amount();
    }
}
