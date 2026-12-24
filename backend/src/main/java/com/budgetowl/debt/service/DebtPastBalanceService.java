package com.budgetowl.debt.service;

import com.budgetowl.common.AmountText;
import com.budgetowl.common.ConflictException;
import com.budgetowl.common.ErrorCode;
import com.budgetowl.common.InvalidRequestException;
import com.budgetowl.common.Money;
import com.budgetowl.common.NotFoundException;
import com.budgetowl.debt.domain.Debt;
import com.budgetowl.debt.persistence.DebtAnchorRepository;
import com.budgetowl.debt.persistence.DebtAnchorRepository.Anchor;
import com.budgetowl.debt.persistence.DebtRepository;
import com.budgetowl.household.domain.Household;
import com.budgetowl.household.service.MembershipService;
import com.budgetowl.networth.service.NetWorthHistoryChanged;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Old statements (docs/features/debt-plan.md, "Actual progress and the Today line", #73): a balance
 * the household adds for an earlier date so a debt's history reaches further back.
 *
 * <p><b>It never changes what a debt is today.</b> It appends to {@code debt_anchors} with source
 * {@code PAST_STATEMENT} and writes nothing else: not {@code debts}' own anchor, not a payment, not
 * the plan. Only the history reads these rows, and an old statement supersedes no other anchor (see
 * {@link DebtTimeline}). Adding or removing one marks the household's history stale from its date,
 * in this transaction.
 *
 * <p>Roles are enforced here: any member reads, only a writer adds or removes. The debt is loaded
 * by id <em>and</em> household, so another household's debt is a {@code 404}. A write locks the
 * debt row as a confirmation does, so "before the current balance date" is checked against the
 * anchor that is still current when the row is written.
 *
 * <p>Nothing here logs an amount.
 */
@Service
public class DebtPastBalanceService {

    /**
     * A debt's old statements. Twenty years of one a month: far more than a household has, and a
     * bound on what a loop of {@code POST}s can make every rebuild of the history read.
     */
    public static final int MAXIMUM_PER_DEBT = 240;

    private static final int DEFAULT_PAGE_SIZE = 50;
    private static final int MAXIMUM_PAGE_SIZE = 200;

    private static final Logger log = LoggerFactory.getLogger(DebtPastBalanceService.class);

    private final MembershipService memberships;
    private final DebtRepository debts;
    private final DebtLocks locks;
    private final DebtAnchorRepository anchors;
    private final DebtBalanceService balances;
    private final ApplicationEventPublisher events;

    public DebtPastBalanceService(
            MembershipService memberships,
            DebtRepository debts,
            DebtLocks locks,
            DebtAnchorRepository anchors,
            DebtBalanceService balances,
            ApplicationEventPublisher events) {
        this.memberships = memberships;
        this.debts = debts;
        this.locks = locks;
        this.anchors = anchors;
        this.balances = balances;
        this.events = events;
    }

    /**
     * One kept balance. {@code removable} is true for every one but the debt's current balance: an
     * old statement, a confirmation since replaced, and the balance it was created with once
     * another has replaced it (#74).
     */
    public record KeptBalance(
            UUID id, LocalDate date, BigDecimal balance, String source, boolean removable) {

        /** Redacted: the balance is what somebody owed. */
        @Override
        public String toString() {
            return "KeptBalance[id=" + id + ", date=" + date + "]";
        }
    }

    /** One page of kept balances, newest date first. */
    public record Page(
            List<KeptBalance> content, int page, int size, long totalElements, int totalPages) {

        public Page {
            content = List.copyOf(content);
        }
    }

    /**
     * Every balance kept for the debt: the one it was created with, each statement confirmed since,
     * and its old statements, the newest date first. A {@code VIEWER} may read.
     *
     * @throws NotFoundException for a debt that is not this household's
     */
    @Transactional(readOnly = true)
    public Page list(UUID actorId, UUID debtId, int page, int size) {
        Household household = memberships.requireMembership(actorId).household();
        Debt debt = require(debtId, household.id());
        List<Anchor> kept = new ArrayList<>(anchors.findForDebt(household.id(), debt.id()));
        kept.sort(
                Comparator.comparing(Anchor::anchorDate)
                        .thenComparing(Anchor::writtenAt)
                        .reversed());
        UUID current = currentAnchor(kept, debt);
        int wanted = size < 1 ? DEFAULT_PAGE_SIZE : Math.min(size, MAXIMUM_PAGE_SIZE);
        int number = Math.max(page, 0);
        int from = (int) Math.min((long) number * wanted, kept.size());
        int to = Math.min(from + wanted, kept.size());
        List<KeptBalance> content = new ArrayList<>(to - from);
        for (Anchor anchor : kept.subList(from, to)) {
            content.add(view(anchor, current));
        }
        return new Page(
                content,
                number,
                wanted,
                kept.size(),
                (int) Math.ceil(kept.size() / (double) wanted));
    }

    /**
     * Adds an old statement.
     *
     * @param balance a decimal string, not negative, in the debt's currency
     * @param date before the debt's current balance date, and not before 1900
     * @throws com.budgetowl.common.ForbiddenException for a {@code VIEWER}
     * @throws NotFoundException for a debt that is not this household's
     * @throws InvalidRequestException {@code validation-failed} naming {@code balance} or {@code
     *     date}
     * @throws ConflictException {@code debt-balance-from-account} for a card's debt, which has no
     *     anchor of its own; {@code past-balance-limit-reached}
     */
    @Transactional
    public KeptBalance add(UUID actorId, UUID debtId, String balance, LocalDate date) {
        Household household = memberships.requireWriteAccess(actorId).household();
        Debt debt = locks.lock(debtId, household.id());
        if (debt.isBalanceFromAccount()) {
            throw DebtService.fromItsCard();
        }
        Money statement =
                AmountText.parse(balance, debt.currency(), AmountText.Sign.NOT_NEGATIVE, "balance");
        LocalDate day = DebtDates.requirePlausible(date, "date", balances.now());
        if (!day.isBefore(debt.anchorDate())) {
            throw new InvalidRequestException(
                    ErrorCode.VALIDATION_FAILED,
                    "an old statement is dated before the debt's current balance",
                    Map.of("field", "date"));
        }
        if (anchors.countPastStatements(household.id(), debt.id()) >= MAXIMUM_PER_DEBT) {
            throw new ConflictException(
                    ErrorCode.PAST_BALANCE_LIMIT_REACHED,
                    "this debt has the most old statements we allow");
        }
        UUID id = anchors.appendPastStatement(household.id(), debt.id(), day, statement.amount());
        // The history, and only the history, reads it: stale from its own day.
        events.publishEvent(new NetWorthHistoryChanged(household.id(), day));
        log.info(
                "debt old statement added householdId={} debtId={} anchorId={} byUserId={}",
                household.id(),
                debt.id(),
                id,
                actorId);
        return new KeptBalance(
                id, day, statement.amount(), DebtAnchorRepository.PAST_STATEMENT, true);
    }

    /**
     * Removes a kept balance: an old statement, or a confirmation or the creating balance that
     * another has since replaced (#74), so a mistyped date stops being read by the history. The
     * debt's current balance is not removable: it is today's, and is corrected by confirming a
     * statement or editing the debt. Nothing but the history changes: not {@code debts}, a payment
     * or the plan.
     *
     * @throws com.budgetowl.common.ForbiddenException for a {@code VIEWER}
     * @throws NotFoundException for a debt, or a kept balance of that debt, that is not this
     *     household's
     * @throws ConflictException {@code conflict} when the kept balance is the debt's current one
     */
    @Transactional
    public void remove(UUID actorId, UUID debtId, UUID anchorId) {
        Household household = memberships.requireWriteAccess(actorId).household();
        Debt debt = locks.lock(debtId, household.id());
        Anchor kept =
                anchors.findForDebt(household.id(), debt.id()).stream()
                        .filter(anchor -> anchor.id().equals(anchorId))
                        .findFirst()
                        .orElseThrow(() -> new NotFoundException("no such balance"));
        LocalDate removed;
        if (kept.isPastStatement()) {
            removed =
                    anchors.deletePastStatement(household.id(), debt.id(), anchorId)
                            .orElseThrow(() -> new NotFoundException("no such balance"));
        } else {
            // Worked out under the debt's lock, so a confirmation racing this one is either seen
            // here or waits until this has committed.
            UUID current = currentAnchor(anchors.findForDebt(household.id(), debt.id()), debt);
            if (anchorId.equals(current)) {
                throw new ConflictException(
                        ErrorCode.CONFLICT, "the debt's current balance cannot be removed");
            }
            removed =
                    anchors.deleteSuperseded(household.id(), debt.id(), anchorId, current)
                            .orElseThrow(() -> new NotFoundException("no such balance"));
        }
        // Removing a confirmation brings back what it superseded, from its own date on; removing
        // the earliest moves the debt's first day later. Either way: stale from its date.
        events.publishEvent(new NetWorthHistoryChanged(household.id(), removed));
        log.info(
                "debt kept balance removed householdId={} debtId={} anchorId={} pastStatement={}"
                        + " byUserId={}",
                household.id(),
                debt.id(),
                anchorId,
                kept.isPastStatement(),
                actorId);
    }

    /**
     * The kept anchor {@code debts} holds today: of those that are not old statements, the one
     * written last with the debt's own date and balance, else the one written last. Null when the
     * debt has none kept. Package-private for its test.
     */
    static UUID currentAnchor(List<Anchor> kept, Debt debt) {
        Anchor matching = null;
        Anchor latest = null;
        for (Anchor anchor : kept) {
            if (anchor.isPastStatement()) {
                continue;
            }
            if (latest == null || !anchor.writtenAt().isBefore(latest.writtenAt())) {
                latest = anchor;
            }
            boolean same =
                    anchor.anchorDate().equals(debt.anchorDate())
                            && anchor.balance().compareTo(debt.anchorBalance().amount()) == 0;
            if (same && (matching == null || !anchor.writtenAt().isBefore(matching.writtenAt()))) {
                matching = anchor;
            }
        }
        Anchor current = matching != null ? matching : latest;
        return current == null ? null : current.id();
    }

    private Debt require(UUID debtId, UUID householdId) {
        return debts.findByIdAndHouseholdId(debtId, householdId)
                .orElseThrow(() -> new NotFoundException("no such debt"));
    }

    private static KeptBalance view(Anchor anchor, UUID current) {
        return new KeptBalance(
                anchor.id(),
                anchor.anchorDate(),
                anchor.balance(),
                anchor.source(),
                anchor.isPastStatement() || !anchor.id().equals(current));
    }
}
