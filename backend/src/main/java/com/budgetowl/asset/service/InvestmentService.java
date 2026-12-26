package com.budgetowl.asset.service;

import com.budgetowl.asset.domain.Asset;
import com.budgetowl.asset.domain.AssetKind;
import com.budgetowl.asset.domain.InvestmentBook;
import com.budgetowl.asset.domain.InvestmentEntry;
import com.budgetowl.asset.domain.InvestmentPosition;
import com.budgetowl.asset.domain.InvestmentPrice;
import com.budgetowl.asset.domain.InvestmentSource;
import com.budgetowl.asset.domain.MetalEntryKind;
import com.budgetowl.asset.domain.MetalMovements;
import com.budgetowl.asset.domain.SecurityType;
import com.budgetowl.asset.persistence.AssetRepository;
import com.budgetowl.asset.persistence.InvestmentEntryRepository;
import com.budgetowl.asset.persistence.InvestmentLinkLookup;
import com.budgetowl.asset.persistence.InvestmentPositionRepository;
import com.budgetowl.asset.persistence.InvestmentPriceRepository;
import com.budgetowl.common.CalendarRange;
import com.budgetowl.common.Change;
import com.budgetowl.common.ConflictException;
import com.budgetowl.common.ErrorCode;
import com.budgetowl.common.InvalidRequestException;
import com.budgetowl.common.Money;
import com.budgetowl.common.NotFoundException;
import com.budgetowl.common.web.PageResponse;
import com.budgetowl.household.domain.Household;
import com.budgetowl.household.service.MembershipService;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * An investment's positions, their Bought and Sold entries and their typed prices (#99,
 * docs/features/assets.md "Investments").
 *
 * <p>Scoping and roles as everywhere: membership is resolved first and every repository call is
 * given that household's id; on every write the role is checked before anything is looked up, so a
 * {@code VIEWER} learns nothing about which ids exist. A position is found by {@code (id,
 * householdId, assetId)} and an entry by {@code (id, householdId, positionId)}, so another
 * household's id under one's own asset is a {@code 404}. Every write locks the investment's row
 * while the never-below-zero rule is checked and the quantity is kept in step, the lock a bank sync
 * takes too.
 *
 * <p><b>Nothing here logs a ticker, a quantity or a price.</b> Audit lines carry ids.
 */
@Service
public class InvestmentService {

    public static final int MAXIMUM_POSITIONS = 200;

    public static final int MAXIMUM_ENTRIES = 1_000;

    public static final int MAXIMUM_PRICES = 1_000;

    private static final Logger log = LoggerFactory.getLogger(InvestmentService.class);

    private final MembershipService memberships;
    private final AssetRepository assets;
    private final InvestmentPositionRepository positions;
    private final InvestmentEntryRepository entries;
    private final InvestmentPriceRepository prices;
    private final InvestmentBooks books;
    private final InvestmentLinkLookup links;
    private final Clock clock;

    public InvestmentService(
            MembershipService memberships,
            AssetRepository assets,
            InvestmentPositionRepository positions,
            InvestmentEntryRepository entries,
            InvestmentPriceRepository prices,
            InvestmentBooks books,
            InvestmentLinkLookup links,
            Clock clock) {
        this.memberships = memberships;
        this.assets = assets;
        this.positions = positions;
        this.entries = entries;
        this.prices = prices;
        this.books = books;
        this.links = links;
        this.clock = clock;
    }

    // ------------------------------------------------------------------------------------ views

    /**
     * A price a position is valued at.
     *
     * @param source {@code MANUAL} (typed), {@code BANK} or {@code FEED}
     */
    public record PriceView(Money price, LocalDate date, InvestmentBook.PriceSource source) {}

    /**
     * One position as a surface sees it.
     *
     * @param value quantity × price now; null when it holds something and has no price
     * @param change value now less its value at the range's start; null when either is unknown
     */
    public record PositionView(
            UUID id,
            String symbol,
            String name,
            SecurityType type,
            InvestmentSource source,
            BigDecimal quantity,
            PriceView price,
            Money value,
            Money change,
            boolean priced,
            long version) {

        @Override
        public String toString() {
            return "PositionView[id=" + id + "]";
        }
    }

