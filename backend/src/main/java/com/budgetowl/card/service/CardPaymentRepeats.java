package com.budgetowl.card.service;

import com.budgetowl.account.domain.Account;
import com.budgetowl.account.persistence.AccountRepository;
import com.budgetowl.bankmatch.service.BankRows;
import com.budgetowl.bill.persistence.BillOccurrenceRepository;
import com.budgetowl.bill.persistence.BillRepository;
import com.budgetowl.bill.service.BillService;
import com.budgetowl.card.domain.CardItems;
import com.budgetowl.card.persistence.CardItemPaymentRepository;
import com.budgetowl.card.persistence.CardItemRow;
import com.budgetowl.debt.persistence.DebtPaymentRepository;
import com.budgetowl.transaction.domain.Transaction;
import com.budgetowl.transaction.persistence.TransactionRepository;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.data.domain.PageRequest;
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

    private static final Comparator<CardItemRow> OLDEST_FIRST =
            Comparator.comparing(CardItemRow::date)
                    .thenComparing(CardItemRow::createdAt)
                    .thenComparing(CardItemRow::id);

    private final TransactionRepository transactions;
    private final AccountRepository accounts;
    private final CardItemPaymentRepository cardItems;
    private final DebtPaymentRepository debtPayments;
    private final BillOccurrenceRepository occurrences;
    private final BillRepository bills;

    CardPaymentRepeats(
            TransactionRepository transactions,
            CardItemPaymentRepository cardItems,
            DebtPaymentRepository debtPayments,
            BillOccurrenceRepository occurrences,
            BillRepository bills,
            AccountRepository accounts) {
        this.accounts = accounts;
        this.transactions = transactions;
        this.cardItems = cardItems;
        this.debtPayments = debtPayments;
        this.occurrences = occurrences;
        this.bills = bills;
    }

    /** One card, what the request pays it and the items it ticks. */
    record Line(UUID cardId, BigDecimal amount, List<UUID> itemIds) {}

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
        Set<UUID> named = rows.stream().map(Transaction::id).collect(Collectors.toSet());
        List<Made> made = new ArrayList<>(lines.size());
        for (Line line : lines) {
            Transaction cardLeg = null;
            for (List<Transaction> legs : transfers.values()) {
                Transaction out = legs.get(0);
                Transaction in = legs.get(1);
                if (in.accountId().equals(line.cardId())
                        && in.amount().compareTo(line.amount()) == 0
                        && out.accountId().equals(fromId)
                        // Only an import writes these, and it names no bank row.
                        && out.importBatchId().isEmpty()
                        && BankRows.writtenAs(out, named, date, note)
                        && BankRows.writtenAs(in, named, date, note)) {
                    cardLeg = in;
                }
            }
            if (cardLeg == null || !paidAsTicked(householdId, cardLeg, line.itemIds())) {
                return Optional.empty();
            }
            made.add(made(householdId, cardLeg));
        }
        return Optional.of(made);
    }

    /**
     * Whether what the payment paid is what these ticks would have: every ticked item paid in full
     * by it, and nothing else paid while an older item of that day was left owing (the rest goes to
     * the oldest first).
     */
    private boolean paidAsTicked(UUID householdId, Transaction cardLeg, List<UUID> itemIds) {
        List<UUID> allocated = cardItems.itemIdsPaidBy(householdId, cardLeg.id());
        if (!allocated.containsAll(itemIds)) {
            return false;
        }
        if (!itemIds.isEmpty()
                && cardItems.items(householdId, itemIds).stream()
                        .anyMatch(item -> item.owed().signum() > 0)) {
            return false;
        }
        List<UUID> others = allocated.stream().filter(id -> !itemIds.contains(id)).toList();
        if (others.isEmpty()) {
            return true;
        }
        CardItemRow newest =
                cardItems.items(householdId, others).stream().max(OLDEST_FIRST).orElseThrow();
        Account card =
                accounts.findByIdAndHouseholdId(cardLeg.accountId(), householdId).orElseThrow();
        Instant paidAt = cardItems.firstPaidAt(householdId, cardLeg.id());
        return cardItems
                .unpaidItems(
                        householdId,
                        card.id(),
                        CardItems.since(card),
                        PageRequest.of(0, CardService.MAXIMUM_ITEMS))
                .stream()
                // One entered since the payment could not have been paid by it. The payment's own
                // time: a leg that is the bank's row was created when it was synced.
                .filter(item -> !item.createdAt().isAfter(paidAt))
                .noneMatch(item -> OLDEST_FIRST.compare(item, newest) < 0);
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
