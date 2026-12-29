package com.budgetowl.rule.service;

import com.budgetowl.household.domain.Household;
import com.budgetowl.household.service.MembershipService;
import com.budgetowl.planlink.service.AutomaticBillPayment;
import com.budgetowl.rule.domain.RecentMatches;
import com.budgetowl.rule.domain.RecentMatches.Recent;
import com.budgetowl.rule.domain.RuleMatcher;
import com.budgetowl.rule.domain.RuleMatcher.Candidate;
import com.budgetowl.rule.persistence.RuleOverviewLedger;
import com.budgetowl.rule.persistence.RuleOverviewLedger.AnswerRow;
import com.budgetowl.rule.persistence.RuleOverviewLedger.Counts;
import com.budgetowl.rule.persistence.RuleOverviewLedger.NameRow;
import com.budgetowl.rule.service.RuleOverviewViews.BankRowRule;
import com.budgetowl.rule.service.RuleOverviewViews.BillRule;
import com.budgetowl.rule.service.RuleOverviewViews.CategoriseRule;
import com.budgetowl.rule.service.RuleOverviewViews.Overview;
import com.budgetowl.rule.service.RuleOverviewViews.RecentView;
import com.budgetowl.rule.service.RuleOverviewViews.Summary;
import com.budgetowl.rule.service.RuleViews.RuleView;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The Rules page (docs/features/rules.md): every kind of automatic rule in one read, each with what
 * it matched recently, and the summary the shell lists the page by.
 *
 * <p><b>Read-only, and any member may read.</b> The household is the caller's own, from their
 * membership; neither read takes an id. Changes go through each kind's own routes, which check the
 * role first: this service writes nothing.
 */
@Service
public class RuleOverviewService {

    /** How far back "matched recently" looks, and how many rows it reads at most. */
    static final int RECENT_DAYS = 90;

    static final int RECENT_ROWS = 2_000;

    /** Remembered bank-row answers the page lists; the rest are counted. */
    static final int BANK_ROWS = 200;

    private final MembershipService memberships;
    private final RuleService rules;
    private final RuleBook book;
    private final RuleOverviewLedger ledger;
    private final AutomaticBillPayment automatic;
    private final Clock clock;

    public RuleOverviewService(
            MembershipService memberships,
            RuleService rules,
            RuleBook book,
            RuleOverviewLedger ledger,
            AutomaticBillPayment automatic,
            Clock clock) {
        this.memberships = memberships;
        this.rules = rules;
        this.book = book;
        this.ledger = ledger;
        this.automatic = automatic;
        this.clock = clock;
    }

    /**
     * Listed in More when the household has a bank connection or any rule at all (rule 7): rules
     * mostly act on rows that arrive on their own, and nobody loses the way to a rule they have.
     */
    @Transactional(readOnly = true)
    public Summary summary(UUID actorId) {
        UUID householdId = memberships.requireMembership(actorId).household().id();
        Counts counts = ledger.counts(householdId);
        return new Summary(counts.bankConnected() || counts.total() > 0, counts.total());
    }

    @Transactional(readOnly = true)
    public Overview overview(UUID actorId) {
        Household household = memberships.requireMembership(actorId).household();
        UUID householdId = household.id();
        List<RecentMatches.Row> recent =
                ledger.recentRows(
                        householdId, LocalDate.now(clock).minusDays(RECENT_DAYS), RECENT_ROWS);

        List<RuleView> ordered = rules.list(actorId);
        Map<UUID, Candidate> candidates = book.load(householdId).byId();
        List<Candidate> inOrder = new ArrayList<>(ordered.size());
        for (RuleView rule : ordered) {
            Candidate candidate = candidates.get(rule.id());
            if (candidate != null) {
                inOrder.add(candidate);
            }
        }
        Map<UUID, Recent> categorised = RecentMatches.firstMatch(inOrder, recent);
        List<CategoriseRule> categorise = new ArrayList<>(ordered.size());
        for (RuleView rule : ordered) {
            categorise.add(
                    new CategoriseRule(
                            rule, RecentView.of(categorised.getOrDefault(rule.id(), Recent.NONE))));
        }

        List<NameRow> names = ledger.statementNames(householdId);
        List<Candidate> nameCandidates = new ArrayList<>(names.size());
        for (NameRow name : names) {
            nameCandidates.add(
                    new Candidate(
                            name.id(),
                            name.matchKind(),
                            RuleMatcher.fold(name.matchText()),
                            name.accountId(),
                            null,
                            null,
                            null,
                            null));
        }
        Map<UUID, Recent> named = RecentMatches.everyMatch(nameCandidates, recent);
        String currency = household.baseCurrency().getCurrencyCode();
        // A bill that pays a card is never marked by a name (BillMatchDecider): the card payment
        // marks it. Asked once per bill, by the decider's own predicate, so the page says the same.
        Map<UUID, Boolean> paysACard = new HashMap<>();
        List<BillRule> bills = new ArrayList<>(names.size());
        for (NameRow name : names) {
            boolean card =
                    paysACard.computeIfAbsent(
                            name.billId(), bill -> automatic.paysACard(householdId, bill));
            bills.add(bill(name, currency, card, named.getOrDefault(name.id(), Recent.NONE)));
        }

        // One more than is shown, to know whether there are more without a count.
        List<AnswerRow> answers = ledger.bankAnswers(householdId, BANK_ROWS + 1);
        int more = 0;
        if (answers.size() > BANK_ROWS) {
            more = ledger.counts(householdId).bankAnswers() - BANK_ROWS;
            answers = answers.subList(0, BANK_ROWS);
        }
        List<BankRowRule> bankRows = new ArrayList<>(answers.size());
        for (AnswerRow answer : answers) {
            bankRows.add(
                    new BankRowRule(
                            answer.transactionId(),
                            answer.answer(),
                            answer.date(),
                            answer.amount().toPlainString(),
                            answer.currency(),
                            answer.payeeName(),
                            answer.accountName()));
        }
        return new Overview(
                RECENT_DAYS,
                List.copyOf(categorise),
                List.copyOf(bills),
                List.copyOf(bankRows),
                Math.max(more, 0));
    }

    /** The bill's range as its own check reads it: expected, give or take when it varies. */
    private static BillRule bill(NameRow name, String currency, boolean paysACard, Recent recent) {
        BigDecimal expected = name.expectedAmount();
        BigDecimal from = expected;
        BigDecimal to = expected;
        if (name.amountVaries() && name.tolerance() != null) {
            from = expected.subtract(name.tolerance()).max(BigDecimal.ZERO);
            to = expected.add(name.tolerance());
        }
        return new BillRule(
                name.id(),
                name.billId(),
                name.billName(),
                name.billActive(),
                name.matchKind(),
                name.matchText(),
                name.accountId(),
                name.accountName(),
                from.toPlainString(),
                to.toPlainString(),
                currency,
                name.debtName(),
                paysACard,
                name.remembered(),
                RecentView.of(recent));
    }
}
