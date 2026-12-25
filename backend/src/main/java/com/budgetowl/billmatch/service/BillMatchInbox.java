package com.budgetowl.billmatch.service;

import com.budgetowl.bill.domain.Bill;
import com.budgetowl.bill.domain.BillTerms;
import com.budgetowl.bill.domain.StatusSource;
import com.budgetowl.bill.persistence.BillOccurrenceRepository;
import com.budgetowl.bill.persistence.BillRepository;
import com.budgetowl.bill.service.BillService;
import com.budgetowl.bill.service.BillTermsHistoryService;
import com.budgetowl.bill.service.BillTermsTimeline;
import com.budgetowl.bill.service.BillsForPeriod;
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
import com.budgetowl.planlink.service.OpenBillOccurrences;
import com.budgetowl.planlink.service.PlanLinkService;
import com.budgetowl.transaction.persistence.TransactionRepository;
import com.budgetowl.transaction.service.TransactionLocks;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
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
    private final OpenBillOccurrences openBills;
    private final BillTermsHistoryService billTerms;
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
            OpenBillOccurrences openBills,
            BillTermsHistoryService billTerms,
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
        this.openBills = openBills;
        this.billTerms = billTerms;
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
        // Only questions about rows nothing owns, so a stale one can never hide a live one.
        List<BillMatchOutcome> askedRows =
                outcomes.findOpenAsks(householdId, PageRequest.of(0, MAXIMUM_LISTED));
        int asksTotal = (int) Math.min(Integer.MAX_VALUE, outcomes.countOpenAsks(householdId));
        Set<UUID> ids = new HashSet<>();
        markedRows.forEach(each -> ids.add(each.transactionId()));
        askedRows.forEach(each -> ids.add(each.transactionId()));
        Map<UUID, BillMatchLedger.Row> rows = new HashMap<>();
        if (!ids.isEmpty()) {
            ledger.rows(householdId, ids).forEach(row -> rows.put(row.transactionId(), row));
        }
        Map<UUID, Bill> billsById = billsOf(householdId);

        List<Mark> marked = new ArrayList<>();
        for (BillMatchOutcome outcome : markedRows) {
            BillMatchLedger.Row row = rows.get(outcome.transactionId());
            if (row == null || !stillPays(householdId, outcome)) {
                continue;
            }
            UUID billId = outcome.billId().orElse(null);
            Bill bill = billsById.get(billId);
            marked.add(
                    new Mark(
                            outcome.id(),
                            row.transactionId(),
                            billId,
                            bill == null ? null : bill.name(),
                            outcome.dueDate().orElse(null),
                            row.date(),
                            row.amount().abs(),
                            row.accountName()));
        }

        // One pass of each month's bills per request, however many questions share it.
        OpenDates open = new OpenDates(actorId, householdId);
        Names names = askedRows.isEmpty() ? null : decider.names(householdId);
        List<Ask> asks = new ArrayList<>();
        for (BillMatchOutcome outcome : askedRows) {
            BillMatchLedger.Row row = rows.get(outcome.transactionId());
            if (row == null) {
                continue;
            }
            asks.add(
                    new Ask(
                            outcome.id(),
                            outcome.reason().orElse(null),
                            row.transactionId(),
                            row.date(),
                            row.amount().abs(),
                            row.payeeName(),
                            row.accountName(),
                            choices(outcome, row, names, billsById, open)));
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
        // Undo acts only on the link the mark made: the same bill, the same date, and (for a
        // mark that did not fill) still the inferred one. Anything since is the person's own.
        if (!stillPays(locked.householdId(), outcome)) {
            throw stale();
        }
        Optional<BigDecimal> before = outcome.paidBeforeFill();
        if (before.isPresent()) {
            billService.unfillTransaction(
                    actorId,
                    transactionId,
                    outcome.billId().orElseThrow(),
                    outcome.dueDate().orElseThrow(),
                    before.get());
        } else {
            planLinks.detach(actorId, transactionId);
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
        boolean offered =
                choices(
                                outcome,
                                row,
                                decider.names(householdId),
                                billsOf(householdId),
                                new OpenDates(actorId, householdId))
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

    /**
     * Home's line was dismissed: these marks were seen.
     *
     * @throws NotFoundException when any id is not one of this household's items, so another
     *     household's is indistinguishable from one that never existed; nothing is changed then
     */
    @Transactional
    public void reviewed(UUID actorId, List<UUID> ids) {
        UUID householdId = memberships.requireWriteAccess(actorId).household().id();
        if (ids.isEmpty()) {
            return;
        }
        List<BillMatchOutcome> found = outcomes.findAllByIds(householdId, ids);
        if (found.size() != new HashSet<>(ids).size()) {
            throw new NotFoundException("no such item");
        }
        for (BillMatchOutcome outcome : found) {
            outcome.reviewed(clock.instant());
            outcomes.saveAndFlush(outcome);
        }
    }

    /** The question's choices, worked out now, so a bill paid since is never offered. */
    private List<Choice> choices(
            BillMatchOutcome outcome,
            BillMatchLedger.Row row,
            Names names,
            Map<UUID, Bill> billsById,
            OpenDates open) {
        List<UUID> candidates = new ArrayList<>();
        if (outcome.reason().orElse(null) == AskReason.SEVERAL_BILLS) {
            candidates.addAll(names.billsFor(row.payeeName(), row.accountId()));
        } else {
            outcome.billId().ifPresent(candidates::add);
        }
        List<Choice> choices = new ArrayList<>();
        for (UUID billId : candidates) {
            Bill bill = billsById.get(billId);
            if (bill == null || !bill.isActive()) {
                continue;
            }
            List<OpenDate> dates = open.of(billId, row.date());
            Optional<OpenDate> target = StatementMatch.choiceFor(dates, row.date());
            OpenDate range = target.orElse(dates.isEmpty() ? null : dates.getFirst());
            // The terms in force on the row's day (ADR-0056), never the bill's mirror columns.
            BillTerms terms = open.terms().inForce(billId, row.date());
            choices.add(
                    new Choice(
                            billId,
                            bill.name(),
                            target.map(OpenDate::dueDate).orElse(null),
                            range == null ? terms.expectedAmount() : range.low(),
                            range == null ? terms.expectedAmount() : range.high(),
                            terms.amountVaries()));
            if (choices.size() == MAXIMUM_CHOICES) {
                break;
            }
        }
        return choices;
    }

    private Map<UUID, Bill> billsOf(UUID householdId) {
        Map<UUID, Bill> found = new HashMap<>();
        for (Bill bill : bills.findAllForHousehold(householdId, true)) {
            found.put(bill.id(), bill);
        }
        return found;
    }

    /**
     * Whether the row is still the payment the mark made: the occurrence it pays is the mark's bill
     * and due date, and, for a mark that did not fill a "Paid, no transaction" one, still the
     * inferred link ({@code AUTO_MATCHED}), not one a person made since.
     */
    private boolean stillPays(UUID householdId, BillMatchOutcome outcome) {
        UUID billId = outcome.billId().orElse(null);
        LocalDate dueDate = outcome.dueDate().orElse(null);
        return occurrences
                .findByTransaction(householdId, outcome.transactionId())
                .filter(found -> found.billId().equals(billId))
                .filter(found -> found.dueDate().equals(dueDate))
                .filter(
                        found ->
                                outcome.paidBeforeFill().isPresent()
                                        || found.statusSource() == StatusSource.AUTO_MATCHED)
                .isPresent();
    }

    /** Each bill's unpaid dates around a date, reading each month's bills once per request. */
    private final class OpenDates {

        private final UUID actorId;
        private final UUID householdId;
        private final Map<LocalDate, List<OpenBillOccurrences.Open>> byDate = new HashMap<>();
        private final Map<YearMonth, BillsForPeriod> months = new HashMap<>();
        private BillTermsTimeline timeline;

        OpenDates(UUID actorId, UUID householdId) {
            this.actorId = actorId;
            this.householdId = householdId;
        }

        List<OpenDate> of(UUID billId, LocalDate date) {
            List<OpenBillOccurrences.Open> found =
                    byDate.computeIfAbsent(
                            date, day -> openBills.around(actorId, householdId, day, 1, months));
            return BillMatchDecider.datesOf(found, billId);
        }

        /** Every bill's terms, read once per request (BillTermsHistoryService, ADR-0056). */
        BillTermsTimeline terms() {
            if (timeline == null) {
                timeline = billTerms.timeline(householdId);
            }
            return timeline;
        }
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
