package com.budgetowl.bank.service;

import com.budgetowl.account.domain.Account;
import com.budgetowl.account.persistence.AccountRepository;
import com.budgetowl.asset.domain.Asset;
import com.budgetowl.asset.persistence.AssetRepository;
import com.budgetowl.bank.domain.BankAccountLink;
import com.budgetowl.bank.domain.BankConnection;
import com.budgetowl.bank.domain.BankInvestmentLink;
import com.budgetowl.bank.domain.BankLoanLink;
import com.budgetowl.bank.domain.ConnectionStatus;
import com.budgetowl.bank.persistence.BankAccountLinkRepository;
import com.budgetowl.bank.persistence.BankConnectionRepository;
import com.budgetowl.bank.persistence.BankFeedStore;
import com.budgetowl.bank.persistence.BankInvestmentLinkRepository;
import com.budgetowl.bank.persistence.BankLoanLinkRepository;
import com.budgetowl.bank.persistence.BankPendingStore;
import com.budgetowl.bank.persistence.PendingMatchRepository;
import com.budgetowl.common.BankCheck;
import com.budgetowl.common.ErrorCode;
import com.budgetowl.debt.domain.Debt;
import com.budgetowl.debt.persistence.DebtRepository;
import com.budgetowl.instance.persistence.InstanceSettingsRepository;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Stream;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Builds what a connection looks like now. Never calls the provider (rule 2). */
@Service
public class ConnectionViews {

    private final BankPendingStore pending;

    private final BankConnectionRepository connections;
    private final BankAccountLinkRepository links;
    private final PendingMatchRepository matches;
    private final BankFeedStore feed;
    private final AccountRepository accounts;
    private final SecretSealer sealer;
    private final ProviderCallBudget budget;
    private final BankInvestmentLinkRepository investmentLinks;
    private final AssetRepository assets;
    private final InstanceSettingsRepository settings;
    private final BankLoanLinkRepository loanLinks;
    private final DebtRepository debts;
    private final ConnectionState state;
    private final Clock clock;

