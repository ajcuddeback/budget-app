package com.budgetowl.advice.service;

import com.budgetowl.account.domain.AccountType;
import com.budgetowl.account.domain.CardTerms;
import com.budgetowl.account.service.AccountView;
import com.budgetowl.advice.domain.CashRunway;
import com.budgetowl.advice.domain.InterestEstimate;
import com.budgetowl.advice.domain.InterestEstimate.Carried;
import com.budgetowl.advice.persistence.AdviceLedgerRepository;
import com.budgetowl.advice.persistence.UnpaidCardItem;
import com.budgetowl.card.domain.CardsDue;
import com.budgetowl.common.Money;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;

/**
 * The rule-based tips (docs/features/money-flow.md, "Tips"; #31 part 3). No model and no outside
 * service: arithmetic over the household's own figures, the same figures What's left and Over by
 * use. Read-only.
 *
 * <ol>
 *   <li><b>Pay a card to avoid interest.</b> For an open card in the base currency that owes
 *       something and has an APR above zero and a due day: <i>pay its whole balance from a checking
 *       account before the due date to avoid about this interest</i> ({@link InterestEstimate}).
 *       Offered only when the checking account can pay it <b>today</b> and still meet every bill
 *       due before the due date ({@link CashRunway#payingToday}), and only when the interest comes
 *       to at least one whole unit. Cards are taken most interest first, and each tip's payment is
 *       held against its account for the next, so two tips together are still affordable.
 *   <li><b>Card spending past what's left.</b> When the month's card spending outside the plan is
 *       more than a What's left that is not below zero. Below zero, Over by says it instead.
 * </ol>
 */
@Service
public class TipRules {

    /** Interest below this many whole units is not worth a tip. */
    static final BigDecimal SMALLEST_INTEREST = BigDecimal.ONE;

    /**
     * The most unpaid card items read for the interest estimates, newest first across every card.
     * Older ones past it count as the part of a balance no item explains, at {@link
     * InterestEstimate#UNKNOWN_AGE_DAYS}.
     */
    static final int MAXIMUM_ITEMS = 2_000;

    /** A card tip's key names the card and its due date; the card-spending tip's, the month. */
    static final String INTEREST_KEY = "card-interest:";

    static final String SPENDING_KEY = "card-spending:";

    private final AdviceLedgerRepository ledger;
    private final OverByFigures overBy;

    public TipRules(AdviceLedgerRepository ledger, OverByFigures overBy) {
        this.ledger = ledger;
        this.overBy = overBy;
    }

    /** Every tip that applies now, dismissed ones included; the caller filters. */
    List<Tip> tips(AdviceContext context, Map<UUID, BigDecimal> unplannedByAccount) {
        if (!context.isCurrentMonth()) {
            return List.of();
        }
        List<Tip> tips = new ArrayList<>(interestTips(context));
        cardSpending(context, unplannedByAccount).ifPresent(tips::add);
        return List.copyOf(tips);
    }

    private record Candidate(
            AccountView card, Money owed, LocalDate dueDate, InterestEstimate estimate) {}

    /**
     * The pay-a-card tips. Every card's unpaid items are read in one query; what a card owes, its
     * APR and its due date come from the account itself.
     */
    List<Tip> interestTips(AdviceContext context) {
        if (!context.isCurrentMonth()) {
            return List.of();
        }
        List<AccountView> cards = new ArrayList<>();
        for (AccountView account : context.accountsById().values()) {
            CardTerms terms = account.cardTerms();
            if (account.type() == AccountType.CREDIT_CARD
                    && !account.archived()
                    && account.balance().currency().equals(context.currency())
                    && terms != null
                    && terms.dueDay() != null
                    && terms.apr() != null
                    && terms.apr().signum() > 0
                    && account.balance().isNegative()) {
                cards.add(account);
            }
        }
        if (cards.isEmpty()) {
            return List.of();
        }
        Map<UUID, List<Carried>> carried = new HashMap<>();
        for (UnpaidCardItem item :
                ledger.unpaidCardItems(
                        context.householdId(),
                        cards.stream().map(AccountView::id).toList(),
                        PageRequest.of(0, MAXIMUM_ITEMS))) {
            carried.computeIfAbsent(item.accountId(), id -> new ArrayList<>())
                    .add(new Carried(item.date(), item.owed()));
        }
        List<Candidate> candidates = new ArrayList<>();
        for (AccountView card : cards) {
            Money owed = card.balance().negated();
            LocalDate due = CardsDue.nextDueDate(context.today(), card.cardTerms().dueDay());
            InterestEstimate estimate =
                    InterestEstimate.of(
                            owed.amount(),
                            card.cardTerms().apr(),
                            carried.getOrDefault(card.id(), List.of()),
                            due);
            if (estimate.interest().compareTo(SMALLEST_INTEREST) >= 0) {
                candidates.add(new Candidate(card, owed, due, estimate));
            }
        }
        candidates.sort(
                Comparator.comparing((Candidate c) -> c.estimate().interest())
                        .reversed()
                        .thenComparing(c -> c.card().id().toString()));

        Map<UUID, BigDecimal> heldBack = new HashMap<>();
        List<Tip> tips = new ArrayList<>();
        for (Candidate candidate : candidates) {
            payFrom(context, candidate, heldBack).ifPresent(tips::add);
        }
        return tips;
    }

