package com.budgetowl.networth.service;

import com.budgetowl.account.domain.Account;
import com.budgetowl.asset.domain.Asset;
import com.budgetowl.asset.domain.AssetValue;
import com.budgetowl.asset.domain.InvestmentEntry;
import com.budgetowl.asset.domain.InvestmentPosition;
import com.budgetowl.asset.domain.InvestmentPrice;
import com.budgetowl.bill.domain.Bill;
import com.budgetowl.debt.domain.Debt;
import com.budgetowl.debt.domain.DebtPayment;
import com.budgetowl.debt.domain.PayoffPlanSnapshot;
import com.budgetowl.debt.persistence.DebtAnchorRepository;
import com.budgetowl.household.domain.Household;
import com.budgetowl.instance.domain.Metal;
import com.budgetowl.instance.domain.MetalPrice;
import com.budgetowl.instance.domain.SecurityPrice;
import com.budgetowl.networth.persistence.NetWorthDirtyRepository;
import com.budgetowl.transaction.domain.Transaction;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.UUID;
import org.hibernate.engine.spi.SessionFactoryImplementor;
import org.hibernate.event.service.spi.EventListenerRegistry;
import org.hibernate.event.spi.EventType;
import org.hibernate.event.spi.PostDeleteEvent;
import org.hibernate.event.spi.PostDeleteEventListener;
import org.hibernate.event.spi.PostInsertEvent;
import org.hibernate.event.spi.PostInsertEventListener;
import org.hibernate.event.spi.PostUpdateEvent;
import org.hibernate.event.spi.PostUpdateEventListener;
import org.hibernate.event.spi.PreDeleteEvent;
import org.hibernate.event.spi.PreDeleteEventListener;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.orm.jpa.EntityManagerFactoryUtils;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionExecution;
import org.springframework.transaction.TransactionExecutionListener;
import org.springframework.transaction.support.AbstractPlatformTransactionManager;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Sees every write that can move a past day's net worth, <b>where it is flushed</b>, and marks the
 * household's history stale for it (docs/features/net-worth-history.md, ADR-0055).
 *
 * <p><b>Why here and not in each service.</b> A past balance moves when a transaction, a debt
 * payment, a debt, an account, an asset, an asset value, a metal price or the base currency is
 * written — by about fifty methods in a dozen services: the ledger, transfers, card charges,
 * import, check-ins, bills that pay a debt. A hook in each is one more place to forget, and
 * ADR-0055 names a forgotten one as this design's cost. Every one of them ends in a flush of one of
 * these entities, so watching the flush cannot forget a path that is added later. The nightly
 * rebuild remains the net under what even this cannot see: a bulk statement, which bypasses the
 * session, publishes for itself ({@code ImportHistoryService.undo}).
 *
 * <p><b>What counts as a change.</b> Only a property that can move a balance: a date or an amount,
 * not a note or a category. {@code fromDay} is the earliest day touched — for an edit, the earlier
 * of the old and the new date — and is null (rebuild everything) for the rare edits whose reach is
 * the whole history: an opening balance, a currency, the base currency, an asset's facts.
 *
 * <p><b>In the writing transaction, on its own connection, at the end.</b> The marks are collected
 * as the writes flush and upserted in {@code beforeCommit}, so they commit or roll back with the
 * write: a crash cannot leave a change with no mark. Not an after-commit step on a second
 * connection: that holds one connection per in-flight request while asking the pool for another,
 * and under concurrent writes the pool starves ({@code DebtLockingIT}). Not upserted as each write
 * flushes either: that takes the household's shared dirty row in the middle of the transaction, a
 * lock-order deadlock against any writer holding a debt row, and serialises every write of the
 * household for as long as the longest import.
 *
 * <p><b>Coalesced.</b> A ten-thousand-row import is one transaction and would otherwise mark ten
 * thousand times. Within one transaction a household is marked once, from the earliest month
 * touched (rounded down to the month's first day, which is earlier than needed and so safe), or for
 * "everything".
 */
@Component
public class NetWorthHistoryWatch
        implements SmartInitializingSingleton,
                PostInsertEventListener,
                PostUpdateEventListener,
                PostDeleteEventListener,
                PreDeleteEventListener {

    private static final long serialVersionUID = 1L;

    private static final Set<String> TRANSACTION_MOVES_A_BALANCE =
            Set.of("date", "amount", "accountId");

    private static final Set<String> PAYMENT_MOVES_A_BALANCE =
            Set.of("paidDate", "amount", "interest", "principal", "provenance");

    /**
     * What a debt's balance does not depend on. Everything else — the anchor, the linked bill and
     * account, whether it is settled or archived — is listed by being absent, so a new column is
     * watched until somebody decides it is not. The rate, minimum, payment, horizon and per-payment
     * parts are here as columns, but only as the mirror of a dated row (ADR-0056): the terms
     * service marks the history from the month a row starts in.
     */
    private static final Set<String> DEBT_DOES_NOT_MOVE_A_BALANCE =
            Set.of(
                    "name",
                    "kind",
                    "servicer",
                    "originalBalance",
                    "customOrder",
                    "payUrl",
                    "balanceSource",
                    "noRollOver",
                    "billSplitConfirmed",
                    "originalTermMonths",
                    // The dated terms (ADR-0056) are rows of their own, and the terms service
                    // publishes the mark for them from the month they start in. These columns
                    // are only their mirror, so writing the mirror moves nothing a second time.
                    "apr",
                    "minimumPayment",
                    "payment",
                    "monthsLeft",
                    "payoffMonth",
                    "escrowPerPayment",
                    "insurancePerPayment",
                    "feesPerPayment",
                    "extraPerMonth",
                    "updatedAt",
                    "version");

    private static final Set<String> ACCOUNT_MOVES_A_BALANCE =
            Set.of("openingBalance", "currency", "archived", "type");

    private static final Set<String> ASSET_MOVES_A_BALANCE =
            Set.of(
                    "kind",
                    "currency",
                    "valuation",
                    "metal",
                    "quantity",
                    "unit",
                    "purity",
                    "soldOn");

    private static final Set<String> VALUE_MOVES_A_BALANCE = Set.of("value", "valueAsOf");

    /**
     * What a bill's change moves in a linked debt's estimate. Its amount is not here: the amount is
     * dated (ADR-0056), and the terms service publishes the mark for a change from the date it
     * starts on.
     */
    private static final Set<String> BILL_MOVES_AN_ESTIMATE =
            Set.of(
                    "schedule",
                    "dayOfMonth",
                    "scheduleMonth",
                    "dayOfWeek",
                    "anchorDate",
                    "active",
                    "startDate",
                    "endDate");

    private static final Set<String> HOUSEHOLD_MOVES_A_BALANCE = Set.of("baseCurrency");

    private final transient EntityManagerFactory entityManagerFactory;
    private final transient PlatformTransactionManager transactionManager;
    private final transient NetWorthDirtyRepository dirty;
    private final transient DebtAnchorRepository anchors;
    private final transient Clock clock;

    public NetWorthHistoryWatch(
            EntityManagerFactory entityManagerFactory,
            PlatformTransactionManager transactionManager,
            NetWorthDirtyRepository dirty,
            DebtAnchorRepository anchors,
            Clock clock) {
        this.entityManagerFactory = entityManagerFactory;
        this.transactionManager = transactionManager;
        this.dirty = dirty;
        this.anchors = anchors;
        this.clock = clock;
    }

    /** Hibernate is built before beans that depend on it, so registering here is not too late. */
    @Override
    public void afterSingletonsInstantiated() {
        EventListenerRegistry registry =
                Objects.requireNonNull(
                        entityManagerFactory
                                .unwrap(SessionFactoryImplementor.class)
                                .getServiceRegistry()
                                .getService(EventListenerRegistry.class),
                        "Hibernate's event listener registry");
        registry.appendListeners(EventType.POST_INSERT, this);
        registry.appendListeners(EventType.POST_UPDATE, this);
        registry.appendListeners(EventType.POST_DELETE, this);
        registry.appendListeners(EventType.PRE_DELETE, this);
        if (transactionManager instanceof AbstractPlatformTransactionManager manager) {
            manager.addListener(
                    new TransactionExecutionListener() {
                        @Override
                        public void afterBegin(
                                TransactionExecution transaction, Throwable failure) {
                            if (failure == null) {
                                register(transaction);
                            }
                        }
                    });
        }
    }

    @Override
    public void onPostInsert(PostInsertEvent event) {
        switch (event.getEntity()) {
            case Transaction transaction -> changed(transaction.householdId(), transaction.date());
            case DebtPayment payment -> changed(payment.householdId(), payment.paidDate());
            case Debt debt -> changed(debt.householdId(), readFrom(debt, debt.anchorDate()));
            // A new account or asset is first known today, or on its first transaction or value,
            // which are rows of their own and publish for themselves.
            case Account account -> changed(account.householdId(), LocalDate.now(clock));
            case Asset asset -> changed(asset.householdId(), LocalDate.now(clock));
            case AssetValue value -> changed(value.householdId(), value.valueAsOf());
            case MetalPrice price -> priceStored(price);
            // An investment's entries and prices move what it was worth from their day (#99).
            case InvestmentEntry entry -> changed(entry.householdId(), entry.entryDate());
            case InvestmentPrice price -> changed(price.householdId(), price.priceDate());
            case SecurityPrice price -> securityPriceStored(price);
            // The first snapshot is the day the debt plan's history starts (#73); it moves no
            // balance, but the start is stored beside the points and is rebuilt from here.
            case PayoffPlanSnapshot snapshot -> {
                // A snapshot a planned extra wrote (ADR-0057) is not the plan's start and moves
                // nothing a rebuilt history reads, so it marks nothing.
                if (snapshot.cause() == PayoffPlanSnapshot.Cause.PLAN) {
                    changed(
                            snapshot.householdId(),
                            LocalDate.ofInstant(snapshot.takenAt(), clock.getZone()));
                }
            }
            default -> {
                // Not a figure a net worth is made of.
            }
        }
    }

    @Override
    public void onPostUpdate(PostUpdateEvent event) {
        Set<String> dirty = dirtyNames(event);
        switch (event.getEntity()) {
            case Transaction transaction -> {
                if (touches(dirty, TRANSACTION_MOVES_A_BALANCE)) {
                    changed(transaction.householdId(), earlier(event, "date", transaction.date()));
                }
            }
            case DebtPayment payment -> {
                if (touches(dirty, PAYMENT_MOVES_A_BALANCE)) {
                    changed(payment.householdId(), earlier(event, "paidDate", payment.paidDate()));
                }
            }
            case Debt debt -> {
                if (dirty.stream().anyMatch(name -> !DEBT_DOES_NOT_MOVE_A_BALANCE.contains(name))) {
                    LocalDate from = earlier(event, "anchorDate", debt.anchorDate());
                    if (from != null && dirty.contains("archivedAt")) {
                        from = leftOrCameBack(event, debt, from);
                    }
                    changed(debt.householdId(), from);
                }
            }
            case Account account -> {
                if (touches(dirty, ACCOUNT_MOVES_A_BALANCE)) {
                    changed(account.householdId(), null);
                }
            }
            case Asset asset -> {
                if (touches(dirty, ASSET_MOVES_A_BALANCE)) {
                    changed(asset.householdId(), null);
                }
            }
            case AssetValue value -> {
                if (touches(dirty, VALUE_MOVES_A_BALANCE)) {
                    changed(value.householdId(), earlier(event, "valueAsOf", value.valueAsOf()));
                }
            }
            case Household household -> {
                if (touches(dirty, HOUSEHOLD_MOVES_A_BALANCE)) {
                    changed(household.id(), null);
                }
            }
            case Bill bill -> {
                // A linked debt's estimate reads its bill's schedule when no rate was entered.
                if (touches(dirty, BILL_MOVES_AN_ESTIMATE)
                        && this.dirty.debtIsLinkedToBill(bill.householdId(), bill.id())) {
                    changed(bill.householdId(), null);
                }
            }
            case MetalPrice price -> priceStored(price);
            case InvestmentPrice price -> changed(price.householdId(), price.priceDate());
            case SecurityPrice price -> securityPriceStored(price);
            default -> {
                // Not a figure a net worth is made of.
            }
        }
    }

    @Override
    public void onPostDelete(PostDeleteEvent event) {
        switch (event.getEntity()) {
            case Transaction transaction -> changed(transaction.householdId(), transaction.date());
            case DebtPayment payment -> changed(payment.householdId(), payment.paidDate());
            case Account account -> changed(account.householdId(), null);
            case Asset asset -> changed(asset.householdId(), null);
            case AssetValue value -> changed(value.householdId(), value.valueAsOf());
            case InvestmentEntry entry -> changed(entry.householdId(), entry.entryDate());
            case InvestmentPrice price -> changed(price.householdId(), price.priceDate());
            // A position deleted with its rows: their own deletes are database cascades, which no
            // listener sees, so the position marks the whole history.
            case InvestmentPosition position -> changed(position.householdId(), null);
            default -> {
                // Not a figure a net worth is made of; a debt and a bill are read before they go.
            }
        }
    }

    /**
     * Before a debt or a bill is deleted, because the rows that say what it touched go with it (a
     * debt's kept anchors cascade, and a bill's link to its debts is cleared). A debt is marked
     * from its earliest kept anchor, where it was first known, or for one that reads its balance
     * from an account from that account's first known day, and the start may move earlier now.
     */
    @Override
    public boolean onPreDelete(PreDeleteEvent event) {
        switch (event.getEntity()) {
            case Debt debt -> {
                // One that reads its card was counted from the card's first known day, and a
                // follower going hands those days back to the debt it took over (ADR-0092).
                LocalDate first = anchors.earliest(debt.householdId(), debt.id());
                changed(
                        debt.householdId(),
                        readFrom(debt, first == null ? debt.anchorDate() : first));
            }
            case Bill bill -> {
                if (dirty.debtIsLinkedToBill(bill.householdId(), bill.id())) {
                    changed(bill.householdId(), null);
                }
            }
            default -> {
                // Nothing to read first.
            }
        }
        return false;
    }

    @Override
    public boolean requiresPostCommitHandling(
            org.hibernate.persister.entity.EntityPersister persister) {
        // Publishing is inside the transaction on purpose: the marker acts after it commits.
        return false;
    }

    // ------------------------------------------------------------------------------- internals

    private static Set<String> dirtyNames(PostUpdateEvent event) {
        String[] names = event.getPersister().getPropertyNames();
        Set<String> dirty = new HashSet<>();
        int[] indexes = event.getDirtyProperties();
        if (indexes == null) {
            // Not known: every property counts as changed, which is the safe direction.
            dirty.addAll(List.of(names));
        } else {
            for (int index : indexes) {
                dirty.add(names[index]);
            }
        }
        return dirty;
    }

    private static boolean touches(Set<String> dirty, Set<String> watched) {
        return dirty.stream().anyMatch(watched::contains);
    }

    /**
     * The earlier of a date's old and new value; null (everything) when the old one is not known,
     * because a guess of "later" would leave days stale.
     */
    private static LocalDate earlier(PostUpdateEvent event, String property, LocalDate current) {
        Object[] before = event.getOldState();
        if (before == null) {
            return null;
        }
        String[] names = event.getPersister().getPropertyNames();
        for (int index = 0; index < names.length; index++) {
            if (names[index].equals(property) && before[index] instanceof LocalDate old) {
                return old.isBefore(current) ? old : current;
            }
        }
        return null;
    }

    /**
     * The earliest day a debt's write can move, for one that reads its balance from an account: it
     * is counted from that account's first known day, not from its anchor, and a card-backed debt
     * that took over a hand-kept one (Follow the linked card, ADR-0092) moves where that debt stops
     * being counted, which is the same day. Null (everything) when the account cannot be read.
     */
    private LocalDate readFrom(Debt debt, LocalDate anchored) {
        if (!debt.isBalanceFromAccount() || debt.accountId().isEmpty()) {
            return anchored;
        }
        return dirty.accountStart(debt.householdId(), debt.accountId().get())
                .map(start -> firstKnown(start, anchored))
                .orElse(null);
    }

    private LocalDate firstKnown(NetWorthDirtyRepository.AccountStart start, LocalDate anchored) {
        LocalDate created = LocalDate.ofInstant(start.createdAt(), clock.getZone());
        LocalDate first =
                start.firstTransaction() != null && start.firstTransaction().isBefore(created)
                        ? start.firstTransaction()
                        : created;
        return first.isBefore(anchored) ? first : anchored;
    }

    /**
     * Removed from the plan or put back (V101 {@code archived_at}): the histories count it before
     * the day it left, so the days from the old and the new day move, whichever is sooner, and for
     * half of a follow (ADR-0092) the days from where the card-backed debt is counted.
     */
    private LocalDate leftOrCameBack(PostUpdateEvent event, Debt debt, LocalDate from) {
        LocalDate sooner = from;
        for (Instant when :
                new Instant[] {
                    debt.archivedAt().orElse(null), before(event, "archivedAt", Instant.class)
                }) {
            if (when != null) {
                LocalDate day = LocalDate.ofInstant(when, clock.getZone());
                sooner = day.isBefore(sooner) ? day : sooner;
            }
        }
        if (debt.replacesDebtId().isPresent()) {
            return readFrom(debt, sooner);
        }
        return sooner;
    }

    /** A property's value before an update, or null when it is not known or was null. */
    private static <T> T before(PostUpdateEvent event, String property, Class<T> type) {
        Object[] old = event.getOldState();
        if (old == null) {
            return null;
        }
        String[] names = event.getPersister().getPropertyNames();
        for (int index = 0; index < names.length; index++) {
            if (names[index].equals(property) && type.isInstance(old[index])) {
                return type.cast(old[index]);
            }
        }
        return null;
    }

    private void priceStored(MetalPrice price) {
        Pending pending = pending();
        if (pending == null || pending.closed) {
            dirty.markHoldersOf(price.metal(), price.day());
        } else {
            pending.prices.merge(price.metal(), price.day(), (a, b) -> a.isBefore(b) ? a : b);
        }
    }

    private void securityPriceStored(SecurityPrice price) {
        Pending pending = pending();
        if (pending == null || pending.closed) {
            dirty.markHoldersOfSymbol(price.symbol(), price.day());
        } else {
            pending.symbols.merge(price.symbol(), price.day(), (a, b) -> a.isBefore(b) ? a : b);
        }
    }

    private void changed(UUID householdId, LocalDate fromDay) {
        LocalDate rounded = fromDay == null ? null : fromDay.withDayOfMonth(1);
        Pending pending = pending();
        if (pending == null || pending.closed) {
            // Outside a transaction, or after the marks were written: at once.
            dirty.mark(householdId, rounded);
        } else if (rounded == null) {
            pending.everything.add(householdId);
        } else {
            pending.days.merge(householdId, rounded, (a, b) -> a.isBefore(b) ? a : b);
        }
    }

    /** Registered when each transaction begins, so it is there before its commit starts. */
    private void register(TransactionExecution execution) {
        if (!execution.isReadOnly()) {
            pending();
        }
    }

    /**
     * What this transaction has to mark, or null outside one. Found among the transaction's own
     * synchronizations, which Spring sets aside when it suspends the transaction for a {@code
     * REQUIRES_NEW} one: the inner transaction finds none, makes its own and writes its own marks
     * when it commits, and the outer keeps its marks for its own commit. A rollback writes nothing.
     */
    private Pending pending() {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            return null;
        }
        for (TransactionSynchronization synchronization :
                TransactionSynchronizationManager.getSynchronizations()) {
            if (synchronization instanceof Pending pending) {
                return pending;
            }
        }
        Pending pending = new Pending();
        TransactionSynchronizationManager.registerSynchronization(pending);
        return pending;
    }

    /**
     * The marks of one transaction, written in {@code beforeCommit}. That callback first flushes
     * the EntityManager, so entities Hibernate would only flush at commit raise their events into
     * this set, and only then writes the marks, one upsert per household in a fixed order.
     * Everything the transaction writes is therefore already written, and the dirty row, which
     * every writer of the household shares, is the last lock it takes, held only for the commit: a
     * writer holding a debt row can never be waiting on the dirty row while another holds it and
     * waits on the debt row, and a long import does not make every other write in the household
     * wait.
     *
     * <p><b>Other before-commit callbacks must not write financial rows.</b> One that did, after
     * this one has taken the dirty row, would put a lock behind it and bring the deadlock back (and
     * its write would be missed by the flush that this callback does). None of them writes today.
     * Ordering cannot enforce this: callbacks with no order of their own also count as lowest
     * precedence, and the sort keeps registration order, so this one (registered when the
     * transaction begins) may run before them.
     */
    private final class Pending implements TransactionSynchronization {

        private final Map<UUID, LocalDate> days = new TreeMap<>();
        private final Set<UUID> everything = new HashSet<>();
        private final Map<Metal, LocalDate> prices = new EnumMap<>(Metal.class);
        private final Map<String, LocalDate> symbols = new TreeMap<>();
        private boolean closed;

        @Override
        public void beforeCommit(boolean readOnly) {
            if (readOnly) {
                return;
            }
            EntityManager session =
                    EntityManagerFactoryUtils.getTransactionalEntityManager(entityManagerFactory);
            if (session != null) {
                session.flush();
            }
            closed = true;
            Set<UUID> households = new TreeSet<>(days.keySet());
            households.addAll(everything);
            for (UUID household : households) {
                dirty.mark(household, everything.contains(household) ? null : days.get(household));
            }
            prices.forEach((metal, day) -> dirty.markHoldersOf(metal, day));
            symbols.forEach((symbol, day) -> dirty.markHoldersOfSymbol(symbol, day));
        }

        /**
         * Lowest precedence, so it runs after any callback that declares an order. It does not
         * guarantee running after callbacks that declare none; see the class note above.
         */
        @Override
        public int getOrder() {
            return LOWEST_PRECEDENCE;
        }
    }
}
