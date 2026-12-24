package com.budgetowl.advice.service;

import com.budgetowl.account.domain.AccountType;
import com.budgetowl.account.service.AccountService;
import com.budgetowl.account.service.AccountView;
import com.budgetowl.advice.domain.OverByAttribution.Piece;
import com.budgetowl.advice.persistence.DismissedTipRepository;
import com.budgetowl.common.NotFoundException;
import com.budgetowl.common.web.PageResponse;
import com.budgetowl.household.domain.Household;
import com.budgetowl.household.domain.HouseholdMember;
import com.budgetowl.household.service.MembershipService;
import com.budgetowl.period.service.PeriodSummary;
import com.budgetowl.period.service.PeriodSummaryService;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * A month's Over by and the tips that apply now (docs/features/money-flow.md, "Over by", "Tips").
 *
 * <p>Scoped as everything is: the household comes from the caller's verified membership and every
 * figure is read through it. Any member, a {@code VIEWER} included, may read; dismissing a tip is a
 * write, refused to a {@code VIEWER}. <b>Nothing here moves money</b>: a tip may offer to open Pay
 * a card, which records the payment itself (CLAUDE.md #13). Nothing here logs a name or an amount.
 */
@Service
public class AdviceService {

    private final MembershipService memberships;
    private final PeriodSummaryService summaries;
    private final AccountService accounts;
    private final CheckingForecasts forecasts;
    private final OverByFigures overBy;
    private final TipRules tipRules;
    private final DismissedTipRepository dismissed;
    private final Clock clock;

    public AdviceService(
            MembershipService memberships,
            PeriodSummaryService summaries,
            AccountService accounts,
            CheckingForecasts forecasts,
            OverByFigures overBy,
            TipRules tipRules,
            DismissedTipRepository dismissed,
            Clock clock) {
        this.memberships = memberships;
        this.summaries = summaries;
        this.accounts = accounts;
        this.forecasts = forecasts;
        this.overBy = overBy;
        this.tipRules = tipRules;
        this.dismissed = dismissed;
        this.clock = clock;
    }

    /** The month's Over by, and the tips the household has not dismissed. */
    @Transactional(readOnly = true)
    public MoneyAdvice advise(UUID actorId, YearMonth period) {
        HouseholdMember membership = memberships.requireMembership(actorId);
        AdviceContext context = context(actorId, membership.household(), period, true);
        List<Piece> unplanned = overBy.unplanned(context);
        List<Tip> tips = tipRules.tips(context, OverByFigures.byAccount(unplanned));
        Set<String> hidden = hidden(context.householdId(), tips);
        List<Tip> shown = new ArrayList<>();
        for (Tip tip : tips) {
            if (!hidden.contains(tip.key())) {
                shown.add(tip);
            }
        }
        return new MoneyAdvice(
                period,
                context.currency(),
                context.today(),
                overBy.figure(context, unplanned).orElse(null),
                shown);
    }

    /**
     * Hides a tip for the whole household. Only a tip the household is being offered now can be
     * dismissed, so no key a client makes up is ever stored. Dismissing one already dismissed is
     * not an error.
     *
     * @throws com.budgetowl.common.ForbiddenException for a {@code VIEWER}
     * @throws NotFoundException when no current tip has that key
     */
    @Transactional
    public void dismiss(UUID actorId, String key) {
        HouseholdMember membership = memberships.requireWriteAccess(actorId);
        Household household = membership.household();
        YearMonth month = YearMonth.from(LocalDate.now(clock));
        // Only the kind the key names is worked out: a card tip needs no month summary and no
        // ledger split, and the card-spending tip needs no card, bill or paycheck.
        List<Tip> offered;
        if (key.startsWith(TipRules.INTEREST_KEY)) {
            offered = tipRules.interestTips(context(actorId, household, month, false));
        } else if (key.startsWith(TipRules.SPENDING_KEY)) {
            AdviceContext context = context(actorId, household, month, true);
            offered =
                    tipRules
                            .cardSpending(
                                    context, OverByFigures.byAccount(overBy.unplanned(context)))
                            .stream()
                            .toList();
        } else {
            offered = List.of();
        }
        if (offered.stream().noneMatch(tip -> tip.key().equals(key))) {
            throw new NotFoundException("no current tip has that key");
        }
        dismissed.dismiss(UUID.randomUUID(), household.id(), key, actorId, Instant.now(clock));
    }

    private Set<String> hidden(UUID householdId, List<Tip> tips) {
        if (tips.isEmpty()) {
            return Set.of();
        }
        List<String> keys = tips.stream().map(Tip::key).toList();
        return new HashSet<>(dismissed.dismissedAmong(householdId, keys));
    }

    /**
     * @param withSummary false for a card tip's dismissal, which reads no month figure: the context
     *     then carries no summary
     */
    private AdviceContext context(
            UUID actorId, Household household, YearMonth period, boolean withSummary) {
        LocalDate today = LocalDate.now(clock);
        PeriodSummary summary = withSummary ? summaries.summarise(actorId, period) : null;
        Map<UUID, AccountView> byId = new LinkedHashMap<>();
        for (AccountView account :
                accounts.list(actorId, true, 0, PageResponse.MAXIMUM_SIZE).accounts()) {
            byId.put(account.id(), account);
        }
        List<AccountView> checking = open(byId, household, AccountType.CHECKING);
        List<AccountView> savings = open(byId, household, AccountType.SAVINGS);
        return new AdviceContext(
                actorId,
                household.id(),
                household.baseCurrency(),
                today,
                period,
                Map.copyOf(byId),
                checking,
                savings,
                summary,
                forecasts.start(actorId, today, checking.size() == 1));
    }

    /** The open accounts of a type in the base currency, the most money first. */
    private static List<AccountView> open(
            Map<UUID, AccountView> byId, Household household, AccountType type) {
        List<AccountView> found = new ArrayList<>();
        for (AccountView account : byId.values()) {
            if (account.type() == type
                    && !account.archived()
                    && account.balance().currency().equals(household.baseCurrency())) {
                found.add(account);
            }
        }
        found.sort(
                Comparator.comparing(AccountView::balance)
                        .reversed()
                        .thenComparing(account -> account.id().toString()));
        return List.copyOf(found);
    }
}
