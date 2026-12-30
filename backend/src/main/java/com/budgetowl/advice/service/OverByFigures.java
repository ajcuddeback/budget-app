package com.budgetowl.advice.service;

import com.budgetowl.account.domain.AccountType;
import com.budgetowl.account.service.AccountView;
import com.budgetowl.advice.domain.CashRunway;
import com.budgetowl.advice.domain.OverByAttribution;
import com.budgetowl.advice.domain.OverByAttribution.EntryGroup;
import com.budgetowl.advice.domain.OverByAttribution.Piece;
import com.budgetowl.advice.domain.OverByAttribution.Shares;
import com.budgetowl.advice.persistence.AccountDayOutflow;
import com.budgetowl.advice.persistence.AdviceLedgerRepository;
import com.budgetowl.advice.persistence.EnvelopeDaySpend;
import com.budgetowl.card.domain.CardsDue;
import com.budgetowl.common.Money;
import com.budgetowl.debt.domain.Debt;
import com.budgetowl.debt.persistence.DebtRepository;
import com.budgetowl.envelope.service.OverPlan;
import com.budgetowl.period.service.PeriodSummary;
import com.budgetowl.period.service.UnplannedSpendingService;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;

/**
 * Over by, named by account (docs/features/money-flow.md, "Over by"; #30). Read-only.
 *
 * <pre>
 * amount       = −left                                    (only when left is below zero)
 * fromSpending = min(amount, overPlan + notInPlan)        the latest charges past the plan
 * planned      = amount − fromSpending                    the plan needs more than income
 * </pre>
 */
@Service
public class OverByFigures {

    private final AdviceLedgerRepository ledger;
    private final DebtRepository debts;
    private final UnplannedSpendingService unplannedSpending;

    public OverByFigures(
            AdviceLedgerRepository ledger,
            DebtRepository debts,
            UnplannedSpendingService unplannedSpending) {
        this.ledger = ledger;
        this.debts = debts;
        this.unplannedSpending = unplannedSpending;
    }

    /** The month's unplanned outflows, by account and day: the rows {@code notInPlan} sums. */
    List<Piece> unplanned(AdviceContext context) {
        List<Piece> pieces = new ArrayList<>();
        for (AccountDayOutflow row :
                ledger.unplannedByAccountAndDay(
                        context.householdId(),
                        context.currency().getCurrencyCode(),
                        context.period().atDay(1),
                        context.period().atEndOfMonth(),
                        unplannedSpending.heldOut(context.householdId()))) {
            pieces.add(new Piece(row.accountId(), row.date(), row.outflow().negate()));
        }
        return List.copyOf(pieces);
    }

    /** The debts a card is held as, whose bills paying the card in full also pays. */
    Set<UUID> cardDebts(AdviceContext context, UUID cardId) {
        Set<UUID> ids = new HashSet<>();
        for (Debt debt : debts.findHeldAt(context.householdId(), cardId)) {
            ids.add(debt.id());
        }
        return Set.copyOf(ids);
    }

