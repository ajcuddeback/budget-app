package com.budgetowl.billmatch.service;

import com.budgetowl.bill.domain.Bill;
import com.budgetowl.bill.domain.BillOccurrence;
import com.budgetowl.bill.persistence.BillOccurrenceRepository;
import com.budgetowl.bill.persistence.BillRepository;
import com.budgetowl.bill.service.BillService;
import com.budgetowl.billmatch.domain.AskReason;
import com.budgetowl.billmatch.domain.BillMatchOutcome;
import com.budgetowl.billmatch.domain.BillMatchOutcome.Kind;
import com.budgetowl.billmatch.domain.StatementMatch;
import com.budgetowl.billmatch.domain.StatementMatch.Names;
import com.budgetowl.billmatch.domain.StatementMatch.OpenDate;
import com.budgetowl.billmatch.persistence.BillMatchLedger;
import com.budgetowl.billmatch.persistence.BillMatchOutcomeRepository;
import com.budgetowl.common.ConflictException;
import com.budgetowl.common.ErrorCode;
import com.budgetowl.common.NotFoundException;
import com.budgetowl.household.domain.Household;
import com.budgetowl.household.domain.HouseholdMember;
import com.budgetowl.household.service.MembershipService;
import com.budgetowl.planlink.service.PlanLinkService;
import com.budgetowl.transaction.persistence.TransactionRepository;
import com.budgetowl.transaction.service.TransactionLocks;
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
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * What statement names did and ask (ADR-0083): Home's "marked N bills paid" line with its Undo, and
 * the questions in the one Needs you list, each answered with one tap.
 *
 * <p>Any member reads; answering needs {@code OWNER} or {@code MEMBER}, checked before any lookup.
 * An item id from a request is a lookup key: another household's is a {@code 404}.
 *
 * <p><b>Locks, in the one order:</b> the row, then the item, then (in the attach or detach) the
 * debt and the bill. The item is read once unlocked only to learn which row to lock first.
 */
@Service
public class BillMatchInbox {

    private static final Logger log = LoggerFactory.getLogger(BillMatchInbox.class);

    /** The most of each listed. A Needs you list longer than this is cut, and says how long. */
    static final int MAXIMUM_LISTED = 50;

    /** At most two bills are offered for a name several bills share. */
    static final int MAXIMUM_CHOICES = 2;

    /** A bill a question offers: its name, the date Mark paid links to (or none), and its range. */
    public record Choice(
            UUID billId,
            String billName,
            LocalDate dueDate,
            BigDecimal low,
            BigDecimal high,
            boolean amountVaries) {

        @Override
        public String toString() {
            return "Choice[" + billId + "]";
        }
    }

    /** One question. {@code amount} is the row's size. */
    public record Ask(
            UUID id,
            AskReason reason,
            UUID transactionId,
            LocalDate date,
            BigDecimal amount,
            String payeeName,
            String accountName,
            List<Choice> choices) {

        @Override
        public String toString() {
            return "Ask[" + id + "]";
        }
    }

    /** One mark nobody has reviewed. */
    public record Mark(
            UUID id,
            UUID transactionId,
            UUID billId,
            String billName,
            LocalDate dueDate,
            LocalDate date,
            BigDecimal amount,
            String accountName) {

        @Override
        public String toString() {
            return "Mark[" + id + "]";
        }
    }

    /** Everything, at most {@link #MAXIMUM_LISTED} of each; {@code asksTotal} before the cut. */
    public record Inbox(List<Mark> marked, List<Ask> asks, int asksTotal, String currency) {}

    private final MembershipService memberships;
    private final BillMatchOutcomeRepository outcomes;
    private final BillMatchLedger ledger;
    private final BillRepository bills;
    private final BillOccurrenceRepository occurrences;
    private final TransactionRepository transactions;
    private final BillMatchDecider decider;
    private final BillService billService;
    private final PlanLinkService planLinks;
    private final Clock clock;

    public BillMatchInbox(
            MembershipService memberships,
            BillMatchOutcomeRepository outcomes,
            BillMatchLedger ledger,
            BillRepository bills,
            BillOccurrenceRepository occurrences,
            TransactionRepository transactions,
            BillMatchDecider decider,
            BillService billService,
            PlanLinkService planLinks,
            Clock clock) {
        this.memberships = memberships;
        this.outcomes = outcomes;
        this.ledger = ledger;
        this.bills = bills;
        this.occurrences = occurrences;
        this.transactions = transactions;
        this.decider = decider;
        this.billService = billService;
        this.planLinks = planLinks;
        this.clock = clock;
    }

