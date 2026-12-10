package com.budgetowl.planlink.service;

import com.budgetowl.account.persistence.AccountRepository;
import com.budgetowl.bill.persistence.BillRepository;
import com.budgetowl.checkin.persistence.ChargeRuleRepository;
import com.budgetowl.checkin.service.ChargeDetection;
import com.budgetowl.common.CalendarRange;
import com.budgetowl.common.Money;
import com.budgetowl.common.NotFoundException;
import com.budgetowl.household.domain.Household;
import com.budgetowl.household.service.MembershipService;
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
import com.budgetowl.planlink.service.PlanLinkViews.SuggestedBy;
import com.budgetowl.planlink.service.PlanLinkViews.TransactionPick;
import com.budgetowl.planlink.service.PlanLinkViews.TransactionPicks;
import com.budgetowl.transaction.domain.Transaction;
import com.budgetowl.transaction.persistence.TransactionRepository;
import java.math.BigDecimal;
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
 * <p><b>The suggestion</b> is at most one candidate, and the person always decides:
 *
 * <ol>
 *   <li>a charge rule for this payee and account maps to a bill, and the charge is that bill's
 *       nearest unpaid occurrence's expected amount (exact, or within the tolerance of a bill that
 *       varies) — {@code RULE_MATCH};
 *   <li>else exactly one bill's nearest unpaid occurrence matches the amount on its own — {@code
 *       AMOUNT_MATCH}. A monthly bill counts once, not once per month in the window.
 * </ol>
 *
 * <p>For money in, the paycheck equivalent of the second rule: exactly one source's nearest
 * unreceived paycheck whose planned amount fits the deposit.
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
            PayeeRepository payees) {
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
    }

    /**
     * The transactions that could have paid this bill's occurrence: money out, in the household's
     * currency, owned by nothing (the What's left test), within {@link #PICK_DAYS} days either side
     * of the due date, nearest first, at most {@link #MAXIMUM}. The occurrence need not exist yet.
     * Any member may read.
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
        bills.findByIdAndHouseholdId(billId, householdId)
                .orElseThrow(() -> new NotFoundException("no such bill"));
        if (accountId != null
                && accounts.findByIdAndHouseholdId(accountId, householdId).isEmpty()) {
            throw new NotFoundException("no such account");
        }
        String currency = household.baseCurrency().getCurrencyCode();
        PageRequest page = PageRequest.of(0, MAXIMUM + 1);
        List<Transaction> found = new ArrayList<>();
        found.addAll(
                links.unownedOutflowsFrom(
                        householdId,
                        currency,
                        accountId,
                        dueDate,
                        dueDate.plusDays(PICK_DAYS),
                        page));
        found.addAll(
                links.unownedOutflowsBefore(
                        householdId,
                        currency,
                        accountId,
                        dueDate.minusDays(PICK_DAYS),
                        dueDate.minusDays(1),
                        page));
        found.sort(
                Comparator.comparingLong(
                                (Transaction each) ->
                                        Math.abs(ChronoUnit.DAYS.between(each.date(), dueDate)))
                        .thenComparing(Transaction::date)
                        .thenComparing(Transaction::id));
        boolean truncated = found.size() > MAXIMUM;
        List<Transaction> shown = truncated ? found.subList(0, MAXIMUM) : found;

        Map<UUID, String> accountNames = new HashMap<>();
        Set<UUID> accountIds = new HashSet<>();
        Set<UUID> payeeIds = new HashSet<>();
        for (Transaction each : shown) {
            accountIds.add(each.accountId());
            each.payeeId().ifPresent(payeeIds::add);
        }
        if (!shown.isEmpty()) {
            accounts.findAllByHouseholdIdAndIdIn(householdId, accountIds)
                    .forEach(account -> accountNames.put(account.id(), account.name()));
        }
        Map<UUID, String> payeeNames = new HashMap<>();
        if (!payeeIds.isEmpty()) {
            payees.findAllByHouseholdIdAndIdIn(householdId, payeeIds)
                    .forEach(payee -> payeeNames.put(payee.id(), payee.name()));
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
                            (int) ChronoUnit.DAYS.between(dueDate, each.date())));
        }
        return new TransactionPicks(currency, List.copyOf(picks), truncated);
    }

    @Transactional(readOnly = true)
    public Candidates candidates(UUID actorId, UUID transactionId) {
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
        return transaction.amount().signum() < 0
                ? forBills(actorId, household, transaction, currency)
                : forIncome(actorId, transaction, currency);
    }

    private Candidates forBills(
            UUID actorId, Household household, Transaction transaction, String currency) {
        BigDecimal charge = transaction.amount().negate();
        List<Open> open =
                openBills.around(actorId, household.id(), transaction.date(), MONTHS_EACH_SIDE);

        // The debts a payment can be recorded on, each looked up once.
        Map<UUID, String> debtNames = new HashMap<>();
        for (Open each : open) {
            if (each.debtId() != null && !debtNames.containsKey(each.debtId())) {
                debtNames.put(
                        each.debtId(),
                        debts.inPlan(household.id(), each.debtId(), household.baseCurrency())
                                .map(debt -> debt.name())
                                .orElse(null));
            }
        }
        List<BillCandidate> all = new ArrayList<>(open.size());
        Map<UUID, BillCandidate> nearestOfBill = new LinkedHashMap<>();
        for (Open each : open) {
            boolean matches =
                    ChargeDetection.withinTolerance(
                            charge, each.expected().amount(), each.tolerance());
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
                            debtNames.get(each.debtId()) == null ? null : each.debtId(),
                            debtNames.get(each.debtId()));
            all.add(candidate);
            nearestOfBill.putIfAbsent(each.billId(), candidate);
        }

        BillCandidate suggested = null;
        SuggestedBy by = null;
        UUID ruleBill =
                transaction.payeeId().isEmpty()
                        ? null
                        : chargeRules
                                .findForPair(
                                        household.id(),
                                        transaction.payeeId().get(),
                                        transaction.accountId())
                                .map(rule -> rule.billId())
                                .orElse(null);
        BillCandidate ruled = ruleBill == null ? null : nearestOfBill.get(ruleBill);
        if (ruled != null && ruled.amountMatches()) {
            suggested = ruled;
            by = SuggestedBy.RULE_MATCH;
        } else {
            List<BillCandidate> matching =
                    nearestOfBill.values().stream().filter(BillCandidate::amountMatches).toList();
            if (matching.size() == 1) {
                suggested = matching.getFirst();
                by = SuggestedBy.AMOUNT_MATCH;
            }
        }

        List<BillCandidate> listed = new ArrayList<>(all.size());
        for (BillCandidate each : all) {
            if (suggested != null && each == suggested) {
                // First, so the cap below can never cut the suggestion.
                listed.addFirst(each.suggestedBecause(by));
            } else {
                listed.add(each);
            }
        }
        boolean truncated = listed.size() > MAXIMUM;
        return new Candidates(
                transaction.id(),
                Kind.BILL,
                null,
                currency,
                List.copyOf(truncated ? listed.subList(0, MAXIMUM) : listed),
                List.of(),
                truncated);
    }

    private Candidates forIncome(UUID actorId, Transaction transaction, String currency) {
        BigDecimal deposit = transaction.amount();
        YearMonth month = YearMonth.from(transaction.date());
        List<IncomeCandidate> all = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (int offset = -MONTHS_EACH_SIDE; offset <= MONTHS_EACH_SIDE; offset++) {
            for (IncomeView source :
                    income.list(actorId, month.plusMonths(offset), false).sources()) {
                if (!source.active()) {
                    continue;
                }
                for (PaycheckView paycheck : source.paychecks()) {
                    if (paycheck.received() || !seen.add(source.id() + "@" + paycheck.payDate())) {
                        continue;
                    }
                    BigDecimal low = paycheck.plannedAmount().amount();
                    BigDecimal high =
                            source.maxAmount() == null ? low : source.maxAmount().amount();
                    boolean matches = deposit.compareTo(low) >= 0 && deposit.compareTo(high) <= 0;
                    all.add(
                            new IncomeCandidate(
                                    source.id(),
                                    source.name(),
                                    paycheck.payDate(),
                                    paycheck.plannedAmount(),
                                    matches,
                                    null));
                }
            }
        }
        all.sort(
                Comparator.comparingLong(
                                (IncomeCandidate each) ->
                                        Math.abs(
                                                ChronoUnit.DAYS.between(
                                                        each.payDate(), transaction.date())))
                        .thenComparing(IncomeCandidate::payDate)
                        .thenComparing(each -> each.incomeSourceName().toLowerCase())
                        .thenComparing(IncomeCandidate::incomeSourceId));

        Map<UUID, IncomeCandidate> nearestOfSource = new LinkedHashMap<>();
        for (IncomeCandidate each : all) {
            nearestOfSource.putIfAbsent(each.incomeSourceId(), each);
        }
        List<IncomeCandidate> matching =
                nearestOfSource.values().stream().filter(IncomeCandidate::amountMatches).toList();
        IncomeCandidate suggested = matching.size() == 1 ? matching.getFirst() : null;

        List<IncomeCandidate> listed = new ArrayList<>(all.size());
        for (IncomeCandidate each : all) {
            if (each == suggested) {
                listed.addFirst(each.suggestedBecause(SuggestedBy.AMOUNT_MATCH));
            } else {
                listed.add(each);
            }
        }
        boolean truncated = listed.size() > MAXIMUM;
        return new Candidates(
                transaction.id(),
                Kind.INCOME,
                null,
                currency,
                List.of(),
                List.copyOf(truncated ? listed.subList(0, MAXIMUM) : listed),
                truncated);
    }
}