    public ConnectionViews(
            BankConnectionRepository connections,
            BankAccountLinkRepository links,
            PendingMatchRepository matches,
            BankFeedStore feed,
            AccountRepository accounts,
            SecretSealer sealer,
            ProviderCallBudget budget,
            BankInvestmentLinkRepository investmentLinks,
            AssetRepository assets,
            InstanceSettingsRepository settings,
            BankLoanLinkRepository loanLinks,
            DebtRepository debts,
            ConnectionState state,
            BankPendingStore pending,
            Clock clock) {
        this.pending = pending;
        this.state = state;
        this.loanLinks = loanLinks;
        this.debts = debts;
        this.budget = budget;
        this.investmentLinks = investmentLinks;
        this.assets = assets;
        this.settings = settings;
        this.clock = clock;
        this.connections = connections;
        this.links = links;
        this.matches = matches;
        this.feed = feed;
        this.accounts = accounts;
        this.sealer = sealer;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public List<BankViews.Connection> all(UUID householdId, UUID actorId) {
        return connections.findAllByHouseholdId(householdId).stream()
                .map(connection -> view(connection, actorId))
                .toList();
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public BankViews.Connection view(BankConnection connection, UUID actorId) {
        UUID householdId = connection.householdId();
        List<BankAccountLink> own =
                BankSyncWriter.lockOrder(links.findAllOfConnection(householdId, connection.id()));
        Map<UUID, Account> named = new HashMap<>();
        if (!own.isEmpty()) {
            accounts.findAllByHouseholdIdAndIdIn(
                            householdId, own.stream().map(BankAccountLink::accountId).toList())
                    .forEach(account -> named.put(account.id(), account));
        }
        Map<UUID, Integer> unreadable = feed.rejectedByLink(householdId);
        Map<UUID, BankPendingStore.Summary> pendingByLink =
                pending.summaries(householdId, own.stream().map(BankAccountLink::id).toList());
        // Once per connection: it unseals the secret (rule 33b).
        BankCheck check = own.isEmpty() ? null : state.check(connection, clock.instant());
        List<BankViews.Link> views = new ArrayList<>();
        int open = 0;
        for (BankAccountLink link : own) {
            Account account = named.get(link.accountId());
            int questions = (int) matches.countByHouseholdIdAndLinkId(householdId, link.id());
            open += questions;
            views.add(
                    new BankViews.Link(
                            link.id(),
                            link.accountId(),
                            account.name(),
                            link.bankName(),
                            link.accountName(),
                            link.syncFrom(),
                            link.createdAccount(),
                            link.flag().orElse(null),
                            link.bankBalance(account.currency()).orElse(null),
                            link.balanceAt(),
                            unreadable.getOrDefault(link.id(), 0),
                            questions,
                            link.leftOutRows(),
                            pendingByLink
                                    .getOrDefault(link.id(), BankPendingStore.Summary.NONE)
                                    .count(),
                            check.quietSince(
                                            link.balanceAt() != null
                                                    ? link.balanceAt()
                                                    : link.watermark().orElse(null))
                                    .orElse(null)));
        }
        List<BankViews.InvestmentLink> investments = new ArrayList<>();
        for (BankInvestmentLink link :
                investmentLinks.findAllOfConnection(householdId, connection.id())) {
            Asset asset = assets.findByIdAndHouseholdId(link.assetId(), householdId).orElse(null);
            if (asset == null) {
                continue;
            }
            investments.add(
                    new BankViews.InvestmentLink(
                            link.id(),
                            asset.id(),
                            asset.name(),
                            link.bankName(),
                            link.accountName(),
                            link.createdAsset(),
                            link.flag().orElse(null),
                            link.bankValue(asset.currency()).orElse(null),
                            asset.currency().getCurrencyCode(),
                            link.valueAt(),
                            link.holdingsRead(),
                            link.holdingsSkipped()));
        }
        List<BankViews.LoanLink> loans = loans(householdId, connection);
        ConnectionState.Live live = state.of(connection);
        ConnectionStatus status = live.status();
        SyncNow syncNow = syncNow(connection, status);
        return new BankViews.Connection(
                connection.id(),
                status,
                live.suspendReason(),
                connection.createdBy().equals(actorId),
                connection.lastSyncAt(),
                connection.lastSuccessAt(),
                connection.providerMessages(),
                views,
                open,
                syncNow.allowedAt(),
                syncNow.blockedReason(),
                investments,
                lastFailure(connection),
                loans,
                nextCheck(
                        connection,
                        status,
                        !own.isEmpty() || !investments.isEmpty() || !loans.isEmpty()));
    }

    /**
     * When the schedule will next try this connection (rule 13, #174): six hours after its last
     * try, or once SimpleFIN's own wait is over, and never before now. The schedule looks every 10
     * minutes, so it runs within that of this time. Null when it will not run at all: no links, a
     * stopped connection, no key or the administrator's switch off.
     */
    private Instant nextCheck(BankConnection connection, ConnectionStatus status, boolean linked) {
        if (!linked
                || !sealer.isConfigured()
                || !settings.findBankConnectionsEnabled().orElse(false)
                || status == ConnectionStatus.SUSPENDED
                || status == ConnectionStatus.KEY_UNAVAILABLE
                || status == ConnectionStatus.NEEDS_RECONNECT) {
            return null;
        }
        Instant now = clock.instant();
        Instant last = connection.lastSyncAt();
        Instant due = last == null ? now : last.plus(BankSyncJob.INTERVAL);
        Instant waiting = connection.rateLimitedUntil();
        if (waiting != null && waiting.isAfter(due)) {
            due = waiting;
        }
        return due.isBefore(now) ? now : due;
    }

    /** The bank loans this connection keeps as debts (#165, rule 32b). */
    private List<BankViews.LoanLink> loans(UUID householdId, BankConnection connection) {
        List<BankViews.LoanLink> loans = new ArrayList<>();
        for (BankLoanLink link : loanLinks.findAllOfConnection(householdId, connection.id())) {
            Debt debt = debts.findByIdAndHouseholdId(link.debtId(), householdId).orElse(null);
            if (debt == null) {
                continue;
            }
            loans.add(
                    new BankViews.LoanLink(
                            link.id(),
                            debt.id(),
                            debt.name(),
                            link.bankName(),
                            link.accountName(),
                            link.createdDebt(),
                            link.flag().orElse(null),
                            link.bankBalance(debt.currency()).orElse(null),
                            debt.currency().getCurrencyCode(),
                            link.balanceAt()));
        }
        return loans;
    }

    /** The reason kept on the connection, read back; nothing for one that is not ours. */
    private static BankViews.LastFailure lastFailure(BankConnection connection) {
        return ProviderFailures.read(connection.lastError())
                .map(
                        stored ->
                                new BankViews.LastFailure(
                                        stored.failure(),
                                        stored.status().isPresent()
                                                ? stored.status().getAsInt()
                                                : null))
                .orElse(null);
    }

    private record SyncNow(Instant allowedAt, ErrorCode reason) {

        String blockedReason() {
            return reason == null ? null : reason.code();
        }
    }

    /** What Sync now would be refused with, so a client can hold the button before it is. */
    private SyncNow syncNow(BankConnection connection, ConnectionStatus status) {
        Instant now = clock.instant();
        if (!sealer.isConfigured() || status == ConnectionStatus.KEY_UNAVAILABLE) {
            return new SyncNow(null, ErrorCode.CONNECTIONS_NOT_CONFIGURED);
        }
        if (!settings.findBankConnectionsEnabled().orElse(false)) {
            return new SyncNow(null, ErrorCode.BANK_CONNECTIONS_OFF);
        }
        if (status == ConnectionStatus.SUSPENDED) {
            return new SyncNow(null, ErrorCode.CONNECTION_SUSPENDED);
        }
        if (connection.leaseHeld(now)) {
            return new SyncNow(null, ErrorCode.SYNC_IN_PROGRESS);
        }
        Instant provider = connection.rateLimitedUntil();
        Instant until =
                Stream.of(
                                provider != null && provider.isAfter(now) ? provider : null,
                                budget.syncNowBlockedUntil(
                                                connection.householdId(),
                                                connection.id(),
                                                connection.createdAt())
                                        .orElse(null))
                        .filter(Objects::nonNull)
                        .max(Comparator.naturalOrder())
                        .orElse(null);
        return new SyncNow(until, until == null ? null : ErrorCode.RATE_LIMITED);
    }
}
