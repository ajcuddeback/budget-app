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
import com.budgetowl.billmatch.domain.ExtraCount;
import com.budgetowl.billmatch.domain.StatementMatch;
import com.budgetowl.billmatch.domain.StatementMatch.Names;
import com.budgetowl.billmatch.domain.StatementMatch.OpenDate;
import com.budgetowl.billmatch.persistence.BillMatchLedger;
import com.budgetowl.billmatch.persistence.BillMatchOutcomeRepository;
import com.budgetowl.common.ConflictException;
import com.budgetowl.common.ErrorCode;
import com.budgetowl.common.NotFoundException;
import com.budgetowl.debt.domain.Debt;
import com.budgetowl.debt.service.PlannedExtraService;
import com.budgetowl.household.domain.Household;
import com.budgetowl.household.domain.HouseholdMember;
import com.budgetowl.household.service.MembershipService;
import com.budgetowl.planlink.service.OpenBillOccurrences;
import com.budgetowl.planlink.service.PlanLinkService;
import com.budgetowl.planlink.service.PlanLinkViews;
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
 * debt, the planned extra a Yes counts toward, and the bill. The item is read once unlocked only to
 * learn which row to lock first.
 */
@Service
public class BillMatchInbox {

    private static final Logger log = LoggerFactory.getLogger(BillMatchInbox.class);

    /** The most of each listed. A Needs you list longer than this is cut, and says how long. */
    static final int MAXIMUM_LISTED = 50;

    /** At most two bills are offered for a name several bills share. */
    static final int MAXIMUM_CHOICES = 2;

