package com.budgetowl.investmove.service;

import com.budgetowl.asset.domain.Asset;
import com.budgetowl.asset.domain.AssetValue;
import com.budgetowl.asset.domain.AssetValueSource;
import com.budgetowl.asset.domain.InvestmentEntry;
import com.budgetowl.asset.domain.MetalEntryKind;
import com.budgetowl.asset.persistence.AssetValueRepository;
import com.budgetowl.asset.persistence.InvestmentLinkLookup;
import com.budgetowl.asset.service.InvestmentService;
import com.budgetowl.common.Money;
import com.budgetowl.investmove.domain.InvestmentMove;
import com.budgetowl.investmove.domain.MoveKind;
import com.budgetowl.investmove.domain.ValueChain;
import com.budgetowl.investmove.domain.ValueRule;
import com.budgetowl.investmove.persistence.InvestmentMoveRepository;
import com.budgetowl.investmove.persistence.MovedAmount;
import com.budgetowl.transaction.domain.Transaction;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * What money moved does to an investment's value (#161, ADR-0079), in one place, so filing a row,
 * Add money, a rule and an undo cannot disagree. The caller holds the investment's row lock.
 *
 * <ul>
 *   <li>{@link ValueRule#FROM_BANK}: nothing. The bank's next figure is the value.
 *   <li>{@link ValueRule#VALUE_ENTRY}: a value entry, the entry before it plus or minus the money,
 *       worked out again with every move entry after it ({@link ValueChain}).
 *   <li>{@link ValueRule#CASH_LINE}: an Added or Taken out entry on the cash line.
 * </ul>
 *
 * <p>Nothing here logs an amount or a value.
 */
@Component
class MoveValues {

    private final InvestmentLinkLookup links;
    private final AssetValueRepository values;
    private final InvestmentMoveRepository moves;
    private final InvestmentService investments;

    MoveValues(
            InvestmentLinkLookup links,
            AssetValueRepository values,
            InvestmentMoveRepository moves,
            InvestmentService investments) {
        this.links = links;
        this.values = values;
        this.moves = moves;
        this.investments = investments;
    }

    /** Which rule applies to this investment now. */
    ValueRule ruleFor(Asset investment) {
        return ValueRule.of(
                links.isLinked(investment.householdId(), investment.id()),
                investment.isValuedFromHoldings());
    }

    /**
     * Whether a rule may file this row here without anything being refused: a rule never forces a
     * row, so a withdrawal the cash line cannot cover is left for a person instead.
     */
    boolean canApply(Asset investment, Transaction row) {
        if (ruleFor(investment) != ValueRule.CASH_LINE) {
            return true;
        }
        return investments.canRecordCashMoved(
                investment, kindOf(MoveKind.of(row.amount())), row.date(), row.amount().abs());
    }

    /**
     * Writes what the move does to the value, and records on the move that it owns it.
     *
     * @return the rule that applied
     */
    @Transactional(propagation = Propagation.MANDATORY)
    ValueRule apply(Asset investment, InvestmentMove move, Transaction row) {
        ValueRule rule = ruleFor(investment);
        switch (rule) {
            case FROM_BANK -> move.releaseValueEffect();
            case VALUE_ENTRY -> {
                AssetValue entry =
                        values.saveAndFlush(
                                AssetValue.fromMove(
                                        investment,
                                        Money.zero(investment.currency()),
                                        row.date(),
                                        move.kind() == MoveKind.CONTRIBUTION
                                                ? AssetValueSource.CONTRIBUTION
                                                : AssetValueSource.WITHDRAWAL));
                move.ownsValueEntry(entry.id());
                moves.saveAndFlush(move);
                rebuild(investment, Map.of(entry.id(), MoveKind.intoInvestment(row.amount())));
            }
            case CASH_LINE -> {
                InvestmentEntry entry =
                        investments.recordCashMoved(
                                investment, kindOf(move.kind()), row.date(), row.amount().abs());
                move.ownsCashEntry(entry.id());
            }
        }
        moves.saveAndFlush(move);
        return rule;
    }

    /** Takes back what the move did to the value, if it did anything and it is still there. */
    @Transactional(propagation = Propagation.MANDATORY)
    void remove(Asset investment, InvestmentMove move) {
        UUID valueEntry = move.valueEntryId().orElse(null);
        UUID cashEntry = move.cashEntryId().orElse(null);
        move.releaseValueEffect();
        moves.saveAndFlush(move);
        if (valueEntry != null) {
            values.findByIdAndHouseholdIdAndAssetId(
                            valueEntry, investment.householdId(), investment.id())
                    .ifPresent(values::delete);
            rebuild(investment, Map.of());
        }
        if (cashEntry != null) {
            investments.removeCashMoved(investment, cashEntry);
        }
    }

    /**
     * Works every move entry of this investment out again from the entries before it.
     *
     * @param pending moves just written whose amount the query below may not see yet, by entry
     */
    @Transactional(propagation = Propagation.MANDATORY)
    void rebuild(Asset investment, Map<UUID, BigDecimal> pending) {
        Map<UUID, BigDecimal> moved = new HashMap<>(pending);
        for (MovedAmount amount :
                moves.findValueEntries(investment.householdId(), investment.id())) {
            moved.putIfAbsent(amount.valueEntryId(), MoveKind.intoInvestment(amount.amount()));
        }
        List<AssetValue> all = values.findAllOrdered(investment.householdId(), investment.id());
        List<ValueChain.Entry> chain = new ArrayList<>(all.size());
        Map<UUID, AssetValue> byId = new HashMap<>();
        for (AssetValue value : all) {
            byId.put(value.id(), value);
            boolean owned = value.source().fromMoneyMoved() && moved.containsKey(value.id());
            chain.add(
                    new ValueChain.Entry(
                            value.id(),
                            value.valueAsOf(),
                            value.createdAt(),
                            value.value(),
                            owned ? moved.get(value.id()) : null));
        }
        ValueChain.rebuild(chain)
                .forEach(
                        (id, worth) -> {
                            AssetValue value = byId.get(id);
                            value.revalue(investment, Money.of(worth, investment.currency()));
                            values.saveAndFlush(value);
                        });
    }

    private static MetalEntryKind kindOf(MoveKind kind) {
        return kind == MoveKind.CONTRIBUTION ? MetalEntryKind.BOUGHT : MetalEntryKind.SOLD;
    }
}
