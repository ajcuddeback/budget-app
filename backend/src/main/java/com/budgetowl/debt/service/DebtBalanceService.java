package com.budgetowl.debt.service;

import com.budgetowl.account.domain.Account;
import com.budgetowl.account.persistence.AccountRepository;
import com.budgetowl.bill.domain.Bill;
import com.budgetowl.bill.persistence.BillRepository;
import com.budgetowl.bill.service.BillTermsHistoryService;
import com.budgetowl.bill.service.BillTermsTimeline;
import com.budgetowl.common.Money;
import com.budgetowl.debt.domain.BalanceSource;
import com.budgetowl.debt.domain.Debt;
import com.budgetowl.debt.domain.DebtTermsRow;
import com.budgetowl.debt.persistence.DebtAnchorRepository;
import com.budgetowl.debt.persistence.DebtPaymentRepository;
import com.budgetowl.debt.persistence.DebtRepository;
import com.budgetowl.debt.persistence.MonthInterestRow;
import com.budgetowl.debt.persistence.PaidMonth;
import com.budgetowl.debt.persistence.PaymentActivity;
import com.budgetowl.debt.persistence.PaymentFact;
import com.budgetowl.debt.persistence.PrincipalSinceAnchor;
import com.budgetowl.household.persistence.HouseholdRepository;
import com.budgetowl.transaction.persistence.CardLedger;
import com.budgetowl.transaction.persistence.TransactionRepository;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Currency;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * What each debt is actually worth today, and at what rate.
 *
 * <p>The one place either figure is derived. Every screen, the payoff ladder and the Bills &amp;
 * Income summary read their balances through here, so there is a single definition of "what is
 * owed" — a second derivation would be a second answer, and the two would differ exactly when it
 * mattered.
 *
 * <p><b>Three figures, in this order, and the order is forced:</b>
 *
 * <ol>
 *   <li><b>The anchored balance</b> — {@code anchorBalance − Σ principal} over the payments on or
 *       after the anchor date. The anchor is the figure as at the <em>start</em> of its date, so a
 *       payment made on that date applies to it; {@code
 *       DebtPaymentRepository.principalPaidSinceAnchor} is where the two exclusions that make that
 *       exact are written out. One query for the whole household, not one per debt.
 *   <li><b>The rate</b> — the entered one, or solved from the entered payment and horizon
 *       <em>against the anchored balance</em>. It has to be this balance: estimation needs a rate
 *       and solving a rate needs a balance, and taking the pre-estimate figure is the one order
 *       that terminates.
 *   <li><b>The estimate</b> — the anchored balance rolled forward over whole months with no logged
 *       payment, applying the same interest formula as everything else and assuming the minimum was
 *       paid. An estimate is <b>not</b> the anchor minus the payments: the designs' own estimate
 *       screen forgets the interest in between, and this does not (see the feature doc's
 *       design-arithmetic note).
 * </ol>
 *
 * <p><b>There is no background job.</b> {@link BalanceSource#ESTIMATED} is computed on read and
 * capped, so no balance moves while nobody is looking and there is no scheduled task to attack.
 *
 * <p>Read-only throughout: nothing here writes, and nothing here resolves a household — the caller
 * has already done that through its membership, and passes the id in.
 */
@Service
public class DebtBalanceService {

    /**
     * How many months the app will assume on a household's behalf.
     *
     * <p>Twelve, because {@code ESTIMATED} is the one place a number the app invented sits in the
     * headline position, and extrapolating a year of guesses into a second year is a refusal
     * dressed as a feature. Past this the debt reports its last confirmed balance and that date,
     * and the screen asks for a statement figure.
     */
    public static final int MAXIMUM_ESTIMATED_MONTHS = 12;

    private final DebtRepository debts;
    private final DebtPaymentRepository payments;
    private final BillRepository bills;
    private final HouseholdRepository households;
    private final AccountRepository accounts;
    private final TransactionRepository transactions;
    private final DebtTermsSolver solver;
    private final DebtAnchorRepository anchorLog;
    private final DebtTermsHistoryService termHistory;
    private final BillTermsHistoryService billTermHistory;
    private final Clock clock;

    public DebtBalanceService(
            DebtRepository debts,
            DebtPaymentRepository payments,
            BillRepository bills,
            HouseholdRepository households,
            AccountRepository accounts,
            TransactionRepository transactions,
            DebtTermsSolver solver,
            DebtAnchorRepository anchorLog,
            DebtTermsHistoryService termHistory,
            BillTermsHistoryService billTermHistory,
            Clock clock) {
        this.debts = debts;
        this.payments = payments;
        this.bills = bills;
        this.households = households;
        this.accounts = accounts;
        this.transactions = transactions;
        this.solver = solver;
        this.anchorLog = anchorLog;
        this.termHistory = termHistory;
        this.billTermHistory = billTermHistory;
        this.clock = clock;
    }

    /**
     * What a card owes by its own ledger, in its currency: the opening balance and every
     * transaction, the other way up. A card at -318.44 owes 318.44.
     */
    @Transactional(readOnly = true)
    public Money owedByCard(Account card) {
        List<CardLedger> rows =
                transactions.cardLedgers(card.householdId(), List.of(card.id()), today(), today());
        Money posted = orZero(rows.isEmpty() ? null : rows.getFirst().total(), card.currency());
        return card.openingBalance().plus(posted).negated();
    }

    /**
     * What a debt pays on its own each month (ADR-0047): its minimum, or, with a linked bill that
     * has a cadence the projection can follow, what the bill puts toward the loan on the bill's
     * dates; and its own extra on top.
     *
     * <p>A bill has such a cadence when it is active, monthly, fortnightly or weekly, and in the
     * debt's currency. A bill's amount is in the household's base currency, so a debt in another
     * currency is paid its minimum: converting would need a rate the instance may not have
     * (ADR-0022).
     *
     * <p>Built from one row of the debt's terms and the bill's amounts (ADR-0056). The split shows
     * the bill's amount on {@code splitDay}; where the bill's amount changes, each date of a month
     * pays at the amount in force on it.
     *
     * @param terms the row of the debt's terms this reads
     * @param bill the linked bill, or null
     * @param billTerms the household's bill terms, read only when there is a bill
     * @param baseCurrency the household's, which denominates every bill
     * @param splitDay the day whose bill amount the split names
     */
    static OwnPayments ownPayments(
            Debt debt,
            DebtTermsInForce terms,
            Bill bill,
            BillTermsTimeline billTerms,
            Currency baseCurrency,
            LocalDate splitDay) {
        Money minimum = terms.minimumPayment();
        Money extra = terms.extraPerMonth().orElse(Money.zero(debt.currency()));
        if (bill == null || !bill.isActive() || !debt.currency().equals(baseCurrency)) {
            return new OwnPayments(minimum, null, null, extra);
        }
        if (!OwnPayments.BillSplit.hasCadence(bill.recurrence().kind())) {
            return new OwnPayments(minimum, null, null, extra);
        }
        int perYear = OwnPayments.BillSplit.paymentsPerYear(bill.recurrence());
        Money zero = Money.zero(debt.currency());
        OwnPayments.BillSplit split =
                new OwnPayments.BillSplit(
                        bill.recurrence().kind(),
                        perYear,
                        Money.of(
                                billTerms.inForce(bill.id(), splitDay).expectedAmount(),
                                debt.currency()),
                        OwnPayments.BillSplit.minimumPerPayment(minimum, bill.recurrence()),
                        terms.escrowPerPayment().orElse(zero),
                        terms.insurancePerPayment().orElse(zero),
                        terms.feesPerPayment().orElse(zero),
                        // A yearly or every-few-months bill has no split a client asks about
                        // (#210): what it pays goes to the loan, as it did before it had a cadence.
                        debt.billSplitConfirmed()
                                || OwnPayments.isSparse(bill.recurrence().kind()));
        if (OwnPayments.isSparse(bill.recurrence().kind())
                && !coversThroughout(split, bill, billTerms, splitDay, debt.currency())) {
            // A yearly or every-few-months bill below the minimum it stands for (a card's annual
            // fee linked to the card): followed, it would raise `left` by more than it pays. The
            // debt pays its minimum every month, exactly as before such a bill had a cadence.
            return new OwnPayments(minimum, null, null, extra);
        }
        // Only a bill whose amount has changed needs a date to ask: with one row it is the same
        // amount on every date, and the split alone says so.
        Function<LocalDate, Money> billAmountOn =
                billTerms.rowsOf(bill.id()).size() > 1
                        ? date ->
                                Money.of(
                                        billTerms.inForce(bill.id(), date).expectedAmount(),
                                        debt.currency())
                        : null;
        // The first change after the split's day that a projection can reach: one far beyond the
        // months it covers moves nothing, and must not switch off the ladder's early exit.
        LocalDate reach = splitDay.plusMonths(PayoffLadder.MAX_MONTHS);
        LocalDate laterChange = null;
        for (var row : billTerms.rowsOf(bill.id())) {
            LocalDate from = row.effectiveFrom().orElse(null);
            if (from != null
                    && from.isAfter(splitDay)
                    && !from.isAfter(reach)
                    && (laterChange == null || from.isBefore(laterChange))) {
                laterChange = from;
            }
        }
        // A bill that ends pays the debt up to its end date, and the minimum from then on (#85).
        return new OwnPayments(
                minimum,
                bill.recurrence(),
                split,
                extra,
                billAmountOn,
                laterChange,
                bill.endDate().orElse(null),
                bill.startDate().orElse(null));
    }

    /**
     * Whether a yearly or every-few-months bill covers the months it stands for on its split's day
     * and under every later amount row a projection can reach (ADR-0056): a bill lowered from a
     * future date would otherwise keep those months skipping after it stopped covering them, and
     * overstate `left` (#210). The minimum's own dated rows are each resolved with their own
     * minimum, so a raised minimum is judged in its own months.
     */
    private static boolean coversThroughout(
            OwnPayments.BillSplit split,
            Bill bill,
            BillTermsTimeline billTerms,
            LocalDate splitDay,
            Currency currency) {
        if (!split.coversItsMonths()) {
            return false;
        }
        LocalDate reach = splitDay.plusMonths(PayoffLadder.MAX_MONTHS);
        for (var row : billTerms.rowsOf(bill.id())) {
            LocalDate from = row.effectiveFrom().orElse(null);
            if (from == null || !from.isAfter(splitDay) || from.isAfter(reach)) {
                continue;
            }
            Money amount = Money.of(billTerms.inForce(bill.id(), from).expectedAmount(), currency);
            if (!split.withBillAmount(amount).coversItsMonths()) {
                return false;
            }
        }
        return true;
    }

    private Currency baseCurrencyOf(UUID householdId) {
        return households
                .findById(householdId)
                .orElseThrow(() -> new IllegalStateException("a debt without a household"))
                .baseCurrency();
    }

    /** The clock, read once per request by whoever needs today's date. */
    public LocalDate today() {
        return LocalDate.now(clock);
    }

    /**
     * The same clock as an instant, for the two rows that record <em>when</em> something was done:
     * a snapshot's {@code takenAt} and a debt's {@code paidOffAt}. Injected rather than called
     * statically so a test can fix time instead of waiting for it.
     */
    public java.time.Instant now() {
        return clock.instant();
    }

    /** The solver, shared rather than constructed twice: it is stateless and has no identity. */
    public DebtTermsSolver solver() {
        return solver;
    }

    /**
     * Every debt in the household, with its derived balance and rate.
     *
     * @param includeArchived archived debts are still listed when asked for — they hold the history
     *     of what was paid against them — and never take part in the plan
     */
    @Transactional(readOnly = true)
    public List<DebtFacts> factsFor(UUID householdId, boolean includeArchived) {
        List<Debt> found = debts.findAllForHousehold(householdId, includeArchived);
        if (found.isEmpty()) {
            return List.of();
        }
        Map<UUID, BigDecimal> principalPaid = new HashMap<>();
        for (PrincipalSinceAnchor rollup : payments.principalPaidSinceAnchor(householdId)) {
            principalPaid.put(rollup.debtId(), rollup.principalPaid());
        }
        Map<UUID, PaymentActivity> activity = new HashMap<>();
        for (PaymentActivity row : payments.activity(householdId)) {
            activity.put(row.debtId(), row);
        }
        Map<UUID, Set<YearMonth>> paidMonths = paidMonths(householdId);

        LocalDate today = today();
        YearMonth thisMonth = YearMonth.from(today);
        List<MonthInterestRow> thisMonthsRows =
                payments.monthInterestRowsForHousehold(
                        householdId, thisMonth.atDay(1), thisMonth.atEndOfMonth());
        Map<UUID, Bill> linkedBills = linkedBills(householdId, found);
        Currency base = baseCurrencyOf(householdId);
        Map<UUID, Ledger> ledgers = ledgers(householdId, found, thisMonth);
        // Loaded once for the whole household: every month of every debt reads from these.
        DebtTermsTimeline debtTerms = termHistory.timeline(householdId);
        BillTermsTimeline billTerms = billTermHistory.timeline(householdId);
        List<DebtFacts> facts = new ArrayList<>(found.size());
        for (Debt debt : found) {
            Ledger ledger = ledgers.get(debt.id());
            facts.add(
                    ledger != null
                            ? factsFromLedger(debt, ledger, today, base, debtTerms, billTerms)
                            : factsFor(
                                    debt,
                                    debtTerms.rowsOf(debt.id()),
                                    billTerms,
                                    principalPaid.get(debt.id()),
                                    activity.get(debt.id()),
                                    paidMonths.getOrDefault(debt.id(), Set.of()),
                                    linkedBills.get(debt.billId().orElse(null)),
                                    thisMonthsRows,
                                    today,
                                    base,
                                    debt.isPaidOff(),
                                    null,
                                    debt.anchorBalance(),
                                    debt.anchorDate()));
        }
        return List.copyOf(facts);
    }

    /**
     * One debt, for the response to a write.
     *
     * <p><b>It runs the household-wide aggregates and picks this debt out in Java.</b> The comment
     * here used to claim the opposite — that it queries one row — and it was worth correcting
     * rather than deleting, because the claim is the one a reader would trust when the payment
     * table is large: the cost of this call grows with the household's whole history, not with this
     * debt's, and it is on the path of every write response and every detail read.
     *
     * <p>Acceptable because {@code DebtService.MAXIMUM_PAYMENTS_PER_DEBT} bounds that history and
     * both aggregates are grouped in SQL — but it is reusing the batched queries for one row, not a
     * narrower query, and a per-debt variant is the thing to add if this ever shows up in a
     * profile.
     */
    @Transactional(readOnly = true)
    public DebtFacts factsFor(Debt debt) {
        UUID householdId = debt.householdId();
        DebtTermsTimeline debtTerms = termHistory.timeline(householdId, List.of(debt.id()));
        BillTermsTimeline billTerms =
                billTermHistory.timeline(
                        householdId, debt.billId().map(List::of).orElse(List.of()));
        Ledger ledger = ledgers(householdId, List.of(debt), YearMonth.from(today())).get(debt.id());
        if (ledger != null) {
            return factsFromLedger(
                    debt, ledger, today(), baseCurrencyOf(householdId), debtTerms, billTerms);
        }
        BigDecimal principalPaid = null;
        for (PrincipalSinceAnchor rollup : payments.principalPaidSinceAnchor(householdId)) {
            if (rollup.debtId().equals(debt.id())) {
                principalPaid = rollup.principalPaid();
            }
        }
        PaymentActivity activity = null;
        for (PaymentActivity row : payments.activity(householdId)) {
            if (row.debtId().equals(debt.id())) {
                activity = row;
            }
        }
        Bill bill =
                debt.billId()
                        .flatMap(id -> bills.findByIdAndHouseholdId(id, householdId))
                        .orElse(null);
        LocalDate today = today();
        YearMonth thisMonth = YearMonth.from(today);
        List<MonthInterestRow> thisMonthsRows =
                payments.monthInterestRows(
                        householdId, debt.id(), thisMonth.atDay(1), thisMonth.atEndOfMonth());
        return factsFor(
                debt,
                debtTerms.rowsOf(debt.id()),
                billTerms,
                principalPaid,
                activity,
                paidMonths(householdId).getOrDefault(debt.id(), Set.of()),
                bill,
                thisMonthsRows,
                today,
                baseCurrencyOf(householdId),
                debt.isPaidOff(),
                null,
                debt.anchorBalance(),
                debt.anchorDate());
    }

    /**
     * A household's debts and their payments, loaded once so {@link #balanceOn} can read any debt
     * on any day without another query: what the net worth history needs to read years of days.
     * Archived and settled debts are included — they held a balance on the days before.
     *
     * <p>Read-only; the caller has resolved {@code householdId}.
     */
    @Transactional(readOnly = true)
    public DebtTimeline timeline(UUID householdId) {
        List<Debt> all = debts.findAllForHousehold(householdId, true);
        Map<UUID, List<PaymentFact>> byDebt = new HashMap<>();
        for (PaymentFact fact : payments.paymentFacts(householdId)) {
            byDebt.computeIfAbsent(fact.debtId(), id -> new ArrayList<>()).add(fact);
        }
        Map<UUID, List<DebtAnchorRepository.Anchor>> anchorsByDebt = new HashMap<>();
        for (DebtAnchorRepository.Anchor anchor : anchorLog.findAll(householdId)) {
            anchorsByDebt.computeIfAbsent(anchor.debtId(), id -> new ArrayList<>()).add(anchor);
        }
        return new DebtTimeline(
                baseCurrencyOf(householdId),
                all,
                byDebt,
                linkedBills(householdId, all),
                anchorsByDebt,
                termHistory.timeline(householdId),
                billTermHistory.timeline(householdId));
    }

    /**
     * What the debt's page would have shown as its balance on {@code day}: the anchor, rolled
     * forward by the payments on or before that day, and by the months estimated on top of them,
     * <b>never past that day</b>, by the same rules and the same formula as {@link #factsFor}. It
     * is {@code factsFor} with "today" set to {@code day} and the payments after it left out.
     *
     * <p>A debt is read as unsettled whatever it is now: the caller says whether it was settled by
     * {@code day}. A debt that reads its balance from a card is not read here — its balance is the
     * card's on that day ({@link #readsFromItsCard}). Meaningless before the debt's anchor date,
     * which is the first day anything is known about it.
     */
    public Money balanceOn(DebtTimeline timeline, Debt debt, LocalDate day) {
        YearMonth month = YearMonth.from(day);
        // The anchor in force that day: the latest kept on or before it. A debt with none kept
        // (it cannot happen once V47 has backfilled) reads its current one.
        Money anchorBalance = debt.anchorBalance();
        LocalDate anchorDate = debt.anchorDate();
        DebtAnchorRepository.Anchor kept = timeline.anchorOn(debt.id(), day);
        if (kept != null) {
            anchorBalance = Money.of(kept.balance(), debt.currency());
            anchorDate = kept.anchorDate();
        }
        List<PaymentFact> all = timeline.paymentsOf(debt.id());
        DebtTimeline.Cursor cursor = timeline.cursorOf(debt.id());
        if (cursor.day != null && day.isBefore(cursor.day)) {
            cursor.reset();
        }
        cursor.day = day;
        while (cursor.paid < all.size() && !all.get(cursor.paid).paidDate().isAfter(day)) {
            cursor.paid++;
        }
        if (!anchorDate.equals(cursor.summedFor)) {
            cursor.summedFor = anchorDate;
            cursor.summed = 0;
            cursor.principal = null;
        }
        while (cursor.summed < cursor.paid) {
            PaymentFact payment = all.get(cursor.summed++);
            if (payment.countsAgainstAnchor(anchorDate)) {
                cursor.principal =
                        cursor.principal == null
                                ? payment.principal()
                                : cursor.principal.add(payment.principal());
            }
        }
        while (cursor.monthStart < cursor.paid
                && YearMonth.from(all.get(cursor.monthStart).paidDate()).isBefore(month)) {
            cursor.monthStart++;
        }
        BigDecimal principalPaid = cursor.principal;
        long paymentCount = cursor.paid;
        LocalDate lastPaid = paymentCount == 0 ? null : all.get(cursor.paid - 1).paidDate();
        List<MonthInterestRow> thisMonthsRows = new ArrayList<>();
        for (int i = cursor.monthStart; i < cursor.paid; i++) {
            PaymentFact payment = all.get(i);
            thisMonthsRows.add(
                    new MonthInterestRow(
                            payment.id(),
                            debt.id(),
                            payment.paidDate(),
                            payment.amount(),
                            payment.interest(),
                            payment.provenance()));
        }
        PaymentActivity activity =
                paymentCount == 0 ? null : new PaymentActivity(debt.id(), lastPaid, paymentCount);
        Set<YearMonth> paidMonths = new HashSet<>();
        for (int i = 0; i < cursor.paid; i++) {
            paidMonths.add(YearMonth.from(all.get(i).paidDate()));
        }
        return factsFor(
                        debt,
                        timeline.debtTerms().rowsOf(debt.id()),
                        timeline.billTerms(),
                        principalPaid,
                        activity,
                        paidMonths,
                        debt.billId().map(timeline::billOf).orElse(null),
                        thisMonthsRows,
                        day,
                        timeline.base(),
                        false,
                        timeline.rates(),
                        anchorBalance,
                        anchorDate)
                .balance();
    }

    // ------------------------------------------------------------------------------- internals

    /**
     * A card in the plan, read from its ledger (docs/features/money-flow.md, "Cards and the debt
     * plan"): owed as of today and never estimated, paid this month by what transfers into the card
     * brought, and the month's interest booked once interest is logged on the card. It takes no
     * linked bill, so it pays its minimum and any extra of its own.
     */
    private DebtFacts factsFromLedger(
            Debt debt,
            Ledger ledger,
            LocalDate today,
            Currency baseCurrency,
            DebtTermsTimeline debtTerms,
            BillTermsTimeline billTerms) {
        YearMonth thisMonth = YearMonth.from(today);
        YearMonth firstPaymentMonth = firstPaymentMonth(null, ledger.lastPaid(), today);
        FirstMonth first =
                firstPaymentMonth.equals(thisMonth)
                        ? new FirstMonth(ledger.interestBooked(), ledger.paidThisMonth())
                        : FirstMonth.untouched(debt.currency());
        MonthlyTerms monthly =
                monthlyTerms(
                        debt,
                        debtTerms.rowsOf(debt.id()),
                        null,
                        billTerms,
                        baseCurrency,
                        today,
                        ledger.owed(),
                        firstPaymentMonth,
                        first,
                        null);
        Rate rate = monthly.rateIn(thisMonth);
        return new DebtFacts(
                debt,
                debtTerms.inMonth(debt, thisMonth),
                monthly,
                ledger.owed(),
                ledger.owed(),
                BalanceSource.CONFIRMED,
                today,
                0,
                false,
                rate.apr(),
                rate.source(),
                rate.derivable(),
                ledger.paymentCount(),
                ledger.lastPaid(),
                firstPaymentMonth,
                thisMonth,
                ledger.interestBooked(),
                ledger.paidThisMonth(),
                null,
                monthly.ownIn(thisMonth));
    }

    /**
     * The ledger of every card among {@code found} that takes its balance from it, by debt id.
     *
     * <p>A card whose account is gone or is now in another currency than the debt is left out, and
     * that debt reads its stored anchor instead: a figure in the wrong unit is worse than an old
     * one, and an exception here would take the whole plan down with it.
     */
    private Map<UUID, Ledger> ledgers(UUID householdId, List<Debt> found, YearMonth month) {
        Map<UUID, UUID> accountOfDebt = new HashMap<>();
        for (Debt debt : found) {
            if (debt.isBalanceFromAccount()) {
                debt.accountId().ifPresent(account -> accountOfDebt.put(debt.id(), account));
            }
        }
        if (accountOfDebt.isEmpty()) {
            return Map.of();
        }
        Map<UUID, Account> cards = new HashMap<>();
        for (Account card :
                accounts.findAllByHouseholdIdAndIdIn(householdId, accountOfDebt.values())) {
            cards.put(card.id(), card);
        }
        Map<UUID, CardLedger> rows = new HashMap<>();
        for (CardLedger row :
                transactions.cardLedgers(
                        householdId,
                        accountOfDebt.values(),
                        month.atDay(1),
                        month.atEndOfMonth())) {
            rows.put(row.accountId(), row);
        }
        Map<UUID, Ledger> ledgers = new HashMap<>();
        for (Debt debt : found) {
            Account card = cards.get(accountOfDebt.get(debt.id()));
            if (!readsFromItsCard(debt, card)) {
                continue;
            }
            CardLedger row = rows.get(card.id());
            Currency currency = card.currency();
            Money posted = orZero(row == null ? null : row.total(), currency);
            ledgers.put(
                    debt.id(),
                    new Ledger(
                            card.openingBalance().plus(posted).negated(),
                            row == null || row.paymentCount() == null ? 0L : row.paymentCount(),
                            row == null ? null : row.lastPaymentDate(),
                            orZero(row == null ? null : row.paidInRange(), currency),
                            row != null
                                    && row.interestChargesInRange() != null
                                    && row.interestChargesInRange() > 0));
        }
        return ledgers;
    }

    /**
     * Whether a debt that takes its balance from an account really reads it from {@code card}: the
     * account exists and is in the debt's currency. The one definition, shared by the balances read
     * today and by the net worth history, so a day in the past reads a card exactly as today does.
     *
     * @param card the account the debt names, or null when it is gone
     */
    public static boolean readsFromItsCard(Debt debt, Account card) {
        return card != null && card.currency().equals(debt.currency());
    }

    private static Money orZero(BigDecimal amount, Currency currency) {
        return amount == null ? Money.zero(currency) : Money.of(amount, currency);
    }

    private record Ledger(
            Money owed,
            long paymentCount,
            LocalDate lastPaid,
            Money paidThisMonth,
            boolean interestBooked) {}

    private DebtFacts factsFor(
            Debt debt,
            List<DebtTermsRow> termRows,
            BillTermsTimeline billTerms,
            BigDecimal principalPaid,
            PaymentActivity activity,
            Set<YearMonth> paidMonths,
            Bill linkedBill,
            List<MonthInterestRow> thisMonthsRows,
            LocalDate today,
            Currency baseCurrency,
            boolean settled,
            Map<RateKey, Rate> rates,
            Money anchorBalance,
            LocalDate anchorDate) {
        Money anchored =
                principalPaid == null
                        ? anchorBalance
                        : anchorBalance.minus(Money.of(principalPaid, debt.currency()));

        LocalDate lastPaid = activity == null ? null : activity.latestPaidDate();
        long paymentCount = activity == null ? 0L : activity.paymentCount();
        YearMonth firstPaymentMonth = firstPaymentMonth(linkedBill, lastPaid, today);
        // This month so far (ADR-0043): whether its interest is booked, and what was paid towards
        // it. A projection that starts this month plans only what is still to come.
        YearMonth thisMonth = YearMonth.from(today);
        boolean booked = MonthInterest.isBooked(debt.id(), thisMonth, thisMonthsRows, null);
        Money paid = MonthInterest.paidIn(debt.id(), thisMonth, thisMonthsRows, debt.currency());
        FirstMonth first =
                firstPaymentMonth.equals(thisMonth)
                        ? new FirstMonth(booked, paid)
                        : FirstMonth.untouched(debt.currency());

        MonthlyTerms monthly =
                monthlyTerms(
                        debt,
                        termRows,
                        linkedBill,
                        billTerms,
                        baseCurrency,
                        today,
                        anchored,
                        firstPaymentMonth,
                        first,
                        rates);
        Rate rate = monthly.rateIn(thisMonth);
        Estimate estimate =
                estimate(debt, settled, anchored, anchorDate, monthly, lastPaid, paidMonths, today);

        return new DebtFacts(
                debt,
                new DebtTermsInForce(debt.currency(), DebtTermsRow.inEffectIn(termRows, thisMonth)),
                monthly,
                estimate.balance(),
                anchored,
                estimate.source(),
                estimate.asOf(),
                estimate.months(),
                estimate.stale(),
                rate.apr(),
                rate.source(),
                rate.derivable(),
                paymentCount,
                lastPaid,
                firstPaymentMonth,
                thisMonth,
                booked,
                paid,
                estimate.clearedOn() == null
                        ? null
                        : estimate.clearedOn().atStartOfDay(clock.getZone()).toInstant(),
                monthly.ownIn(thisMonth));
    }

    /**
     * What the arithmetic uses in each month of a debt (ADR-0056): the rate, the minimum, and what
     * it pays on its own. One row means the same in every month, resolved now; several mean each
     * month reads the row in force in it, resolved as it is asked for.
     */
    private MonthlyTerms monthlyTerms(
            Debt debt,
            List<DebtTermsRow> termRows,
            Bill linkedBill,
            BillTermsTimeline billTerms,
            Currency baseCurrency,
            LocalDate today,
            Money anchored,
            YearMonth firstPaymentMonth,
            FirstMonth first,
            Map<RateKey, Rate> memo) {
        Function<DebtTermsRow, MonthlyTerms.Resolved> resolve =
                row -> {
                    DebtTermsInForce terms = new DebtTermsInForce(debt.currency(), row);
                    // The bill's amount the split names: today's, or the day a later row starts.
                    LocalDate splitDay =
                            row.effectiveMonth()
                                    .map(month -> month.atDay(1))
                                    .filter(start -> start.isAfter(today))
                                    .orElse(today);
                    return new MonthlyTerms.Resolved(
                            rate(row.id(), terms, anchored, firstPaymentMonth, first, memo),
                            terms.minimumPayment(),
                            ownPayments(debt, terms, linkedBill, billTerms, baseCurrency, splitDay),
                            terms.payment().orElse(null));
                };
        if (termRows.size() == 1) {
            MonthlyTerms.Resolved only = resolve.apply(termRows.getFirst());
            return MonthlyTerms.constant(only.rate(), only.minimum(), only.own(), only.payment());
        }
        return MonthlyTerms.dated(termRows, resolve);
    }

    /**
     * The rate the arithmetic uses.
     *
     * <p>Entered, or solved from the entered payment and horizon — the installment-loan case where
     * a statement gives a balance, a payment and a term but never names the rate.
     *
     * <p><b>When it can be neither.</b> A payment that clears this balance before its horizon at
     * every rate under 1000% implies no rate at all, and a balance falls as payments are logged, so
     * a debt that solved on Monday can stop solving on Friday. The rate is then reported as not
     * available and <b>zero is used for ranking only</b>, so the debt keeps its minimum and its
     * place in the ladder rather than vanishing from the plan. Ranking it as 0% puts it last under
     * avalanche, which is recorded as a known gap rather than hidden.
     *
     * @param rowId the terms row the rate is read from, which with the balance and the month is
     *     what a solved rate depends on
     */
    private Rate rate(
            UUID rowId,
            DebtTermsInForce terms,
            Money anchored,
            YearMonth firstPaymentMonth,
            FirstMonth first,
            Map<RateKey, Rate> memo) {
        if (memo == null) {
            return rate(terms, anchored, firstPaymentMonth, first);
        }
        // Solving a rate is the one expensive step, and its inputs only change when a payment is
        // logged: a history reading a debt on every day of years solves it once per distinct input.
        return memo.computeIfAbsent(
                new RateKey(rowId, anchored, firstPaymentMonth, first),
                key -> rate(terms, anchored, firstPaymentMonth, first));
    }

    private Rate rate(
            DebtTermsInForce terms, Money anchored, YearMonth firstPaymentMonth, FirstMonth first) {
        Optional<BigDecimal> entered = terms.apr();
        if (entered.isPresent()) {
            return new Rate(entered.get(), TermSource.ENTERED, true);
        }
        Horizon horizon = horizonOf(terms, firstPaymentMonth);
        if (terms.payment().isEmpty() || horizon == null || !anchored.isPositive()) {
            return new Rate(BigDecimal.ZERO, TermSource.SOLVED, false);
        }
        TermsSolution solution =
                solver.solve(
                        DebtTerms.solvingApr(
                                        anchored,
                                        terms.payment().orElseThrow(),
                                        horizon,
                                        firstPaymentMonth)
                                .withFirstMonth(first));
        return switch (solution) {
            case TermsSolution.Solved solved ->
                    new Rate(solved.terms().apr(), TermSource.SOLVED, true);
            case TermsSolution.Unsolvable ignored ->
                    new Rate(BigDecimal.ZERO, TermSource.SOLVED, false);
        };
    }

    /**
     * The entered horizon, in whichever face it was stored, or null when it was not entered.
     *
     * <p>A payoff month before the first payment month is a horizon in the past. It is {@code
     * terms-unsolvable} where it <em>arrives</em>, and simply absent here — a stored row that has
     * aged past its own payoff month must not make every read of it throw.
     */
    static Horizon horizonOf(DebtTermsInForce terms, YearMonth firstPaymentMonth) {
        if (terms.monthsLeft().isPresent()) {
            int months = terms.monthsLeft().orElseThrow();
            return months > DebtTermsSolver.MAX_MONTHS ? null : Horizon.ofMonths(months);
        }
        // isSolvableSpan, not merely !isBefore: a payoff month far in the future is as unanswerable
        // as one in the past, and asking the shared predicate is what keeps Horizon.endingIn from
        // being reached with a span it has to throw about.
        return terms.payoffMonth()
                .filter(month -> Horizon.isSolvableSpan(month, firstPaymentMonth))
                .map(month -> Horizon.endingIn(month, firstPaymentMonth))
                .orElse(null);
    }

    /**
     * Rolls the balance forward over the months nobody logged a payment in.
     *
     * <p>Whole months only, never past today, and <b>month by month</b> (#176): each month since
     * the anchor that has no logged payment assumes its minimum, whether it falls before the last
     * payment or after it. Counting only from the last payment, as this did before, assumed none in
     * a gap the last payment closed, so logging one extra payment months after the anchor made the
     * balance jump up by every minimum it stopped assuming.
     *
     * <p>A month counts as come once a whole month has passed since the anchor (before the last
     * payment) or since the last payment (after it), as before. Staleness is judged on the months
     * since the later of the anchor and the last payment, as before: a household that logs a
     * payment every month is never told its figure is stale.
     *
     * @param paidMonths the months with a payment in them, up to today
     */
    private Estimate estimate(
            Debt debt,
            boolean settled,
            Money anchored,
            LocalDate anchorDate,
            MonthlyTerms monthly,
            LocalDate lastPaid,
            Set<YearMonth> paidMonths,
            LocalDate today) {
        // A payment dated after today (an edit of a row, before #176's review refused it) closes no
        // gap that has not come: the estimate never runs past today (M4).
        LocalDate lastCome = lastPaid == null || !lastPaid.isAfter(today) ? lastPaid : today;
        LocalDate from = lastCome == null || lastCome.isBefore(anchorDate) ? anchorDate : lastCome;
        long since = ChronoUnit.MONTHS.between(from, today);
        if (since > MAXIMUM_ESTIMATED_MONTHS && anchored.isPositive() && !settled) {
            // Reported as stale rather than estimated: the figure is the last one somebody
            // confirmed, and the screen asks for a statement instead of extrapolating a year of
            // guesses into a second one.
            return new Estimate(
                    anchored, debt.balanceSource(), from, Math.toIntExact(since), true, null);
        }
        if (!anchored.isPositive() || settled) {
            // Nothing to roll forward. Returning before the months are listed also keeps the loops
            // below bounded by MAXIMUM_ESTIMATED_MONTHS: an anchor years old is stale above.
            return new Estimate(anchored, debt.balanceSource(), from, 0, false, null);
        }
        List<Assumed> assumed = new ArrayList<>();
        YearMonth anchorMonth = YearMonth.from(anchorDate);
        // The gap the last payment closed: a month in it with no payment had none logged.
        for (int month = 1;
                from.equals(lastCome) && !anchorDate.plusMonths(month).isAfter(lastCome);
                month++) {
            YearMonth inMonth = anchorMonth.plusMonths(month);
            if (!paidMonths.contains(inMonth)) {
                assumed.add(new Assumed(inMonth, anchorDate.plusMonths(month)));
            }
        }
        YearMonth fromMonth = YearMonth.from(from);
        for (long month = 1; month <= since; month++) {
            assumed.add(new Assumed(fromMonth.plusMonths(month), from.plusMonths(month)));
        }
        if (assumed.isEmpty()) {
            return new Estimate(anchored, debt.balanceSource(), from, 0, false, null);
        }
        Money balance = anchored;
        LocalDate clearedOn = null;
        for (Assumed month : assumed) {
            // Each assumed month reads the terms in force in it (ADR-0056): a rate that changed
            // last spring is not charged this winter.
            balance =
                    balance.plus(solver.interestFor(balance, monthly.aprIn(month.month())))
                            .minus(monthly.minimumIn(month.month()));
            if (!balance.isPositive()) {
                // The assumed minimums have cleared it. Estimating past zero would invent an
                // overpayment nobody made.
                balance = Money.zero(debt.currency());
                clearedOn = month.due();
                break;
            }
        }
        return new Estimate(
                balance, BalanceSource.ESTIMATED, today, assumed.size(), false, clearedOn);
    }

    /** A month whose minimum is assumed, and the day it fell due. */
    private record Assumed(YearMonth month, LocalDate due) {}

    /** Every month each debt has a payment in, grouped in one query. */
    private Map<UUID, Set<YearMonth>> paidMonths(UUID householdId) {
        Map<UUID, Set<YearMonth>> found = new HashMap<>();
        for (PaidMonth row : payments.paidMonths(householdId)) {
            found.computeIfAbsent(row.debtId(), id -> new HashSet<>()).add(row.yearMonth());
        }
        return found;
    }

    /**
     * The month the projection's first period starts in — the debt's next payment date.
     *
     * <p>The linked bill's next occurrence if there is one, otherwise the day-of-month of the most
     * recent payment, otherwise today. Month-end clamps the way a bill schedule does: the 31st
     * becomes the 28th in February.
     */
    private static YearMonth firstPaymentMonth(
            Bill linkedBill, LocalDate lastPaid, LocalDate today) {
        if (linkedBill != null) {
            Optional<LocalDate> next = nextOccurrence(linkedBill, today);
            if (next.isPresent()) {
                return YearMonth.from(next.orElseThrow());
            }
        }
        if (lastPaid != null) {
            LocalDate candidate = clampTo(YearMonth.from(today), lastPaid.getDayOfMonth());
            return YearMonth.from(
                    candidate.isBefore(today)
                            ? clampTo(
                                    YearMonth.from(today).plusMonths(1), candidate.getDayOfMonth())
                            : candidate);
        }
        return YearMonth.from(today);
    }

    /**
     * The bill's next due date on or after today, looked for in this month and the next.
     *
     * <p>Two months is enough for every schedule that projects anything: the longest gap between
     * two occurrences of a {@code MONTHLY}, {@code WEEKLY} or {@code FORTNIGHTLY} bill is under a
     * month, and a {@code YEARLY} or {@code EVERY_N_MONTHS} one outside its month — like an {@code
     * IRREGULAR} one, which projects nothing at all — falls through to the payment-date rule rather
     * than making this scan twelve months to find out.
     */
    private static Optional<LocalDate> nextOccurrence(Bill bill, LocalDate today) {
        if (!bill.isActive()) {
            return Optional.empty();
        }
        YearMonth month = YearMonth.from(today);
        for (YearMonth candidate : List.of(month, month.plusMonths(1))) {
            for (LocalDate date : bill.datesIn(candidate)) {
                if (!date.isBefore(today)) {
                    return Optional.of(date);
                }
            }
        }
        return Optional.empty();
    }

    private static LocalDate clampTo(YearMonth month, int dayOfMonth) {
        return month.atDay(Math.min(dayOfMonth, month.lengthOfMonth()));
    }

    private Map<UUID, Bill> linkedBills(UUID householdId, List<Debt> found) {
        Map<UUID, Bill> byId = new HashMap<>();
        for (Debt debt : found) {
            debt.billId()
                    .filter(id -> !byId.containsKey(id))
                    .flatMap(id -> bills.findByIdAndHouseholdId(id, householdId))
                    .ifPresent(bill -> byId.put(bill.id(), bill));
        }
        return byId;
    }

    record Rate(BigDecimal apr, TermSource source, boolean derivable) {}

    /** What a solved rate depends on, so a history can reuse it between payments. */
    record RateKey(UUID rowId, Money anchored, YearMonth firstPaymentMonth, FirstMonth first) {}

    /**
     * @param clearedOn the day the assumed minimums reached zero, or null if they did not
     */
    private record Estimate(
            Money balance,
            BalanceSource source,
            LocalDate asOf,
            int months,
            boolean stale,
            LocalDate clearedOn) {}
}