    /** One type's share of the priced value now. {@code share} has four decimals: 0.6234. */
    public record AllocationView(SecurityType type, Money value, BigDecimal share) {}

    /**
     * What an investment holds.
     *
     * @param total the priced value now, cash included
     * @param unpriced how many positions held have no price
     */
    public record HoldingsView(
            UUID assetId,
            String currency,
            String range,
            List<PositionView> positions,
            PositionView cash,
            List<AllocationView> allocation,
            Money total,
            int unpriced,
            boolean bankLinked) {

        public HoldingsView {
            positions = List.copyOf(positions);
            allocation = List.copyOf(allocation);
        }

        @Override
        public String toString() {
            return "HoldingsView[assetId=" + assetId + "]";
        }
    }

    /** One entry. */
    public record EntryView(
            UUID id,
            MetalEntryKind kind,
            LocalDate date,
            BigDecimal quantity,
            InvestmentSource source,
            boolean opening,
            Instant createdAt) {

        @Override
        public String toString() {
            return "EntryView[id=" + id + "]";
        }
    }

    /** An entry just recorded, and the position's quantity after it. */
    public record Recorded(EntryView entry, BigDecimal positionQuantity) {

        @Override
        public String toString() {
            return "Recorded[entry=" + entry.id() + "]";
        }
    }

    /**
     * A new position.
     *
     * @param symbol null for cash
     * @param date its first Bought entry's date; null for today
     * @param price a price per share to value it at, or null; never for cash
     */
    public record NewPosition(
            String symbol,
            String name,
            SecurityType type,
            String quantity,
            LocalDate date,
            String price) {

        @Override
        public String toString() {
            return "NewPosition[type=" + type + "]";
        }
    }

    // ------------------------------------------------------------------------------------ reads

    /** Any member, a {@code VIEWER} included. */
    @Transactional(readOnly = true)
    public HoldingsView holdings(UUID actorId, UUID assetId, String rangeText) {
        Household household = memberships.requireMembership(actorId).household();
        MetalHistoryRange range =
                MetalHistoryRange.parse(rangeText == null ? MetalHistoryRange.DEFAULT : rangeText);
        Asset investment = requireInvestment(assetId, household.id(), false);
        return view(investment, range);
    }

    @Transactional(readOnly = true)
    public AssetViews.Page<EntryView> entries(
            UUID actorId, UUID assetId, UUID positionId, int page, int size) {
        Household household = memberships.requireMembership(actorId).household();
        Asset investment = requireInvestment(assetId, household.id(), false);
        InvestmentPosition position = requirePosition(investment, positionId);
        Page<InvestmentEntry> found =
                entries.findPageForPosition(
                        household.id(), position.id(), PageResponse.request(page, size));
        return new AssetViews.Page<>(
                found.getContent().stream().map(InvestmentService::entryView).toList(),
                found.getNumber(),
                found.getSize(),
                found.getTotalElements(),
                found.getTotalPages());
    }

    // ----------------------------------------------------------------------------------- writes

