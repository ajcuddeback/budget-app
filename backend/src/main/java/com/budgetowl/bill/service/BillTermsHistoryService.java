package com.budgetowl.bill.service;

import com.budgetowl.bill.domain.Bill;
import com.budgetowl.bill.domain.BillTerms;
import com.budgetowl.bill.persistence.BillRepository;
import com.budgetowl.bill.persistence.BillTermsRepository;
import com.budgetowl.common.ConflictException;
import com.budgetowl.common.ErrorCode;
import com.budgetowl.common.Money;
import com.budgetowl.common.NotFoundException;
import com.budgetowl.household.domain.Household;
import com.budgetowl.household.service.MembershipService;
import com.budgetowl.networth.service.NetWorthHistoryChanged;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Currency;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * A bill's amount terms by date (ADR-0056, docs/features/bills-and-income.md): the one place that
 * answers <em>"the terms of bill B on day D"</em>, and the only one that writes them.
 *
 * <p><b>Every reader of a bill's expected amount, whether it varies, or its tolerance goes through
 * {@link #timeline}.</b> The {@code bills} columns are a mirror of the row in force on the day of
 * the last write, kept for a release that reads them, and an architecture test forbids reading them
 * anywhere else. A reader that did would silently answer today's terms for last March.
 *
 * <p>Authorization stays in the callers: {@code BillService} resolves the household and the role,
 * and the two public endpoints here do the same for themselves. The timeline readers take the
 * household id of a membership somebody else has already verified, as every reader of financial
 * data does.
 *
 * <p>Nothing here logs an amount.
 */
@Service
public class BillTermsHistoryService {

    /**
     * The cap on one bill's rows. Each change from a date adds one, so without a bound a caller
     * holding write access could add rows until the disk filled.
     */
    public static final int MAXIMUM_TERMS_PER_BILL = 1_000;

    private static final Logger log = LoggerFactory.getLogger(BillTermsHistoryService.class);

    private final BillTermsRepository terms;
    private final BillRepository bills;
    private final MembershipService memberships;
    private final ApplicationEventPublisher events;
    private final Clock clock;

    public BillTermsHistoryService(
            BillTermsRepository terms,
            BillRepository bills,
            MembershipService memberships,
            ApplicationEventPublisher events,
            Clock clock) {
        this.terms = terms;
        this.bills = bills;
        this.memberships = memberships;
        this.events = events;
        this.clock = clock;
    }

    // ------------------------------------------------------------------------------- reading

    /** Every bill's terms in the household, in one query. */
    @Transactional(readOnly = true)
    public BillTermsTimeline timeline(UUID householdId) {
        return new BillTermsTimeline(terms.findForHousehold(householdId));
    }

    /** The terms of these bills, in one query. */
    @Transactional(readOnly = true)
    public BillTermsTimeline timeline(UUID householdId, Collection<UUID> billIds) {
        if (billIds.isEmpty()) {
            return new BillTermsTimeline(List.of());
        }
        return new BillTermsTimeline(terms.findForBills(householdId, billIds));
    }

    /** The bill's rows, oldest first. A {@code VIEWER} may read them. */
    @Transactional(readOnly = true)
    public List<BillTermsView> list(UUID actorId, UUID billId) {
        Household household = memberships.requireMembership(actorId).household();
        Bill bill = require(billId, household.id());
        Currency currency = household.baseCurrency();
        List<BillTermsView> views = new ArrayList<>();
        for (BillTerms row : timeline(household.id(), List.of(bill.id())).rowsOf(bill.id())) {
            views.add(
                    new BillTermsView(
                            row.id(),
                            row.effectiveFrom().orElse(null),
                            Money.of(row.expectedAmount(), currency),
                            row.amountVaries(),
                            row.tolerance().orElse(null)));
        }
        return List.copyOf(views);
    }

    // ------------------------------------------------------------------------------- writing

    /**
     * A new bill's first terms, undated, from the figures it was created with.
     *
     * @param saved the bill, already saved
     */
    @Transactional
    public void writeFirst(Bill saved, Currency baseCurrency) {
        terms.save(
                BillTerms.of(
                        saved,
                        null,
                        Money.of(saved.expectedAmount(), baseCurrency),
                        saved.amountVaries(),
                        saved.tolerance().orElse(null),
                        baseCurrency));
    }

    /**
     * Changes the amount terms from {@code from}: the rows that start on or after it are replaced
     * by one row, the figures of the row in force then with whatever was sent laid over them.
     * Nothing is written when the result equals the row in force at {@code from} — an older app
     * that resends today's figures with every edit does not add a row each time, or drop a change
     * scheduled for later.
     *
     * <p>Also writes the mirror: the {@code bills} columns follow the row in force today.
     *
     * @param amount null to keep the amount
     * @param amountVaries null to keep it, and the tolerance with it
     * @param tolerance with {@code amountVaries}: required when it varies, null when it does not
     * @return whether a row was written
     * @throws ConflictException {@code conflict} for a bill that has changed too many times
     * @throws IllegalArgumentException for figures {@link BillTerms#of} refuses
     */
    @Transactional
    public boolean change(
            Bill bill,
            Currency baseCurrency,
            LocalDate from,
            Money amount,
            Boolean amountVaries,
            BigDecimal tolerance) {
        UUID householdId = bill.householdId();
        List<BillTerms> rows = terms.findForBills(householdId, List.of(bill.id()));
        BillTerms base = BillTerms.inEffectOn(rows, from);

        Money newAmount = amount == null ? Money.of(base.expectedAmount(), baseCurrency) : amount;
        boolean newVaries = amountVaries == null ? base.amountVaries() : amountVaries;
        BigDecimal newTolerance = amountVaries == null ? base.tolerance().orElse(null) : tolerance;
        BillTerms candidate =
                BillTerms.of(bill, from, newAmount, newVaries, newTolerance, baseCurrency);

        boolean written = !candidate.sameFiguresAs(base);
        List<BillTerms> after = rows;
        if (written) {
            if (rows.size() >= MAXIMUM_TERMS_PER_BILL) {
                throw new ConflictException(
                        ErrorCode.CONFLICT, "this bill has changed too many times");
            }
            terms.deleteFrom(householdId, bill.id(), from);
            terms.save(candidate);
            after = new ArrayList<>();
            for (BillTerms row : rows) {
                // The rule the planner applies to its values too (#85).
                if (!BillTermRow.replacedBy(row.effectiveFrom().orElse(null), from)) {
                    after.add(row);
                }
            }
            after.add(candidate);
            // From the first day the change touches: nothing before it moves.
            events.publishEvent(new NetWorthHistoryChanged(householdId, from));
            bill.touch();
        }
        mirror(bill, BillTerms.inEffectOn(after, LocalDate.now(clock)), baseCurrency);
        return written;
    }

    /**
     * Removes one row of a bill's amount history; the figures fall back to the row before it. A
     * {@code VIEWER} may not, and the first row may not be removed.
     *
     * @throws NotFoundException for a row that is not this bill's, or a bill that is not this
     *     household's
     * @throws ConflictException {@code terms-first-row-required}
     */
    @Transactional
    public void remove(UUID actorId, UUID billId, UUID termsId) {
        Household household = memberships.requireWriteAccess(actorId).household();
        Currency currency = household.baseCurrency();
        Bill bill = require(billId, household.id());
        BillTerms row =
                terms.findOne(household.id(), billId, termsId)
                        .orElseThrow(() -> new NotFoundException("no such terms"));
        LocalDate from =
                row.effectiveFrom()
                        .orElseThrow(
                                () ->
                                        new ConflictException(
                                                ErrorCode.TERMS_FIRST_ROW_REQUIRED,
                                                "the first terms have always applied and stay"));
        List<BillTerms> rows = terms.findForBills(household.id(), List.of(billId));
        terms.delete(row);
        List<BillTerms> after = new ArrayList<>(rows);
        after.removeIf(other -> other.id().equals(termsId));
        events.publishEvent(new NetWorthHistoryChanged(household.id(), from));
        bill.touch();
        mirror(bill, BillTerms.inEffectOn(after, LocalDate.now(clock)), currency);
        bills.saveAndFlush(bill);
        log.info(
                "bill terms removed householdId={} billId={} termsId={} byUserId={}",
                household.id(),
                billId,
                termsId,
                actorId);
    }

    /** The {@code bills} columns follow the row in force: the mirror an older release reads. */
    private static void mirror(Bill bill, BillTerms inForce, Currency baseCurrency) {
        bill.expect(Money.of(inForce.expectedAmount(), baseCurrency), baseCurrency);
        bill.variesBy(inForce.amountVaries(), inForce.tolerance().orElse(null));
    }

    private Bill require(UUID billId, UUID householdId) {
        return bills.findByIdAndHouseholdId(billId, householdId)
                .orElseThrow(() -> new NotFoundException("no such bill"));
    }
}