    /** One month's planned extras, read in one page: a household holds at most 600 in all. */
    private static final int MAXIMUM_PLANNED_READ = 200;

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
            List<Choice> choices,
            CountExtra countExtra) {

        @Override
        public String toString() {
            return "Ask[" + id + "]";
        }
    }

    /**
     * The extra an out-of-range payment of a debt's bill could count toward (#170): "Count the
     * extra $X toward December's planned extra?". Null on every other question.
     *
     * @param amount what of the payment counts toward the planned extra: what it paid beyond the
     *     scheduled amount, capped at what is left
     */
    public record CountExtra(
            UUID plannedExtraId, YearMonth month, BigDecimal amount, UUID debtId, String debtName) {

        @Override
        public String toString() {
            return "CountExtra[" + plannedExtraId + "]";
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
    private final PlannedExtraService plannedExtras;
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
            PlannedExtraService plannedExtras,
            BillTermsHistoryService billTerms,
            Clock clock) {
        this.plannedExtras = plannedExtras;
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
     * How many questions {@link #list} counts in {@code asksTotal}, by the same query, without
     * building them: "Needs you"'s summary (0.9.0). Any member.
     */
    @Transactional(readOnly = true)
    public int askCount(UUID actorId) {
        UUID householdId = memberships.requireMembership(actorId).household().id();
        return (int) Math.min(Integer.MAX_VALUE, outcomes.countOpenAsks(householdId));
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
        Extras extras = new Extras(actorId, household);
        List<Ask> asks = new ArrayList<>();
        for (BillMatchOutcome outcome : askedRows) {
            BillMatchLedger.Row row = rows.get(outcome.transactionId());
            if (row == null) {
                continue;
            }
            List<Choice> choices = choices(outcome, row, names, billsById, open);
            asks.add(
                    new Ask(
                            outcome.id(),
                            outcome.reason().orElse(null),
                            row.transactionId(),
                            row.date(),
                            row.amount().abs(),
                            row.payeeName(),
                            row.accountName(),
                            choices,
                            countExtra(outcome, row, choices, open, extras)));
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
        markPaid(actorId, id, billId, dueDate, null);
    }

    /**
     * Mark paid, answering "Count the extra $X toward {Month}'s planned extra?" when {@code
     * countExtra} is set (#170). Either answer marks the bill paid with the row and records the
     * debt payment at the row's whole amount, linked to the row, writing no transaction; {@code
     * true} also counts the question's {@code X} toward the planned extra, {@code false} does not.
     * Null is the plain Mark paid, exactly as before.
     *
     * @throws ConflictException {@code conflict} when the question no longer offers it: the bill or
     *     date changed, or (with {@code countExtra}) the planned extra is gone or has nothing left
     */
    @Transactional
    public void markPaid(
            UUID actorId, UUID id, UUID billId, LocalDate dueDate, Boolean countExtra) {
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
        OpenDates open = new OpenDates(actorId, householdId);
        List<Choice> choices =
                choices(outcome, row, decider.names(householdId), billsOf(householdId), open);
        boolean offered =
                choices.stream()
                        .anyMatch(
                                choice ->
                                        choice.billId().equals(billId)
                                                && dueDate.equals(choice.dueDate()));
        if (!offered) {
            throw stale();
        }
        if (countExtra == null) {
            // In range: the payment on the debt behind the bill is logged when that is certain,
            // as the matcher logs it for a row it marks itself (#176).
            // Decided under the debt's lock, inside the attach (#176 review, M2).
            planLinks.attachToBillPayingWhenCertain(
                    actorId, outcome.transactionId(), billId, dueDate);
        } else {
            // Worked out again now, under the row's and the item's locks: what the person was
            // shown may have been paid or deleted since. The planned extra's own lock, taken when
            // the payment links to it, is where its sum is checked.
            CountExtra offer =
                    countExtra(
                            outcome,
                            row,
                            choices,
                            open,
                            new Extras(
                                    actorId, memberships.requireWriteAccess(actorId).household()));
            if (offer == null || !billId.equals(choices.getFirst().billId())) {
                throw stale();
            }
            PlanLinkViews.Attached attached =
                    planLinks.attachToBill(
                            actorId,
                            outcome.transactionId(),
                            billId,
                            dueDate,
                            false,
                            true,
                            countExtra
                                    ? new PlanLinkService.PlannedExtraPart(
                                            offer.plannedExtraId(), offer.amount())
                                    : null);
            if (!attached.debtPaymentRecorded()) {
                // A payment already answered the date, so nothing would count toward the extra:
                // nothing is written, and the question is asked again.
                throw stale();
            }
        }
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

    /**
     * The "Count the extra" offer for a question (#170), or null for the usual one: an out-of-range
     * question about one bill, with a date to mark, that pays a debt in the plan (not a card's),
     * the row above the top of the range, and a planned extra for that debt in the row's month with
     * something left.
     */
    private CountExtra countExtra(
            BillMatchOutcome outcome,
            BillMatchLedger.Row row,
            List<Choice> choices,
            OpenDates open,
            Extras extras) {
        if (outcome.reason().orElse(null) != AskReason.OUT_OF_RANGE
                || choices.size() != 1
                || choices.getFirst().dueDate() == null) {
            return null;
        }
        Choice choice = choices.getFirst();
        Debt debt = extras.debtOf(choice.billId());
        if (debt == null) {
            return null;
        }
        OpenDate date =
                StatementMatch.choiceFor(open.of(choice.billId(), row.date()), row.date())
                        .filter(found -> found.dueDate().equals(choice.dueDate()))
                        .orElse(null);
        if (date == null
                || planLinks.linkedPayment(
                                extras.actorId,
                                debt.id(),
                                choice.billId(),
                                choice.dueDate(),
                                row.date(),
                                outcome.transactionId(),
                                row.amount())
                        != PlanLinkService.LinkedPayment.PAY) {
            // The loan has, or may have, this real payment (ADR-0086, decision 10): nothing would
            // count toward the extra, so plain Mark paid is offered (it holds and asks when that
            // is unclear), never a question that stays stale.
            return null;
        }
        YearMonth month = YearMonth.from(row.date());
        return ExtraCount.offer(row.amount().abs(), date, extras.in(month), debt.id())
                .map(
                        offer ->
                                new CountExtra(
                                        offer.plannedExtraId(),
                                        month,
                                        offer.amount(),
                                        debt.id(),
                                        debt.name()))
                .orElse(null);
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

    /**
     * The debts bills pay and each month's planned extras, read once per request however many
     * questions share them. Only base-currency installment debts in the plan: a card's payments are
     * matched as card payments, never as a bill's.
     */
    private final class Extras {

        private final UUID actorId;
        private final Household household;
        private final Map<UUID, Optional<Debt>> debtOfBill = new HashMap<>();
        private final Map<YearMonth, List<ExtraCount.Planned>> months = new HashMap<>();

        Extras(UUID actorId, Household household) {
            this.actorId = actorId;
            this.household = household;
        }

        Debt debtOf(UUID billId) {
            return debtOfBill
                    .computeIfAbsent(
                            billId,
                            bill ->
                                    planLinks
                                            .debtPaidBy(
                                                    household.id(), bill, household.baseCurrency())
                                            .filter(debt -> !debt.isBalanceFromAccount()))
                    .orElse(null);
        }

        List<ExtraCount.Planned> in(YearMonth month) {
            return months.computeIfAbsent(
                    month,
                    asked ->
                            plannedExtras
                                    .list(actorId, null, asked, null, 0, MAXIMUM_PLANNED_READ)
                                    .content()
                                    .stream()
                                    .map(
                                            view ->
                                                    new ExtraCount.Planned(
                                                            view.id(),
                                                            view.debtId(),
                                                            view.target() == null
                                                                    ? null
                                                                    : view.target().debtId(),
                                                            view.remaining().amount()))
                                    .toList());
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