    /**
     * A new position with its first Bought entry and, optionally, a typed price. The first position
     * of an investment typed by hand, not valued by a bank, makes it follow its holdings.
     *
     * @throws ConflictException {@code investment-position-exists}, {@code asset-limit-reached}
     * @throws InvalidRequestException {@code validation-failed} naming the field
     */
    @Transactional
    public PositionView addPosition(UUID actorId, UUID assetId, NewPosition requested) {
        Household household = memberships.requireWriteAccess(actorId).household();
        Asset investment = requireInvestment(assetId, household.id(), true);
        BigDecimal peakBefore = peak(investment);
        SecurityType type = required(requested.type(), "type");
        if (positions.countByHouseholdIdAndAssetId(household.id(), investment.id())
                >= MAXIMUM_POSITIONS) {
            throw limit("an investment holds at most " + MAXIMUM_POSITIONS + " positions");
        }
        InvestmentPosition position;
        if (type == SecurityType.CASH) {
            if (requested.symbol() != null && !requested.symbol().isBlank()) {
                throw invalid("cash has no ticker", "symbol");
            }
            if (requested.price() != null) {
                throw invalid("cash has no price", "price");
            }
            if (positions.findCash(household.id(), investment.id()).isPresent()) {
                throw exists();
            }
            position = InvestmentPosition.cash(investment);
        } else {
            String symbol =
                    InvestmentPosition.normalise(required(requested.symbol(), "symbol"))
                            .orElseThrow(
                                    () ->
                                            invalid(
                                                    "a ticker is 1-15 letters, digits, dots or"
                                                            + " dashes",
                                                    "symbol"));
            if (positions.findBySymbol(household.id(), investment.id(), symbol).isPresent()) {
                throw exists();
            }
            position = InvestmentPosition.of(investment, symbol, type);
        }
        try {
            position.rename(requested.name());
        } catch (IllegalArgumentException refused) {
            throw invalid(refused.getMessage(), "name");
        }
        BigDecimal quantity = quantity(investment, position, requested.quantity());
        LocalDate date =
                requested.date() == null ? LocalDate.now(clock) : requireDate(requested.date());
        BigDecimal price = requested.price() == null ? null : price(requested.price(), "price");
        LocalDate priceDate = date;

        InvestmentPosition saved = save(position);
        entries.saveAndFlush(
                InvestmentEntry.of(
                                saved,
                                MetalEntryKind.BOUGHT,
                                date,
                                quantity,
                                InvestmentSource.MANUAL)
                        .asOpening());
        follow(saved);
        if (price != null) {
            prices.saveAndFlush(
                    InvestmentPrice.of(saved, priceDate, price, InvestmentSource.MANUAL));
        }
        followHoldingsIfTyped(investment);
        requireWithinMaximum(investment, peakBefore);
        touch(investment);
        log.info(
                "investment position added householdId={} assetId={} positionId={} byUserId={}",
                household.id(),
                investment.id(),
                saved.id(),
                actorId);
        return positionOf(investment, saved.id());
    }

    /**
     * A position's name (three-way) and type. Its ticker never changes.
     *
     * @throws InvalidRequestException to or from cash
     */
    @Transactional
    public PositionView changePosition(
            UUID actorId,
            UUID assetId,
            UUID positionId,
            Change<String> name,
            SecurityType type,
            Long version) {
        Household household = memberships.requireWriteAccess(actorId).household();
        Asset investment = requireInvestment(assetId, household.id(), true);
        InvestmentPosition position = requirePosition(investment, positionId);
        if (version != null && version != position.version()) {
            throw new ConflictException(
                    ErrorCode.STALE_VERSION, "the position changed since it was read");
        }
        switch (name) {
            case Change.Unchanged<String> ignored -> {
                // Not mentioned.
            }
            case Change.Cleared<String> ignored -> position.rename(null);
            case Change.SetTo<String> given -> {
                try {
                    position.rename(given.value());
                } catch (IllegalArgumentException refused) {
                    throw invalid(refused.getMessage(), "name");
                }
            }
        }
        if (type != null) {
            try {
                position.retype(type);
            } catch (IllegalArgumentException refused) {
                throw invalid(refused.getMessage(), "type");
            }
        }
        positions.saveAndFlush(position);
        log.info(
                "investment position changed householdId={} assetId={} positionId={} byUserId={}",
                household.id(),
                investment.id(),
                position.id(),
                actorId);
        return positionOf(investment, position.id());
    }

    /** Deletes the position with its entries and prices. */
    @Transactional
    public void deletePosition(UUID actorId, UUID assetId, UUID positionId) {
        Household household = memberships.requireWriteAccess(actorId).household();
        Asset investment = requireInvestment(assetId, household.id(), true);
        InvestmentPosition position = requirePosition(investment, positionId);
        positions.delete(position);
        touch(investment);
        log.info(
                "investment position deleted householdId={} assetId={} positionId={} byUserId={}",
                household.id(),
                investment.id(),
                positionId,
                actorId);
    }