    /**
     * Unreviewed marks still standing, and questions about rows nothing has attached since, newest
     * row first. Any member.
     */
    @Transactional(readOnly = true)
    public Inbox list(UUID actorId) {
        HouseholdMember member = memberships.requireMembership(actorId);
        Household household = member.household();
        UUID householdId = household.id();

        List<BillMatchOutcome> markedRows =
                outcomes.findOfKind(
                        householdId, Kind.MARKED, true, PageRequest.of(0, MAXIMUM_LISTED));
        List<BillMatchOutcome> askedRows =
                outcomes.findOfKind(
                        householdId, Kind.ASKED, false, PageRequest.of(0, MAXIMUM_LISTED * 4));
        Set<UUID> ids = new HashSet<>();
        markedRows.forEach(each -> ids.add(each.transactionId()));
        askedRows.forEach(each -> ids.add(each.transactionId()));
        Map<UUID, BillMatchLedger.Row> rows = new HashMap<>();
        Set<UUID> owned = new HashSet<>();
        if (!ids.isEmpty()) {
            ledger.rows(householdId, ids).forEach(row -> rows.put(row.transactionId(), row));
            owned.addAll(ledger.owned(householdId, ids));
        }
        Map<UUID, String> billNames = new HashMap<>();
        for (Bill bill : bills.findAllForHousehold(householdId, true)) {
            billNames.put(bill.id(), bill.name());
        }

        List<Mark> marked = new ArrayList<>();
        for (BillMatchOutcome outcome : markedRows) {
            BillMatchLedger.Row row = rows.get(outcome.transactionId());
            UUID billId = outcome.billId().orElse(null);
            if (row == null || !stillPays(householdId, outcome.transactionId(), billId)) {
                continue;
            }
            marked.add(
                    new Mark(
                            outcome.id(),
                            row.transactionId(),
                            billId,
                            billNames.get(billId),
                            outcome.dueDate().orElse(null),
                            row.date(),
                            row.amount().abs(),
                            row.accountName()));
        }

        Names names = null;
        List<Ask> asks = new ArrayList<>();
        int asksTotal = 0;
        for (BillMatchOutcome outcome : askedRows) {
            BillMatchLedger.Row row = rows.get(outcome.transactionId());
            if (row == null || owned.contains(outcome.transactionId())) {
                continue;
            }
            if (names == null) {
                names = decider.names(householdId);
            }
            List<Choice> choices = choices(actorId, householdId, outcome, row, names, billNames);
            if (choices.isEmpty() && outcome.reason().orElse(null) == AskReason.SEVERAL_BILLS) {
                continue;
            }
            asksTotal++;
            if (asks.size() < MAXIMUM_LISTED) {
                asks.add(
                        new Ask(
                                outcome.id(),
                                outcome.reason().orElse(null),
                                row.transactionId(),
                                row.date(),
                                row.amount().abs(),
                                row.payeeName(),
                                row.accountName(),
                                choices));
            }
        }
        return new Inbox(
                List.copyOf(marked),
                List.copyOf(asks),
                asksTotal,
                household.baseCurrency().getCurrencyCode());
    }

    /**
     * Undo a mark: unlinks the row (a filled "Paid, no transaction" occurrence is put back as it
     * was) and never marks it again. An Undo of an Undo is a {@code 409}.
     */
    @Transactional
    public void undo(UUID actorId, UUID id) {
        Locked locked = lock(actorId, id);
        BillMatchOutcome outcome = locked.outcome();
        if (outcome.kind() != Kind.MARKED) {
            throw stale();
        }
        UUID transactionId = outcome.transactionId();
        UUID billId = outcome.billId().orElse(null);
        if (stillPays(locked.householdId(), transactionId, billId)) {
            Optional<BigDecimal> before = outcome.paidBeforeFill();
            if (before.isPresent()) {
                billService.unfillTransaction(actorId, transactionId, before.get());
            } else {
                planLinks.detach(actorId, transactionId);
            }
        }
        outcome.refused(actorId);
        outcomes.saveAndFlush(outcome);
        log.info(
                "bill mark undone householdId={} itemId={} byUserId={}",
                locked.householdId(),
                id,
                actorId);
    }

