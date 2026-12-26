package com.budgetowl.bank.service;

import com.budgetowl.account.domain.Account;
import com.budgetowl.common.Money;
import com.budgetowl.imports.persistence.ImportLedgerRepository;
import com.budgetowl.imports.persistence.ImportPayees;
import com.budgetowl.investmove.service.InvestmentMoveService;
import com.budgetowl.rule.domain.RuleMatcher.Candidate;
import com.budgetowl.rule.service.RuleBook;
import com.budgetowl.transaction.domain.Transaction;
import com.budgetowl.transaction.domain.TransactionStatus;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;

/**
 * Writes bank rows to the ledger (rule 19): {@code CLEARED}, attached to nothing, filed and named
 * by the household's rules where one matches (#97, docs/features/transaction-rules.md rule 4) and
 * otherwise in "Needs a category".
 *
 * <p>It publishes no {@code TransactionsCreated}, on purpose: that is what lets a plan item claim a
 * new row, and a synced row is never claimed by itself (rule 27, control C17). The one exception is
 * a bill's statement name (ADR-0083), which hears {@link BankRowsWritten} instead.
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
    private final RuleBook rules;
    private final InvestmentMoveService investmentMoves;
    private final ApplicationEventPublisher events;

    BankRowWriter(
            ImportLedgerRepository ledger,
            ImportPayees payees,
            RuleBook rules,
            InvestmentMoveService investmentMoves,
            ApplicationEventPublisher events) {
        this.investmentMoves = investmentMoves;
        this.events = events;
        this.ledger = ledger;
        this.payees = payees;
        this.rules = rules;
    }

    /** The rows written, in the order given, already flushed. */
    List<Transaction> write(Account account, List<Line> lines) {
        return write(account, lines, false);
    }

    /**
     * The same, for a sync that pairs its rows before the bill matcher decides them (#176, G4).
     *
     * @param pairingFollows the caller hands the rows to the bill matcher after pairing
     */
    List<Transaction> write(Account account, List<Line> lines, boolean pairingFollows) {
        if (lines.isEmpty()) {
            return List.of();
        }
        RuleBook.Book book = rules.load(account.householdId());
        List<Optional<Candidate>> placed = new ArrayList<>(lines.size());
        for (Line line : lines) {
            placed.add(book.place(line.payee(), account.id(), line.amount()));
        }
        Set<String> names =
                lines.stream()
                        .map(Line::payee)
                        .filter(name -> name != null)
                        .collect(Collectors.toCollection(java.util.LinkedHashSet::new));
        placed.stream()
                .flatMap(Optional::stream)
                .map(Candidate::renameTo)
                .filter(name -> name != null)
                .forEach(names::add);
        Map<String, UUID> payeeIds = payees.getOrCreate(account.householdId(), names);
        List<Transaction> written = new ArrayList<>(lines.size());
        for (int index = 0; index < lines.size(); index++) {
            Line line = lines.get(index);
            Transaction row =
                    Transaction.of(
                            account,
                            line.date(),
                            Money.of(line.amount(), account.currency()),
                            TransactionStatus.CLEARED);
            if (line.payee() != null) {
                row.payTo(payeeIds.get(line.payee()));
            }
            Optional<Candidate> rule = placed.get(index);
            if (rule.isPresent()) {
                // A rule only labels the row being written: category and payee, nothing else.
                if (rule.get().categoryId() != null) {
                    row.fileUnder(rule.get().categoryId());
                }
                if (rule.get().renameTo() != null) {
                    row.payTo(payeeIds.get(rule.get().renameTo()));
                }
            }
            row.annotate(line.note());
            row.importedAs(line.externalId());
            written.add(ledger.save(row));
        }
        ledger.saveAndFlush(written.getLast());
        // A rule may file a row as money moved to or from an investment (#161), once it is
        // written. The sync holds this account, so an investment a member holds right now is not
        // waited for: that row arrives unfiled, for a person, as if no rule had named it.
        for (int index = 0; index < lines.size(); index++) {
            Optional<Candidate> rule = placed.get(index);
            if (rule.isPresent() && rule.get().investmentId() != null) {
                investmentMoves.fileByRule(
                        account.householdId(),
                        rule.get().investmentId(),
                        written.get(index),
                        null,
                        false);
            }
        }
        // After any filing above, so the bill matcher (#163) sees which rows are already money
        // moved and leaves them alone.
        events.publishEvent(
                new BankRowsWritten(
                        account.householdId(),
                        written.stream().map(Transaction::id).toList(),
                        pairingFollows));
        return written;
    }
}