    /**
     * @throws InvalidRequestException {@code investment-quantity-negative}, or {@code
     *     validation-failed} naming the field
     * @throws ConflictException {@code asset-limit-reached}
     */
    @Transactional
    public Recorded addEntry(
            UUID actorId,
            UUID assetId,
            UUID positionId,
            MetalEntryKind kind,
            LocalDate date,
            String quantityText) {
        Household household = memberships.requireWriteAccess(actorId).household();
        Asset investment = requireInvestment(assetId, household.id(), true);
        BigDecimal peakBefore = peak(investment);
        InvestmentPosition position = requirePosition(investment, positionId);
        MetalEntryKind given = required(kind, "kind");
        LocalDate day = requireDate(date);
        BigDecimal quantity = quantity(investment, position, quantityText);
        if (entries.countManual(household.id(), position.id()) >= MAXIMUM_ENTRIES) {
            throw limit("a position is limited to " + MAXIMUM_ENTRIES + " entries");
        }
        InvestmentEntry entry =
                InvestmentEntry.of(position, given, day, quantity, InvestmentSource.MANUAL);
        List<MetalMovements.Movement> movements =
                new ArrayList<>(movements(household.id(), position.id()));
        movements.add(entry.movement());
        requireNeverNegative(movements);
        if (MetalMovements.total(movements).compareTo(InvestmentPosition.MAXIMUM_QUANTITY) >= 0) {
            throw invalid(
                    "a position holds less than "
                            + InvestmentPosition.MAXIMUM_QUANTITY.toPlainString(),
                    "quantity");
        }
        InvestmentEntry saved = entries.saveAndFlush(entry);
        follow(position);
        if (given == MetalEntryKind.BOUGHT) {
            followHoldingsIfTyped(investment);
        }
        requireWithinMaximum(investment, peakBefore);
        touch(investment);
        log.info(
                "investment entry added householdId={} assetId={} entryId={} byUserId={}",
                household.id(),
                investment.id(),
                saved.id(),
                actorId);
        return new Recorded(entryView(saved), position.quantity());
    }

    /**
     * @throws InvalidRequestException {@code investment-quantity-negative} if a later sale relied
     *     on it
     */
    @Transactional
    public void deleteEntry(UUID actorId, UUID assetId, UUID positionId, UUID entryId) {
        Household household = memberships.requireWriteAccess(actorId).household();
        Asset investment = requireInvestment(assetId, household.id(), true);
        BigDecimal peakBefore = peak(investment);
        InvestmentPosition position = requirePosition(investment, positionId);
        InvestmentEntry entry =
                entries.findByIdAndHouseholdIdAndPositionId(entryId, household.id(), position.id())
                        .orElseThrow(() -> new NotFoundException("no such entry"));
        List<MetalMovements.Movement> remaining = new ArrayList<>();
        for (InvestmentEntry other : entries.findAllForPosition(household.id(), position.id())) {
            if (!other.id().equals(entry.id())) {
                remaining.add(other.movement());
            }
        }
        requireNeverNegative(remaining);
        entries.delete(entry);
        follow(position);
        requireWithinMaximum(investment, peakBefore);
        touch(investment);
        log.info(
                "investment entry deleted householdId={} assetId={} entryId={} byUserId={}",
                household.id(),
                investment.id(),
                entryId,
                actorId);
    }

    /**
     * A typed price per share for a day. A second one that day replaces the first.
     *
     * @throws InvalidRequestException for cash, or a bad price or date
     * @throws ConflictException {@code asset-limit-reached}
     */
    @Transactional
    public PositionView addPrice(
            UUID actorId, UUID assetId, UUID positionId, LocalDate date, String priceText) {
        Household household = memberships.requireWriteAccess(actorId).household();
        Asset investment = requireInvestment(assetId, household.id(), true);
        BigDecimal peakBefore = peak(investment);
        InvestmentPosition position = requirePosition(investment, positionId);
        if (position.isCash()) {
            throw invalid("cash has no price", "price");
        }
        LocalDate day = requireDate(date);
        BigDecimal price = price(priceText, "price");
        Optional<InvestmentPrice> sameDay =
                prices.findOnDay(household.id(), position.id(), day, InvestmentSource.MANUAL);
        if (sameDay.isPresent()) {
            sameDay.get().reprice(price);
            prices.saveAndFlush(sameDay.get());
        } else {
            if (prices.countManual(household.id(), position.id()) >= MAXIMUM_PRICES) {
                throw limit("a position is limited to " + MAXIMUM_PRICES + " prices");
            }
            prices.saveAndFlush(InvestmentPrice.of(position, day, price, InvestmentSource.MANUAL));
        }
        requireWithinMaximum(investment, peakBefore);
        touch(investment);
        log.info(
                "investment price typed householdId={} assetId={} positionId={} byUserId={}",
                household.id(),
                investment.id(),
                position.id(),
                actorId);
        return positionOf(investment, position.id());
    }

