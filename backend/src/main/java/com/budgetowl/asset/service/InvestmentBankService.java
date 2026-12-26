package com.budgetowl.asset.service;

import com.budgetowl.asset.domain.Asset;
import com.budgetowl.asset.domain.AssetKind;
import com.budgetowl.asset.domain.AssetValue;
import com.budgetowl.asset.domain.InvestmentEntry;
import com.budgetowl.asset.domain.InvestmentPosition;
import com.budgetowl.asset.domain.InvestmentPrice;
import com.budgetowl.asset.domain.InvestmentSource;
import com.budgetowl.asset.domain.MetalEntryKind;
import com.budgetowl.asset.domain.MetalMovements;
import com.budgetowl.asset.domain.SecurityType;
import com.budgetowl.asset.persistence.AssetRepository;
import com.budgetowl.asset.persistence.AssetValueRepository;
import com.budgetowl.asset.persistence.InvestmentEntryRepository;
import com.budgetowl.asset.persistence.InvestmentLocks;
import com.budgetowl.asset.persistence.InvestmentPositionRepository;
import com.budgetowl.asset.persistence.InvestmentPriceRepository;
import com.budgetowl.common.ConflictException;
import com.budgetowl.common.ErrorCode;
import com.budgetowl.common.Money;
import com.budgetowl.household.domain.Household;
import com.budgetowl.household.persistence.HouseholdRepository;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Currency;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * What a bank sync may do to an investment it values (#99, bank-connections.md rule 32a): record
 * the bank's balance as its value, and fill its positions from the bank's holdings. <b>Never a
 * ledger row.</b>
 *
 * <p>Called only by the bank's link and sync services, inside their transaction, with the household
 * they resolved from the connection's own row under its lock. Every look-up here is scoped to that
 * household. The investment's row is locked as a member's write locks it, so a sync and a member
 * cannot each pass the never-below-zero rule against what the other is changing.
 *
 * <p><b>Nothing a bank sends can fail a sync from here</b>: a holding that cannot be applied is
 * skipped and counted. Nothing here logs a ticker, a quantity or an amount.
 */
@Service
public class InvestmentBankService {

    private final HouseholdRepository households;
    private final AssetRepository assets;
    private final AssetValueRepository values;
    private final InvestmentPositionRepository positions;
    private final InvestmentEntryRepository entries;
    private final InvestmentPriceRepository prices;
    private final InvestmentLocks locks;
    private final Clock clock;

    public InvestmentBankService(
            HouseholdRepository households,
            AssetRepository assets,
            AssetValueRepository values,
            InvestmentPositionRepository positions,
            InvestmentEntryRepository entries,
            InvestmentPriceRepository prices,
            InvestmentLocks locks,
            Clock clock) {
        this.households = households;
        this.assets = assets;
        this.values = values;
        this.positions = positions;
        this.entries = entries;
        this.prices = prices;
        this.locks = locks;
        this.clock = clock;
    }

    /**
     * One holding as the bank stated it, already checked by the parser.
     *
     * @param shares not negative, at most eight decimals
     * @param marketValue not negative, in the account's currency
     */
    public record BankHolding(
            String symbol, String name, BigDecimal shares, BigDecimal marketValue) {

        public BankHolding {
            Objects.requireNonNull(symbol, "symbol");
            Objects.requireNonNull(shares, "shares");
            Objects.requireNonNull(marketValue, "marketValue");
        }

        @Override
        public String toString() {
            return "BankHolding[redacted]";
        }
    }

    /**
     * What one sync said about one investment.
     *
     * @param balance the account's balance, or null when the bank gave none
     * @param day the balance's day, in the instance's zone
     * @param holdings the bank's holdings, or empty when it sent no list at all
     * @param complete every holding in the list was readable: only then may cash and sales be
     *     derived from it
     */
    public record BankReport(
            Money balance, LocalDate day, Optional<List<BankHolding>> holdings, boolean complete) {

        @Override
        public String toString() {
            return "BankReport[day=" + day + "]";
        }
    }

    /** An investment a link may value: this household's, not sold, in the bank's currency. */
    @Transactional(propagation = Propagation.MANDATORY)
    public Optional<Asset> linkable(UUID householdId, UUID assetId, Currency currency) {
        return assets.findByIdAndHouseholdIdForUpdate(assetId, householdId)
                .filter(asset -> asset.kind() == AssetKind.INVESTMENT)
                .filter(asset -> asset.soldOn().isEmpty())
                .filter(asset -> asset.currency().equals(currency));
    }

    /**
     * A new investment for a bank account, valued by the bank from now on. Its first value is
     * recorded at once from the balance the owner was shown, when there is one.
     *
     * @throws ConflictException {@code asset-limit-reached}
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public Asset createFromBank(
            UUID householdId, String name, Currency currency, Money balance, LocalDate day) {
        Household household =
                households
                        .findById(householdId)
                        .orElseThrow(() -> new IllegalStateException("no such household"));
        if (assets.countByHouseholdId(householdId) >= AssetService.MAXIMUM_PER_HOUSEHOLD) {
            throw new ConflictException(
                    ErrorCode.ASSET_LIMIT_REACHED,
                    "a household is limited to " + AssetService.MAXIMUM_PER_HOUSEHOLD + " assets");
        }
        Asset asset = Asset.of(household, name, AssetKind.INVESTMENT, currency);
        Asset saved = assets.saveAndFlush(asset);
        if (balance != null && !balance.isNegative() && balance.currency().equals(currency)) {
            values.saveAndFlush(AssetValue.fromBank(saved, balance, day));
        }
        return saved;
    }

    /**
     * Linked: valued by the bank from now on. Positions already there stay and say what it holds.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void valueByBank(Asset investment) {
        if (investment.isValuedFromHoldings()) {
            investment.valueManually();
            investment.touch(clock.instant());
            assets.saveAndFlush(investment);
        }
    }

    /**
     * {@link #record} for a sync, in a transaction of its own (#99).
     *
     * <p>Whatever one investment's figures do, they must not fail the sync of every other account
     * on the connection. A failure here rolls back only this investment's value and holdings; the
     * caller counts them as skipped and flags the link. A savepoint in the sync's own transaction
     * would not do: the persistence context would keep the rolled-back positions and flush them at
     * commit. It takes a second connection for its short life; syncs run one at a time on the
     * schedule, plus a rate-limited Sync now.
     *
     * <p><b>It must not wait on its caller.</b> The sync calls this before it locks any account,
     * holding only its connection's row, which nothing here touches; and every lock wait here is
     * bounded ({@link InvestmentLocks}), so a member's sale or undo holding the investment while it
     * waits for an account the sync might hold fails this fast instead of hanging both.
     *
     * @return as {@link #record}
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public int recordFromSync(UUID householdId, UUID assetId, BankReport report) {
        locks.waitBrieflyInThisTransaction();
        return apply(householdId, assetId, report);
    }

    /**
     * Records one sync's figures for an investment it values.
     *
     * @return how many holdings were applied; -1 when the investment is gone or sold
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public int record(UUID householdId, UUID assetId, BankReport report) {
        return apply(householdId, assetId, report);
    }

    private int apply(UUID householdId, UUID assetId, BankReport report) {
        Asset investment =
                assets.findByIdAndHouseholdIdForUpdate(assetId, householdId)
                        .filter(asset -> asset.kind() == AssetKind.INVESTMENT)
                        .filter(asset -> asset.soldOn().isEmpty())
                        .orElse(null);
        if (investment == null) {
            return -1;
        }
        boolean changed = false;
        if (report.balance() != null
                && !report.balance().isNegative()
                && report.balance().currency().equals(investment.currency())) {
            recordValue(investment, report.balance(), report.day());
            changed = true;
        }
        int applied = 0;
        if (report.holdings().isPresent()) {
            applied = holdings(investment, report);
            changed |= applied > 0;
        }
        if (changed) {
            investment.touch(clock.instant());
            assets.saveAndFlush(investment);
        }
        return applied;
    }

    private void recordValue(Asset investment, Money balance, LocalDate day) {
        Optional<AssetValue> sameDay =
                values.findBankOnDay(investment.householdId(), investment.id(), day);
        if (sameDay.isPresent()) {
            sameDay.get().revalue(investment, balance);
            values.saveAndFlush(sameDay.get());
        } else {
            values.saveAndFlush(AssetValue.fromBank(investment, balance, day));
        }
    }

    private int holdings(Asset investment, BankReport report) {
        UUID householdId = investment.householdId();
        LocalDate day = report.day();
        // The same ticker twice (lots, or two lines of one fund) is one position.
        Map<String, BankHolding> merged = new LinkedHashMap<>();
        for (BankHolding stated : report.holdings().orElseThrow()) {
            // Checked here as well as by the parser: nothing a bank sends may fail a write.
            if (InvestmentPosition.normalise(stated.symbol())
                            .filter(stated.symbol()::equals)
                            .isEmpty()
                    || stated.shares().signum() < 0
                    || stated.marketValue().signum() < 0) {
                continue;
            }
            BankHolding holding =
                    new BankHolding(
                            stated.symbol(),
                            InvestmentPosition.fittedName(stated.name()),
                            stated.shares(),
                            stated.marketValue());
            merged.merge(
                    holding.symbol(),
                    holding,
                    (a, b) ->
                            new BankHolding(
                                    a.symbol(),
                                    a.name() == null ? b.name() : a.name(),
                                    a.shares().add(b.shares()),
                                    a.marketValue().add(b.marketValue())));
        }
        Map<String, InvestmentPosition> bySymbol = new HashMap<>();
        for (InvestmentPosition position :
                positions.findAllForAsset(householdId, investment.id())) {
            position.symbol().ifPresent(symbol -> bySymbol.put(symbol, position));
        }
        int applied = 0;
        BigDecimal held = BigDecimal.ZERO;
        for (BankHolding holding : merged.values()) {
            held = held.add(holding.marketValue());
        }
        for (BankHolding holding : merged.values()) {
            InvestmentPosition position = bySymbol.get(holding.symbol());
            if (position == null) {
                if (positions.countByHouseholdIdAndAssetId(householdId, investment.id())
                        >= InvestmentService.MAXIMUM_POSITIONS) {
                    continue;
                }
                position = InvestmentPosition.of(investment, holding.symbol(), SecurityType.OTHER);
                position.rename(holding.name());
                position = positions.saveAndFlush(position);
            } else if (position.name().isEmpty() && holding.name() != null) {
                position.rename(holding.name());
            }
            if (moveTo(position, holding.shares(), day)) {
                applied++;
            }
            if (holding.shares().signum() > 0) {
                priceFromBank(position, holding, day);
            }
        }
        if (report.complete()) {
            // A position the bank set before and no longer lists has been sold.
            for (InvestmentPosition position : bySymbol.values()) {
                if (position.source() == InvestmentSource.BANK
                        && !merged.containsKey(position.symbol().orElse(""))) {
                    moveTo(position, BigDecimal.ZERO, day);
                }
            }
            if (report.balance() != null) {
                cash(investment, report.balance().amount().subtract(held), day);
            }
        }
        return applied;
    }

    /**
     * One Bought or Sold entry of the difference, so the position holds {@code target} on {@code
     * day}. Skipped, not refused, when the never-below-zero rule would refuse it.
     *
     * @return whether the position now holds the bank's figure
     */
    private boolean moveTo(InvestmentPosition position, BigDecimal target, LocalDate day) {
        if (target.signum() < 0 || target.compareTo(InvestmentPosition.MAXIMUM_QUANTITY) >= 0) {
            return false;
        }
        List<MetalMovements.Movement> movements = new ArrayList<>();
        for (InvestmentEntry entry :
                entries.findAllForPosition(position.householdId(), position.id())) {
            movements.add(entry.movement());
        }
        BigDecimal now = new MetalMovements.Timeline(movements).on(day);
        BigDecimal difference = target.subtract(now);
        position.fromBank();
        if (difference.signum() == 0) {
            positions.saveAndFlush(position);
            return true;
        }
        if (difference.abs().compareTo(InvestmentPosition.MAXIMUM_QUANTITY) >= 0) {
            return false;
        }
        MetalEntryKind kind = difference.signum() > 0 ? MetalEntryKind.BOUGHT : MetalEntryKind.SOLD;
        InvestmentEntry entry =
                InvestmentEntry.of(position, kind, day, difference.abs(), InvestmentSource.BANK);
        if (movements.isEmpty() && kind == MetalEntryKind.BOUGHT) {
            entry.asOpening();
        }
        movements.add(entry.movement());
        BigDecimal total = MetalMovements.total(movements);
        if (MetalMovements.firstShortfall(movements).isPresent()
                || total.compareTo(InvestmentPosition.MAXIMUM_QUANTITY) >= 0) {
            return false;
        }
        entries.saveAndFlush(entry);
        position.followEntries(total, clock.instant());
        positions.saveAndFlush(position);
        return true;
    }

    /** Market value ÷ shares at four decimals, the bank's price for the day. */
    private void priceFromBank(InvestmentPosition position, BankHolding holding, LocalDate day) {
        BigDecimal price =
                holding.marketValue()
                        .divide(holding.shares(), InvestmentPrice.SCALE, RoundingMode.HALF_EVEN);
        if (price.signum() <= 0 || price.compareTo(InvestmentPrice.MAXIMUM_PRICE) >= 0) {
            return;
        }
        Optional<InvestmentPrice> sameDay =
                prices.findOnDay(position.householdId(), position.id(), day, InvestmentSource.BANK);
        if (sameDay.isPresent()) {
            sameDay.get().reprice(price);
            prices.saveAndFlush(sameDay.get());
        } else {
            prices.saveAndFlush(InvestmentPrice.of(position, day, price, InvestmentSource.BANK));
        }
    }

    /** Cash is what the balance holds beyond the holdings, when that is not negative. */
    private void cash(Asset investment, BigDecimal amount, LocalDate day) {
        int minor = Math.max(investment.currency().getDefaultFractionDigits(), 0);
        BigDecimal rounded = amount.setScale(Math.min(minor, Money.SCALE), RoundingMode.HALF_EVEN);
        if (rounded.signum() < 0) {
            return;
        }
        InvestmentPosition cash =
                positions.findCash(investment.householdId(), investment.id()).orElse(null);
        if (cash == null) {
            if (rounded.signum() == 0
                    || positions.countByHouseholdIdAndAssetId(
                                    investment.householdId(), investment.id())
                            >= InvestmentService.MAXIMUM_POSITIONS) {
                return;
            }
            cash = positions.saveAndFlush(InvestmentPosition.cash(investment));
        }
        moveTo(cash, rounded, day);
    }
}
