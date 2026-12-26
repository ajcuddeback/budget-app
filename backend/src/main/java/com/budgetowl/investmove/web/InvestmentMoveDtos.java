package com.budgetowl.investmove.web;

import com.budgetowl.investmove.domain.FiledBy;
import com.budgetowl.investmove.domain.MoveKind;
import com.budgetowl.investmove.domain.ValueRule;
import com.budgetowl.investmove.service.InvestmentMoveService.MoveView;
import com.budgetowl.investmove.service.InvestmentMoveService.MovesView;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** Request and response bodies for money moved (#161). Amounts are strings (ADR-0006). */
public final class InvestmentMoveDtos {

    private InvestmentMoveDtos() {}

    /** "This went to an investment" / "This came from an investment" on a ledger row. */
    public record FileRowRequest(@NotNull UUID assetId) {}

    /**
     * Add money ({@code CONTRIBUTION}, from {@code accountId}) or Take money out ({@code
     * WITHDRAWAL}, into it).
     *
     * @param bankMatchToken the bank's row of this money, from {@code POST /api/bank-candidates}
     * @param bankRowsDeclined the person was offered a bank row and recorded a new one (rule 28a)
     */
    public record RecordMoveRequest(
            @NotNull MoveKind kind,
            @NotNull UUID accountId,
            @NotBlank
                    @Pattern(
                            regexp = "[0-9]{1,15}(\\.[0-9]{1,4})?",
                            message =
                                    "must be a positive decimal amount with at most 15 integer"
                                            + " digits and 4 decimal places")
                    String amount,
            @NotNull LocalDate date,
            @Size(max = 500) String note,
            @Size(min = 1, max = 200) String bankMatchToken,
            Boolean bankRowsDeclined) {

        @Override
        public String toString() {
            return "RecordMoveRequest[redacted]";
        }
    }

    /**
     * One move. {@code amount} is positive, in {@code currency}, the investment's.
     *
     * @param valueRule {@code FROM_BANK}, {@code VALUE_ENTRY} or {@code CASH_LINE}: what money
     *     moved does to this investment's value
     * @param valueChanged whether this move changed the value
     */
    public record MoveResponse(
            UUID id,
            UUID assetId,
            UUID transactionId,
            MoveKind kind,
            LocalDate date,
            BigDecimal amount,
            String currency,
            UUID accountId,
            String accountName,
            boolean recordedTransaction,
            FiledBy filedBy,
            boolean fromBank,
            ValueRule valueRule,
            boolean valueChanged) {

        static MoveResponse of(MoveView view) {
            return new MoveResponse(
                    view.id(),
                    view.assetId(),
                    view.transactionId(),
                    view.kind(),
                    view.date(),
                    view.amount().amount(),
                    view.amount().currency().getCurrencyCode(),
                    view.accountId(),
                    view.accountName(),
                    view.recordedTransaction(),
                    view.filedBy(),
                    view.fromBank(),
                    view.valueRule(),
                    view.valueChanged());
        }

        @Override
        public String toString() {
            return "MoveResponse[id=" + id + "]";
        }
    }

    /**
     * An investment's money in and out over a range, and its growth, worked out (never stored):
     * {@code growth = (valueAtEnd − valueAtStart) − (putIn − takenOut)}.
     *
     * @param from the range's first day; money moved on it is inside {@code valueAtStart}
     * @param to the last day counted
     * @param growth null when there is no value at one end
     * @param count every move the investment has; {@code moves} lists the newest 50
     */
    public record MovesResponse(
            UUID assetId,
            String currency,
            String range,
            LocalDate from,
            LocalDate to,
            BigDecimal putIn,
            BigDecimal takenOut,
            BigDecimal valueAtStart,
            BigDecimal valueAtEnd,
            BigDecimal growth,
            ValueRule valueRule,
            List<MoveResponse> moves,
            long count) {

        static MovesResponse of(MovesView view) {
            return new MovesResponse(
                    view.assetId(),
                    view.putIn().currency().getCurrencyCode(),
                    view.range(),
                    view.from(),
                    view.to(),
                    view.putIn().amount(),
                    view.takenOut().amount(),
                    view.valueAtStart() == null ? null : view.valueAtStart().amount(),
                    view.valueAtEnd() == null ? null : view.valueAtEnd().amount(),
                    view.growth() == null ? null : view.growth().amount(),
                    view.valueRule(),
                    view.moves().stream().map(MoveResponse::of).toList(),
                    view.count());
        }

        @Override
        public String toString() {
            return "MovesResponse[assetId=" + assetId + "]";
        }
    }
}