    // -------------------------------------------------------------- money moved (#161)

    /**
     * Money moved into or out of an investment valued from its holdings moves its cash line
     * (ADR-0079): an <i>Added</i> entry for a contribution, a <i>Taken out</i> one for a
     * withdrawal, of the money, dated the ledger row's day. The cash line is made if there is none.
     * Under the same rules as any entry: never below zero on any date, the value cap, the entry
     * limit.
     *
     * <p>Called by money moved only, with the investment already locked by it (asset, then account,
     * then row: ADR-0079). It checks no role; its caller has.
     *
     * @param amount the money, above zero
     * @return the entry written, which the move owns
     * @throws InvalidRequestException {@code investment-quantity-negative} when taking out more
     *     cash than it holds on some date, naming {@code amount}
     */
    @Transactional(propagation = org.springframework.transaction.annotation.Propagation.MANDATORY)
    public InvestmentEntry recordCashMoved(
            Asset investment, MetalEntryKind kind, LocalDate date, BigDecimal amount) {
        if (investment.kind() != AssetKind.INVESTMENT) {
            throw new NotFoundException("no such investment");
        }
        BigDecimal peakBefore = peak(investment);
        int scale =
                Math.min(
                        Math.max(investment.currency().getDefaultFractionDigits(), 0), Money.SCALE);
        if (amount.signum() <= 0
                || amount.compareTo(InvestmentPosition.MAXIMUM_QUANTITY) >= 0
                || amount.stripTrailingZeros().scale() > scale) {
            throw invalid("cash moves in the currency's smallest unit, above zero", "amount");
        }
        Optional<InvestmentPosition> existing =
                positions.findCash(investment.householdId(), investment.id());
        if (existing.isEmpty() && kind == MetalEntryKind.SOLD) {
            throw new InvalidRequestException(
                    ErrorCode.INVESTMENT_QUANTITY_NEGATIVE,
                    "there is no cash to take out",
                    Map.of("field", "amount", "date", date.toString()));
        }
        InvestmentPosition cash =
                existing.orElseGet(() -> save(InvestmentPosition.cash(investment)));
        if (entries.countManual(investment.householdId(), cash.id()) >= MAXIMUM_ENTRIES) {
            throw limit("a position is limited to " + MAXIMUM_ENTRIES + " entries");
        }
        InvestmentEntry entry =
                InvestmentEntry.of(cash, kind, date, amount, InvestmentSource.MANUAL);
        List<MetalMovements.Movement> movements =
                new ArrayList<>(movements(investment.householdId(), cash.id()));
        movements.add(entry.movement());
        try {
            requireNeverNegative(movements);
        } catch (InvalidRequestException refused) {
            throw new InvalidRequestException(
                    ErrorCode.INVESTMENT_QUANTITY_NEGATIVE,
                    "the cash line would be below zero on a date",
                    Map.of(
                            "field",
                            "amount",
                            "date",
                            String.valueOf(refused.params().get("date"))));
        }
        InvestmentEntry saved = entries.saveAndFlush(entry);
        follow(cash);
        requireWithinMaximum(investment, peakBefore);
        touch(investment);
        return saved;
    }

    /**
     * Whether {@link #recordCashMoved} would take this without refusing it on the amount, the entry
     * limit, the value cap or the never-below-zero rule: a rule files a row only then, and
     * otherwise leaves it for a person (#161). Writes nothing.
     */
    public boolean canRecordCashMoved(
            Asset investment, MetalEntryKind kind, LocalDate date, BigDecimal amount) {
        int scale =
                Math.min(
                        Math.max(investment.currency().getDefaultFractionDigits(), 0), Money.SCALE);
        if (amount.signum() <= 0
                || amount.compareTo(InvestmentPosition.MAXIMUM_QUANTITY) >= 0
                || amount.stripTrailingZeros().scale() > scale) {
            return false;
        }
        // The cap recordCashMoved holds it to: money added raises the highest value by at most
        // itself, so one that could take it past the cap is left alone (a rule never forces a
        // row, and a refusal inside a sync or an import would roll the whole batch back).
        if (kind == MetalEntryKind.BOUGHT
                && peak(investment).add(amount).compareTo(InvestmentBook.MAXIMUM_VALUE) > 0) {
            return false;
        }
        Optional<InvestmentPosition> cash =
                positions.findCash(investment.householdId(), investment.id());
        if (cash.isEmpty()) {
            return kind == MetalEntryKind.BOUGHT;
        }
        if (entries.countManual(investment.householdId(), cash.get().id()) >= MAXIMUM_ENTRIES) {
            return false;
        }
        List<MetalMovements.Movement> movements =
                new ArrayList<>(movements(investment.householdId(), cash.get().id()));
        movements.add(
                new MetalMovements.Movement(
                        date, kind == MetalEntryKind.BOUGHT ? amount : amount.negate()));
        return MetalMovements.firstShortfall(movements).isEmpty();
    }

