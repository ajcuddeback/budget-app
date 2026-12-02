package com.budgetowl.debt.service;

import com.budgetowl.common.ConflictException;
import com.budgetowl.common.ErrorCode;
import com.budgetowl.common.NotFoundException;
import com.budgetowl.debt.domain.Debt;
import com.budgetowl.debt.domain.DebtTermsRow;
import com.budgetowl.debt.persistence.DebtRepository;
import com.budgetowl.debt.persistence.DebtTermsRowRepository;
import com.budgetowl.household.domain.Household;
import com.budgetowl.household.service.MembershipService;
import com.budgetowl.networth.service.NetWorthHistoryChanged;
import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * A debt's terms by month (ADR-0056, docs/features/bills-and-income.md): the one place that answers
 * <em>"the terms of debt X in month M"</em>, and the only one that writes them.
 *
 * <p><b>Every reader of a debt's rate, minimum, payment, horizon, per-payment parts or extra goes
 * through {@link #timeline}.</b> The {@code debts} columns are a mirror of the row in force on the
 * day of the last write, kept for a release that reads them, and an architecture test forbids
 * reading them anywhere else.
 *
 * <p>Authorization stays in the callers, except the two endpoints here ({@link #list}, {@link
 * #remove}), which resolve the household and the role for themselves.
 *
 * <p>Nothing here logs an amount or a rate.
 */
@Service
public class DebtTermsHistoryService {

    /**
     * The cap on one debt's rows. Each change from a month adds one, so without a bound a caller
     * holding write access could add rows until the disk filled.
     */
    public static final int MAXIMUM_ROWS_PER_DEBT = 600;

    private static final Logger log = LoggerFactory.getLogger(DebtTermsHistoryService.class);

    private final DebtTermsRowRepository rows;
    private final DebtRepository debts;
    private final MembershipService memberships;
    private final ApplicationEventPublisher events;
    private final Clock clock;

    public DebtTermsHistoryService(
            DebtTermsRowRepository rows,
            DebtRepository debts,
            MembershipService memberships,
            ApplicationEventPublisher events,
            Clock clock) {
        this.rows = rows;
        this.debts = debts;
        this.memberships = memberships;
        this.events = events;
        this.clock = clock;
    }

    // ------------------------------------------------------------------------------- reading

    /** Every debt's terms in the household, in one query. */
    @Transactional(readOnly = true)
    public DebtTermsTimeline timeline(UUID householdId) {
        return new DebtTermsTimeline(rows.findForHousehold(householdId));
    }

    /** The terms of these debts, in one query. */
    @Transactional(readOnly = true)
    public DebtTermsTimeline timeline(UUID householdId, Collection<UUID> debtIds) {
        if (debtIds.isEmpty()) {
            return new DebtTermsTimeline(List.of());
        }
        return new DebtTermsTimeline(rows.findForDebts(householdId, debtIds));
    }

    /** The debt's rows, oldest first. A {@code VIEWER} may read them. */
    @Transactional(readOnly = true)
    public List<DebtTermsRowView> list(UUID actorId, UUID debtId) {
        Household household = memberships.requireMembership(actorId).household();
        Debt debt = require(debtId, household.id());
        List<DebtTermsRowView> views = new ArrayList<>();
        for (DebtTermsRow row : timeline(household.id(), List.of(debt.id())).rowsOf(debt.id())) {
            DebtTermsInForce terms = new DebtTermsInForce(debt.currency(), row);
            views.add(
                    new DebtTermsRowView(
                            row.id(),
                            row.effectiveMonth().orElse(null),
                            terms.apr().orElse(null),
                            terms.minimumPayment(),
                            terms.payment().orElse(null),
                            terms.monthsLeft().orElse(null),
                            terms.payoffMonth().orElse(null),
                            terms.originalTermMonths().orElse(null),
                            terms.escrowPerPayment().orElse(null),
                            terms.insurancePerPayment().orElse(null),
                            terms.feesPerPayment().orElse(null),
                            terms.extraPerMonth().orElse(null)));
        }
        return List.copyOf(views);
    }

    // ------------------------------------------------------------------------------- writing

    /**
     * The row in force in {@code month}, for a change from it to start from. The caller copies it
     * ({@link DebtTermsRow#copyFrom}) and changes the copy.
     */
    @Transactional(readOnly = true)
    public DebtTermsRow inForce(Debt debt, YearMonth month) {
        return timeline(debt.householdId(), List.of(debt.id())).inMonth(debt.id(), month);
    }

    /**
     * Writes a new debt's first row, undated.
     *
     * @param saved the debt, already saved
     * @param first the draft the creation built and validated
     */
    @Transactional
    public void writeFirst(Debt saved, DebtTermsRow first) {
        first.forDebt(saved.id());
        rows.save(first);
    }

    /**
     * Replaces the rows that start on or after {@code month} with {@code draft}, which starts in
     * it. Nothing is written when the draft carries the figures of {@code base}, the row in force
     * in {@code month}: an older app that resends today's figures with every edit does not add a
     * row each time, or drop a change scheduled for later.
     *
     * <p>Also writes the mirror: the {@code debts} columns follow the row in force this month.
     *
     * @return whether a row was written
     * @throws ConflictException {@code conflict} for a debt that has changed too many times
     */
    @Transactional
    public boolean replaceFrom(Debt debt, YearMonth month, DebtTermsRow base, DebtTermsRow draft) {
        UUID householdId = debt.householdId();
        List<DebtTermsRow> all = rows.findForDebts(householdId, List.of(debt.id()));
        boolean written = !draft.sameFiguresAs(base);
        List<DebtTermsRow> after = all;
        if (written) {
            if (all.size() >= MAXIMUM_ROWS_PER_DEBT) {
                throw new ConflictException(
                        ErrorCode.CONFLICT, "this debt has changed terms too many times");
            }
            LocalDate first = month.atDay(1);
            rows.deleteFrom(householdId, debt.id(), first);
            draft.forDebt(debt.id());
            rows.save(draft);
            after = new ArrayList<>();
            for (DebtTermsRow row : all) {
                if (row.effectiveMonth().filter(from -> !from.isBefore(month)).isEmpty()) {
                    after.add(row);
                }
            }
            after.add(draft);
            // From the first day of the month: nothing before it moves.
            events.publishEvent(new NetWorthHistoryChanged(householdId, first));
        }
        mirror(debt, DebtTermsRow.inEffectIn(after, YearMonth.now(clock)));
        return written;
    }

    /**
     * Removes one row of a debt's history of terms; the figures fall back to the row before it. A
     * {@code VIEWER} may not, and the first row may not be removed.
     *
     * @throws NotFoundException for a row that is not this debt's, or a debt that is not this
     *     household's
     * @throws ConflictException {@code terms-first-row-required}
     */
    @Transactional
    public void remove(UUID actorId, UUID debtId, UUID termsId) {
        Household household = memberships.requireWriteAccess(actorId).household();
        Debt debt = require(debtId, household.id());
        // A settled debt takes no new terms, and taking one away is a new terms too.
        DebtService.requireNotSettled(debt);
        DebtTermsRow row =
                rows.findOne(household.id(), debtId, termsId)
                        .orElseThrow(() -> new NotFoundException("no such terms"));
        YearMonth from =
                row.effectiveMonth()
                        .orElseThrow(
                                () ->
                                        new ConflictException(
                                                ErrorCode.TERMS_FIRST_ROW_REQUIRED,
                                                "the first terms have always applied and stay"));
        List<DebtTermsRow> all = rows.findForDebts(household.id(), List.of(debtId));
        rows.delete(row);
        List<DebtTermsRow> after = new ArrayList<>(all);
        after.removeIf(other -> other.id().equals(termsId));
        events.publishEvent(new NetWorthHistoryChanged(household.id(), from.atDay(1)));
        mirror(debt, DebtTermsRow.inEffectIn(after, YearMonth.now(clock)));
        // The version moves although the mirror may not have: a writer holding the old one is
        // refused.
        debt.touch();
        debts.saveAndFlush(debt);
        log.info(
                "debt terms removed householdId={} debtId={} termsId={} byUserId={}",
                household.id(),
                debtId,
                termsId,
                actorId);
    }

    /**
     * Writes {@code row}'s figures onto the {@code debts} columns: the mirror an older release
     * reads. Never read back as terms.
     */
    public void mirror(Debt debt, DebtTermsRow row) {
        DebtTermsInForce terms = new DebtTermsInForce(debt.currency(), row);
        debt.setMinimumPayment(terms.minimumPayment());
        terms.apr().ifPresentOrElse(debt::enterApr, debt::releaseApr);
        terms.payment().ifPresentOrElse(debt::enterPayment, debt::releasePayment);
        if (terms.monthsLeft().isPresent()) {
            debt.enterMonthsLeft(terms.monthsLeft().orElseThrow());
        } else if (terms.payoffMonth().isPresent()) {
            debt.enterPayoffMonth(terms.payoffMonth().orElseThrow());
        } else {
            debt.releaseHorizon();
        }
        debt.setEscrowPerPayment(terms.escrowPerPayment().orElse(null));
        debt.setInsurancePerPayment(terms.insurancePerPayment().orElse(null));
        debt.setFeesPerPayment(terms.feesPerPayment().orElse(null));
        debt.setExtraPerMonth(terms.extraPerMonth().orElse(null));
        debt.setOriginalTermMonths(terms.originalTermMonths().orElse(null));
    }

    private Debt require(UUID debtId, UUID householdId) {
        return debts.findByIdAndHouseholdId(debtId, householdId)
                .orElseThrow(() -> new NotFoundException("no such debt"));
    }
}
