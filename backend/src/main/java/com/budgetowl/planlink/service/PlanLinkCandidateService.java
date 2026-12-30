package com.budgetowl.planlink.service;

import com.budgetowl.account.persistence.AccountRepository;
import com.budgetowl.bill.domain.Bill;
import com.budgetowl.bill.persistence.BillRepository;
import com.budgetowl.checkin.persistence.ChargeRuleRepository;
import com.budgetowl.checkin.service.ChargeDetection;
import com.budgetowl.common.CalendarRange;
import com.budgetowl.common.Money;
import com.budgetowl.common.NotFoundException;
import com.budgetowl.common.schedule.ScheduleKind;
import com.budgetowl.debt.domain.Debt;
import com.budgetowl.household.domain.Household;
import com.budgetowl.household.service.MembershipService;
import com.budgetowl.income.domain.IncomeSource;
import com.budgetowl.income.persistence.IncomeSourceRepository;
import com.budgetowl.income.service.IncomeService;
import com.budgetowl.income.service.IncomeView;
import com.budgetowl.income.service.PaycheckView;
import com.budgetowl.payee.persistence.PayeeRepository;
import com.budgetowl.planlink.persistence.PlanLinkRepository;
import com.budgetowl.planlink.service.OpenBillOccurrences.Open;
import com.budgetowl.planlink.service.PlanLinkViews.BillCandidate;
import com.budgetowl.planlink.service.PlanLinkViews.Candidates;
import com.budgetowl.planlink.service.PlanLinkViews.IncomeCandidate;
import com.budgetowl.planlink.service.PlanLinkViews.Kind;
import com.budgetowl.planlink.service.PlanLinkViews.Reason;
import com.budgetowl.planlink.service.PlanLinkViews.ReceivedPaycheck;
import com.budgetowl.planlink.service.PlanLinkViews.SuggestedBy;
import com.budgetowl.planlink.service.PlanLinkViews.TransactionPick;
import com.budgetowl.planlink.service.PlanLinkViews.TransactionPicks;
import com.budgetowl.transaction.domain.Transaction;
import com.budgetowl.transaction.persistence.TransactionRepository;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Which unpaid bill occurrence or expected paycheck a transaction could settle (#112).
 *
 * <p><b>Window.</b> The transaction's month and the month on either side: a rent paid on the 30th
 * is due on the 1st, and a bill paid early is due next month. Only unpaid ones are offered, nearest
 * due date first; the list is capped at {@link #MAXIMUM} and says when it was cut.
 *
 * <p><b>The suggestion</b> is at most one candidate, and the person always decides. Never on the
 * amount alone (#115):
 *
 * <ol>
 *   <li>a charge rule for this payee and account maps to a bill, and the charge is that bill's
 *       nearest unpaid occurrence's expected amount (exact, or within the tolerance of a bill that
 *       varies) — {@code RULE_MATCH};
 *   <li>else exactly one of the household's active bills that has not ended is named like the payee
 *       ({@link NameMatch#onlyNamed}), and it has an occurrence in the window — {@code NAME_MATCH}.
 *       The pickers from a bill's or paycheck's side ask the same question.
 * </ol>
 *
 * <p>For money in, only the second: exactly one active source named like the payee. An occurrence
 * that is paid with no transaction is a candidate too (#115). The same code serves the entry form
 * before the transaction exists ({@link PlanLinkFormService}), which narrows the window to a week.
 *
 * <p>Any member may read, a {@code VIEWER} included; another household's transaction is a 404.
 */
@Service
public class PlanLinkCandidateService {

    /** The most candidates returned. */
    public static final int MAXIMUM = 50;

    /** The month of the transaction and this many on either side. */
    static final int MONTHS_EACH_SIDE = 1;

    /** The picker's window: this many days either side of the due date. */
    public static final int PICK_DAYS = 14;

    /**
     * The wider read a person asks for when nothing near the date is right (0.10.2): this many
     * months either side of the deposit's own, for money in.
     */
    static final int WIDER_MONTHS_EACH_SIDE = 6;

    private final MembershipService memberships;
    private final TransactionRepository transactions;
    private final ChargeRuleRepository chargeRules;
    private final PlanLinkGate gate;
    private final OpenBillOccurrences openBills;
    private final IncomeService income;
    private final PlanLinkDebts debts;
    private final PlanLinkRepository links;
    private final BillRepository bills;
    private final AccountRepository accounts;
    private final PayeeRepository payees;
    private final IncomeSourceRepository sources;
    private final RecordedDeposits recordedDeposits;
    private final Clock clock;

    public PlanLinkCandidateService(
            MembershipService memberships,
            TransactionRepository transactions,
            ChargeRuleRepository chargeRules,
            PlanLinkGate gate,
            OpenBillOccurrences openBills,
            IncomeService income,
            PlanLinkDebts debts,
            PlanLinkRepository links,
            BillRepository bills,
            AccountRepository accounts,
            PayeeRepository payees,
            IncomeSourceRepository sources,
            RecordedDeposits recordedDeposits,
            Clock clock) {
        this.memberships = memberships;
        this.transactions = transactions;
        this.chargeRules = chargeRules;
        this.gate = gate;
        this.openBills = openBills;
        this.income = income;
        this.debts = debts;
        this.links = links;
        this.bills = bills;
        this.accounts = accounts;
        this.payees = payees;
        this.sources = sources;
        this.recordedDeposits = recordedDeposits;
        this.clock = clock;
    }

    /**
     * The bills a payee's name is judged against: not retired, and not ended. A bill whose end date
     * has gone by is history, so a new bill with its name is still the only one named so.
     */
    private List<Bill> nameableBills(UUID householdId) {
        LocalDate today = LocalDate.now(clock);
        return bills.findAllForHousehold(householdId, false).stream()
                .filter(bill -> !bill.endedBy(today))
                .toList();
    }

    /** The sources a payee's name is judged against: not retired, and not past an end date. */
    private List<IncomeSource> nameableSources(UUID householdId) {
        LocalDate today = LocalDate.now(clock);
        return sources.findAllForHousehold(householdId, false).stream()
                .filter(source -> source.endDate().map(end -> !end.isBefore(today)).orElse(true))
                .toList();
    }

    /**
     * The transactions that could have paid this bill's occurrence: money out, in the household's
     * currency, owned by nothing (the What's left test), within {@link #PICK_DAYS} days either side
     * of the due date, nearest first, at most {@link #MAXIMUM}. The occurrence need not exist yet.
     * Any member may read.
     *
     * <p>At most one is {@code suggestedBy}, so that Mark paid can offer it before recording a
     * second payment (#115): the nearest a charge rule ties to this bill whose amount fits, else
     * the nearest whose payee is named like this bill and no other. Never on the amount alone.
     *
     * @param accountId narrows to one account, or null for all
     * @throws NotFoundException for a bill or account that is not this household's
     */
    @Transactional(readOnly = true)
    public TransactionPicks transactionsFor(
            UUID actorId, UUID billId, LocalDate dueDate, UUID accountId) {
        Household household = memberships.requireMembership(actorId).household();
        UUID householdId = household.id();
        CalendarRange.within(dueDate, "dueDate");
        // The lookup is the household check: another household's bill is a 404, never a list.
        bills.findByIdAndHouseholdId(billId, householdId)
                .orElseThrow(() -> new NotFoundException("no such bill"));
        requireAccount(householdId, accountId);
        Set<List<UUID>> ruled = new HashSet<>();
        chargeRules
                .findForBills(householdId, List.of(billId))
                .forEach(rule -> ruled.add(List.of(rule.payeeId(), rule.accountId())));
        // The occurrence's amount is needed only to judge a rule, so the plan is read only then.
        Open occurrence =
                ruled.isEmpty()
                        ? null
                        : openBills.around(actorId, householdId, dueDate, 0).stream()
                                .filter(each -> each.billId().equals(billId))
                                .filter(each -> each.dueDate().equals(dueDate))
                                .findFirst()
                                .orElse(null);
        List<Bill> active = nameableBills(householdId);
        Matcher matcher =
                (transaction, payeeName) -> {
                    boolean rule =
                            occurrence != null
                                    && transaction.payeeId().isPresent()
                                    && ruled.contains(
                                            List.of(
                                                    transaction.payeeId().get(),
                                                    transaction.accountId()))
                                    && ChargeDetection.withinTolerance(
                                            transaction.amount().negate(),
                                            occurrence.expected().amount(),
                                            occurrence.tolerance());
                    if (rule) {
                        return SuggestedBy.RULE_MATCH;
                    }
                    Bill named = NameMatch.onlyNamed(payeeName, active, Bill::name);
                    return named != null && named.id().equals(billId)
                            ? SuggestedBy.NAME_MATCH
                            : null;
                };
        Picked picked = picked(household, false, accountId, dueDate, matcher);
        Debt debt =
                debts.promptedFor(householdId, billId, household.baseCurrency())
                        .filter(any -> !debts.paidAndLogged(householdId, billId, dueDate))
                        .orElse(null);
        // Each row's own answer, by the rule its link applies (0.8.2): a payment already on the
        // loan
        // for that real payment starts the box unticked when that row is chosen.
        List<TransactionPick> picks =
                debt == null
                        ? picked.picks()
                        : picked.picks().stream()
                                .map(
                                        pick ->
                                                pick.withExistingPayment(
                                                        debts.existingFor(
                                                                        householdId,
                                                                        debt.id(),
                                                                        billId,
                                                                        dueDate,
                                                                        pick.date(),
                                                                        pick.id(),
                                                                        pick.amount().amount(),
                                                                        household.baseCurrency())
                                                                .orElse(null)))
                                .toList();
        return new TransactionPicks(
                household.baseCurrency().getCurrencyCode(),
                picks,
                picked.truncated(),
                debt != null,
                debt == null
                        ? null
                        : debts.loggedOutsideBills(
                                        householdId, debt.id(), dueDate, household.baseCurrency())
                                .orElse(null));
    }

    /**
     * The deposits that could be this paycheck, for "Use a deposit already recorded" (#115): money
     * in, in the household's currency, owned by nothing, within {@link #PICK_DAYS} days either side
     * of the pay date, nearest first, at most {@link #MAXIMUM}. At most one is suggested: the
     * nearest whose payee is named like this source and no other ({@code NAME_MATCH}); money in has
     * no charge rules. Any member may read.
     *
     * @param accountId narrows to one account, or null for all
     * @throws NotFoundException for a source or account that is not this household's
     */
    @Transactional(readOnly = true)
    public TransactionPicks depositsFor(
            UUID actorId, UUID sourceId, LocalDate payDate, UUID accountId) {
        Household household = memberships.requireMembership(actorId).household();
        UUID householdId = household.id();
        CalendarRange.within(payDate, "payDate");
        // The lookup is the household check: another household's source is a 404.
        sources.findByIdAndHouseholdId(sourceId, householdId)
                .orElseThrow(() -> new NotFoundException("no such income source"));
        requireAccount(householdId, accountId);
        List<IncomeSource> active = nameableSources(householdId);
        Picked picked =
                picked(
                        household,
                        true,
                        accountId,
                        payDate,
                        (transaction, payeeName) -> {
                            IncomeSource named =
                                    NameMatch.onlyNamed(payeeName, active, IncomeSource::name);
                            return named != null && named.id().equals(sourceId)
                                    ? SuggestedBy.NAME_MATCH
                                    : null;
                        });
        return new TransactionPicks(
                household.baseCurrency().getCurrencyCode(),
                picked.picks(),
                picked.truncated(),
                false,
                null);
    }

    /** Why a recorded row could be the plan item asked about, or null when it is no reason. */
    @FunctionalInterface
    private interface Matcher {
        SuggestedBy match(Transaction transaction, String payeeName);
    }

    private record Picked(List<TransactionPick> picks, boolean truncated) {}

    private void requireAccount(UUID householdId, UUID accountId) {
        if (accountId != null
                && accounts.findByIdAndHouseholdId(accountId, householdId).isEmpty()) {
            throw new NotFoundException("no such account");
        }
    }

    /**
     * The unowned rows either side of {@code around}, nearest first and capped, the nearest rule
     * match (else the nearest name match) marked as the one suggestion.
     */
    private Picked picked(
            Household household,
            boolean inflow,
            UUID accountId,
            LocalDate around,
            Matcher matcher) {
        UUID householdId = household.id();
        String currency = household.baseCurrency().getCurrencyCode();
        PageRequest page = PageRequest.of(0, MAXIMUM + 1);
        List<Transaction> found = new ArrayList<>();
        found.addAll(
                links.unownedFrom(
                        householdId,
                        inflow,
                        currency,
                        accountId,
                        around,
                        around.plusDays(PICK_DAYS),
                        page));
        found.addAll(
                links.unownedBefore(
                        householdId,
                        inflow,
                        currency,
                        accountId,
                        around.minusDays(PICK_DAYS),
                        around.minusDays(1),
                        page));
        found.sort(
                Comparator.comparingLong(
                                (Transaction each) ->
                                        Math.abs(ChronoUnit.DAYS.between(each.date(), around)))
                        .thenComparing(Transaction::date)
                        .thenComparing(Transaction::id));
        boolean truncated = found.size() > MAXIMUM;
        List<Transaction> shown = truncated ? found.subList(0, MAXIMUM) : found;

        Set<UUID> accountIds = new HashSet<>();
        Set<UUID> payeeIds = new HashSet<>();
        for (Transaction each : shown) {
            accountIds.add(each.accountId());
            each.payeeId().ifPresent(payeeIds::add);
        }
        Map<UUID, String> accountNames = new HashMap<>();
        if (!shown.isEmpty()) {
            accounts.findAllByHouseholdIdAndIdIn(householdId, accountIds)
                    .forEach(account -> accountNames.put(account.id(), account.name()));
        }
        Map<UUID, String> payeeNames = new HashMap<>();
        if (!payeeIds.isEmpty()) {
            payees.findAllByHouseholdIdAndIdIn(householdId, payeeIds)
                    .forEach(payee -> payeeNames.put(payee.id(), payee.name()));
        }
        Transaction suggested = null;
        SuggestedBy by = null;
        for (Transaction each : shown) {
            SuggestedBy reason =
                    matcher.match(each, each.payeeId().map(payeeNames::get).orElse(null));
            if (reason == SuggestedBy.RULE_MATCH) {
                suggested = each;
                by = reason;
                break;
            }
            if (reason != null && suggested == null) {
                suggested = each;
                by = reason;
            }
        }
        List<TransactionPick> picks = new ArrayList<>(shown.size());
        for (Transaction each : shown) {
            picks.add(
                    new TransactionPick(
                            each.id(),
                            each.accountId(),
                            accountNames.get(each.accountId()),
                            each.date(),
                            Money.of(each.amount(), household.baseCurrency()),
                            each.payeeId().map(payeeNames::get).orElse(null),
                            (int) ChronoUnit.DAYS.between(around, each.date()),
                            each == suggested ? by : null,
                            null));
        }
        return new Picked(List.copyOf(picks), truncated);
    }

    @Transactional(readOnly = true)
    public Candidates candidates(UUID actorId, UUID transactionId) {
        return candidates(actorId, transactionId, false);
    }

    /**
     * {@link #candidates(UUID, UUID)}, or for money in with {@code wider}, every active source's
     * open paychecks over {@link #WIDER_MONTHS_EACH_SIDE} months either side: the way forward when
     * nothing near the date is the one (0.10.2). Money out reads the same either way.
     */
    @Transactional(readOnly = true)
    public Candidates candidates(UUID actorId, UUID transactionId, boolean wider) {
        Household household = memberships.requireMembership(actorId).household();
        Transaction transaction =
                transactions
                        .findByIdAndHouseholdId(transactionId, household.id())
                        .orElseThrow(() -> new NotFoundException("no such transaction"));
        String currency = household.baseCurrency().getCurrencyCode();
        var refusal = gate.refusal(household, transaction);
        if (refusal.isPresent()) {
            return new Candidates(
                    transaction.id(),
                    Kind.NONE,
                    Reason.valueOf(refusal.get().name()),
                    currency,
                    List.of(),
                    List.of(),
                    false);
        }
        String payeeName =
                transaction.payeeId().isEmpty()
                        ? null
                        : payees.findByIdAndHouseholdId(transaction.payeeId().get(), household.id())
                                .map(payee -> payee.name())
                                .orElse(null);
        return transaction.amount().signum() < 0
                ? billCandidates(
                        actorId,
                        household,
                        transaction.id(),
                        transaction.date(),
                        transaction.amount().negate(),
                        transaction.payeeId().orElse(null),
                        payeeName,
                        transaction.accountId(),
                        MONTHS_EACH_SIDE,
                        null)
                : incomeCandidates(
                        actorId,
                        household,
                        transaction.id(),
                        transaction.date(),
                        transaction.amount(),
                        payeeName,
                        wider ? WIDER_MONTHS_EACH_SIDE : MONTHS_EACH_SIDE,
                        null,
                        true,
                        wider);
    }

    /**
     * The unpaid (or paid-without-transaction) occurrences a charge could settle, with at most one
     * suggested, and never on the amount alone (#115): a charge rule for this payee and account
     * whose bill's amount fits ({@code RULE_MATCH}), else the one bill whose name is the payee's
     * ({@code NAME_MATCH}).
     *
     * @param charge the positive amount, or null when it is not known yet (the form before an
     *     amount is typed); only feeds the informational {@code amountMatches}
     * @param payeeId the payee, or null; with {@code accountId} it finds the charge rule
     * @param payeeName the payee's name as stored or typed, or null
     * @param monthsEachSide how many months either side of the date's own are read
     * @param withinDays only occurrences due this many days either side of the date, or null for
     *     everything read
     */
    Candidates billCandidates(
            UUID actorId,
            Household household,
            UUID transactionId,
            LocalDate date,
            BigDecimal charge,
            UUID payeeId,
            String payeeName,
            UUID accountId,
            int monthsEachSide,
            Integer withinDays) {
        String currency = household.baseCurrency().getCurrencyCode();
        List<Open> open =
                openBills.around(actorId, household.id(), date, monthsEachSide).stream()
                        .filter(each -> withinDays == null || each.gapDays() <= withinDays)
                        .toList();

        // The debts a payment can be recorded on, each looked up once.
        Map<UUID, String> debtNames = new HashMap<>();
        for (Open each : open) {
            if (each.debtId() != null && !debtNames.containsKey(each.debtId())) {
                debtNames.put(
                        each.debtId(),
                        // Only where the box applies (L6): never a card's, which Pay a card pays.
                        debts.prompted(household.id(), each.debtId(), household.baseCurrency())
                                .map(debt -> debt.name())
                                .orElse(null));
            }
        }
        List<BillCandidate> all = new ArrayList<>(open.size());
        Map<UUID, BillCandidate> nearestOfBill = new LinkedHashMap<>();
        for (Open each : open) {
            boolean matches =
                    charge != null
                            && ChargeDetection.withinTolerance(
                                    charge, each.expected().amount(), each.tolerance());
            // A paid occurrence whose tick logged a debt payment is not asked again; one with none
            // (its recorded transaction was deleted, or nobody ticked the box) is (#113).
            boolean asksDebt =
                    debtNames.get(each.debtId()) != null
                            && !(each.paidWithoutTransaction()
                                    && debts.paidAndLogged(
                                            household.id(), each.billId(), each.dueDate()));
            BillCandidate candidate =
                    new BillCandidate(
                            each.billId(),
                            each.billName(),
                            each.dueDate(),
                            each.expected(),
                            each.tolerance() == null
                                    ? null
                                    : Money.of(each.tolerance(), household.baseCurrency()),
                            each.overdue(),
                            matches,
                            null,
                            asksDebt ? each.debtId() : null,
                            asksDebt ? debtNames.get(each.debtId()) : null,
                            each.paidWithoutTransaction(),
                            // A payment already on the loan for this real payment, near the row
                            // or claiming the date: the box starts unticked with the note (0.8.2).
                            asksDebt
                                    ? debts.existingFor(
                                                    household.id(),
                                                    each.debtId(),
                                                    each.billId(),
                                                    each.dueDate(),
                                                    date,
                                                    transactionId,
                                                    charge,
                                                    household.baseCurrency())
                                            .orElse(null)
                                    : null);
            all.add(candidate);
            nearestOfBill.putIfAbsent(each.billId(), candidate);
        }

        BillCandidate suggested = null;
        SuggestedBy by = null;
        UUID ruleBill =
                payeeId == null || accountId == null
                        ? null
                        : chargeRules
                                .findForPair(household.id(), payeeId, accountId)
                                .map(rule -> rule.billId())
                                .orElse(null);
        BillCandidate ruled = ruleBill == null ? null : nearestOfBill.get(ruleBill);
        if (ruled != null && ruled.amountMatches()) {
            suggested = ruled;
            by = SuggestedBy.RULE_MATCH;
        } else {
            Bill named = NameMatch.onlyNamed(payeeName, nameableBills(household.id()), Bill::name);
            suggested = named == null ? null : nearestOfBill.get(named.id());
            by = suggested == null ? null : SuggestedBy.NAME_MATCH;
        }
        // The account ranks first (0.8.2, two Visible lines on two cards): a bill paid from
        // another account than the row's comes after every other, nearest first within each.
        if (accountId != null) {
            Map<UUID, UUID> paidFrom = new HashMap<>();
            for (Bill bill : bills.findAllForHousehold(household.id(), false)) {
                bill.paidFromAccountId().ifPresent(account -> paidFrom.put(bill.id(), account));
            }
            all.sort(
                    Comparator.comparingInt(
                            (BillCandidate each) -> {
                                UUID account = paidFrom.get(each.billId());
                                return account == null || account.equals(accountId) ? 0 : 1;
                            }));
        }
        List<BillCandidate> listed =
                ordered(
                        all,
                        suggested,
                        by,
                        suggestedFirst(transactionId),
                        BillCandidate::suggestedBecause);
        boolean truncated = all.size() > MAXIMUM;
        return new Candidates(
                transactionId,
                Kind.BILL,
                null,
                currency,
                List.copyOf(listed),
                List.of(),
                truncated);
    }

    /**
     * The unreceived paychecks a deposit could be, suggested only when the payee's name and the
     * source's are the same words and only one active source is (#115). Money in has no charge
     * rules.
     *
     * <p>A paycheck marked received with no deposit behind it is offered too (#116), judged on the
     * amount it was received at; linking fills it in rather than receiving it twice.
     *
     * @param deposit the positive amount, or null when not known yet
     */
    Candidates incomeCandidates(
            UUID actorId,
            Household household,
            UUID transactionId,
            LocalDate date,
            BigDecimal deposit,
            String payeeName,
            int monthsEachSide,
            Integer withinDays) {
        return incomeCandidates(
                actorId,
                household,
                transactionId,
                date,
                deposit,
                payeeName,
                monthsEachSide,
                withinDays,
                false,
                false);
    }

    /**
     * {@link #incomeCandidates(UUID, Household, UUID, LocalDate, BigDecimal, String, int,
     * Integer)}, and for a deposit already in the ledger ({@code offerReplacements}) the paychecks
     * near it that a receipt already recorded a deposit for, which this row may stand in for
     * (0.10.2).
     *
     * <p><b>The amount never keeps a paycheck out</b>: a deposit larger or smaller than planned is
     * offered with {@code amountMatches: false} and its {@code amountDifference}. Linking counts
     * the deposit's own amount as received. An {@code IRREGULAR} source projects no dates, so it
     * offers one paycheck on the deposit's own date, which linking brings into being, as an
     * irregular bill does.
     */
    Candidates incomeCandidates(
            UUID actorId,
            Household household,
            UUID transactionId,
            LocalDate date,
            BigDecimal deposit,
            String payeeName,
            int monthsEachSide,
            Integer withinDays,
            boolean offerReplacements,
            boolean wider) {
        String currency = household.baseCurrency().getCurrencyCode();
        YearMonth month = YearMonth.from(date);
        List<IncomeCandidate> all = new ArrayList<>();
        List<PaycheckView> recorded = new ArrayList<>();
        Map<UUID, IncomeView> sourceNames = new HashMap<>();
        Set<String> seen = new HashSet<>();
        for (int offset = -monthsEachSide; offset <= monthsEachSide; offset++) {
            for (IncomeView source :
                    income.list(actorId, month.plusMonths(offset), false).sources()) {
                if (!source.active()) {
                    continue;
                }
                sourceNames.put(source.id(), source);
                if (offset == 0 && irregularIsOpenOn(source, date)) {
                    seen.add(source.id() + "@" + date);
                    all.add(
                            incomeCandidate(
                                    source, date, source.amount(), false, deposit, household));
                }
                for (PaycheckView paycheck : source.paychecks()) {
                    if (paycheck.received()
                            && paycheck.recordedTransaction()
                            && paycheck.transactionId() != null
                            // The swap's own window, one rule for the list and the write.
                            && RecordedDeposits.withinWindow(paycheck.payDate(), date)) {
                        recorded.add(paycheck);
                    }
                    if ((paycheck.received() && !paycheck.receivedWithoutDeposit())
                            || (withinDays != null
                                    && Math.abs(ChronoUnit.DAYS.between(paycheck.payDate(), date))
                                            > withinDays)
                            || !seen.add(source.id() + "@" + paycheck.payDate())) {
                        continue;
                    }
                    boolean filling = paycheck.receivedWithoutDeposit();
                    Money expected = filling ? paycheck.receivedAmount() : paycheck.plannedAmount();
                    all.add(
                            incomeCandidate(
                                    source,
                                    paycheck.payDate(),
                                    expected,
                                    filling,
                                    deposit,
                                    household));
                }
            }
        }
        all.sort(
                Comparator.comparingLong(
                                (IncomeCandidate each) ->
                                        Math.abs(ChronoUnit.DAYS.between(each.payDate(), date)))
                        .thenComparing(IncomeCandidate::payDate)
                        .thenComparing(each -> each.incomeSourceName().toLowerCase())
                        .thenComparing(IncomeCandidate::incomeSourceId));

        IncomeSource named =
                NameMatch.onlyNamed(payeeName, nameableSources(household.id()), IncomeSource::name);
        IncomeCandidate suggested =
                named == null
                        ? null
                        : all.stream()
                                .filter(each -> each.incomeSourceId().equals(named.id()))
                                .findFirst()
                                .orElse(null);
        List<IncomeCandidate> listed =
                ordered(
                        all,
                        suggested,
                        SuggestedBy.NAME_MATCH,
                        suggestedFirst(transactionId),
                        IncomeCandidate::suggestedBecause);
        boolean truncated = all.size() > MAXIMUM;
        return new Candidates(
                transactionId,
                Kind.INCOME,
                null,
                currency,
                List.of(),
                List.copyOf(listed),
                truncated,
                offerReplacements ? received(household, recorded, sourceNames, date) : List.of(),
                wider);
    }

    /**
     * One open paycheck as a candidate. The plan figure (up to {@code maxAmount} for ranged pay)
     * contains the deposit, or the difference says by how much it does not.
     */
    private static IncomeCandidate incomeCandidate(
            IncomeView source,
            LocalDate payDate,
            Money expected,
            boolean filling,
            BigDecimal deposit,
            Household household) {
        BigDecimal low = expected.amount();
        BigDecimal high = filling || source.maxAmount() == null ? low : source.maxAmount().amount();
        boolean matches =
                deposit != null && deposit.compareTo(low) >= 0 && deposit.compareTo(high) <= 0;
        BigDecimal difference =
                deposit == null || matches
                        ? null
                        : deposit.compareTo(low) < 0
                                ? deposit.subtract(low)
                                : deposit.subtract(high);
        return new IncomeCandidate(
                source.id(),
                source.name(),
                payDate,
                expected,
                matches,
                null,
                filling,
                difference == null ? null : Money.of(difference, household.baseCurrency()));
    }

    /**
     * An irregular source projects nothing, so it is offered on the deposit's own date while it is
     * running then and nothing is received on that date yet.
     */
    private static boolean irregularIsOpenOn(IncomeView source, LocalDate date) {
        return source.recurrence().kind() == ScheduleKind.IRREGULAR
                && (source.startDate() == null || !date.isBefore(source.startDate()))
                && (source.endDate() == null || !date.isAfter(source.endDate()))
                && source.paychecks().stream().noneMatch(each -> each.payDate().equals(date));
    }

    /**
     * The paychecks whose receipt recorded its own deposit, nearest the date first, each saying
     * whether that deposit may give way to this row ({@link RecordedDeposits}).
     */
    private List<ReceivedPaycheck> received(
            Household household,
            List<PaycheckView> recorded,
            Map<UUID, IncomeView> sourceNames,
            LocalDate date) {
        if (recorded.isEmpty()) {
            return List.of();
        }
        Set<String> seen = new HashSet<>();
        List<PaycheckView> unique = new ArrayList<>();
        for (PaycheckView each : recorded) {
            if (seen.add(each.incomeSourceId() + "@" + each.payDate())) {
                unique.add(each);
            }
        }
        unique.sort(
                Comparator.comparingLong(
                                (PaycheckView each) ->
                                        Math.abs(ChronoUnit.DAYS.between(each.payDate(), date)))
                        .thenComparing(PaycheckView::payDate));
        List<PaycheckView> shown = unique.size() > MAXIMUM ? unique.subList(0, MAXIMUM) : unique;
        Map<UUID, Transaction> deposits = new HashMap<>();
        Set<UUID> accountIds = new HashSet<>();
        for (PaycheckView each : shown) {
            transactions
                    .findByIdAndHouseholdId(each.transactionId(), household.id())
                    .ifPresent(
                            row -> {
                                deposits.put(row.id(), row);
                                accountIds.add(row.accountId());
                            });
        }
        Map<UUID, String> accountNames = new HashMap<>();
        if (!accountIds.isEmpty()) {
            accounts.findAllByHouseholdIdAndIdIn(household.id(), accountIds)
                    .forEach(account -> accountNames.put(account.id(), account.name()));
        }
        List<ReceivedPaycheck> listed = new ArrayList<>(shown.size());
        for (PaycheckView each : shown) {
            Transaction deposit = deposits.get(each.transactionId());
            if (deposit == null) {
                continue;
            }
            IncomeView source = sourceNames.get(each.incomeSourceId());
            listed.add(
                    new ReceivedPaycheck(
                            each.incomeSourceId(),
                            source.name(),
                            each.payDate(),
                            each.receivedAmount(),
                            deposit.id(),
                            deposit.date(),
                            accountNames.get(deposit.accountId()),
                            recordedDeposits
                                    .refusal(
                                            household.id(),
                                            deposit,
                                            each.payDate(),
                                            source.name(),
                                            source.accountId())
                                    .orElse(null)));
        }
        return List.copyOf(listed);
    }

    /**
     * An existing transaction's candidates list the suggestion first (as they always have); the
     * form's, which has no transaction yet, is strictly nearest first and only flags it (#115).
     */
    private static boolean suggestedFirst(UUID transactionId) {
        return transactionId != null;
    }

    /**
     * The list in its final order, capped at {@link #MAXIMUM}, with the suggestion marked and never
     * cut by the cap (a client that pre-fills it must find it in the list it was given).
     */
    private static <T> List<T> ordered(
            List<T> nearestFirst,
            T suggested,
            SuggestedBy by,
            boolean suggestionFirst,
            java.util.function.BiFunction<T, SuggestedBy, T> mark) {
        List<T> listed = new ArrayList<>(nearestFirst.size());
        T marked = null;
        for (T each : nearestFirst) {
            if (suggested != null && each == suggested) {
                marked = mark.apply(each, by);
                if (suggestionFirst) {
                    listed.addFirst(marked);
                } else {
                    listed.add(marked);
                }
            } else {
                listed.add(each);
            }
        }
        if (listed.size() <= MAXIMUM) {
            return listed;
        }
        List<T> capped = new ArrayList<>(listed.subList(0, MAXIMUM));
        boolean kept = false;
        for (T each : capped) {
            kept |= each == marked;
        }
        if (marked != null && !kept) {
            capped.set(MAXIMUM - 1, marked);
        }
        return capped;
    }
}