    /**
     * Takes back a cash entry money moved wrote, when the move is undone. An entry already deleted
     * by hand is nothing to take back.
     *
     * @throws InvalidRequestException {@code investment-quantity-negative} when a later <i>Taken
     *     out</i> relied on it
     */
    @Transactional(propagation = org.springframework.transaction.annotation.Propagation.MANDATORY)
    public void removeCashMoved(Asset investment, UUID entryId) {
        Optional<InvestmentPosition> cash =
                positions.findCash(investment.householdId(), investment.id());
        if (cash.isEmpty()) {
            return;
        }
        Optional<InvestmentEntry> entry =
                entries.findByIdAndHouseholdIdAndPositionId(
                        entryId, investment.householdId(), cash.get().id());
        if (entry.isEmpty()) {
            return;
        }
        BigDecimal peakBefore = peak(investment);
        List<MetalMovements.Movement> remaining = new ArrayList<>();
        for (InvestmentEntry other :
                entries.findAllForPosition(investment.householdId(), cash.get().id())) {
            if (!other.id().equals(entryId)) {
                remaining.add(other.movement());
            }
        }
        try {
            requireNeverNegative(remaining);
        } catch (InvalidRequestException refused) {
            // The field is the move's amount; the date and, since #90, how short it would be, are
            // the cash line's own.
            Map<String, Object> params = new java.util.LinkedHashMap<>();
            params.put("field", "amount");
            params.put("date", String.valueOf(refused.params().get("date")));
            Object shortBy = refused.params().get("short");
            if (shortBy != null) {
                params.put("short", String.valueOf(shortBy));
            }
            throw new InvalidRequestException(
                    ErrorCode.INVESTMENT_QUANTITY_NEGATIVE,
                    "a later Taken out relies on this cash",
                    params);
        }
        entries.delete(entry.get());
        follow(cash.get());
        requireWithinMaximum(investment, peakBefore);
        touch(investment);
    }

    // ------------------------------------------------------------------------------- internals

    private HoldingsView view(Asset investment, MetalHistoryRange range) {
        InvestmentBooks.Loaded loaded = books.load(investment.householdId(), List.of(investment));
        InvestmentBook book = loaded.book(investment.id());
        LocalDate now = LocalDate.now(clock).plusDays(1);
        LocalDate start = start(range, book);
        List<PositionView> held = new ArrayList<>();
        PositionView cash = null;
        Map<SecurityType, Money> byType = new EnumMap<>(SecurityType.class);
        Money total = Money.zero(investment.currency());
        int unpriced = 0;
        for (InvestmentPosition position :
                loaded.positions().getOrDefault(investment.id(), List.of())) {
            PositionView view = positionView(investment, position, book, now, start);
            if (position.isCash()) {
                cash = view;
            } else {
                held.add(view);
            }
            if (view.value() == null) {
                unpriced++;
            } else if (view.value().isPositive()) {
                byType.merge(view.type(), view.value(), Money::plus);
                total = total.plus(view.value());
            }
        }
        List<AllocationView> allocation = new ArrayList<>();
        for (Map.Entry<SecurityType, Money> part : byType.entrySet()) {
            allocation.add(
                    new AllocationView(
                            part.getKey(),
                            part.getValue(),
                            total.isPositive()
                                    ? part.getValue()
                                            .amount()
                                            .divide(total.amount(), 4, RoundingMode.HALF_EVEN)
                                    : BigDecimal.ZERO.setScale(4)));
        }
        return new HoldingsView(
                investment.id(),
                investment.currency().getCurrencyCode(),
                range.text(),
                held,
                cash,
                allocation,
                total,
                unpriced,
                links.isLinked(investment.householdId(), investment.id()));
    }

