package com.budgetowl.planlink.service;

import com.budgetowl.account.domain.Account;
import com.budgetowl.account.persistence.AccountRepository;
import com.budgetowl.common.CalendarRange;
import com.budgetowl.common.NotFoundException;
import com.budgetowl.household.domain.Household;
import com.budgetowl.household.service.MembershipService;
import com.budgetowl.payee.domain.Payee;
import com.budgetowl.payee.persistence.PayeeRepository;
import com.budgetowl.planlink.service.PlanLinkViews.Candidates;
import com.budgetowl.planlink.service.PlanLinkViews.FormQuery;
import com.budgetowl.planlink.service.PlanLinkViews.Kind;
import com.budgetowl.planlink.service.PlanLinkViews.Reason;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * What a transaction that is not saved yet could pay (#115): the choices behind the entry form's
 * "Pays a bill" and "Paycheck" fields.
 *
 * <p><b>Narrow on purpose.</b> Only occurrences due within {@link #FORM_DAYS} days either side of
 * the date, nearest first, and a suggestion only when a charge rule for the payee and account says
 * so or the payee's name is the bill's. Never on the amount alone: the amount is an informational
 * flag. The same suggestion rule as {@code GET /api/transactions/{id}/plan-candidates}, which this
 * service shares its code with.
 *
 * <p>Reads only, open to any member. Every id is looked up through the caller's household, and one
 * that is not theirs is a {@code 404}. Nothing is written: a payee that does not exist yet is not
 * created by asking.
 */
@Service
public class PlanLinkFormService {

    /** Days either side of the date: "about a week". */
    public static final int FORM_DAYS = 7;

    /** A week either side can touch the month on either side of the date's own, no more. */
    private static final int MONTHS_EACH_SIDE = 1;

    private final MembershipService memberships;
    private final AccountRepository accounts;
    private final PayeeRepository payees;
    private final PlanLinkCandidateService candidates;

    public PlanLinkFormService(
            MembershipService memberships,
            AccountRepository accounts,
            PayeeRepository payees,
            PlanLinkCandidateService candidates) {
        this.memberships = memberships;
        this.accounts = accounts;
        this.payees = payees;
        this.candidates = candidates;
    }

    /**
     * @throws NotFoundException for an account or payee that is not this household's
     */
    @Transactional(readOnly = true)
    public Candidates candidates(UUID actorId, FormQuery query) {
        Household household = memberships.requireMembership(actorId).household();
        UUID householdId = household.id();
        CalendarRange.within(query.date(), "date");
        Account account = null;
        if (query.accountId() != null) {
            account =
                    accounts.findByIdAndHouseholdId(query.accountId(), householdId)
                            .orElseThrow(() -> new NotFoundException("no such account"));
        }
        UUID payeeId = null;
        String payeeName = null;
        if (query.payeeId() != null) {
            Payee payee =
                    payees.findByIdAndHouseholdId(query.payeeId(), householdId)
                            .orElseThrow(() -> new NotFoundException("no such payee"));
            payeeId = payee.id();
            payeeName = payee.name();
        } else if (query.payeeName() != null && !query.payeeName().isBlank()) {
            payeeName = query.payeeName().trim();
            payeeId = payees.findByName(householdId, payeeName).map(Payee::id).orElse(null);
        }

        String base = household.baseCurrency().getCurrencyCode();
        boolean foreign =
                (account != null && !account.currency().equals(household.baseCurrency()))
                        || (query.currency() != null && !query.currency().equals(base));
        if (foreign) {
            return new Candidates(
                    null, Kind.NONE, Reason.FOREIGN_CURRENCY, base, List.of(), List.of(), false);
        }
        BigDecimal amount = query.amount() == null ? null : new BigDecimal(query.amount()).abs();
        return query.direction() == PlanLinkViews.Direction.OUT
                ? candidates.billCandidates(
                        actorId,
                        household,
                        null,
                        query.date(),
                        amount,
                        payeeId,
                        payeeName,
                        query.accountId(),
                        MONTHS_EACH_SIDE,
                        FORM_DAYS)
                : candidates.incomeCandidates(
                        actorId,
                        household,
                        null,
                        query.date(),
                        amount,
                        payeeName,
                        MONTHS_EACH_SIDE,
                        FORM_DAYS);
    }
}
