package com.budgetowl.bank.service;

import com.budgetowl.account.domain.Account;
import com.budgetowl.common.Money;
import com.budgetowl.imports.persistence.ImportLedgerRepository;
import com.budgetowl.imports.persistence.ImportPayees;
import com.budgetowl.transaction.domain.Transaction;
import com.budgetowl.transaction.domain.TransactionStatus;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

/**
 * Writes bank rows to the ledger (rule 19): {@code CLEARED}, no category, attached to nothing.
 *
 * <p>It publishes no event, on purpose: {@code TransactionsCreated} is what lets a plan item claim
 * a new row, and a synced row is never claimed by itself (rule 27, control C17).
 */
@Component
class BankRowWriter {

    record Line(LocalDate date, BigDecimal amount, String payee, String note, String externalId) {

        @Override
        public String toString() {
            return "Line[redacted]";
        }
    }

    private final ImportLedgerRepository ledger;
    private final ImportPayees payees;

    BankRowWriter(ImportLedgerRepository ledger, ImportPayees payees) {
        this.ledger = ledger;
        this.payees = payees;
    }

    /** The rows written, in the order given, already flushed. */
    List<Transaction> write(Account account, List<Line> lines) {
        if (lines.isEmpty()) {
            return List.of();
        }
        Set<String> names =
                lines.stream()
                        .map(Line::payee)
                        .filter(name -> name != null)
                        .collect(Collectors.toCollection(java.util.LinkedHashSet::new));
        Map<String, UUID> payeeIds = payees.getOrCreate(account.householdId(), names);
        List<Transaction> written = new ArrayList<>(lines.size());
        for (Line line : lines) {
            Transaction row =
                    Transaction.of(
                            account,
                            line.date(),
                            Money.of(line.amount(), account.currency()),
                            TransactionStatus.CLEARED);
            if (line.payee() != null) {
                row.payTo(payeeIds.get(line.payee()));
            }
            row.annotate(line.note());
            row.importedAs(line.externalId());
            written.add(ledger.save(row));
        }
        ledger.saveAndFlush(written.getLast());
        return written;
    }
}
