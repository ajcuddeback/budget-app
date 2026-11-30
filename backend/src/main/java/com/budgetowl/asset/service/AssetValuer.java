package com.budgetowl.asset.service;

import com.budgetowl.asset.domain.Asset;
import com.budgetowl.asset.domain.AssetValue;
import com.budgetowl.asset.persistence.AssetValueRepository;
import com.budgetowl.asset.service.AssetViews.SpotPrice;
import com.budgetowl.common.Money;
import com.budgetowl.instance.domain.Metal;
import com.budgetowl.instance.domain.MetalPrice;
import com.budgetowl.instance.service.MetalPriceService;
import java.time.LocalDate;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The one definition of what an asset is worth now, shared by the asset list and net worth so the
 * two cannot disagree.
 *
 * <p>A manual asset is worth its latest typed value. A live-priced holding is worth its quantity at
 * the latest stored spot price, or nothing yet — reported as no value, never as zero.
 */
@Service
public class AssetValuer {

    private final AssetValueRepository values;
    private final MetalPriceService prices;

    public AssetValuer(AssetValueRepository values, MetalPriceService prices) {
        this.values = values;
        this.prices = prices;
    }

    /**
     * @param value null when there is none
     * @param valueAsOf a manual value's day
     * @param price a live value's spot price
     */
    public record Valued(Money value, LocalDate valueAsOf, SpotPrice price) {}

    /** Each asset's current value. The caller has resolved {@code householdId} from membership. */
    @Transactional(readOnly = true)
    public Map<UUID, Valued> valueAll(UUID householdId, Collection<Asset> assets) {
        Map<UUID, Valued> valued = new HashMap<>();
        if (assets.isEmpty()) {
            return valued;
        }
        Map<UUID, AssetValue> latest = new HashMap<>();
        List<UUID> ids = assets.stream().map(Asset::id).toList();
        for (AssetValue row : values.findLatest(householdId, ids)) {
            latest.put(row.assetId(), row);
        }
        Map<Metal, MetalPrice> spot = prices.latest();
        for (Asset asset : assets) {
            valued.put(asset.id(), valueOf(asset, latest.get(asset.id()), spot));
        }
        return valued;
    }

    static Valued valueOf(Asset asset, AssetValue latestManual, Map<Metal, MetalPrice> spot) {
        if (asset.isLivePriced()) {
            MetalPrice price = spot.get(asset.metal().orElseThrow());
            if (price == null) {
                return new Valued(null, null, null);
            }
            return new Valued(
                    asset.valueAt(price.price()),
                    null,
                    new SpotPrice(Money.of(price.price(), asset.currency()), price.takenAt()));
        }
        if (latestManual == null) {
            return new Valued(null, null, null);
        }
        return new Valued(
                Money.of(latestManual.value(), asset.currency()), latestManual.valueAsOf(), null);
    }
}
