package com.budgetowl.card.service;

import com.budgetowl.bankmatch.service.BankRows;
import com.budgetowl.bill.persistence.BillOccurrenceRepository;
import com.budgetowl.bill.persistence.BillRepository;
import com.budgetowl.bill.service.BillService;
import com.budgetowl.card.persistence.CardItemPaymentRepository;
import com.budgetowl.debt.persistence.DebtPaymentRepository;
import com.budgetowl.transaction.domain.Transaction;
import com.budgetowl.transaction.persistence.TransactionRepository;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * Whether a card payment naming bank rows has already been made: the rows are its legs and the rest
 * of the request is what it wrote. A repeat is answered with that payment, so a client that lost
 * the response is not told the rows are gone and records the money again.
 *
 * <p>No transaction of its own: it joins the caller's, which holds the rows' locks.
 */
@Component
class CardPaymentRepeats {

    private final TransactionRepository transactions;
    private final CardItemPaymentRepository cardItems;
    private final DebtPaymentRepository debtPayments;
    private final BillOccurrenceRepository occurrences;
    private final BillRepository bills;

    CardPaymentRepeats(
            TransactionRepository transactions,
            CardItemPaymentRepository cardItems,
            DebtPaymentRepository debtPayments,
            BillOccurrenceRepository occurrences,
            BillRepository bills) {
        this.transactions = transactions;
        this.cardItems = cardItems;
        this.debtPayments = debtPayments;
        this.occurrences = occurrences;
        this.bills = bills;
    }

    /** One card and what the request pays it. */
    record Line(UUID cardId, BigDecimal amount) {}

    /** What one line's earlier payment wrote and did. */
    record Made(
            Transaction cardLeg, long itemsPaid, UUID debtPaymentId, BillService.AutoPaid bill) {}

    /**
     * @param rows the rows the tokens name, locked
     * @return one per line in order, or empty when this is not a repeat
     */
    Optional<List<Made>> find(
            UUID householdId,
            UUID fromId,
            LocalDate date,
            String note,
            List<Line> lines,
            List<Transaction> rows) {
        Map<UUID, List<Transaction>> transfers = transfersHolding(householdId, lines.size(), rows);
        if (transfers.size() != lines.size()) {
            return Optional.empty();
        }
        List<UUID> found = new ArrayList<>();
        transfers.values().forEach(legs -> legs.forEach(leg -> found.add(leg.id())));
        if (!rows.stream().allMatch(row -> found.contains(row.id()))) {
            return Optional.empty();
        }
        List<Made> made = new ArrayList<>(lines.size());
        for (Line line : lines) {
            Transaction cardLeg = null;
            for (List<Transaction> legs : transfers.values()) {
                Transaction out = legs.get(0);
                Transaction in = legs.get(1);
                if (in.accountId().equals(line.cardId())
                        && in.amount().compareTo(line.amount()) == 0
                        && out.accountId().equals(fromId)
                        && BankRows.writtenAs(out, date, note)
                        && BankRows.writtenAs(in, date, note)) {
                    cardLeg = in;
                }
            }
            if (cardLeg == null) {
                return Optional.empty();
            }
            made.add(made(householdId, cardLeg));
        }
        return Optional.of(made);
    }

    /** The transfers of this payment: one, or every transfer of the rows' lump sum. */
    private Map<UUID, List<Transaction>> transfersHolding(
            UUID householdId, int lines, List<Transaction> rows) {
        Map<UUID, List<Transaction>> transfers = new LinkedHashMap<>();
        if (rows.stream().anyMatch(row -> !row.isTransfer())) {
            return transfers;
        }
        List<UUID> groups = new ArrayList<>();
        if (lines == 1) {
            rows.forEach(row -> groups.add(row.transferGroupId().orElseThrow()));
        } else {
            UUID lumpSum = rows.get(0).cardPaymentGroupId().orElse(null);
            if (lumpSum == null
                    || !rows.stream()
                            .allMatch(
                                    row ->
                                            Objects.equals(
                                                    row.cardPaymentGroupId().orElse(null),
                                                    lumpSum))) {
                return transfers;
            }
            transactions
                    .findCardPaymentGroupLegs(householdId, lumpSum)
                    .forEach(leg -> groups.add(leg.transferGroupId().orElseThrow()));
        }
        for (UUID group : groups) {
            transfers.computeIfAbsent(group, id -> transactions.findTransferLegs(householdId, id));
        }
        return transfers;
    }

    private Made made(UUID householdId, Transaction cardLeg) {
        UUID transfer = cardLeg.transferGroupId().orElseThrow();
        UUID debtPaymentId =
                debtPayments.findLoggedByCardPayments(householdId, List.of(transfer)).stream()
                        .map(payment -> payment.id())
                        .findFirst()
                        .orElse(null);
        BillService.AutoPaid bill =
                occurrences
                        .findByCardPayment(householdId, transfer)
                        .flatMap(row -> bills.findByIdAndHouseholdId(row.billId(), householdId))
                        .map(paid -> new BillService.AutoPaid(paid.id(), paid.name()))
                        .orElse(null);
        return new Made(
                cardLeg,
                cardItems.allocationIdsOf(householdId, cardLeg.id()).size(),
                debtPaymentId,
                bill);
    }
}
