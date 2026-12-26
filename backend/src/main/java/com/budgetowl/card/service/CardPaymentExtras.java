package com.budgetowl.card.service;

import com.budgetowl.account.domain.Account;
import com.budgetowl.account.persistence.AccountRepository;
import com.budgetowl.bill.domain.Bill;
import com.budgetowl.bill.persistence.BillRepository;
import com.budgetowl.bill.service.BillTermsHistoryService;
import com.budgetowl.billmatch.domain.ExtraCount;
import com.budgetowl.card.persistence.CardItemPaymentRepository;
import com.budgetowl.common.ConflictException;
import com.budgetowl.common.ErrorCode;
import com.budgetowl.common.InvalidRequestException;
import com.budgetowl.common.Money;
import com.budgetowl.common.NotFoundException;
import com.budgetowl.debt.domain.CardPaymentExtra;
import com.budgetowl.debt.domain.Debt;
import com.budgetowl.debt.domain.DebtPayment;
import com.budgetowl.debt.domain.DebtPlannedExtra;
import com.budgetowl.debt.persistence.CardPaymentExtraRepository;
import com.budgetowl.debt.persistence.CardPaymentLeg;
import com.budgetowl.debt.persistence.DebtPaymentRepository;
import com.budgetowl.debt.persistence.DebtRepository;
import com.budgetowl.debt.service.DebtLocks;
import com.budgetowl.debt.service.DebtTermsHistoryService;
import com.budgetowl.debt.service.PlannedExtraLinkRules;
import com.budgetowl.debt.service.PlannedExtraService;
import com.budgetowl.household.domain.Household;
import com.budgetowl.household.service.MembershipService;
import com.budgetowl.transaction.domain.Transaction;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * A card payment counts toward the month's planned extra (#172, docs/features/debt-plan.md, "A card
 * payment toward a planned extra"). A planning figure: nothing here moves money or a balance (rule
 * 13); the card payment already did.
 *
 * <ul>
 *   <li><b>Pay a card</b> says so with the payment ({@link #countOnPay}).
 *   <li>A card payment that landed any other way (the bank's pairing, an answered pair, an import,
 *       Pay from) is asked about in the one Needs you list, "Count the extra $X toward {Month}'s
 *       planned extra?" ({@link #asks}), and answered Yes or No ({@link #answer}).
 *   <li><b>Stop counting this</b> takes the count back and keeps the payment ({@link
 *       #stopCounting}).
 * </ul>
 *
 * <p><b>Where the count lives.</b> For a card the plan reads from its account, a {@link
 * CardPaymentExtra} row (V92). For a manually tracked debt linked to the card, on the debt payment
 * the card payment logged (V50's columns); a row there is only ever a "No". Either way {@code
 * PlannedExtraLedger} adds it, so the plan, the budget and the planned-extra views agree.
 *
 * <p><b>Locks, in the one order:</b> the card, then the debt, then the planned extra, then (in Pay
 * a card) the bill. The same rules as a debt payment's link ({@link PlannedExtraLinkRules}),
 * checked under the planned extra's lock. Any member reads; writing needs {@code OWNER} or {@code
 * MEMBER}, checked before any lookup. An id from a request is a lookup key: another household's
 * card payment or planned extra is a {@code 404}.
 */
@Service
public class CardPaymentExtras {

    private static final Logger log = LoggerFactory.getLogger(CardPaymentExtras.class);

    /** The most questions listed. */
    static final int MAXIMUM_LISTED = 50;

    /** One month's planned extras, read in one page: a household holds at most 600 in all. */
    private static final int MAXIMUM_PLANNED_READ = 200;

    /**
     * What Pay a card said about one card's payment.
     *
     * @param plannedExtraId the planned extra it counts toward, or null
     * @param part how much of it, a decimal string, or null for what is left capped at the payment
     * @param countExtra {@code false}: offered and left off (never asked); null: nothing said
     */
    public record Requested(UUID plannedExtraId, String part, Boolean countExtra) {

        boolean counts() {
            return plannedExtraId != null;
        }

        boolean declines() {
            return plannedExtraId == null && Boolean.FALSE.equals(countExtra);
        }

        /** Carries an amount; never printed. */
        @Override
        public String toString() {
            return "Requested[" + plannedExtraId + "]";
        }
    }

    /** What a card payment counts toward a planned extra. */
    public record Counted(UUID plannedExtraId, YearMonth month, Money part) {

        /** Carries an amount; never printed. */
        @Override
        public String toString() {
            return "Counted[" + plannedExtraId + "]";
        }
    }

    /**
     * "Count the extra $X toward {Month}'s planned extra?": the same shape as a bill question's
     * offer (#170).
     *
     * @param amount what of the payment would count, a plain figure in the debt's currency
     */
    public record CountExtra(
            UUID plannedExtraId, YearMonth month, BigDecimal amount, UUID debtId, String debtName) {

        @Override
        public String toString() {
            return "CountExtra[" + plannedExtraId + "]";
        }
    }

    /** One question about one card payment. {@code amount} is what arrived on the card. */
    public record Ask(
            UUID transferGroupId,
            UUID transactionId,
            UUID cardId,
            String cardName,
            String fromAccountName,
            LocalDate date,
            BigDecimal amount,
            String currency,
            CountExtra countExtra) {

        @Override
        public String toString() {
            return "Ask[" + transferGroupId + "]";
        }
    }

    /**
     * One card's payment for {@link #countOnPay}.
     *
     * @param debt the card's debt: its ledger debt, or the manually tracked debt the payment was
     *     logged on; null when it has neither
     * @param loggedPaymentId the debt payment the card payment logged, for a tracked debt
     */
    public record Pending(
            CardPaymentEffects.Paid paid, Debt debt, UUID loggedPaymentId, Requested requested) {

        @Override
        public String toString() {
            return "Pending[" + paid + "]";
        }
    }

    private final MembershipService memberships;
    private final AccountRepository accounts;
    private final CardDebtLinks cardDebts;
    private final DebtRepository debts;
    private final DebtLocks locks;
    private final DebtPaymentRepository debtPayments;
    private final CardPaymentExtraRepository rows;
    private final PlannedExtraService plannedExtras;
    private final BillRepository bills;
    private final BillTermsHistoryService billTerms;
    private final DebtTermsHistoryService debtTerms;
    private final CardItemPaymentRepository cardItems;
    private final Clock clock;

    public CardPaymentExtras(
            MembershipService memberships,
            AccountRepository accounts,
            CardDebtLinks cardDebts,
            DebtRepository debts,
            DebtLocks locks,
            DebtPaymentRepository debtPayments,
            CardPaymentExtraRepository rows,
            PlannedExtraService plannedExtras,
            BillRepository bills,
            BillTermsHistoryService billTerms,
            DebtTermsHistoryService debtTerms,
            CardItemPaymentRepository cardItems,
            Clock clock) {
        this.memberships = memberships;
        this.accounts = accounts;
        this.cardDebts = cardDebts;
        this.debts = debts;
        this.locks = locks;
        this.debtPayments = debtPayments;
        this.rows = rows;
        this.plannedExtras = plannedExtras;
        this.bills = bills;
        this.billTerms = billTerms;
        this.debtTerms = debtTerms;
        this.cardItems = cardItems;
        this.clock = clock;
    }

    // ------------------------------------------------------------------------------- Pay a card

    /**
     * The card's ledger debt, which Pay a card locks with the manual debts (debts after cards, in
     * the one order) when the payment says anything about a planned extra. Empty otherwise.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public Optional<Debt> ledgerDebt(UUID householdId, UUID cardId) {
        return cardDebts.inPlay(householdId, cardId).stream()
                .filter(Debt::isBalanceFromAccount)
                .findFirst();
    }

    /**
     * Counts each payment toward the planned extra its request names, or records the "No" a sheet
     * left off. The caller holds every card's lock and every debt's, and has logged the tracked
     * debts' payments; this takes the planned extras' locks, in id order, before any is checked.
     *
     * @return what counted, by transfer
     * @throws InvalidRequestException {@code planned-extra-link-invalid} with the reason, which
     *     rolls the whole payment back: the person asked for it with the payment
     * @throws NotFoundException for a planned extra that is not this household's
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public Map<UUID, Counted> countOnPay(UUID actorId, Collection<Pending> pending) {
        Household household = memberships.requireWriteAccess(actorId).household();
        Set<UUID> toLock = new TreeSet<>(java.util.Comparator.comparing(UUID::toString));
        for (Pending each : pending) {
            if (each.requested().counts()) {
                toLock.add(each.requested().plannedExtraId());
            }
        }
        Map<UUID, DebtPlannedExtra> locked = new HashMap<>();
        for (UUID id : toLock) {
            locked.put(id, locks.lockPlannedExtra(id, household.id()));
        }
        Map<UUID, Counted> counted = new HashMap<>();
        for (Pending each : pending) {
            CardPaymentEffects.Paid paid = each.paid();
            Requested requested = each.requested();
            if (!requested.counts() && !requested.declines()) {
                continue;
            }
            UUID legId =
                    rows.findLeg(household.id(), paid.transferGroupId())
                            .orElseThrow(() -> new NotFoundException("no such card payment"))
                            .transactionId();
            if (requested.declines()) {
                if (each.debt() != null) {
                    decline(household.id(), legId, each.debt().id(), actorId);
                }
                continue;
            }
            Debt debt = each.debt();
            if (debt == null) {
                // The card counts toward no debt, so no debt's planned extra can be this one.
                throw PlannedExtraLinkRules.refused("other-debt");
            }
            if (!debt.currency().equals(paid.amount().currency())) {
                // A card and its debt in two currencies: no rate is invented (ADR-0022).
                throw PlannedExtraLinkRules.refused("currency-differs");
            }
            if (!debt.isBalanceFromAccount() && each.loggedPaymentId() == null) {
                // The tracked debt refused the payment (the response says why), so nothing was
                // paid toward it and nothing can count.
                continue;
            }
            DebtPlannedExtra extra = locked.get(requested.plannedExtraId());
            Money part =
                    PlannedExtraLinkRules.requireLinkable(
                            household,
                            debt,
                            extra,
                            Money.of(paid.amount().amount(), debt.currency()),
                            paid.date(),
                            requested.part(),
                            Money.of(
                                    othersCounted(household.id(), extra.id(), legId),
                                    debt.currency()));
            write(household.id(), debt, each.loggedPaymentId(), legId, extra, part, actorId);
            counted.put(paid.transferGroupId(), new Counted(extra.id(), extra.month(), part));
            log.info(
                    "card payment counted toward a planned extra householdId={} transferGroupId={}"
                            + " plannedExtraId={} byUserId={}",
                    household.id(),
                    paid.transferGroupId(),
                    extra.id(),
                    actorId);
        }
        return counted;
    }

    // ------------------------------------------------------------------------------- Needs you

    /**
     * The questions: card payments this month and last that nothing has been said about, whose
     * card's debt has a planned extra open in the payment's month, and that pay something beyond
     * the month's regular payment. Newest first. Worked out on every read. Any member.
     */
    @Transactional(readOnly = true)
    public List<Ask> asks(UUID actorId) {
        Household household = memberships.requireMembership(actorId).household();
        UUID householdId = household.id();
        LocalDate today = LocalDate.now(clock);
        YearMonth current = YearMonth.from(today);
        YearMonth last = current.minusMonths(1);
        // Only payments that could be asked about: the query keeps those on a card whose debt has
        // a planned extra with something left in the payment's month, one month at a time.
        List<CardPaymentLeg> legs = new ArrayList<>();
        legs.addAll(
                rows.askableIn(
                        householdId,
                        current.atDay(1),
                        current.atDay(1),
                        today,
                        PageRequest.of(0, MAXIMUM_LISTED)));
        legs.addAll(
                rows.askableIn(
                        householdId,
                        last.atDay(1),
                        last.atDay(1),
                        last.atEndOfMonth(),
                        PageRequest.of(0, MAXIMUM_LISTED)));
        if (legs.isEmpty()) {
            return List.of();
        }
        Reads reads = new Reads(actorId, householdId);
        Map<UUID, DebtPayment> logged = loggedBy(householdId, legs);
        List<Ask> asks = new ArrayList<>();
        for (CardPaymentLeg leg : legs) {
            DebtPayment payment = logged.get(leg.transferGroupId());
            if (payment != null && payment.plannedExtraId().isPresent()) {
                // Pay a card already counted it.
                continue;
            }
            Debt debt = reads.debtOf(leg, payment);
            if (debt == null) {
                continue;
            }
            CountExtra offer = offer(householdId, leg, debt, reads);
            if (offer == null) {
                continue;
            }
            if (asks.size() == MAXIMUM_LISTED) {
                break;
            }
            asks.add(
                    new Ask(
                            leg.transferGroupId(),
                            leg.transactionId(),
                            leg.cardId(),
                            leg.cardName(),
                            leg.fromAccountName(),
                            leg.date(),
                            leg.amount(),
                            leg.currency(),
                            offer));
        }
        return List.copyOf(asks);
    }

    /**
     * Answers "Count the extra $X toward {Month}'s planned extra?". {@code count}: Yes counts X
     * toward it; No records that it does not, and it is never asked again. Either way nothing
     * moves.
     *
     * <p>The offer is worked out again now, under the card's, the debt's and (for Yes) the planned
     * extra's locks: what the person was shown may have been paid, deleted or answered since.
     *
     * @throws NotFoundException when the card payment is not this household's
     * @throws ConflictException {@code conflict} when the question no longer offers this: answered
     *     already, or the planned extra or the amount is not what it offers now
     */
    @Transactional
    public void answer(
            UUID actorId,
            UUID transferGroupId,
            boolean count,
            UUID plannedExtraId,
            BigDecimal amount) {
        Household household = memberships.requireWriteAccess(actorId).household();
        UUID householdId = household.id();
        Locked held = lock(householdId, transferGroupId);
        if (held.row() != null
                || held.logged() != null && held.logged().plannedExtraId().isPresent()) {
            throw stale();
        }
        CountExtra offer =
                offer(householdId, held.leg(), held.debt(), new Reads(actorId, householdId));
        if (offer == null
                || !offer.plannedExtraId().equals(plannedExtraId)
                || offer.amount().compareTo(amount) != 0) {
            throw stale();
        }
        if (!count) {
            decline(householdId, held.leg().transactionId(), held.debt().id(), actorId);
            log.info(
                    "card payment question answered no householdId={} transferGroupId={}"
                            + " byUserId={}",
                    householdId,
                    transferGroupId,
                    actorId);
            return;
        }
        DebtPlannedExtra extra = locks.lockPlannedExtra(plannedExtraId, householdId);
        Money part;
        try {
            part =
                    PlannedExtraLinkRules.requireLinkable(
                            household,
                            held.debt(),
                            extra,
                            Money.of(held.leg().amount(), held.debt().currency()),
                            held.leg().date(),
                            offer.amount().toPlainString(),
                            Money.of(
                                    othersCounted(
                                            householdId, extra.id(), held.leg().transactionId()),
                                    held.debt().currency()));
        } catch (InvalidRequestException gone) {
            // Paid toward by another payment while this one waited for the lock.
            throw stale();
        }
        write(
                householdId,
                held.debt(),
                held.logged() == null ? null : held.logged().id(),
                held.leg().transactionId(),
                extra,
                part,
                actorId);
        log.info(
                "card payment question answered yes householdId={} transferGroupId={}"
                        + " plannedExtraId={} byUserId={}",
                householdId,
                transferGroupId,
                plannedExtraId,
                actorId);
    }

    /**
     * Stop counting this: the card payment counts toward no planned extra, and is not asked about
     * again. The payment and every balance stay as they are.
     *
     * @throws NotFoundException when the card payment is not this household's
     * @throws ConflictException {@code conflict} when it counts toward nothing
     */
    @Transactional
    public void stopCounting(UUID actorId, UUID transferGroupId) {
        UUID householdId = memberships.requireWriteAccess(actorId).household().id();
        Locked held = lock(householdId, transferGroupId);
        if (held.row() != null && held.row().plannedExtraId().isPresent()) {
            held.row().declined(actorId);
            rows.saveAndFlush(held.row());
        } else if (held.logged() != null && held.logged().plannedExtraId().isPresent()) {
            held.logged().fulfils(null, null);
            debtPayments.saveAndFlush(held.logged());
            decline(householdId, held.leg().transactionId(), held.debt().id(), actorId);
        } else {
            throw stale();
        }
        log.info(
                "card payment stopped counting toward a planned extra householdId={}"
                        + " transferGroupId={} byUserId={}",
                householdId,
                transferGroupId,
                actorId);
    }

    // ------------------------------------------------------------------------------- the card page

    /**
     * What each of these card payments counts toward a planned extra, by transfer, for the card's
     * page and its Stop counting this. Payments that count toward nothing are left out.
     */
    @Transactional(propagation = Propagation.MANDATORY, readOnly = true)
    public Map<UUID, Counted> countedOf(
            UUID householdId, java.util.Currency currency, List<CardPaymentView> payments) {
        if (payments.isEmpty()) {
            return Map.of();
        }
        Map<UUID, CardPaymentView> byLeg = new HashMap<>();
        Map<UUID, CardPaymentView> byTransfer = new HashMap<>();
        for (CardPaymentView payment : payments) {
            byLeg.put(payment.transactionId(), payment);
            byTransfer.put(payment.transferGroupId(), payment);
        }
        Map<UUID, Counted> counted = new HashMap<>();
        for (CardPaymentExtra row : rows.findByTransactions(householdId, byLeg.keySet())) {
            CardPaymentView payment = byLeg.get(row.transactionId());
            if (row.plannedExtraId().isPresent()) {
                counted.put(
                        payment.transferGroupId(),
                        new Counted(
                                row.plannedExtraId().get(),
                                YearMonth.from(payment.date()),
                                Money.of(row.part().orElseThrow(), currency)));
            }
        }
        for (DebtPayment payment :
                debtPayments.findLoggedByCardPayments(householdId, byTransfer.keySet())) {
            if (payment.plannedExtraId().isPresent()) {
                counted.put(
                        payment.cardPaymentTransferGroupId().orElseThrow(),
                        new Counted(
                                payment.plannedExtraId().get(),
                                YearMonth.from(payment.paidDate()),
                                Money.of(payment.plannedExtraPart().orElseThrow(), currency)));
            }
        }
        return counted;
    }

    /**
     * Whether any of these card legs counts toward a planned extra: a change of its amount or date
     * would leave the count behind.
     */
    @Transactional(propagation = Propagation.MANDATORY, readOnly = true)
    public boolean counts(UUID householdId, Collection<UUID> legIds) {
        return rows.findByTransactions(householdId, legIds).stream()
                .anyMatch(row -> row.plannedExtraId().isPresent());
    }

    // ------------------------------------------------------------------------------- helpers

    private record Locked(
            CardPaymentLeg leg, Debt debt, DebtPayment logged, CardPaymentExtra row) {}

    /** The card, then the debt, both of this household; write access was checked first. */
    private Locked lock(UUID householdId, UUID transferGroupId) {
        CardPaymentLeg read =
                rows.findLeg(householdId, transferGroupId)
                        .orElseThrow(() -> new NotFoundException("no such card payment"));
        Account card =
                accounts.findByIdAndHouseholdIdForUpdate(read.cardId(), householdId)
                        .orElseThrow(() -> new NotFoundException("no such card payment"));
        // Read again under the card's lock: an undo that held it may have taken the payment away.
        CardPaymentLeg leg =
                rows.findLeg(householdId, transferGroupId)
                        .filter(found -> found.cardId().equals(card.id()))
                        .orElseThrow(() -> new NotFoundException("no such card payment"));
        DebtPayment logged = loggedBy(householdId, List.of(leg)).get(transferGroupId);
        Debt debt =
                ledgerDebt(householdId, card.id())
                        .map(Debt::id)
                        .or(() -> Optional.ofNullable(logged).map(DebtPayment::debtId))
                        .map(id -> locks.lock(id, householdId))
                        .filter(found -> !found.isArchived())
                        .orElseThrow(CardPaymentExtras::stale);
        CardPaymentExtra row =
                rows.findByTransaction(householdId, leg.transactionId()).orElse(null);
        return new Locked(leg, debt, logged, row);
    }

    /**
     * The offer for one card payment to {@code debt}, or null: a planned extra open in its month
     * for this debt (its own, or Let the plan decide sending it here), and something paid beyond
     * the month's regular payment.
     */
    private CountExtra offer(UUID householdId, CardPaymentLeg leg, Debt debt, Reads reads) {
        if (!debt.currency().getCurrencyCode().equals(leg.currency())) {
            return null;
        }
        YearMonth month = YearMonth.from(leg.date());
        List<ExtraCount.Planned> open = reads.extrasIn(month);
        if (ExtraCount.pick(open, debt.id()).isEmpty()) {
            return null;
        }
        return ExtraCount.cardOffer(
                        leg.amount(),
                        reads.regular(debt, leg.date()),
                        reads.earlierRegular(leg),
                        open,
                        debt.id())
                .map(
                        found ->
                                new CountExtra(
                                        found.plannedExtraId(),
                                        month,
                                        found.amount(),
                                        debt.id(),
                                        debt.name()))
                .orElse(null);
    }

    /**
     * The month's regular payment on the payment's day: the card's bill's expected amount then,
     * when the debt has an active bill, else the debt's minimum in force that month (ADR-0056). The
     * bill and both timelines are read once per request ({@link Reads}).
     */
    private static BigDecimal regularPayment(
            Debt debt,
            LocalDate date,
            Optional<Bill> activeBill,
            com.budgetowl.bill.service.BillTermsTimeline billTimeline,
            com.budgetowl.debt.service.DebtTermsTimeline debtTimeline) {
        if (activeBill.isPresent()) {
            return billTimeline.inForce(activeBill.get().id(), date).expectedAmount();
        }
        return debtTimeline.inMonth(debt, YearMonth.from(date)).minimumPayment().amount();
    }

    /**
     * What payments into the card earlier that month paid toward the regular payment: their
     * amounts, less what of them already counts toward a planned extra. {@code incoming} is the
     * month's payments into the card, oldest first; {@code counted} what each counts, by leg.
     */
    private static BigDecimal earlierRegular(
            CardPaymentLeg leg, List<Transaction> incoming, Map<UUID, BigDecimal> counted) {
        BigDecimal paid = BigDecimal.ZERO;
        for (Transaction each : incoming) {
            if (each.id().equals(leg.transactionId())) {
                break;
            }
            paid =
                    paid.add(each.amount())
                            .subtract(counted.getOrDefault(each.id(), BigDecimal.ZERO));
        }
        return paid.max(BigDecimal.ZERO);
    }

    /**
     * What each of these card legs counts toward a planned extra, by leg: both stores read once.
     */
    private Map<UUID, BigDecimal> countedByLeg(UUID householdId, List<Transaction> legs) {
        Map<UUID, BigDecimal> counted = new HashMap<>();
        if (legs.isEmpty()) {
            return counted;
        }
        Set<UUID> legIds = new HashSet<>();
        Map<UUID, UUID> legByTransfer = new HashMap<>();
        for (Transaction each : legs) {
            legIds.add(each.id());
            each.transferGroupId().ifPresent(transfer -> legByTransfer.put(transfer, each.id()));
        }
        for (CardPaymentExtra row : rows.findByTransactions(householdId, legIds)) {
            row.part().ifPresent(part -> counted.merge(row.transactionId(), part, BigDecimal::add));
        }
        if (!legByTransfer.isEmpty()) {
            for (DebtPayment payment :
                    debtPayments.findLoggedByCardPayments(householdId, legByTransfer.keySet())) {
                UUID leg = legByTransfer.get(payment.cardPaymentTransferGroupId().orElseThrow());
                payment.plannedExtraPart()
                        .ifPresent(part -> counted.merge(leg, part, BigDecimal::add));
            }
        }
        return counted;
    }

    /** What every other payment counted toward the planned extra carries; call with it locked. */
    private BigDecimal othersCounted(UUID householdId, UUID plannedExtraId, UUID exceptLegId) {
        BigDecimal cards = rows.plannedExtraPaidExcept(householdId, plannedExtraId, exceptLegId);
        BigDecimal payments =
                debtPayments.plannedExtraPaidExcept(householdId, plannedExtraId, new UUID(0L, 0L));
        return (cards == null ? BigDecimal.ZERO : cards)
                .add(payments == null ? BigDecimal.ZERO : payments);
    }

    /** Writes the count: on the logged debt payment for a tracked debt, else on the card's row. */
    private void write(
            UUID householdId,
            Debt debt,
            UUID loggedPaymentId,
            UUID legId,
            DebtPlannedExtra extra,
            Money part,
            UUID actorId) {
        if (!debt.isBalanceFromAccount()) {
            DebtPayment payment =
                    debtPayments
                            .findOne(householdId, debt.id(), loggedPaymentId)
                            .orElseThrow(() -> new NotFoundException("no such payment"));
            payment.fulfils(extra.id(), part);
            debtPayments.saveAndFlush(payment);
            return;
        }
        CardPaymentExtra row =
                rows.findByTransaction(householdId, legId)
                        .orElseGet(() -> CardPaymentExtra.of(householdId, legId, debt.id()));
        row.counts(debt.id(), extra.id(), part, actorId);
        rows.saveAndFlush(row);
    }

    private void decline(UUID householdId, UUID legId, UUID debtId, UUID actorId) {
        CardPaymentExtra row =
                rows.findByTransaction(householdId, legId)
                        .orElseGet(() -> CardPaymentExtra.of(householdId, legId, debtId));
        row.declined(actorId);
        rows.saveAndFlush(row);
    }

    /** The debt payments these card payments logged on a tracked debt, by transfer. */
    private Map<UUID, DebtPayment> loggedBy(UUID householdId, List<CardPaymentLeg> legs) {
        Set<UUID> transfers = new HashSet<>();
        legs.forEach(leg -> transfers.add(leg.transferGroupId()));
        Map<UUID, DebtPayment> found = new HashMap<>();
        for (DebtPayment payment : debtPayments.findLoggedByCardPayments(householdId, transfers)) {
            payment.cardPaymentTransferGroupId().ifPresent(id -> found.put(id, payment));
        }
        return found;
    }

    /** Each card's debt and each month's planned extras, read once per request. */
    private final class Reads {

        private final UUID actorId;
        private final UUID householdId;
        private final Map<UUID, Optional<Debt>> ledgerDebts = new HashMap<>();
        private final Map<YearMonth, List<ExtraCount.Planned>> months = new HashMap<>();
        private final Map<UUID, Optional<Bill>> activeBills = new HashMap<>();
        private final Map<String, List<Transaction>> incoming = new HashMap<>();
        private final Map<String, Map<UUID, BigDecimal>> countedIn = new HashMap<>();
        private com.budgetowl.bill.service.BillTermsTimeline billTimeline;
        private com.budgetowl.debt.service.DebtTermsTimeline debtTimeline;

        /** The month's regular payment for {@code debt} on {@code date}, every read shared. */
        BigDecimal regular(Debt debt, LocalDate date) {
            Optional<Bill> bill =
                    activeBills.computeIfAbsent(
                            debt.id(),
                            ignored ->
                                    debt.billId()
                                            .flatMap(
                                                    id ->
                                                            bills.findByIdAndHouseholdId(
                                                                    id, householdId))
                                            .filter(Bill::isActive));
            if (bill.isPresent() && billTimeline == null) {
                billTimeline = billTerms.timeline(householdId);
            }
            if (bill.isEmpty() && debtTimeline == null) {
                debtTimeline = debtTerms.timeline(householdId);
            }
            return regularPayment(debt, date, bill, billTimeline, debtTimeline);
        }

        /** What earlier payments into the card that month paid toward the regular payment. */
        BigDecimal earlierRegular(CardPaymentLeg leg) {
            YearMonth month = YearMonth.from(leg.date());
            String key = leg.cardId() + "/" + month;
            List<Transaction> paidIn =
                    incoming.computeIfAbsent(
                            key,
                            ignored ->
                                    cardItems.incomingBetween(
                                            householdId,
                                            leg.cardId(),
                                            month.atDay(1),
                                            month.atEndOfMonth()));
            Map<UUID, BigDecimal> counted =
                    countedIn.computeIfAbsent(key, ignored -> countedByLeg(householdId, paidIn));
            return CardPaymentExtras.earlierRegular(leg, paidIn, counted);
        }

        Reads(UUID actorId, UUID householdId) {
            this.actorId = actorId;
            this.householdId = householdId;
        }

        /** The card's ledger debt, else the tracked debt the payment was logged on. */
        Debt debtOf(CardPaymentLeg leg, DebtPayment logged) {
            Optional<Debt> ledger =
                    ledgerDebts.computeIfAbsent(
                            leg.cardId(), card -> ledgerDebt(householdId, card));
            if (ledger.isPresent()) {
                return ledger.get();
            }
            if (logged == null) {
                return null;
            }
            return debts.findByIdAndHouseholdId(logged.debtId(), householdId)
                    .filter(debt -> !debt.isArchived())
                    .orElse(null);
        }

        List<ExtraCount.Planned> extrasIn(YearMonth month) {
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

    private static ConflictException stale() {
        return new ConflictException(ErrorCode.CONFLICT, "this was answered a moment ago");
    }
}