    /**
     * Mark paid from a question: links the row to one of the dates the question offers, through the
     * hand attach and every rule it holds.
     *
     * @throws ConflictException {@code conflict} when that bill and date are not what the question
     *     offers now
     */
    @Transactional
    public void markPaid(UUID actorId, UUID id, UUID billId, LocalDate dueDate) {
        Locked locked = lock(actorId, id);
        BillMatchOutcome outcome = locked.outcome();
        if (outcome.kind() != Kind.ASKED) {
            throw stale();
        }
        UUID householdId = locked.householdId();
        BillMatchLedger.Row row =
                ledger.rows(householdId, List.of(outcome.transactionId())).stream()
                        .findFirst()
                        .orElseThrow(() -> new NotFoundException("no such item"));
        Map<UUID, String> billNames = new HashMap<>();
        for (Bill bill : bills.findAllForHousehold(householdId, true)) {
            billNames.put(bill.id(), bill.name());
        }
        boolean offered =
                choices(actorId, householdId, outcome, row, decider.names(householdId), billNames)
                        .stream()
                        .anyMatch(
                                choice ->
                                        choice.billId().equals(billId)
                                                && dueDate.equals(choice.dueDate()));
        if (!offered) {
            throw stale();
        }
        planLinks.attachToBill(actorId, outcome.transactionId(), billId, dueDate, false, false);
        outcome.settled(billId, dueDate, actorId);
        outcomes.saveAndFlush(outcome);
        log.info(
                "bill question answered paid householdId={} itemId={} billId={} byUserId={}",
                householdId,
                id,
                billId,
                actorId);
    }

    /** Not this bill: never asked or marked again. */
    @Transactional
    public void notThisBill(UUID actorId, UUID id) {
        Locked locked = lock(actorId, id);
        if (locked.outcome().kind() != Kind.ASKED) {
            throw stale();
        }
        locked.outcome().refused(actorId);
        outcomes.saveAndFlush(locked.outcome());
        log.info(
                "bill question answered not this bill householdId={} itemId={} byUserId={}",
                locked.householdId(),
                id,
                actorId);
    }

    /** Home's line was dismissed: these marks were seen. Ids not this household's are skipped. */
    @Transactional
    public void reviewed(UUID actorId, List<UUID> ids) {
        UUID householdId = memberships.requireWriteAccess(actorId).household().id();
        if (ids.isEmpty()) {
            return;
        }
        for (BillMatchOutcome outcome : outcomes.findAllByIds(householdId, ids)) {
            outcome.reviewed(clock.instant());
            outcomes.saveAndFlush(outcome);
        }
    }

    /** The question's choices, worked out now, so a bill paid since is never offered. */
    private List<Choice> choices(
            UUID actorId,
            UUID householdId,
            BillMatchOutcome outcome,
            BillMatchLedger.Row row,
            Names names,
            Map<UUID, String> billNames) {
        List<UUID> candidates;
        if (outcome.reason().orElse(null) == AskReason.SEVERAL_BILLS) {
            candidates = new ArrayList<>();
            for (UUID billId : names.billsFor(row.payeeName(), row.accountId())) {
                if (billNames.containsKey(billId) && active(householdId, billId)) {
                    candidates.add(billId);
                }
            }
        } else {
            candidates = outcome.billId().filter(b -> active(householdId, b)).stream().toList();
        }
        List<Choice> choices = new ArrayList<>();
        for (UUID billId : candidates.stream().limit(MAXIMUM_CHOICES).toList()) {
            List<OpenDate> open = decider.openDates(actorId, householdId, row.date(), billId);
            Optional<OpenDate> target = StatementMatch.choiceFor(open, row.date());
            OpenDate range = target.orElse(open.isEmpty() ? null : open.getFirst());
            Bill bill = bills.findByIdAndHouseholdId(billId, householdId).orElse(null);
            if (bill == null) {
                continue;
            }
            choices.add(
                    new Choice(
                            billId,
                            billNames.get(billId),
                            target.map(OpenDate::dueDate).orElse(null),
                            range == null ? bill.expectedAmount() : range.low(),
                            range == null ? bill.expectedAmount() : range.high(),
                            bill.amountVaries()));
        }
        return choices;
    }

    private boolean active(UUID householdId, UUID billId) {
        return bills.findByIdAndHouseholdId(billId, householdId).filter(Bill::isActive).isPresent();
    }

    /** Whether the row is still the payment of that bill. */
    private boolean stillPays(UUID householdId, UUID transactionId, UUID billId) {
        return occurrences
                .findByTransaction(householdId, transactionId)
                .map(BillOccurrence::billId)
                .filter(found -> found.equals(billId))
                .isPresent();
    }

    private record Locked(UUID householdId, BillMatchOutcome outcome) {}

    /** The row, then the item, both of this household; write access checked first. */
    private Locked lock(UUID actorId, UUID id) {
        UUID householdId = memberships.requireWriteAccess(actorId).household().id();
        BillMatchOutcome read =
                outcomes.findByIdAndHouseholdId(id, householdId)
                        .orElseThrow(() -> new NotFoundException("no such item"));
        TransactionLocks.lockInOrder(transactions, householdId, List.of(read.transactionId()));
        BillMatchOutcome outcome =
                outcomes.findByIdAndHouseholdIdForUpdate(id, householdId)
                        .orElseThrow(() -> new NotFoundException("no such item"));
        return new Locked(householdId, outcome);
    }

    private static ConflictException stale() {
        return new ConflictException(ErrorCode.CONFLICT, "this was answered a moment ago");
    }
}
