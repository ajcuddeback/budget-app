package com.budgetowl.bank.service;

import com.budgetowl.account.domain.Account;
import com.budgetowl.account.persistence.AccountRepository;
import com.budgetowl.bank.domain.BankAccountLink;
import com.budgetowl.bank.domain.BankConnection;
import com.budgetowl.bank.domain.ConnectionStatus;
import com.budgetowl.bank.domain.SuspendReason;
import com.budgetowl.bank.persistence.BankAccountLinkRepository;
import com.budgetowl.bank.persistence.BankConnectionRepository;
import com.budgetowl.bank.persistence.BankFeedStore;
import com.budgetowl.bank.persistence.PendingMatchRepository;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Builds what a connection looks like now. Never calls the provider (rule 2). */
@Service
public class ConnectionViews {

    private final BankConnectionRepository connections;
    private final BankAccountLinkRepository links;
    private final PendingMatchRepository matches;
    private final BankFeedStore feed;
    private final AccountRepository accounts;
    private final ConnectionGuard guard;
    private final SecretSealer sealer;

    public ConnectionViews(
            BankConnectionRepository connections,
            BankAccountLinkRepository links,
            PendingMatchRepository matches,
            BankFeedStore feed,
            AccountRepository accounts,
            ConnectionGuard guard,
            SecretSealer sealer) {
        this.connections = connections;
        this.links = links;
        this.matches = matches;
        this.feed = feed;
        this.accounts = accounts;
        this.guard = guard;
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
        List<BankAccountLink> own = links.findAllOfConnection(householdId, connection.id());
        Map<UUID, Account> named = new HashMap<>();
        if (!own.isEmpty()) {
            accounts.findAllByHouseholdIdAndIdIn(
                            householdId, own.stream().map(BankAccountLink::accountId).toList())
                    .forEach(account -> named.put(account.id(), account));
        }
        Map<UUID, Integer> unreadable = feed.rejectedByLink(householdId);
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
                            link.cutoffAt().isPresent(),
                            link.flag().orElse(null),
                            link.bankBalance(account.currency()).orElse(null),
                            link.balanceAt(),
                            unreadable.getOrDefault(link.id(), 0),
                            questions));
        }
        Optional<SuspendReason> suspended = guard.reasonToSuspend(connection);
        return new BankViews.Connection(
                connection.id(),
                suspended.isPresent() ? ConnectionStatus.SUSPENDED : readable(connection),
                suspended.orElse(null),
                connection.createdBy().equals(actorId),
                connection.lastSyncAt(),
                connection.lastSuccessAt(),
                connection.providerMessages(),
                views,
                open);
    }

    private ConnectionStatus readable(BankConnection connection) {
        try {
            sealer.unseal(connection.sealed(), connection.secretContext());
        } catch (UnsealException unreadable) {
            return unreadable.reason() == UnsealException.Reason.KEY_UNAVAILABLE
                    ? ConnectionStatus.KEY_UNAVAILABLE
                    : ConnectionStatus.NEEDS_RECONNECT;
        }
        return connection.status() == ConnectionStatus.KEY_UNAVAILABLE
                ? ConnectionStatus.OK
                : connection.status();
    }
}