    private PositionView positionOf(Asset investment, UUID positionId) {
        InvestmentBooks.Loaded loaded = books.load(investment.householdId(), List.of(investment));
        InvestmentBook book = loaded.book(investment.id());
        LocalDate now = LocalDate.now(clock).plusDays(1);
        LocalDate start = start(MetalHistoryRange.ONE_MONTH, book);
        return loaded.positions().getOrDefault(investment.id(), List.of()).stream()
                .filter(position -> position.id().equals(positionId))
                .findFirst()
                .map(position -> positionView(investment, position, book, now, start))
                .orElseThrow(() -> new NotFoundException("no such position"));
    }

    private static PositionView positionView(
            Asset investment,
            InvestmentPosition position,
            InvestmentBook book,
            LocalDate now,
            LocalDate start) {
        Money value = book.positionValueOn(position.id(), now).orElse(null);
        Money then = start == null ? null : book.positionValueOn(position.id(), start).orElse(null);
        Money change = value == null || then == null ? null : value.minus(then);
        PriceView price =
                position.isCash()
                        ? null
                        : book.priceOn(position.id(), now)
                                .map(
                                        found ->
                                                new PriceView(
                                                        Money.of(
                                                                found.price(),
                                                                investment.currency()),
                                                        found.day(),
                                                        found.source()))
                                .orElse(null);
        return new PositionView(
                position.id(),
                position.symbol().orElse(null),
                position.name().orElse(null),
                position.type(),
                position.source(),
                position.quantity(),
                price,
                value,
                change,
                value != null,
                position.version());
    }

    /** The range's first day; for all of it, the investment's first entry. */
    private LocalDate start(MetalHistoryRange range, InvestmentBook book) {
        if (range == MetalHistoryRange.ALL) {
            return book.firstEntryDate().orElse(null);
        }
        Instant now = clock.instant();
        return LocalDate.ofInstant(range.from(now, clock.getZone()), clock.getZone());
    }

    private List<MetalMovements.Movement> movements(UUID householdId, UUID positionId) {
        return entries.findAllForPosition(householdId, positionId).stream()
                .map(InvestmentEntry::movement)
                .toList();
    }

    static void requireNeverNegative(List<MetalMovements.Movement> movements) {
        HoldingShortfall.refuseIfNegative(
                movements,
                ErrorCode.INVESTMENT_QUANTITY_NEGATIVE,
                "the position would be below zero on a date");
    }

    /** The investment's highest value on any day, before any cap. */
    private BigDecimal peak(Asset investment) {
        return books.load(investment.householdId(), List.of(investment))
                .book(investment.id())
                .highestValue();
    }

    /**
     * Refuses a write that raises the investment's highest value past {@link
     * InvestmentBook#MAXIMUM_VALUE}: the whole write rolls back. One that leaves the peak where it
     * was, or lowers it (a sale), is allowed even if some past day is over already, so an
     * investment over the cap can always be brought back under it.
     */
    private void requireWithinMaximum(Asset investment, BigDecimal peakBefore) {
        BigDecimal after = peak(investment);
        if (after.compareTo(InvestmentBook.MAXIMUM_VALUE) > 0 && after.compareTo(peakBefore) > 0) {
            throw new InvalidRequestException(
                    ErrorCode.INVESTMENT_VALUE_TOO_LARGE,
                    "an investment is worth at most "
                            + InvestmentBook.MAXIMUM_VALUE.toPlainString(),
                    Map.of("field", "quantity"));
        }
    }

    /** Keeps the position's quantity the sum of its entries. */
    void follow(InvestmentPosition position) {
        BigDecimal total = MetalMovements.total(movements(position.householdId(), position.id()));
        position.followEntries(total, clock.instant());
        positions.saveAndFlush(position);
    }

