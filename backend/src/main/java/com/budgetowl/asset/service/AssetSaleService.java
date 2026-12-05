package com.budgetowl.asset.service;

import com.budgetowl.asset.domain.Asset;
import com.budgetowl.asset.domain.AssetKind;
import com.budgetowl.asset.domain.MetalEntryKind;
import com.budgetowl.asset.persistence.AssetRepository;
import com.budgetowl.asset.service.MetalEntryService.Sold;
import com.budgetowl.common.CalendarRange;
import com.budgetowl.common.ConflictException;
import com.budgetowl.common.ErrorCode;
import com.budgetowl.common.HouseholdDay;
import com.budgetowl.common.InvalidRequestException;
import com.budgetowl.common.Money;
import com.budgetowl.common.NotFoundException;
import com.budgetowl.household.domain.Household;
import com.budgetowl.household.service.MembershipService;
import com.budgetowl.transaction.service.TransactionService;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Selling an asset (#103, docs/features/assets.md, "Sell and Add more").
 *
 * <p>A <b>metal holding</b> is sold by quantity, part or all: the sale is a Sold entry, with what
 * was received on it. A <b>home, vehicle or other asset</b> is sold whole: the sale is a state of
 * the asset ({@code sold_on}), and it keeps its value history.
 *
 * <p><b>Money that moves, moves an account</b> (ADR-0045, CLAUDE.md rule 13). With {@code
 * intoAccountId}, the sale writes the money-in transaction in the same save and owns it; undoing
 * the sale deletes that transaction and nothing else, and refuses when the bank has had its say.
 * Without an account the sale is recorded alone and no money moves.
 *
 * <p>Lock order: the asset row, then the account, then the transaction. The household comes from
 * the caller's verified membership; the role is checked before anything is looked up, so a {@code
 * VIEWER} learns nothing about which ids exist. <b>Nothing here logs an amount, a quantity or a
 * date</b>; audit lines carry ids.
 */
@Service
public class AssetSaleService {

    private static final Logger log = LoggerFactory.getLogger(AssetSaleService.class);

    private final MembershipService memberships;
    private final AssetRepository assets;
    private final MetalEntryService metalEntries;
    private final TransactionService ledger;
    private final Clock clock;

    public AssetSaleService(
            MembershipService memberships,
            AssetRepository assets,
            MetalEntryService metalEntries,
            TransactionService ledger,
            Clock clock) {
        this.memberships = memberships;
        this.assets = assets;
        this.metalEntries = metalEntries;
        this.ledger = ledger;
        this.clock = clock;
    }

    /**
     * What a caller asks to sell. The amounts are the wire's strings.
     *
     * @param quantity a metal holding's, part or all; null for all. Refused for anything else
     * @param amount what was received, not negative
     * @param intoAccountId the account the money arrived in, or null for none; needs an amount
     *     above zero
     */
    public record NewSale(LocalDate date, String quantity, String amount, UUID intoAccountId) {

        @Override
        public String toString() {
            return "NewSale[]";
        }
    }

    /**
     * A sale just recorded.
     *
     * @param entryId a metal sale's entry; null for a whole sale of another asset
     * @param quantity what was sold, in the holding's unit; null for another asset
     * @param holdingQuantity what a metal holding has left; null for another asset
     * @param soldOut nothing is left: it is now sold
     * @param costBasis a metal sale's average cost, when known
     * @param gain received less cost, negative for a loss; null unless both are known
     * @param version the asset's version after the sale
     */
    public record SaleView(
            UUID assetId,
            AssetKind kind,
            LocalDate date,
            Money received,
            UUID entryId,
            BigDecimal quantity,
            BigDecimal holdingQuantity,
            boolean soldOut,
            UUID transactionId,
            UUID accountId,
            BigDecimal costBasis,
            BigDecimal gain,
            long version) {

        @Override
        public String toString() {
            return "SaleView[assetId=" + assetId + "]";
        }
    }

