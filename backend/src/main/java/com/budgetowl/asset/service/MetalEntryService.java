package com.budgetowl.asset.service;

import com.budgetowl.account.persistence.AccountRepository;
import com.budgetowl.asset.domain.Asset;
import com.budgetowl.asset.domain.AssetKind;
import com.budgetowl.asset.domain.MetalCostBasis;
import com.budgetowl.asset.domain.MetalEntry;
import com.budgetowl.asset.domain.MetalEntryKind;
import com.budgetowl.asset.domain.MetalMovements;
import com.budgetowl.asset.domain.MetalMovements.Movement;
import com.budgetowl.asset.persistence.AssetRepository;
import com.budgetowl.asset.persistence.MetalEntryRepository;
import com.budgetowl.common.CalendarRange;
import com.budgetowl.common.ConflictException;
import com.budgetowl.common.ErrorCode;
import com.budgetowl.common.HouseholdDay;
import com.budgetowl.common.InvalidRequestException;
import com.budgetowl.common.Money;
import com.budgetowl.common.NotFoundException;
import com.budgetowl.common.web.PageResponse;
import com.budgetowl.household.domain.Household;
import com.budgetowl.household.service.MembershipService;
import com.budgetowl.payee.service.PayeeService;
import com.budgetowl.transaction.persistence.TransactionAccount;
import com.budgetowl.transaction.service.PlannedDeposit;
import com.budgetowl.transaction.service.PlannedSpending;
import com.budgetowl.transaction.service.TransactionService;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The dated Bought and Sold entries of a metal holding (#80, docs/features/assets.md).
 *
 * <p>A holding's quantity is the sum of its entries — Bought adds, Sold subtracts — and <b>never
 * goes below zero on any date</b>. {@code assets.quantity} stays, as the current total, and this
 * service is the only thing that changes it as a consequence of an entry, in the same transaction,
 * so an older client and every existing reader keep working. {@link #recordOpening} and {@link
 * #recordDifference} are how the holding's own create and edit paths stay consistent with its
 * entries.
 *
 * <p>Scoping and roles work as in {@link AssetService}: the household comes from the caller's
 * verified membership, an id in a path is a lookup key, another household's is a {@code 404}, and a
 * write checks the role before anything is looked up. <b>Nothing here logs a quantity or a
 * date</b>; audit lines carry ids.
 */
@Service
public class MetalEntryService {

    /** A cost control: the value history reads every entry of every holding. */
    public static final int MAXIMUM_PER_ASSET = 1_000;

    private static final Logger log = LoggerFactory.getLogger(MetalEntryService.class);

    private final MembershipService memberships;
    private final AssetRepository assets;
    private final MetalEntryRepository entries;
    private final AccountRepository accounts;
    private final TransactionService ledger;
    private final PayeeService payees;
    private final Clock clock;

    public MetalEntryService(
            MembershipService memberships,
            AssetRepository assets,
            MetalEntryRepository entries,
            AccountRepository accounts,
            TransactionService ledger,
            PayeeService payees,
            Clock clock) {
        this.memberships = memberships;
        this.assets = assets;
        this.entries = entries;
        this.accounts = accounts;
        this.ledger = ledger;
        this.payees = payees;
        this.clock = clock;
    }

    /**
     * What a caller asks to be recorded. The quantity and amount are the wire's strings.
     *
     * @param amount what was paid (#103), for a Bought only; a sale goes through {@code
     *     AssetSaleService}
     * @param fromAccountId the account the payment left; needs {@code amount}
     */
    public record NewEntry(
            MetalEntryKind kind,
            LocalDate date,
            String quantity,
            String amount,
            UUID fromAccountId) {

        /** An entry with no price and no account: what a client from before #103 sends. */
        public NewEntry(MetalEntryKind kind, LocalDate date, String quantity) {
            this(kind, date, quantity, null, null);
        }

        @Override
        public String toString() {
            return "NewEntry[kind=" + kind + "]";
        }
    }

    /**
     * One entry as a surface sees it.
     *
     * @param amount what was paid or received, or null for an entry with no price
     * @param transactionId the ledger transaction it recorded, while it still exists
     * @param accountId the account that transaction is in
     * @param opening the entry the holding was created with: "Owned before", not a purchase
     * @param costBasis a sale's average cost, when the cost is known (else null)
     * @param gain a sale's gain, negative for a loss; null unless the cost and the amount are known
     */
    public record EntryView(
            UUID id,
            MetalEntryKind kind,
            LocalDate date,
            BigDecimal quantity,
            java.time.Instant createdAt,
            BigDecimal amount,
            UUID transactionId,
            UUID accountId,
            boolean opening,
            BigDecimal costBasis,
            BigDecimal gain) {

        @Override
        public String toString() {
            return "EntryView[id=" + id + "]";
        }
    }

    /**
     * The entry just recorded, and the holding's quantity after it.
     *
     * @param holdingQuantity the sum of all the holding's entries, now also {@code assets.quantity}
     */
    public record Recorded(EntryView entry, BigDecimal holdingQuantity) {

        @Override
        public String toString() {
            return "Recorded[id=" + entry.id() + "]";
        }
    }

    /**
     * A sale just recorded.
     *
     * @param soldOut the holding has nothing left
     */
    public record Sold(EntryView entry, BigDecimal holdingQuantity, boolean soldOut) {

        @Override
        public String toString() {
            return "Sold[id=" + entry.id() + "]";
        }
    }

    // ------------------------------------------------------------------------------------ reads

    /** A holding's entries, newest first. A {@code VIEWER} may read. */
    @Transactional(readOnly = true)
    public AssetViews.Page<EntryView> list(UUID actorId, UUID assetId, int page, int size) {
        Household household = memberships.requireMembership(actorId).household();
        Asset asset = requireMetal(assetId, household.id(), false);
        int clamped =
                Math.clamp(
                        size <= 0 ? PageResponse.DEFAULT_SIZE : size, 1, PageResponse.MAXIMUM_SIZE);
        Page<MetalEntry> found =
                entries.findPageForAsset(
                        household.id(), asset.id(), PageRequest.of(Math.max(page, 0), clamped));
        Map<UUID, MetalCostBasis.Result> basis = costBasis(household.id(), asset.id());
        Map<UUID, UUID> accountOf = accountsOf(household.id(), found.getContent());
        List<EntryView> content = new ArrayList<>(found.getNumberOfElements());
        for (MetalEntry entry : found.getContent()) {
            content.add(view(entry, basis, accountOf));
        }
        return new AssetViews.Page<>(
                content,
                found.getNumber(),
                found.getSize(),
                found.getTotalElements(),
                found.getTotalPages());
    }

    // ----------------------------------------------------------------------------------- writes

    /**
     * @throws com.budgetowl.common.ForbiddenException for a {@code VIEWER}
     * @throws NotFoundException if the asset is not a metal holding of this household
     * @throws InvalidRequestException {@code validation-failed} naming the field, or {@code
     *     metal-quantity-negative}
     * @throws ConflictException {@code asset-limit-reached} past {@link #MAXIMUM_PER_ASSET}
     */
    @Transactional
    public Recorded add(UUID actorId, UUID assetId, NewEntry requested) {
        Household household = memberships.requireWriteAccess(actorId).household();
        Asset asset = requireMetal(assetId, household.id(), true);
        MetalEntryKind kind = required(requested.kind(), "kind");
        LocalDate date = requireDate(requested.date());
        BigDecimal quantity = quantity(requested.quantity());
        Money paid = null;
        if (requested.amount() != null || requested.fromAccountId() != null) {
            if (kind != MetalEntryKind.BOUGHT) {
                throw invalid("a sale is recorded with Sell, which says what you got", "amount");
            }
            paid = paidFor(asset, requested.amount(), requested.fromAccountId(), "amount");
        }
        if (requested.fromAccountId() != null
                && date.isAfter(HouseholdDay.latestToday(clock.instant()))) {
            // It writes a ledger transaction, so it is dated as a sale is: no later than today.
            throw invalid("a payment cannot be dated in the future", "date");
        }

        MetalEntry entry =
                record(
                        asset,
                        household,
                        kind,
                        date,
                        quantity,
                        paid,
                        requested.fromAccountId(),
                        "fromAccountId");
        log.info(
                "metal entry added householdId={} assetId={} entryId={} byUserId={}",
                household.id(),
                asset.id(),
                entry.id(),
                actorId);
        return new Recorded(
                view(entry, Map.of(), accountsOf(household.id(), List.of(entry))),
                asset.quantity().orElseThrow());
    }

    /**
     * @throws NotFoundException for an entry that is not this holding's in this household
     * @throws InvalidRequestException {@code metal-quantity-negative} if a later sale depended on
     *     it
     */
    @Transactional
    public void delete(UUID actorId, UUID assetId, UUID entryId) {
        Household household = memberships.requireWriteAccess(actorId).household();
        Asset asset = requireMetal(assetId, household.id(), true);
        MetalEntry entry =
                entries.findByIdAndHouseholdIdAndAssetId(entryId, household.id(), asset.id())
                        .orElseThrow(() -> new NotFoundException("no such entry"));
        List<MetalEntry> remaining =
                new ArrayList<>(entries.findAllForAsset(household.id(), asset.id()));
        remaining.removeIf(other -> other.id().equals(entry.id()));
        BigDecimal total = requireNeverNegative(remaining);

        // What the entry recorded goes with it, unless it has since become half of a transfer
        // (then it is not the entry's alone). Asset first (locked above), then the account, then
        // the transaction.
        UUID recorded = entry.transactionId().orElse(null);
        boolean ownsTransaction =
                recorded != null && !ledger.isTransferHalf(household.id(), recorded);
        if (ownsTransaction) {
            lockAccountOf(household.id(), recorded);
        }
        entries.delete(entry);
        follow(asset, total);
        if (ownsTransaction) {
            // Refused when the bank has had its say: the person deletes it from the ledger, which
            // says what they mean. The whole delete rolls back with it.
            ledger.deleteRecordedUnlessSettled(
                    household.id(),
                    recorded,
                    entry.kind() == MetalEntryKind.SOLD
                            ? ErrorCode.ASSET_SALE_SETTLED
                            : ErrorCode.ASSET_PURCHASE_SETTLED);
        }
        log.info(
                "metal entry deleted householdId={} assetId={} entryId={} byUserId={}",
                household.id(),
                asset.id(),
                entryId,
                actorId);
    }

    /**
     * Says what was paid for the entry a holding was created with, after the fact (#103): an amount
     * only, no account and no transaction. It makes the average cost known, so sales read a gain or
     * a loss.
     *
     * @throws NotFoundException for an entry that is not this holding's in this household
     * @throws InvalidRequestException {@code validation-failed} naming {@code entryId} for any
     *     entry but the opening one, or {@code amount}
     */
    @Transactional
    public EntryView priceOpening(UUID actorId, UUID assetId, UUID entryId, String amount) {
        Household household = memberships.requireWriteAccess(actorId).household();
        Asset asset = requireMetal(assetId, household.id(), true);
        MetalEntry entry =
                entries.findByIdAndHouseholdIdAndAssetId(entryId, household.id(), asset.id())
                        .orElseThrow(() -> new NotFoundException("no such entry"));
        if (!entry.isOpening()) {
            throw new InvalidRequestException(
                    ErrorCode.VALIDATION_FAILED,
                    "only the opening entry is priced afterwards",
                    Map.of("field", "entryId", "reason", "not-opening"));
        }
        if (amount == null) {
            throw invalid("amount is required", "amount");
        }
        entry.pricedAfterTheFact(AssetService.amount(amount, asset.currency(), "amount").amount());
        MetalEntry saved = entries.saveAndFlush(entry);
        log.info(
                "metal opening entry priced householdId={} assetId={} entryId={} byUserId={}",
                household.id(),
                asset.id(),
                entryId,
                actorId);
        return view(saved, costBasis(household.id(), asset.id()), Map.of());
    }

    // ----------------------------------------------------- the holding's own create and edit paths

    /**
     * A new metal holding's first entry: Bought, today, of the quantity it was created with. The
     * caller has already checked the household and the role; this runs in its transaction.
     */
    void recordOpening(Household household, Asset saved, String paid, UUID fromAccountId) {
        if (paid == null && fromAccountId == null) {
            entries.saveAndFlush(
                    MetalEntry.of(
                                    saved,
                                    MetalEntryKind.BOUGHT,
                                    LocalDate.now(clock),
                                    saved.quantity().orElseThrow())
                            .asOpening());
            return;
        }
        // Said what was paid: it is a purchase, with a price and maybe an account, not "owned
        // before". The asset is new, so there is no other writer to lock out.
        Money price = paidFor(saved, paid, fromAccountId, "paid");
        record(
                saved,
                household,
                MetalEntryKind.BOUGHT,
                LocalDate.now(clock),
                saved.quantity().orElseThrow(),
                price,
                fromAccountId,
                "paidFromAccountId");
    }

    /**
     * Sells part or all of a locked holding (#103), recording what was received and, with an
     * account, the money-in transaction, in this transaction. The caller has checked the role and
     * locked the asset.
     *
     * @param quantity null for all that is held
     * @throws InvalidRequestException {@code metal-quantity-negative} when it would oversell
     */
    Sold recordSale(
            Household household,
            Asset asset,
            LocalDate date,
            BigDecimal quantity,
            Money received,
            UUID intoAccountId) {
        BigDecimal selling = quantity == null ? asset.quantity().orElseThrow() : quantity;
        if (selling.signum() <= 0) {
            throw invalid("there is nothing to sell", "quantity");
        }
        MetalEntry entry =
                record(
                        asset,
                        household,
                        MetalEntryKind.SOLD,
                        date,
                        selling,
                        received,
                        intoAccountId,
                        "intoAccountId");
        boolean soldOut = asset.quantity().orElseThrow().signum() == 0;
        if (soldOut) {
            // The sale that takes it to nothing is the day it stops counting. Its history stays.
            asset.soldOut(date);
            assets.saveAndFlush(asset);
        }
        return new Sold(
                view(
                        entry,
                        costBasis(household.id(), asset.id()),
                        accountsOf(household.id(), List.of(entry))),
                asset.quantity().orElseThrow(),
                soldOut);
    }

    /**
     * The quantity was edited on the holding's own edit path (an older client, which knows nothing
     * of entries): record the difference between what the entries add up to and the new quantity as
     * a Bought or a Sold <b>dated today</b>, so the entries and the quantity agree again. Nothing
     * is recorded when they already agree.
     *
     * @throws InvalidRequestException {@code metal-quantity-negative} if a sale today would take
     *     the holding below zero on a later date (an entry dated after today)
     */
    void recordDifference(Asset asset) {
        List<MetalEntry> existing = entries.findAllForAsset(asset.householdId(), asset.id());
        BigDecimal summed = MetalMovements.total(movements(existing));
        BigDecimal wanted = asset.quantity().orElseThrow();
        BigDecimal difference = wanted.subtract(summed);
        if (difference.signum() == 0) {
            return;
        }
        record(
                asset,
                null,
                difference.signum() > 0 ? MetalEntryKind.BOUGHT : MetalEntryKind.SOLD,
                LocalDate.now(clock),
                difference.abs(),
                null,
                null,
                null);
    }

    // ------------------------------------------------------------------------------- internals

    /**
     * Adds an entry to a locked holding and keeps its quantity in step.
     *
     * @param household null when no account is involved
     * @param amount what was paid or received, or null for an entry with no price
     * @param accountId the account that money left or arrived in, or null for none; needs {@code
     *     amount}, which must then be above zero
     * @param field the request field naming the account, for a refusal
     */
    private MetalEntry record(
            Asset asset,
            Household household,
            MetalEntryKind kind,
            LocalDate date,
            BigDecimal quantity,
            Money amount,
            UUID accountId,
            String field) {
        UUID householdId = asset.householdId();
        if (entries.countByHouseholdIdAndAssetId(householdId, asset.id()) >= MAXIMUM_PER_ASSET) {
            throw new ConflictException(
                    ErrorCode.ASSET_LIMIT_REACHED,
                    "a holding is limited to " + MAXIMUM_PER_ASSET + " entries");
        }
        MetalEntry entry;
        try {
            entry = MetalEntry.of(asset, kind, date, quantity);
        } catch (IllegalArgumentException refused) {
            throw invalid(refused.getMessage(), "quantity");
        }
        if (amount != null) {
            entry.priced(amount.amount());
        }
        List<MetalEntry> all = new ArrayList<>(entries.findAllForAsset(householdId, asset.id()));
        all.add(entry);
        BigDecimal total = requireNeverNegative(all);
        if (accountId != null) {
            // Asset (locked by the caller), then the account, then the transaction.
            entry.recordedWith(settle(household, asset, kind, date, amount, accountId, field));
        }
        MetalEntry saved = entries.saveAndFlush(entry);
        follow(asset, total);
        return saved;
    }

    /**
     * What was paid, as money in the holding's currency, and the account it left, checked together:
     * an account needs an amount above zero (a transaction of nothing is not a transaction).
     */
    private static Money paidFor(Asset asset, String text, UUID accountId, String field) {
        if (text == null) {
            throw invalid("an account needs the amount that moved", field);
        }
        Money money = AssetService.amount(text, asset.currency(), field);
        if (accountId != null && !money.isPositive()) {
            throw new InvalidRequestException(
                    ErrorCode.VALIDATION_FAILED,
                    "money that moves is more than zero",
                    Map.of("field", field, "reason", "not-positive"));
        }
        return money;
    }

    /**
     * Writes the ledger transaction an entry records: spending for a purchase, money in for a sale.
     */
    UUID settle(
            Household household,
            Asset asset,
            MetalEntryKind kind,
            LocalDate date,
            Money amount,
            UUID accountId,
            String field) {
        // The account first, so a purchase and the account's archiving, deletion or another write
        // queue instead of racing; not-this-household's is a 404 here.
        accounts.findByIdAndHouseholdIdForUpdate(accountId, household.id())
                .orElseThrow(() -> new NotFoundException("no such account"));
        UUID payeeId = payees.getOrCreate(household, asset.name()).id();
        return kind == MetalEntryKind.BOUGHT
                ? ledger.recordSpendingLocked(
                                household,
                                new PlannedSpending(accountId, date, amount, payeeId, null),
                                field)
                        .id()
                : ledger.recordDepositLocked(
                                household,
                                new PlannedDeposit(accountId, date, amount, payeeId),
                                field)
                        .id();
    }

    /** Locks the account a recorded transaction is in. */
    void lockAccountOf(UUID householdId, UUID transactionId) {
        TransactionAccount account =
                ledger.accountsOf(householdId, List.of(transactionId)).get(transactionId);
        if (account != null) {
            accounts.findByIdAndHouseholdIdForUpdate(account.accountId(), householdId);
        }
    }

    /** The gain or loss of each sale whose cost is known, by average cost. */
    private Map<UUID, MetalCostBasis.Result> costBasis(UUID householdId, UUID assetId) {
        List<MetalCostBasis.Lot> lots = new ArrayList<>();
        for (MetalEntry entry : entries.findAllForAsset(householdId, assetId)) {
            lots.add(
                    new MetalCostBasis.Lot(
                            entry.id(),
                            entry.kind(),
                            entry.entryDate(),
                            entry.quantity(),
                            entry.amount().orElse(null)));
        }
        return MetalCostBasis.of(lots);
    }

    /** The account each of these entries' transactions is in, by entry id. One query. */
    private Map<UUID, UUID> accountsOf(UUID householdId, Collection<MetalEntry> found) {
        List<UUID> transactionIds =
                found.stream().flatMap(entry -> entry.transactionId().stream()).toList();
        Map<UUID, UUID> byEntry = new HashMap<>();
        if (transactionIds.isEmpty()) {
            return byEntry;
        }
        Map<UUID, TransactionAccount> byTransaction =
                ledger.accountsOf(householdId, transactionIds);
        for (MetalEntry entry : found) {
            entry.transactionId()
                    .map(byTransaction::get)
                    .ifPresent(account -> byEntry.put(entry.id(), account.accountId()));
        }
        return byEntry;
    }

    /** The total of {@code all}, which must not go below zero on any date. */
    private static BigDecimal requireNeverNegative(List<MetalEntry> all) {
        List<Movement> movements = movements(all);
        MetalMovements.firstNegativeDate(movements)
                .ifPresent(
                        date -> {
                            throw new InvalidRequestException(
                                    ErrorCode.METAL_QUANTITY_NEGATIVE,
                                    "the holding would be below zero on a date",
                                    Map.of("field", "quantity", "date", date.toString()));
                        });
        return MetalMovements.total(movements);
    }

    private void follow(Asset asset, BigDecimal total) {
        try {
            asset.followEntries(total);
        } catch (IllegalArgumentException refused) {
            throw invalid(refused.getMessage(), "quantity");
        }
        // The asset's own columns may not change, but its quantity does, and the version is what a
        // client holds to say which quantity it read.
        asset.touch(clock.instant());
        assets.saveAndFlush(asset);
    }

    private static List<Movement> movements(List<MetalEntry> all) {
        return all.stream().map(MetalEntry::movement).toList();
    }

    private Asset requireMetal(UUID assetId, UUID householdId, boolean forUpdate) {
        Asset asset =
                (forUpdate
                                ? assets.findByIdAndHouseholdIdForUpdate(assetId, householdId)
                                : assets.findByIdAndHouseholdId(assetId, householdId))
                        .orElseThrow(() -> new NotFoundException("no such asset"));
        if (asset.kind() != AssetKind.PRECIOUS_METAL) {
            throw new NotFoundException("no such metal holding");
        }
        return asset;
    }

    /**
     * An entry records something that happened, so it is dated no later than tomorrow on the
     * server's clock (the day of slack is for a household east of the server), as a value is.
     */
    private LocalDate requireDate(LocalDate date) {
        required(date, "date");
        if (date.isAfter(LocalDate.now(clock).plusDays(1))) {
            throw invalid("an entry cannot be dated in the future", "date");
        }
        return CalendarRange.within(date, "date");
    }

    static BigDecimal quantity(String text) {
        BigDecimal parsed;
        try {
            parsed = new BigDecimal(required(text, "quantity").strip());
        } catch (NumberFormatException malformed) {
            throw invalid("not a decimal number", "quantity");
        }
        if (parsed.signum() <= 0
                || parsed.compareTo(Asset.MAXIMUM_QUANTITY) >= 0
                || parsed.stripTrailingZeros().scale() > 6) {
            throw invalid("a quantity is above zero, with at most 6 decimals", "quantity");
        }
        return parsed;
    }

    private static EntryView view(
            MetalEntry entry, Map<UUID, MetalCostBasis.Result> basis, Map<UUID, UUID> accountOf) {
        MetalCostBasis.Result result = basis.get(entry.id());
        return new EntryView(
                entry.id(),
                entry.kind(),
                entry.entryDate(),
                entry.quantity(),
                entry.createdAt(),
                entry.amount().orElse(null),
                entry.transactionId().orElse(null),
                accountOf.get(entry.id()),
                entry.isOpening(),
                result == null ? null : result.cost(),
                result == null ? null : result.gain());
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
