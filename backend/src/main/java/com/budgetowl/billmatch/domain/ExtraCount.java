package com.budgetowl.billmatch.domain;

import com.budgetowl.billmatch.domain.StatementMatch.OpenDate;
import java.math.BigDecimal;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * "Count the extra $X toward {Month}'s planned extra?" (#170): a debt's bill paid by more than it
 * was due, in a month the household planned to pay that debt extra. And the same question for a
 * card payment (#172), where the regular payment is the card's bill, else its minimum.
 *
 * <p>Plain Java with no database and no clock. The question is asked instead of the bill's usual
 * "out of range" one only when every condition holds: the row is above the top of the bill's range,
 * and the month has a planned extra for the debt with something left. {@code X} is what the row
 * paid beyond the scheduled amount, never more than what is left.
 */
public final class ExtraCount {

    private ExtraCount() {}

    /**
     * A planned extra the payment could count toward: the debt's own, or a <i>Let the plan
     * decide</i> one the plan sends to this debt that month.
     *
     * @param debtId the debt it names, or null for Let the plan decide
     * @param targetDebtId where a Let the plan decide row's money goes that month, or null
     * @param remaining what is still to pay of it, never negative
     */
    public record Planned(UUID id, UUID debtId, UUID targetDebtId, BigDecimal remaining) {

        public Planned {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(remaining, "remaining");
        }

        /** Carries an amount; never printed. */
        @Override
        public String toString() {
            return "Planned[" + id + "]";
        }
    }

    /** The offer: which planned extra, and how much of the payment counts toward it. */
    public record Offer(UUID plannedExtraId, BigDecimal amount) {

        public Offer {
            Objects.requireNonNull(plannedExtraId, "plannedExtraId");
            Objects.requireNonNull(amount, "amount");
        }

        /** Carries an amount; never printed. */
        @Override
        public String toString() {
            return "Offer[" + plannedExtraId + "]";
        }
    }

    /**
     * The planned extra a payment to {@code debtId} could count toward: the first of the month's
     * rows, in the order given (the order the clients list them), that is this debt's or that Let
     * the plan decide sends here, and still has something left. The log-a-payment form picks the
     * same one.
     */
    public static Optional<Planned> pick(List<Planned> month, UUID debtId) {
        Objects.requireNonNull(debtId, "debtId");
        return month.stream()
                .filter(row -> row.remaining().signum() > 0)
                .filter(
                        row ->
                                debtId.equals(row.debtId())
                                        || row.debtId() == null
                                                && debtId.equals(row.targetDebtId()))
                .findFirst();
    }

    /**
     * How much of a payment of {@code size} toward {@code date} counts as extra: what it paid
     * beyond the scheduled amount, capped at what is left of the planned extra. Empty unless the
     * payment is above the top of the bill's range and something is left.
     *
     * @param size the row's size, positive
     */
    public static Optional<BigDecimal> extra(BigDecimal size, OpenDate date, BigDecimal remaining) {
        Objects.requireNonNull(size, "size");
        Objects.requireNonNull(date, "date");
        Objects.requireNonNull(remaining, "remaining");
        if (size.compareTo(date.high()) <= 0 || remaining.signum() <= 0) {
            return Optional.empty();
        }
        BigDecimal beyond = size.subtract(date.expected());
        if (beyond.signum() <= 0) {
            return Optional.empty();
        }
        return Optional.of(beyond.min(remaining));
    }

    /**
     * How much of a <b>card payment</b> of {@code size} counts as extra (#172): what it paid beyond
     * what is still due of the month's regular payment, capped at what is left of the planned
     * extra. When earlier payments that month already met the regular payment, the whole payment is
     * extra. Empty when nothing would count.
     *
     * @param size the payment, positive
     * @param regular the month's regular payment: the card's bill expected that day, else the
     *     debt's minimum; never negative
     * @param earlierRegular what earlier payments into the card that month paid toward it: their
     *     amounts less whatever of them already counts toward a planned extra
     * @param remaining what is left of the planned extra
     */
    public static Optional<BigDecimal> cardExtra(
            BigDecimal size, BigDecimal regular, BigDecimal earlierRegular, BigDecimal remaining) {
        Objects.requireNonNull(size, "size");
        Objects.requireNonNull(regular, "regular");
        Objects.requireNonNull(earlierRegular, "earlierRegular");
        Objects.requireNonNull(remaining, "remaining");
        if (size.signum() <= 0 || remaining.signum() <= 0) {
            return Optional.empty();
        }
        BigDecimal stillDue = regular.subtract(earlierRegular).max(BigDecimal.ZERO);
        BigDecimal beyond = size.subtract(stillDue);
        if (beyond.signum() <= 0) {
            return Optional.empty();
        }
        return Optional.of(beyond.min(remaining));
    }

    /** Both steps for a card payment: the offer, or empty when there is nothing to ask. */
    public static Optional<Offer> cardOffer(
            BigDecimal size,
            BigDecimal regular,
            BigDecimal earlierRegular,
            List<Planned> month,
            UUID debtId) {
        return pick(month, debtId)
                .flatMap(
                        planned ->
                                cardExtra(size, regular, earlierRegular, planned.remaining())
                                        .map(amount -> new Offer(planned.id(), amount)));
    }

    /** Both steps: the offer for this payment, or empty when the question is the usual one. */
    public static Optional<Offer> offer(
            BigDecimal size, OpenDate date, List<Planned> month, UUID debtId) {
        return pick(month, debtId)
                .flatMap(
                        planned ->
                                extra(size, date, planned.remaining())
                                        .map(amount -> new Offer(planned.id(), amount)));
    }
}