    /**
     * @param unplanned {@link #unplanned}, read once for the whole advice
     * @return empty when the month is not over
     */
    Optional<OverBy> figure(AdviceContext context, List<Piece> unplanned) {
        PeriodSummary summary = context.summary();
        Money left = summary.left();
        if (!left.isNegative()) {
            return Optional.empty();
        }
        Money amount = left.negated();
        Money spentPast = summary.overPlan().plus(summary.notInPlan());
        Money fromSpending = spentPast.compareTo(amount) < 0 ? spentPast : amount;
        Money planned = amount.minus(fromSpending);

        List<Piece> pieces = new ArrayList<>(unplanned);
        Map<UUID, BigDecimal> over = new LinkedHashMap<>();
        for (OverPlan.Item item : summary.breakdown().overPlan().items()) {
            if (item.amount().isPositive()) {
                over.put(item.id(), item.amount().amount());
            }
        }
        if (!over.isEmpty()) {
            List<EntryGroup> entries = new ArrayList<>();
            for (EnvelopeDaySpend row :
                    ledger.envelopeSpendByDay(context.householdId(), over.keySet())) {
                entries.add(
                        new EntryGroup(row.envelopeId(), row.accountId(), row.date(), row.spent()));
            }
            pieces.addAll(OverByAttribution.envelopePieces(over, entries));
        }
        Shares shares = OverByAttribution.attribute(fromSpending.amount(), pieces);

        List<OverBy.Line> lines = new ArrayList<>();
        BigDecimal unnamed = shares.notFromAnAccount();
        for (Map.Entry<UUID, BigDecimal> share : shares.byAccount().entrySet()) {
            AccountView account = context.accountsById().get(share.getKey());
            if (account == null) {
                // Beyond the accounts read (a household with more than the page holds): counted,
                // but not named.
                unnamed = unnamed.add(share.getValue());
                continue;
            }
            lines.add(line(context, account, Money.of(share.getValue(), context.currency())));
        }
        return Optional.of(
                new OverBy(
                        amount,
                        fromSpending,
                        planned,
                        Money.of(unnamed, context.currency()),
                        lines));
    }

    private OverBy.Line line(AdviceContext context, AccountView account, Money amount) {
        if (account.type() == AccountType.CREDIT_CARD) {
            Integer dueDay = account.cardTerms() == null ? null : account.cardTerms().dueDay();
            if (!context.isCurrentMonth() || dueDay == null) {
                return new OverBy.Line(
                        account.id(),
                        account.name(),
                        account.type(),
                        amount,
                        null,
                        null,
                        context.isCurrentMonth() ? account.balance().negated() : null,
                        null);
            }
            LocalDate due = CardsDue.nextDueDate(context.today(), dueDay);
            Money owed = account.balance().negated();
            return new OverBy.Line(
                    account.id(),
                    account.name(),
                    account.type(),
                    amount,
                    null,
                    due,
                    owed,
                    incomeCovers(context, account.id(), owed, due));
        }
        return new OverBy.Line(
                account.id(),
                account.name(),
                account.type(),
                amount,
                account.type() == AccountType.SAVINGS ? null : coverFrom(context, account, amount),
                null,
                null,
                null);
    }

    /**
     * Whether some checking account can pay what the card owes by its due date, with the pay that
     * arrives first and after the bills due first. A card that owes nothing is covered.
     */
    private boolean incomeCovers(AdviceContext context, UUID cardId, Money owed, LocalDate due) {
        if (!owed.isPositive()) {
            return true;
        }
        Set<UUID> cardDebts = cardDebts(context, cardId);
        for (AccountView checking : context.checking()) {
            CashRunway.Result run =
                    CashRunway.payingOnTheDueDate(
                            checking.balance().amount(),
                            owed.amount(),
                            context.forecast().movements(checking.id(), cardDebts, due));
            if (run.covers()) {
                return true;
            }
        }
        return false;
    }

    /** The open savings account holding the most, if it holds at least the share. */
    private static OverBy.CoverFrom coverFrom(
            AdviceContext context, AccountView account, Money amount) {
        AccountView best = null;
        for (AccountView savings : context.savings()) {
            if (savings.id().equals(account.id()) || savings.balance().compareTo(amount) < 0) {
                continue;
            }
            if (best == null || savings.balance().compareTo(best.balance()) > 0) {
                best = savings;
            }
        }
        return best == null ? null : new OverBy.CoverFrom(best.id(), best.name(), best.balance());
    }

    /** The unplanned spending on each card this month, for the card-spending tip. */
    static Map<UUID, BigDecimal> byAccount(List<Piece> pieces) {
        Map<UUID, BigDecimal> sums = new HashMap<>();
        for (Piece piece : pieces) {
            if (piece.accountId() != null) {
                sums.merge(piece.accountId(), piece.amount(), BigDecimal::add);
            }
        }
        return Map.copyOf(sums);
    }
}
