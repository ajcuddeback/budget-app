package com.budgetowl.billmatch.service;

import com.budgetowl.bill.domain.Bill;
import com.budgetowl.bill.persistence.BillRepository;
import com.budgetowl.bill.service.BillService;
import com.budgetowl.billmatch.domain.BillMatchOutcome;
import com.budgetowl.billmatch.domain.BillStatementName;
import com.budgetowl.billmatch.domain.StatementMatch;
import com.budgetowl.billmatch.domain.StatementMatch.Decision;
import com.budgetowl.billmatch.domain.StatementMatch.MatchedBill;
import com.budgetowl.billmatch.domain.StatementMatch.Names;
import com.budgetowl.billmatch.domain.StatementMatch.OpenDate;
import com.budgetowl.billmatch.persistence.BillMatchOutcomeRepository;
import com.budgetowl.billmatch.persistence.BillStatementNameRepository;
import com.budgetowl.common.HouseholdDay;
import com.budgetowl.common.Money;
import com.budgetowl.household.domain.Household;
import com.budgetowl.payee.persistence.PayeeRepository;
import com.budgetowl.planlink.service.AutomaticBillPayment;
import com.budgetowl.planlink.service.OpenBillOccurrences;
import com.budgetowl.planlink.service.OpenBillOccurrences.Open;
import com.budgetowl.planlink.service.PlanLinkGate;
import com.budgetowl.rule.domain.RuleMatcher;
import com.budgetowl.rule.domain.RuleMatcher.Candidate;
import com.budgetowl.transaction.domain.Transaction;
import com.budgetowl.transaction.persistence.TransactionRepository;
import com.budgetowl.transaction.service.TransactionLocks;
import com.budgetowl.transaction.service.TransactionSplits;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Decides one row by its statement name, once (ADR-0083): marks it paid, asks about it, or leaves
 * it. No transaction of its own: it joins the caller's, which must be one per row so a failure
 * undoes only that row's work.
 *
 * <p><b>Locks, in the one order:</b> the row ({@link TransactionLocks#lockInOrder}), then the bill
 * (in {@link AutomaticBillPayment#mark}, after the debt the bill pays, when it pays one). The
 * decision is re-read under the row's lock, so two syncs, or a sync and a charge rule's
 * auto-attach, decide a row once.
 */
@Component
public class BillMatchDecider {

    private static final Logger log = LoggerFactory.getLogger(BillMatchDecider.class);

    /** What was decided. {@code NONE}: the row is not a bill's, or was decided before. */
    public enum Result {
        NONE,
        MARKED,
        ASKED
    }

    private final BillStatementNameRepository names;
    private final BillMatchOutcomeRepository outcomes;
    private final TransactionRepository transactions;
    private final PayeeRepository payees;
    private final BillRepository bills;
    private final PlanLinkGate gate;
    private final OpenBillOccurrences openBills;
    private final AutomaticBillPayment automatic;
    private final TransactionSplits splits;
    private final Clock clock;

    public BillMatchDecider(
            BillStatementNameRepository names,
            BillMatchOutcomeRepository outcomes,
            TransactionRepository transactions,
            PayeeRepository payees,
            BillRepository bills,
            PlanLinkGate gate,
            OpenBillOccurrences openBills,
            AutomaticBillPayment automatic,
            TransactionSplits splits,
            Clock clock) {
        this.names = names;
        this.outcomes = outcomes;
        this.transactions = transactions;
        this.payees = payees;
        this.bills = bills;
        this.gate = gate;
        this.openBills = openBills;
        this.automatic = automatic;
        this.splits = splits;
        this.clock = clock;
    }

    /** Every statement name of the household, ready to match. One query. */
    public Names names(UUID householdId) {
        List<Candidate> ordered = new ArrayList<>();
        Map<UUID, UUID> billOf = new HashMap<>();
        for (BillStatementName name : names.findAllForHousehold(householdId)) {
            ordered.add(
                    new Candidate(
                            name.id(),
                            name.matchKind(),
                            RuleMatcher.fold(name.matchText()),
                            name.accountId().orElse(null),
                            null,
                            null,
                            null,
                            null));
            billOf.put(name.id(), name.billId());
        }
        return Names.of(ordered, billOf);
    }

    /**
     * Decides the row. {@code actorId} is a member with write access in {@code household}, already
     * checked by the caller, and every check runs as them.
     *
     * @param decidedBy who the decision is recorded as made by: the member who wrote or asked about
     *     the row, or null for Nightjar Budget itself (a bank sync, which no member started)
     */
    public Result decide(
            UUID actorId, Household household, UUID transactionId, Names known, UUID decidedBy) {
        UUID householdId = household.id();
        if (!TransactionLocks.lockInOrder(transactions, householdId, List.of(transactionId))
                        .contains(transactionId)
                || outcomes.existsByHouseholdIdAndTransactionId(householdId, transactionId)) {
            return Result.NONE;
        }
        Transaction row =
                transactions.findByIdAndHouseholdId(transactionId, householdId).orElse(null);
        if (row == null
                || row.amount().signum() >= 0
                || row.payeeId().isEmpty()
                || row.isTransfer()
                || row.date().isAfter(HouseholdDay.latestToday(clock.instant()))
                // A split row (#96) is several categories' spending: a person decides whether one
                // bill is paid by it, never the matcher. A filed (#161) or paired row is refused
                // by the gate below: money moved is owned, a pair is a transfer.
                || splits.isSplit(row)
                || gate.refusal(household, row).isPresent()) {
            return Result.NONE;
        }
        String payee =
                payees.findByIdAndHouseholdId(row.payeeId().get(), householdId)
                        .map(found -> found.name())
                        .orElse(null);
        List<UUID> named = known.billsFor(payee, row.accountId());
        if (named.isEmpty()) {
            return Result.NONE;
        }
        List<MatchedBill> matched = new ArrayList<>();
        for (UUID billId : named) {
            bills.findByIdAndHouseholdId(billId, householdId)
                    .filter(Bill::isActive)
                    // A card's bill is marked by the card payment, never by name (#176, G4).
                    .filter(bill -> !automatic.paysACard(householdId, bill.id()))
                    .ifPresent(
                            bill ->
                                    matched.add(
                                            new MatchedBill(
                                                    bill.id(),
                                                    bill.paidFromAccountId().orElse(null))));
        }
        List<UUID> eligible = StatementMatch.eligible(matched, row.accountId());
        if (eligible.isEmpty()) {
            return Result.NONE;
        }
        Decision decision;
        if (eligible.size() > 1) {
            // Several bills by name: the account, then the amount and the date (0.8.2).
            Set<UUID> tied = new HashSet<>(known.billsNamedIn(payee, row.accountId()));
            for (MatchedBill bill : matched) {
                if (row.accountId().equals(bill.paidFromAccountId())) {
                    tied.add(bill.billId());
                }
            }
            List<Open> every = openBills.around(actorId, householdId, row.date(), 1);
            Map<UUID, List<OpenDate>> openOf = new HashMap<>();
            for (UUID each : eligible) {
                openOf.put(each, datesOf(every, each));
            }
            decision = StatementMatch.decideAmong(eligible, tied, openOf, row.date(), row.amount());
        } else {
            UUID only = eligible.getFirst();
            decision =
                    StatementMatch.decide(
                            only,
                            openDates(actorId, householdId, row.date(), only),
                            row.date(),
                            row.amount());
        }
        if (decision instanceof Decision.Ask asked) {
            return ask(householdId, row, asked, decidedBy);
        }
        Decision.Mark mark = (Decision.Mark) decision;
        UUID billId = mark.billId();
        BigDecimal charge = row.amount().negate();
        // What it did is read under the bill's lock: a person marking the bill paid between the
        // read above and this is what the undo must put back, not what was read before.
        Optional<BillService.AutoAttached> attached =
                automatic.mark(
                        actorId,
                        household,
                        billId,
                        mark.date().dueDate(),
                        Money.of(charge, household.baseCurrency()),
                        row.date(),
                        row.id());
        if (attached.isEmpty()) {
            // The bill or its date changed under us: leave the row for a person, quietly.
            return Result.NONE;
        }
        outcomes.saveAndFlush(
                BillMatchOutcome.marked(
                        householdId,
                        row.id(),
                        billId,
                        mark.date().dueDate(),
                        attached.get().paidBefore(),
                        decidedBy));
        log.info(
                "bill marked paid by its statement name householdId={} transactionId={} billId={}",
                householdId,
                row.id(),
                billId);
        return Result.MARKED;
    }

    /** The bill's unpaid dates around the row: its month and the month either side. */
    List<OpenDate> openDates(UUID actorId, UUID householdId, LocalDate date, UUID billId) {
        return datesOf(openBills.around(actorId, householdId, date, 1), billId);
    }

    /** One bill's dates among every bill's open ones. */
    static List<OpenDate> datesOf(List<Open> every, UUID billId) {
        List<OpenDate> open = new ArrayList<>();
        for (Open each : every) {
            if (each.billId().equals(billId)) {
                open.add(
                        new OpenDate(
                                each.dueDate(),
                                each.expected().amount(),
                                each.tolerance(),
                                each.paidWithoutTransaction()));
            }
        }
        return open;
    }

    private Result ask(UUID householdId, Transaction row, Decision.Ask asked, UUID decidedBy) {
        outcomes.saveAndFlush(
                BillMatchOutcome.asked(
                        householdId,
                        row.id(),
                        asked.reason(),
                        asked.billId(),
                        asked.dueDate(),
                        decidedBy));
        log.info(
                "bill match asked householdId={} transactionId={} reason={}",
                householdId,
                row.id(),
                asked.reason());
        return Result.ASKED;
    }
}
