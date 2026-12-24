package com.budgetowl.asset.service;

import com.budgetowl.asset.domain.Asset;
import com.budgetowl.asset.domain.AssetKind;
import com.budgetowl.asset.domain.InvestmentBook;
import com.budgetowl.asset.domain.InvestmentBook.PricePoint;
import com.budgetowl.asset.domain.InvestmentBook.PriceSource;
import com.budgetowl.asset.domain.InvestmentEntry;
import com.budgetowl.asset.domain.InvestmentPosition;
import com.budgetowl.asset.domain.InvestmentPrice;
import com.budgetowl.asset.domain.InvestmentSource;
import com.budgetowl.asset.domain.MetalMovements;
import com.budgetowl.asset.persistence.InvestmentEntryRepository;
import com.budgetowl.asset.persistence.InvestmentPositionRepository;
import com.budgetowl.asset.persistence.InvestmentPriceRepository;
import com.budgetowl.instance.domain.SecurityPrice;
import com.budgetowl.instance.service.SecurityPriceService;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Loads investments' positions, entries and prices once, and builds each one's {@link
 * InvestmentBook} (#99). The one place a holdings value is assembled, so the asset list, net worth,
 * its trend, its history and the value history cannot disagree about a day.
 *
 * <p>Read-only, and given the household its caller resolved; every query is scoped to it. The
 * feed's prices are instance data and are joined by ticker, for an investment in USD only
 * (ADR-0022: they are never converted). Bounded by 100 assets of 200 positions.
 */
@Service
public class InvestmentBooks {

    private final InvestmentPositionRepository positions;
    private final InvestmentEntryRepository entries;
    private final InvestmentPriceRepository prices;
    private final SecurityPriceService feed;

    public InvestmentBooks(
            InvestmentPositionRepository positions,
            InvestmentEntryRepository entries,
            InvestmentPriceRepository prices,
            SecurityPriceService feed) {
        this.positions = positions;
        this.entries = entries;
        this.prices = prices;
        this.feed = feed;
    }

    /**
     * What was loaded.
     *
     * @param books one per investment asked for, even one with no position
     * @param positions each investment's positions, cash last
     */
    public record Loaded(
            Map<UUID, InvestmentBook> books, Map<UUID, List<InvestmentPosition>> positions) {

        public static Loaded none() {
            return new Loaded(Map.of(), Map.of());
        }

        public InvestmentBook book(UUID assetId) {
            return books.get(assetId);
        }
    }

    /** Books for every investment among {@code assets}; anything else is ignored. */
    @Transactional(readOnly = true)
    public Loaded load(UUID householdId, Collection<Asset> assets) {
        List<Asset> investments =
                assets.stream().filter(asset -> asset.kind() == AssetKind.INVESTMENT).toList();
        if (investments.isEmpty()) {
            return Loaded.none();
        }
        List<UUID> ids = investments.stream().map(Asset::id).toList();
        Map<UUID, List<InvestmentPosition>> byAsset = new HashMap<>();
        Set<String> usdSymbols = new HashSet<>();
        Map<UUID, Asset> assetOf = new HashMap<>();
        investments.forEach(asset -> assetOf.put(asset.id(), asset));
        for (InvestmentPosition position : positions.findAllForAssets(householdId, ids)) {
            byAsset.computeIfAbsent(position.assetId(), id -> new ArrayList<>()).add(position);
            Asset owner = assetOf.get(position.assetId());
            if (owner != null && usesFeed(owner)) {
                position.symbol().ifPresent(usdSymbols::add);
            }
        }
        Map<UUID, List<MetalMovements.Movement>> movements = new HashMap<>();
        for (InvestmentEntry entry : entries.findAllForAssets(householdId, ids)) {
            movements
                    .computeIfAbsent(entry.positionId(), id -> new ArrayList<>())
                    .add(entry.movement());
        }
        Map<UUID, List<PricePoint>> own = new HashMap<>();
        for (InvestmentPrice price : prices.findAllForAssets(householdId, ids)) {
            own.computeIfAbsent(price.positionId(), id -> new ArrayList<>())
                    .add(
                            new PricePoint(
                                    price.priceDate(),
                                    price.price(),
                                    price.source() == InvestmentSource.BANK
                                            ? PriceSource.BANK
                                            : PriceSource.MANUAL));
        }
        Map<String, List<SecurityPrice>> fed = feed.pricesFor(usdSymbols);

        Map<UUID, InvestmentBook> books = new HashMap<>();
        Map<UUID, List<InvestmentPosition>> sorted = new HashMap<>();
        for (Asset investment : investments) {
            List<InvestmentPosition> held =
                    ordered(byAsset.getOrDefault(investment.id(), List.of()));
            sorted.put(investment.id(), held);
            List<InvestmentBook.Holding> holdings = new ArrayList<>(held.size());
            for (InvestmentPosition position : held) {
                List<PricePoint> known =
                        new ArrayList<>(own.getOrDefault(position.id(), List.of()));
                if (usesFeed(investment) && position.symbol().isPresent()) {
                    for (SecurityPrice price :
                            fed.getOrDefault(position.symbol().get(), List.of())) {
                        known.add(new PricePoint(price.day(), price.price(), PriceSource.FEED));
                    }
                }
                holdings.add(
                        new InvestmentBook.Holding(
                                position.id(),
                                position.type(),
                                movements.getOrDefault(position.id(), List.of()),
                                known));
            }
            books.put(investment.id(), new InvestmentBook(investment.currency(), holdings));
        }
        return new Loaded(books, sorted);
    }

    /** The feed's prices are in USD and are never converted (ADR-0022, ADR-0071). */
    static boolean usesFeed(Asset investment) {
        return "USD".equals(investment.currency().getCurrencyCode());
    }

    /** Tickers in order, cash last: how every list shows them. */
    private static List<InvestmentPosition> ordered(List<InvestmentPosition> found) {
        List<InvestmentPosition> sorted = new ArrayList<>(found);
        sorted.sort(
                (a, b) -> {
                    if (a.isCash() != b.isCash()) {
                        return a.isCash() ? 1 : -1;
                    }
                    return a.symbol().orElse("").compareTo(b.symbol().orElse(""));
                });
        return List.copyOf(sorted);
    }
}