    /**
     * @throws com.budgetowl.common.ForbiddenException for a {@code VIEWER}
     * @throws NotFoundException for an asset or account that is not this household's
     * @throws ConflictException {@code asset-already-sold}, {@code account-archived}, {@code
     *     asset-limit-reached}
     * @throws InvalidRequestException {@code validation-failed} naming the field (with reason
     *     {@code currency-mismatch} or {@code not-positive}), or {@code metal-quantity-negative}
     *     when it would sell more than is held
     */
    @Transactional
    public SaleView sell(UUID actorId, UUID assetId, NewSale requested) {
        Household household = memberships.requireWriteAccess(actorId).household();
        Asset asset =
                assets.findByIdAndHouseholdIdForUpdate(assetId, household.id())
                        .orElseThrow(() -> new NotFoundException("no such asset"));
        LocalDate date = requireDate(requested.date());
        Money received = receivedFor(asset, requested);

        SaleView sold;
        if (asset.kind() == AssetKind.PRECIOUS_METAL) {
            BigDecimal quantity =
                    requested.quantity() == null
                            ? null
                            : MetalEntryService.quantity(requested.quantity());
            Sold recorded =
                    metalEntries.recordSale(
                            household, asset, date, quantity, received, requested.intoAccountId());
            sold =
                    new SaleView(
                            asset.id(),
                            asset.kind(),
                            date,
                            received,
                            recorded.entry().id(),
                            recorded.entry().quantity(),
                            recorded.holdingQuantity(),
                            recorded.soldOut(),
                            recorded.entry().transactionId(),
                            recorded.entry().accountId(),
                            recorded.entry().costBasis(),
                            recorded.entry().gain(),
                            asset.version());
        } else {
            if (requested.quantity() != null) {
                throw invalid("only a metal holding is sold in part", "quantity");
            }
            if (asset.soldOn().isPresent()) {
                throw new ConflictException(
                        ErrorCode.ASSET_ALREADY_SOLD, "this asset is already sold");
            }
            UUID transactionId = null;
            if (requested.intoAccountId() != null) {
                transactionId =
                        metalEntries.settle(
                                household,
                                asset,
                                MetalEntryKind.SOLD,
                                date,
                                received,
                                requested.intoAccountId(),
                                "intoAccountId");
            }
            asset.sellWhole(date, received.amount(), transactionId);
            asset.touch(clock.instant());
            assets.saveAndFlush(asset);
            sold =
                    new SaleView(
                            asset.id(),
                            asset.kind(),
                            date,
                            received,
                            null,
                            null,
                            null,
                            true,
                            transactionId,
                            transactionId == null ? null : requested.intoAccountId(),
                            null,
                            null,
                            asset.version());
        }
        log.info(
                "asset sold householdId={} assetId={} transactionId={} byUserId={}",
                household.id(),
                asset.id(),
                sold.transactionId(),
                actorId);
        return sold;
    }

    /**
     * Undoes the whole sale of a home, vehicle or other asset: it counts again from its own
     * history, and the money-in transaction the sale recorded is deleted. One it was not the sale's
     * to delete (it is half of a transfer now) is left alone.
     *
     * @throws ConflictException {@code asset-not-sold}; {@code asset-sale-settled} when the bank
     *     has matched or reconciled the transaction, in which case nothing changes
     * @throws InvalidRequestException {@code validation-failed} for a metal holding, whose sales
     *     are undone by deleting their entry
     */
    @Transactional
    public void undoSale(UUID actorId, UUID assetId) {
        Household household = memberships.requireWriteAccess(actorId).household();
        Asset asset =
                assets.findByIdAndHouseholdIdForUpdate(assetId, household.id())
                        .orElseThrow(() -> new NotFoundException("no such asset"));
        if (asset.kind() == AssetKind.PRECIOUS_METAL) {
            throw invalid("a metal sale is undone by deleting its entry", "id");
        }
        if (asset.soldOn().isEmpty()) {
            throw new ConflictException(ErrorCode.ASSET_NOT_SOLD, "this asset is not sold");
        }
        UUID recorded = asset.soldTransactionId().orElse(null);
        boolean ownsTransaction =
                recorded != null && !ledger.isTransferHalf(household.id(), recorded);
        if (ownsTransaction) {
            // Asset (locked above), then the account, then the transaction.
            metalEntries.lockAccountOf(household.id(), recorded);
        }
        asset.unsell();
        asset.touch(clock.instant());
        assets.saveAndFlush(asset);
        if (ownsTransaction) {
            ledger.deleteRecordedUnlessSettled(
                    household.id(), recorded, ErrorCode.ASSET_SALE_SETTLED);
        }
        log.info(
                "asset sale undone householdId={} assetId={} byUserId={}",
                household.id(),
                assetId,
                actorId);
    }

    // ------------------------------------------------------------------------------- internals

    /** What was received, in the asset's currency; an account needs it above zero. */
    private static Money receivedFor(Asset asset, NewSale requested) {
        if (requested.amount() == null) {
            throw invalid("amount is required", "amount");
        }
        Money received = AssetService.amount(requested.amount(), asset.currency(), "amount");
        if (requested.intoAccountId() != null && !received.isPositive()) {
            throw new InvalidRequestException(
                    ErrorCode.VALIDATION_FAILED,
                    "money that moves is more than zero",
                    Map.of("field", "amount", "reason", "not-positive"));
        }
        return received;
    }

    /**
     * A sale records something that happened, so it is dated no later than today: the latest date
     * anywhere on Earth now (there is no household time zone), and not before 1900.
     */
    private LocalDate requireDate(LocalDate date) {
        if (date == null) {
            throw invalid("date is required", "date");
        }
        if (date.isAfter(HouseholdDay.latestToday(clock.instant()))) {
            throw invalid("a sale cannot be dated in the future", "date");
        }
        return CalendarRange.within(date, "date");
    }

    private static InvalidRequestException invalid(String detail, String field) {
        return new InvalidRequestException(
                ErrorCode.VALIDATION_FAILED, detail, Map.of("field", field));
    }
}