    /**
     * The tip for one card, from the first checking account (most money first) that can pay it
     * today and still meet its bills before the due date; that payment is then held against the
     * account for the next card. Empty when none can.
     */
    private Optional<Tip> payFrom(
            AdviceContext context, Candidate candidate, Map<UUID, BigDecimal> heldBack) {
        AccountView card = candidate.card();
        Money owed = candidate.owed();
        Set<UUID> cardDebts = overBy.cardDebts(context, card.id());
        for (AccountView checking : context.checking()) {
            BigDecimal available =
                    checking.balance()
                            .amount()
                            .subtract(heldBack.getOrDefault(checking.id(), BigDecimal.ZERO));
            CashRunway.Result run =
                    CashRunway.payingToday(
                            available,
                            owed.amount(),
                            context.forecast()
                                    .movements(checking.id(), cardDebts, candidate.dueDate()));
            if (run.covers()) {
                heldBack.merge(checking.id(), owed.amount(), BigDecimal::add);
                return Optional.of(
                        new Tip(
                                INTEREST_KEY + card.id() + ":" + candidate.dueDate(),
                                Tip.Kind.PAY_CARD_TO_AVOID_INTEREST,
                                card.id(),
                                card.name(),
                                checking.id(),
                                checking.name(),
                                owed,
                                candidate.dueDate(),
                                money(context, candidate.estimate().interest()),
                                candidate.estimate().apr(),
                                candidate.estimate().days(),
                                money(context, available),
                                money(context, run.bills()),
                                money(context, run.income()),
                                money(context, run.lowest()),
                                null,
                                List.of()));
            }
        }
        return Optional.empty();
    }

    /** The card-spending tip, if it applies. */
    Optional<Tip> cardSpending(AdviceContext context, Map<UUID, BigDecimal> unplannedByAccount) {
        if (!context.isCurrentMonth()) {
            return Optional.empty();
        }
        Money left = context.summary().left();
        if (left.isNegative()) {
            return Optional.empty();
        }
        List<Tip.CardShare> shares = new ArrayList<>();
        BigDecimal total = BigDecimal.ZERO;
        for (AccountView account : context.accountsById().values()) {
            BigDecimal spent = unplannedByAccount.get(account.id());
            if (account.type() == AccountType.CREDIT_CARD && spent != null && spent.signum() > 0) {
                shares.add(new Tip.CardShare(account.id(), account.name(), money(context, spent)));
                total = total.add(spent);
            }
        }
        if (total.compareTo(left.amount()) <= 0) {
            return Optional.empty();
        }
        shares.sort(
                Comparator.comparing((Tip.CardShare share) -> share.amount())
                        .reversed()
                        .thenComparing(share -> share.accountId().toString()));
        return Optional.of(
                new Tip(
                        SPENDING_KEY + context.period(),
                        Tip.Kind.CARD_SPENDING_PAST_LEFT,
                        null,
                        null,
                        null,
                        null,
                        money(context, total),
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        left,
                        shares));
    }

    private static Money money(AdviceContext context, BigDecimal amount) {
        return Money.of(amount, context.currency());
    }
}