    /**
     * An investment typed by hand follows its holdings once it has any (#99): "it keeps its manual
     * value until positions are added". One a bank values stays valued by the bank.
     */
    private void followHoldingsIfTyped(Asset investment) {
        if (!investment.isValuedFromHoldings()
                && !links.isLinked(investment.householdId(), investment.id())) {
            investment.valueFromHoldings();
        }
    }

    /** What an investment holds changed, and the version is what a client holds to say so. */
    private void touch(Asset investment) {
        investment.touch(clock.instant());
        assets.saveAndFlush(investment);
    }

    private InvestmentPosition save(InvestmentPosition position) {
        try {
            return positions.saveAndFlush(position);
        } catch (DataIntegrityViolationException violation) {
            // Two adds of one ticker racing past the look-up: the unique index is the control.
            throw exists();
        }
    }

    private Asset requireInvestment(UUID assetId, UUID householdId, boolean forUpdate) {
        Asset asset =
                (forUpdate
                                ? assets.findByIdAndHouseholdIdForUpdate(assetId, householdId)
                                : assets.findByIdAndHouseholdId(assetId, householdId))
                        .orElseThrow(() -> new NotFoundException("no such asset"));
        if (asset.kind() != AssetKind.INVESTMENT) {
            throw new NotFoundException("no such investment");
        }
        return asset;
    }

    private InvestmentPosition requirePosition(Asset investment, UUID positionId) {
        return positions
                .findByIdAndHouseholdIdAndAssetId(
                        positionId, investment.householdId(), investment.id())
                .orElseThrow(() -> new NotFoundException("no such position"));
    }

    /** No later than tomorrow on the server's clock, as every entry; not before 1900. */
    private LocalDate requireDate(LocalDate date) {
        required(date, "date");
        if (date.isAfter(LocalDate.now(clock).plusDays(1))) {
            throw invalid("an entry cannot be dated in the future", "date");
        }
        return CalendarRange.within(date, "date");
    }

    /**
     * Above zero, below a billion; eight decimals for shares, the currency's minor unit for cash.
     */
    static BigDecimal quantity(Asset investment, InvestmentPosition position, String text) {
        BigDecimal parsed;
        try {
            parsed = new BigDecimal(required(text, "quantity").strip());
        } catch (NumberFormatException malformed) {
            throw invalid("not a decimal number", "quantity");
        }
        int scale =
                position.isCash()
                        ? Math.min(
                                Math.max(investment.currency().getDefaultFractionDigits(), 0),
                                Money.SCALE)
                        : InvestmentPosition.QUANTITY_SCALE;
        if (parsed.signum() <= 0
                || parsed.compareTo(InvestmentPosition.MAXIMUM_QUANTITY) >= 0
                || parsed.stripTrailingZeros().scale() > scale) {
            throw invalid(
                    "a quantity is above zero, with at most " + scale + " decimals", "quantity");
        }
        return parsed;
    }

    static BigDecimal price(String text, String field) {
        BigDecimal parsed;
        try {
            parsed = new BigDecimal(text.strip());
        } catch (NumberFormatException malformed) {
            throw invalid("not a decimal number", field);
        }
        if (parsed.signum() <= 0
                || parsed.compareTo(InvestmentPrice.MAXIMUM_PRICE) >= 0
                || parsed.stripTrailingZeros().scale() > InvestmentPrice.SCALE) {
            throw invalid(
                    "a price is above zero and below 1,000,000, with at most 4 decimals", field);
        }
        return parsed;
    }

    private static EntryView entryView(InvestmentEntry entry) {
        return new EntryView(
                entry.id(),
                entry.kind(),
                entry.entryDate(),
                entry.quantity(),
                entry.source(),
                entry.isOpening(),
                entry.createdAt());
    }

    private static ConflictException exists() {
        return new ConflictException(
                ErrorCode.INVESTMENT_POSITION_EXISTS, "the investment already holds that");
    }

    private static ConflictException limit(String detail) {
        return new ConflictException(ErrorCode.ASSET_LIMIT_REACHED, detail);
    }

    private static <T> T required(T value, String field) {
        if (value == null) {
            throw invalid(field + " is required", field);
        }
        return value;
    }

    private static InvalidRequestException invalid(String detail, String field) {
        return new InvalidRequestException(
                ErrorCode.VALIDATION_FAILED, detail, Map.of("field", field));
    }
}
