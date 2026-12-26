package com.budgetowl.billmatch.domain;

import com.budgetowl.rule.domain.RuleMatcher;
import com.budgetowl.rule.domain.RuleMatcher.Candidate;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Whether a row is a bill's payment, by its statement name, and whether it is safe to mark it paid
 * (ADR-0083, docs/features/bills-and-income.md, "How it shows on your statement").
 *
 * <p>Plain Java with no database and no clock. <b>The name decides which bill; the amount only
 * decides whether to mark it or ask.</b> Never the amount alone, and never a guess between two
 * bills or two dates.
 */
public final class StatementMatch {

    /**
     * How many days before the row's date a due date may be: a payment up to 10 days late. Bank
     * rows post a few days after the charge, and autopay often charges on or after the due date.
     */
    public static final int LATE_DAYS = 10;

    /** How many days after the row's date a due date may be: a payment up to 5 days early. */
    public static final int EARLY_DAYS = 5;

    private StatementMatch() {}

    /** A bill a statement name points at. {@code paidFromAccountId} is null when it names none. */
    public record MatchedBill(UUID billId, UUID paidFromAccountId) {

        public MatchedBill {
            Objects.requireNonNull(billId, "billId");
        }
    }

    /**
     * One unpaid date of a bill.
     *
     * @param expected what it is planned at (for a "Paid, no transaction" one, what it was paid at)
     * @param tolerance the give or take on the terms in force on the due date; null for a fixed
     *     amount
     */
    public record OpenDate(
            LocalDate dueDate,
            BigDecimal expected,
            BigDecimal tolerance,
            boolean paidWithoutTransaction) {

        public OpenDate {
            Objects.requireNonNull(dueDate, "dueDate");
            Objects.requireNonNull(expected, "expected");
        }

        /** The amount's size is within the range: exactly, or within the give or take. */
        public boolean fits(BigDecimal size) {
            BigDecimal allowed = tolerance == null ? BigDecimal.ZERO : tolerance;
            return size.subtract(expected).abs().compareTo(allowed) <= 0;
        }

        /** The low end of the range, never below zero. */
        public BigDecimal low() {
            BigDecimal allowed = tolerance == null ? BigDecimal.ZERO : tolerance;
            return expected.subtract(allowed).max(BigDecimal.ZERO);
        }

        /** The high end of the range. */
        public BigDecimal high() {
            return tolerance == null ? expected : expected.add(tolerance);
        }
    }

    /** What to do with the row. */
    public sealed interface Decision {

        /** Link it as this date's payment. */
        record Mark(UUID billId, OpenDate date) implements Decision {}

        /**
         * Ask. {@code billId} is the bill (the first of several) and {@code dueDate} the date the
         * question is about, or null.
         */
        record Ask(AskReason reason, UUID billId, LocalDate dueDate) implements Decision {}
    }

    /**
     * Every statement name, ready to match: each name's id mapped to its bill.
     *
     * @param billOfName each name's id to its bill
     */
    public record Names(RuleMatcher matcher, Map<UUID, UUID> billOfName) {

        public Names {
            Objects.requireNonNull(matcher, "matcher");
            billOfName = Map.copyOf(billOfName);
        }

        public static Names of(List<Candidate> ordered, Map<UUID, UUID> billOfName) {
            return new Names(RuleMatcher.of(ordered), billOfName);
        }

        /** The bills whose names the row's payee meets, each once, in the names' order. */
        public List<UUID> billsFor(String payee, UUID accountId) {
            Set<UUID> bills = new LinkedHashSet<>();
            for (Candidate name : matcher.all(payee, accountId, null)) {
                UUID bill = billOfName.get(name.id());
                if (bill != null) {
                    bills.add(bill);
                }
            }
            return List.copyOf(bills);
        }
    }

    /**
     * Step one: which bill. The bills a name pointed at, less those paid from another account than
     * the row's, in order. One is the bill; two or more is {@link AskReason#SEVERAL_BILLS}; none
     * means the row is not a bill's and nothing is said.
     */
    public static List<UUID> eligible(List<MatchedBill> matched, UUID rowAccountId) {
        List<UUID> bills = new ArrayList<>();
        for (MatchedBill bill : matched) {
            if ((bill.paidFromAccountId() == null || bill.paidFromAccountId().equals(rowAccountId))
                    && !bills.contains(bill.billId())) {
                bills.add(bill.billId());
            }
        }
        return List.copyOf(bills);
    }

    /** Whether a due date is close enough to the row's date to be the one it pays. */
    public static boolean inWindow(LocalDate dueDate, LocalDate rowDate) {
        return !dueDate.isBefore(rowDate.minusDays(LATE_DAYS))
                && !dueDate.isAfter(rowDate.plusDays(EARLY_DAYS));
    }

    /**
     * Step two, for the one bill: its unpaid dates (any number, any distance) and the row. Exactly
     * one in the window and the amount in range is a mark; anything else is a question.
     *
     * @param amount the row's, signed; only its size is compared
     */
    public static Decision decide(
            UUID billId, List<OpenDate> open, LocalDate rowDate, BigDecimal amount) {
        List<OpenDate> near =
                open.stream()
                        .filter(date -> inWindow(date.dueDate(), rowDate))
                        .sorted(Comparator.comparing(OpenDate::dueDate))
                        .toList();
        if (near.isEmpty()) {
            return new Decision.Ask(AskReason.NO_DATE, billId, null);
        }
        if (near.size() > 1) {
            return new Decision.Ask(AskReason.TWO_DATES, billId, near.getFirst().dueDate());
        }
        OpenDate only = near.getFirst();
        if (!only.fits(amount.abs())) {
            return new Decision.Ask(AskReason.OUT_OF_RANGE, billId, only.dueDate());
        }
        return new Decision.Mark(billId, only);
    }

    /**
     * The date a question's <i>Mark paid</i> links to: the one in the window, the earliest of
     * several there, or else the nearest unpaid one at all (ties: the earlier).
     */
    public static Optional<OpenDate> choiceFor(List<OpenDate> open, LocalDate rowDate) {
        Optional<OpenDate> near =
                open.stream()
                        .filter(date -> inWindow(date.dueDate(), rowDate))
                        .min(Comparator.comparing(OpenDate::dueDate));
        if (near.isPresent()) {
            return near;
        }
        return open.stream()
                .min(
                        Comparator.comparingLong(
                                        (OpenDate date) ->
                                                Math.abs(
                                                        date.dueDate().toEpochDay()
                                                                - rowDate.toEpochDay()))
                                .thenComparing(OpenDate::dueDate));
    }
}
