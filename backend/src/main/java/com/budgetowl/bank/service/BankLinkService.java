package com.budgetowl.bank.service;

import com.budgetowl.account.domain.Account;
import com.budgetowl.account.domain.AccountType;
import com.budgetowl.account.persistence.AccountRepository;
import com.budgetowl.account.service.AccountService;
import com.budgetowl.account.service.NewAccount;
import com.budgetowl.asset.domain.Asset;
import com.budgetowl.asset.domain.AssetKind;
import com.budgetowl.asset.persistence.AssetRepository;
import com.budgetowl.asset.service.InvestmentBankService;
import com.budgetowl.bank.domain.BankAccountLink;
import com.budgetowl.bank.domain.BankConnection;
import com.budgetowl.bank.domain.BankInvestmentLink;
import com.budgetowl.bank.domain.BankKeys;
import com.budgetowl.bank.domain.BankLimitException;
import com.budgetowl.bank.domain.BankLoanLink;
import com.budgetowl.bank.domain.CallKind;
import com.budgetowl.bank.domain.ConnectionEvent;
import com.budgetowl.bank.domain.ConnectionStatus;
import com.budgetowl.bank.domain.FetchWindow;
import com.budgetowl.bank.domain.LoanBalance;
import com.budgetowl.bank.domain.ProviderAccount;
import com.budgetowl.bank.domain.ProviderAccounts;
import com.budgetowl.bank.domain.ProviderFailure;
import com.budgetowl.bank.domain.ProviderUnavailableException;
import com.budgetowl.bank.domain.SealedSecret;
import com.budgetowl.bank.domain.Secret;
import com.budgetowl.bank.persistence.BankAccountLinkRepository;
import com.budgetowl.bank.persistence.BankConnectionRepository;
import com.budgetowl.bank.persistence.BankFeedStore;
import com.budgetowl.bank.persistence.BankInvestmentLinkRepository;
import com.budgetowl.bank.persistence.BankLoanLinkRepository;
import com.budgetowl.bank.persistence.BankRecords;
import com.budgetowl.common.AmountText;
import com.budgetowl.common.CalendarRange;
import com.budgetowl.common.ConflictException;
import com.budgetowl.common.ErrorCode;
import com.budgetowl.common.InvalidRequestException;
import com.budgetowl.common.Money;
import com.budgetowl.common.NotFoundException;
import com.budgetowl.debt.domain.DebtType;
import com.budgetowl.debt.service.DebtBankService;
import com.budgetowl.household.service.MembershipService;
import com.budgetowl.networth.service.NetWorthHistoryChanged;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Currency;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Link accounts, and changing or removing links (rules 6 to 11). Owner only. Every change is made
 * under the connection's row lock, the one a sync's write takes (rule 16).
 */
@Service
public class BankLinkService {

    /** A save is checked against a list no older than this (rule 7a). */
    static final Duration LIST_LIFETIME = Duration.ofMinutes(30);

    /** A debt's name, as the debt screens take it. */
    static final int DEBT_NAME_MAX_LENGTH = com.budgetowl.debt.domain.Debt.NAME_MAX_LENGTH;

    private static final Pattern LAST_FOUR =
            Pattern.compile("(?:^|[^0-9])([0-9]{4})[^0-9A-Za-z]*$");

    private final MembershipService memberships;
    private final BankConnectionRepository connections;
    private final BankAccountLinkRepository links;
    private final BankFeedStore feed;
    private final BankRecords records;
    private final AccountRepository accounts;
    private final AccountService accountService;
    private final BankRules rules;
    private final ProviderCallBudget budget;
    private final ConnectionViews views;
    private final SecretSealer sealer;
    private final BankDataProvider provider;
    private final BankSyncService sync;
    private final ApplicationEventPublisher events;
    private final BankInvestmentLinkRepository investmentLinks;
    private final AssetRepository assets;
    private final InvestmentBankService investments;
    private final BankLoanLinkRepository loanLinks;
    private final DebtBankService loansBank;
    private final Clock clock;
    private final TransactionTemplate transaction;

    public BankLinkService(
            MembershipService memberships,
            BankConnectionRepository connections,
            BankAccountLinkRepository links,
            BankFeedStore feed,
            BankRecords records,
            AccountRepository accounts,
            AccountService accountService,
            BankRules rules,
            ProviderCallBudget budget,
            ConnectionViews views,
            SecretSealer sealer,
            BankDataProvider provider,
            BankSyncService sync,
            ApplicationEventPublisher events,
            BankInvestmentLinkRepository investmentLinks,
            AssetRepository assets,
            InvestmentBankService investments,
            BankLoanLinkRepository loanLinks,
            DebtBankService loansBank,
            Clock clock,
            PlatformTransactionManager transactions) {
        this.memberships = memberships;
        this.connections = connections;
        this.links = links;
        this.feed = feed;
        this.records = records;
        this.accounts = accounts;
        this.accountService = accountService;
        this.rules = rules;
        this.budget = budget;
        this.views = views;
        this.sealer = sealer;
        this.provider = provider;
        this.sync = sync;
        this.events = events;
        this.investmentLinks = investmentLinks;
        this.assets = assets;
        this.investments = investments;
        this.loanLinks = loanLinks;
        this.loansBank = loansBank;
        this.clock = clock;
        this.transaction = new TransactionTemplate(transactions);
    }

    /** What the person chose for one bank account. */
    public record Choice(
            String accountKey,
            Action action,
            UUID accountId,
            LocalDate syncFrom,
            boolean moveSyncedRows,
            String name,
            String type,
            String lastFour,
            String openingBalance,
            UUID assetId,
            UUID debtId,
            String debtType,
            String apr,
            String minimumPayment) {

        /** Without a loan: what every caller from before #165 builds. */
        public Choice(
                String accountKey,
                Action action,
                UUID accountId,
                LocalDate syncFrom,
                boolean moveSyncedRows,
                String name,
                String type,
                String lastFour,
                String openingBalance,
                UUID assetId) {
            this(
                    accountKey,
                    action,
                    accountId,
                    syncFrom,
                    moveSyncedRows,
                    name,
                    type,
                    lastFour,
                    openingBalance,
                    assetId,
                    null,
                    null,
                    null,
                    null);
        }

        /** Without an investment: what every caller from before #99 builds. */
        public Choice(
                String accountKey,
                Action action,
                UUID accountId,
                LocalDate syncFrom,
                boolean moveSyncedRows,
                String name,
                String type,
                String lastFour,
                String openingBalance) {
            this(
                    accountKey,
                    action,
                    accountId,
                    syncFrom,
                    moveSyncedRows,
                    name,
                    type,
                    lastFour,
                    openingBalance,
                    null);
        }

        @Override
        public String toString() {
            return "Choice[action=" + action + "]";
        }
    }

    public enum Action {
        LINK,
        CREATE,
        /** Track it as an investment (#99, rule 32a): a value each sync, never a row. */
        INVEST,
        /** Track it as a loan (#165, rule 32b): the debt's balance each sync, never a row. */
        LOAN,
        SKIP
    }

    private record Asked(
            UUID householdId, Secret credential, SealedSecret sealed, Instant countedAt) {}

    // ------------------------------------------------------------------------- the bank's list

    /**
     * How long a list SimpleFIN gave is shown again instead of asking it again (rule 15c): opening
     * Link accounts twice costs one request, not two. Well inside {@link #LIST_LIFETIME}, so a list
     * that is shown can still be saved.
     */
    static final Duration LIST_REUSE = Duration.ofMinutes(15);

    /** The bank's accounts: the list kept from the last 15 minutes, or a fresh one. */
    public BankViews.ProviderList providerAccounts(UUID actorId, UUID connectionId) {
        return providerAccounts(actorId, connectionId, false);
    }

    /**
     * Asks the bank what accounts there are, and keeps the answer for the save (rule 7a), unless it
     * was asked in the last {@link #LIST_REUSE} and {@code refresh} is false (rule 15c).
     */
    public BankViews.ProviderList providerAccounts(
            UUID actorId, UUID connectionId, boolean refresh) {
        if (!refresh) {
            BankViews.ProviderList kept = transaction.execute(s -> kept(actorId, connectionId));
            if (kept != null) {
                return kept;
            }
        }
        Asked asked =
                Objects.requireNonNull(transaction.execute(s -> admit(actorId, connectionId)));
        ProviderAccounts answer;
        try {
            Instant now = clock.instant();
            // The accounts are what is wanted; an hour of rows is as few as can be asked for.
            answer =
                    provider.fetchAccounts(
                            asked.credential(),
                            new FetchWindow(now.minus(Duration.ofHours(1)), now));
        } catch (ProviderException failure) {
            ProviderFailures.warn(
                    ProviderFailures.Call.ACCOUNT_LIST, provider.id(), connectionId, failure);
            if (!ProviderFailures.reachedProvider(failure)) {
                // Nothing was sent, so SimpleFIN counted nothing; neither do we (rule 15b).
                budget.giveBack(
                        asked.householdId(),
                        connectionId,
                        CallKind.ACCOUNT_LIST,
                        asked.countedAt());
            }
            transaction.executeWithoutResult(s -> failed(asked, connectionId, failure));
            ProviderFailure said = ProviderFailures.of(failure);
            Instant now = clock.instant();
            if (said == ProviderFailure.RATE_LIMITED) {
                throw BankLimitException.provider(now.plus(Duration.ofHours(24)), now);
            }
            // Each has its own words: refused, payment, an error status, unreadable, unreachable.
            throw new ProviderUnavailableException(
                    said == ProviderFailure.SETUP_TOKEN_REJECTED ? ProviderFailure.REFUSED : said);
        }
        return Objects.requireNonNull(
                transaction.execute(s -> keep(actorId, asked, connectionId, answer)));
    }

    /** The list kept from the last {@link #LIST_REUSE}, or null when there is none to show. */
    private BankViews.ProviderList kept(UUID actorId, UUID connectionId) {
        UUID householdId = memberships.requireOwnership(actorId).household().id();
        BankConnection connection = rules.require(connectionId, householdId);
        // Switched off (ADR-0077), the kept list is refused like a fresh one: Link accounts is a
        // step towards asking the bank. After the household check, so another's id is still 404.
        rules.requireSwitchedOn();
        rules.requireStanding(connection);
        Instant listedAt = connection.accountsListedAt();
        if (listedAt == null || !listedAt.plus(LIST_REUSE).isAfter(clock.instant())) {
            return null;
        }
        return offer(
                householdId,
                feed.accounts(householdId, connectionId),
                connection.providerMessages(),
                listedAt);
    }

    private Asked admit(UUID actorId, UUID connectionId) {
        UUID householdId = memberships.requireOwnership(actorId).household().id();
        BankConnection connection = rules.lock(connectionId, householdId);
        rules.requireSwitchedOn();
        rules.requireStanding(connection);
        Instant now = clock.instant();
        Instant waiting = connection.rateLimitedUntil();
        if (waiting != null && waiting.isAfter(now)) {
            // SimpleFIN's own 429, answered earlier: its limit, not ours.
            throw BankLimitException.provider(waiting, now);
        }
        SealedSecret sealed = connection.sealed();
        Secret credential;
        try {
            credential = sealer.unseal(sealed, connection.secretContext());
        } catch (UnsealException unreadable) {
            throw BankRules.notConfigured();
        }
        Instant countedAt =
                budget.take(
                        householdId, connectionId, connection.createdAt(), CallKind.ACCOUNT_LIST);
        return new Asked(householdId, credential, sealed, countedAt);
    }

    /**
     * A status is written only if the credential that was asked is still the current one. The
     * reason is kept whatever the kind, so the Banks page can say why (rule 33a); an unreachable
     * bank still leaves the state as it was.
     */
    private void failed(Asked asked, UUID connectionId, ProviderException failure) {
        connections
                .findByIdAndHouseholdIdForUpdate(connectionId, asked.householdId())
                .filter(connection -> sameCredential(connection, asked.sealed()))
                .ifPresent(
                        connection -> {
                            ConnectionStatus as = BankSyncService.statusFor(failure);
                            String reason = ProviderFailures.reason(failure);
                            if (as != ConnectionStatus.PROVIDER_DOWN && !connection.isSuspended()) {
                                connection.failed(clock.instant(), as, reason);
                            } else {
                                connection.attemptFailed(reason);
                            }
                        });
    }

    private static boolean sameCredential(BankConnection connection, SealedSecret asked) {
        return Arrays.equals(connection.sealed().nonce(), asked.nonce());
    }

    private BankViews.ProviderList keep(
            UUID actorId, Asked asked, UUID connectionId, ProviderAccounts answer) {
        UUID householdId = memberships.requireOwnership(actorId).household().id();
        BankConnection connection = rules.lock(connectionId, householdId);
        rules.requireStanding(connection);
        if (!sameCredential(connection, asked.sealed())) {
            throw new ConflictException(
                    ErrorCode.PROVIDER_LIST_STALE, "reconnected while the bank was asked");
        }
        List<BankFeedStore.ListedAccount> listed = new ArrayList<>();
        for (ProviderAccount account : answer.accounts()) {
            Matcher digits = LAST_FOUR.matcher(account.name());
            listed.add(
                    new BankFeedStore.ListedAccount(
                            BankKeys.accountHash(account.id()),
                            account.bankName(),
                            account.name(),
                            digits.find() ? digits.group(1) : null,
                            account.currency().map(c -> c.getCurrencyCode()).orElse(null),
                            account.balance().map(Money::amount).orElse(null),
                            account.balanceAt().orElse(null)));
        }
        feed.replaceAccounts(householdId, connectionId, listed);
        Instant listedAt = clock.instant();
        connection.accountsListed(listedAt, answer.messages());
        return offer(householdId, listed, answer.messages(), listedAt);
    }

    private BankViews.ProviderList offer(
            UUID householdId,
            List<BankFeedStore.ListedAccount> listed,
            List<String> messages,
            Instant listedAt) {
        Map<String, BankAccountLink> linked = new HashMap<>();
        Set<UUID> taken = new HashSet<>();
        for (BankAccountLink link : links.findAllByHouseholdId(householdId)) {
            linked.put(link.providerAccountHash(), link);
            taken.add(link.accountId());
        }
        Map<String, BankInvestmentLink> tracked = new HashMap<>();
        Set<UUID> trackedAssets = new HashSet<>();
        for (BankInvestmentLink link : investmentLinks.findAllByHouseholdId(householdId)) {
            tracked.put(link.providerAccountHash(), link);
            trackedAssets.add(link.assetId());
        }
        Map<String, BankLoanLink> loans = new HashMap<>();
        Set<UUID> keptDebts = new HashSet<>();
        Set<String> listedHashes = new HashSet<>();
        listed.forEach(bank -> listedHashes.add(bank.accountHash()));
        for (BankLoanLink link : loanLinks.findAllByHouseholdId(householdId)) {
            loans.put(link.providerAccountHash(), link);
            if (!listedHashes.contains(link.providerAccountHash())) {
                // Kept by a bank account this list does not show: not offered.
                keptDebts.add(link.debtId());
            }
        }
        List<Account> open =
                accounts.findEveryByHouseholdId(householdId).stream()
                        .filter(account -> !account.isArchived())
                        .toList();
        List<BankViews.BankAccountChoice> choices = new ArrayList<>();
        Set<UUID> suggested = new HashSet<>();
        for (BankFeedStore.ListedAccount bank : listed) {
            BankAccountLink link = linked.get(bank.accountHash());
            Account suggestion = link == null ? suggest(bank, open, taken, suggested) : null;
            if (suggestion != null) {
                suggested.add(suggestion.id());
            }
            UUID target = link == null ? null : link.accountId();
            int elsewhere =
                    bank.currency() == null
                            ? 0
                            : feed.syncedElsewhere(
                                            householdId,
                                            bank.accountHash(),
                                            target == null ? new UUID(0, 0) : target,
                                            bank.currency())
                                    .size();
            BankInvestmentLink investment = tracked.get(bank.accountHash());
            BankLoanLink loan = loans.get(bank.accountHash());
            choices.add(
                    new BankViews.BankAccountChoice(
                            bank.accountHash(),
                            bank.bankName(),
                            bank.accountName(),
                            bank.lastFour(),
                            bank.currency(),
                            money(bank.balance(), bank.currency()),
                            bank.balanceAt(),
                            link == null ? null : link.id(),
                            target,
                            link == null ? null : link.syncFrom(),
                            suggestion == null ? null : suggestion.id(),
                            elsewhere,
                            link != null && link.createdAccount(),
                            investment == null ? null : investment.id(),
                            investment == null ? null : investment.assetId(),
                            loan == null ? null : loan.id(),
                            loan == null ? null : loan.debtId()));
        }
        Map<UUID, Instant> opened = feed.openedFromBank(householdId);
        List<BankViews.LinkableAccount> linkable =
                open.stream()
                        .map(account -> linkable(householdId, account, opened.get(account.id())))
                        .toList();
        List<BankViews.LinkableInvestment> investable =
                assets.findAllForHousehold(householdId).stream()
                        .filter(asset -> asset.kind() == AssetKind.INVESTMENT)
                        .filter(asset -> asset.soldOn().isEmpty())
                        .filter(asset -> !trackedAssets.contains(asset.id()))
                        .map(
                                asset ->
                                        new BankViews.LinkableInvestment(
                                                asset.id(),
                                                asset.name(),
                                                asset.currency().getCurrencyCode()))
                        .toList();
        List<BankViews.LinkableDebt> debts =
                loansBank.linkable(householdId).stream()
                        .filter(debt -> !keptDebts.contains(debt.debtId()))
                        .map(
                                debt ->
                                        new BankViews.LinkableDebt(
                                                debt.debtId(),
                                                debt.name(),
                                                debt.type().name(),
                                                debt.currency().getCurrencyCode()))
                        .toList();
        return new BankViews.ProviderList(choices, linkable, messages, investable, listedAt, debts);
    }

    /** An account opened from a bank defaults to the day of that balance, and no earlier. */
    private BankViews.LinkableAccount linkable(UUID householdId, Account account, Instant opened) {
        LocalDate openedOn = opened == null ? null : day(opened);
        return new BankViews.LinkableAccount(
                account.id(),
                account.name(),
                account.currency().getCurrencyCode(),
                openedOn == null ? defaultSyncFrom(householdId, account.id()) : openedOn,
                openedOn);
    }

    private LocalDate day(Instant instant) {
        return LocalDate.ofInstant(instant, clock.getZone());
    }

    private static Money money(java.math.BigDecimal amount, String currency) {
        return amount == null || currency == null
                ? null
                : Money.of(amount, Currency.getInstance(currency));
    }

    /** Same currency, and the last four or else the name. Never applied without a save. */
    private static Account suggest(
            BankFeedStore.ListedAccount bank,
            List<Account> open,
            Set<UUID> taken,
            Set<UUID> suggested) {
        List<Account> fitting =
                open.stream()
                        .filter(a -> !taken.contains(a.id()) && !suggested.contains(a.id()))
                        .filter(a -> a.currency().getCurrencyCode().equals(bank.currency()))
                        .toList();
        return fitting.stream()
                .filter(
                        a ->
                                bank.lastFour() != null
                                        && a.lastFour().filter(bank.lastFour()::equals).isPresent())
                .findFirst()
                .or(
                        () ->
                                fitting.stream()
                                        .filter(a -> a.name().equalsIgnoreCase(bank.accountName()))
                                        .findFirst())
                .orElse(null);
    }

    /** Rule 8: the day after the newest transaction, or today for an empty account. */
    private LocalDate defaultSyncFrom(UUID householdId, UUID accountId) {
        return feed.newestTransactionDate(householdId, accountId)
                .map(date -> date.plusDays(1))
                .orElseGet(() -> LocalDate.now(clock));
    }

    // ------------------------------------------------------------------------------- the save

    /** All or nothing. Accounts the request does not name keep what they have. */
    public BankViews.Saved save(UUID actorId, UUID connectionId, List<Choice> choices) {
        Applied applied =
                Objects.requireNonNull(
                        transaction.execute(s -> apply(actorId, connectionId, choices)));
        if (applied.anyLinked()) {
            sync.afterLinksSaved(applied.householdId(), connectionId, actorId);
        }
        return Objects.requireNonNull(
                transaction.execute(
                        s ->
                                new BankViews.Saved(
                                        views.view(
                                                rules.require(connectionId, applied.householdId()),
                                                actorId),
                                        applied.moved(),
                                        applied.notMoved())));
    }

    private record Applied(
            UUID householdId, boolean anyLinked, int moved, List<BankViews.NotMoved> notMoved) {}

    /**
     * @param current the bank account's account link, if it has one
     * @param tracked its investment link, if it has one (#99)
     */
    private record Planned(
            Choice choice,
            BankFeedStore.ListedAccount bank,
            BankAccountLink current,
            BankInvestmentLink tracked,
            BankLoanLink loan) {}

    private Applied apply(UUID actorId, UUID connectionId, List<Choice> choices) {
        UUID householdId = memberships.requireOwnership(actorId).household().id();
        BankConnection connection = rules.lock(connectionId, householdId);
        rules.requireSwitchedOn();
        rules.requireStanding(connection);
        List<Planned> plan = plan(householdId, connection, choices);
        Map<UUID, Account> targets = lockTargets(householdId, plan);
        refuseMovingIntoBankOpened(householdId, plan);
        requireOneToOne(householdId, plan);

        requireInvestmentsFree(householdId, plan);
        requireLoansFree(householdId, plan);

        // Removals first, so an account or a bank account freed here can be taken again below.
        for (Planned planned : plan) {
            if (planned.current() != null && replaces(planned)) {
                links.remove(householdId, planned.current().id());
                event(householdId, connectionId, actorId, ConnectionEvent.UNLINKED);
            }
            if (planned.tracked() != null && untracks(planned)) {
                investmentLinks.remove(householdId, planned.tracked().id());
                event(householdId, connectionId, actorId, ConnectionEvent.UNLINKED);
            }
            if (planned.loan() != null && unloans(planned)) {
                loanLinks.remove(householdId, planned.loan().id());
                event(householdId, connectionId, actorId, ConnectionEvent.UNLINKED);
            }
        }
        boolean anyLinked = false;
        int moved = 0;
        List<BankViews.NotMoved> notMoved = new ArrayList<>();
        for (Planned planned : plan) {
            Choice choice = planned.choice();
            if (choice.action() == Action.SKIP) {
                continue;
            }
            if (choice.action() == Action.INVEST) {
                if (planned.tracked() == null || untracks(planned)) {
                    investmentLinks.saveAndFlush(track(householdId, connection, planned));
                    event(householdId, connectionId, actorId, ConnectionEvent.LINKED);
                }
                anyLinked = true;
                continue;
            }
            if (choice.action() == Action.LOAN) {
                if (planned.loan() == null || unloans(planned)) {
                    loanLinks.saveAndFlush(loan(actorId, householdId, connection, planned));
                    event(householdId, connectionId, actorId, ConnectionEvent.LINKED);
                }
                anyLinked = true;
                continue;
            }
            if (planned.current() != null && !replaces(planned)) {
                if (choice.syncFrom() != null
                        && !choice.syncFrom().equals(planned.current().syncFrom())) {
                    changeDate(planned.current(), choice.syncFrom());
                    event(householdId, connectionId, actorId, ConnectionEvent.SYNC_FROM_CHANGED);
                    anyLinked = true;
                }
                continue;
            }
            BankAccountLink link =
                    choice.action() == Action.LINK
                            ? existing(householdId, connection, planned, targets)
                            : created(actorId, householdId, connection, planned);
            links.saveAndFlush(link);
            event(householdId, connectionId, actorId, ConnectionEvent.LINKED);
            anyLinked = true;
            if (choice.moveSyncedRows()) {
                for (BankFeedStore.SyncedElsewhere row :
                        // Moved, and so locked, in the services' id order.
                        feed
                                .syncedElsewhere(
                                        householdId,
                                        planned.bank().accountHash(),
                                        link.accountId(),
                                        planned.bank().currency())
                                .stream()
                                .sorted(
                                        Comparator.comparing(
                                                BankFeedStore.SyncedElsewhere::transactionId))
                                .toList()) {
                    if (row.movable()
                            && feed.move(
                                    householdId,
                                    row.transactionId(),
                                    link.accountId(),
                                    planned.bank().currency())) {
                        moved++;
                    } else {
                        notMoved.add(stayed(row, planned.bank().currency()));
                    }
                }
            }
        }
        if (moved > 0) {
            // A bulk statement the history's watch cannot see.
            events.publishEvent(NetWorthHistoryChanged.everything(householdId));
        }
        if (anyLinked) {
            connection.due();
        }
        return new Applied(householdId, anyLinked, moved, List.copyOf(notMoved));
    }

    private static BankViews.NotMoved stayed(
            BankFeedStore.SyncedElsewhere row, String targetCurrency) {
        BankViews.Held reason = BankViews.Held.ATTACHED;
        if (!row.currency().equals(targetCurrency)) {
            reason = BankViews.Held.CURRENCY;
        } else if (row.transfer()) {
            reason = BankViews.Held.TRANSFER;
        } else if (row.reconciled()) {
            reason = BankViews.Held.RECONCILED;
        }
        return new BankViews.NotMoved(
                row.transactionId(),
                row.date(),
                row.payee(),
                money(row.amount(), row.currency()),
                reason);
    }

    /** Whether the loan link goes: anything but keeping the same debt. */
    private static boolean unloans(Planned planned) {
        Choice choice = planned.choice();
        return choice.action() != Action.LOAN
                || choice.debtId() == null
                || !planned.loan().debtId().equals(choice.debtId());
    }

    /**
     * A debt is kept by one bank loan at most: one already kept by an account this save does not
     * name, or named twice here, is refused. Each is this household's open loan, in the bank
     * account's currency; a new one needs a name. Debts are locked in id order, after accounts, as
     * every payment takes them.
     */
    private void requireLoansFree(UUID householdId, List<Planned> plan) {
        Set<String> rechosen = new HashSet<>();
        plan.forEach(planned -> rechosen.add(planned.bank().accountHash()));
        Set<UUID> taken = new HashSet<>();
        loanLinks.findAllByHouseholdId(householdId).stream()
                .filter(link -> !rechosen.contains(link.providerAccountHash()))
                .forEach(link -> taken.add(link.debtId()));
        List<Planned> existing = new ArrayList<>();
        for (Planned planned : plan) {
            Choice choice = planned.choice();
            if (choice.action() != Action.LOAN) {
                continue;
            }
            if (choice.moveSyncedRows() || choice.syncFrom() != null) {
                throw invalid("a loan syncs no rows", "links");
            }
            if (choice.debtId() == null) {
                String name = choice.name() == null ? "" : choice.name().strip();
                if (name.isEmpty() || name.length() > DEBT_NAME_MAX_LENGTH) {
                    throw invalid("a new debt needs a name of 1-60 characters", "name");
                }
                if (planned.bank().balance() == null) {
                    throw invalid("the bank gave no balance for this loan", "links");
                }
                continue;
            }
            if (!taken.add(choice.debtId())) {
                throw alreadyLinked();
            }
            existing.add(planned);
        }
        existing.stream()
                .sorted(Comparator.comparing(planned -> planned.choice().debtId()))
                .forEach(
                        planned ->
                                loansBank.requireLinkable(
                                        householdId,
                                        planned.choice().debtId(),
                                        Currency.getInstance(planned.bank().currency())));
    }

    /**
     * Tracks a bank loan as a debt: an existing one, kept by the bank from now on, or a new one.
     * Its balance is recorded at once from the list the owner was shown.
     */
    private BankLoanLink loan(
            UUID actorId, UUID householdId, BankConnection connection, Planned planned) {
        Choice choice = planned.choice();
        BankFeedStore.ListedAccount bank = planned.bank();
        Money balance = money(bank.balance(), bank.currency());
        Money owed = balance == null ? null : LoanBalance.owed(balance);
        Instant at = bank.balanceAt() == null ? connection.accountsListedAt() : bank.balanceAt();
        LocalDate day = day(at);
        boolean created = choice.debtId() == null;
        UUID debtId;
        if (created) {
            debtId =
                    loansBank.createFromBank(
                            actorId,
                            householdId,
                            choice.name().strip(),
                            loanType(choice.debtType()),
                            owed,
                            day,
                            choice.apr(),
                            choice.minimumPayment());
        } else {
            debtId = choice.debtId();
            if (owed != null) {
                loansBank.record(householdId, debtId, owed, day);
            }
        }
        BankLoanLink link =
                BankLoanLink.of(
                        householdId,
                        connection.id(),
                        debtId,
                        bank.accountHash(),
                        bank.bankName(),
                        bank.accountName(),
                        created);
        if (owed != null) {
            link.bankSays(owed, at);
        }
        return link;
    }

    /** A new loan's type: one of the installment types, Personal loan when none is given. */
    private static DebtType loanType(String requested) {
        if (requested == null) {
            return DebtType.PERSONAL_LOAN;
        }
        // An unknown name is refused as any other type a loan cannot take.
        return DebtBankService.LOAN_TYPES.stream()
                .filter(type -> type.name().equals(requested))
                .findFirst()
                .orElseThrow(
                        () -> invalid("a loan from the bank is an installment debt", "debtType"));
    }

    /** Whether the investment link goes: anything but tracking it as the same investment. */
    private static boolean untracks(Planned planned) {
        Choice choice = planned.choice();
        return choice.action() != Action.INVEST
                || choice.assetId() == null
                || !planned.tracked().assetId().equals(choice.assetId());
    }

    /**
     * An investment is tracked by one bank account at most: one already tracked by an account this
     * save does not name, or named twice here, is refused. Each is this household's investment, not
     * sold, in the bank account's currency.
     */
    private void requireInvestmentsFree(UUID householdId, List<Planned> plan) {
        Set<String> rechosen = new HashSet<>();
        plan.forEach(planned -> rechosen.add(planned.bank().accountHash()));
        Set<UUID> taken = new HashSet<>();
        investmentLinks.findAllByHouseholdId(householdId).stream()
                .filter(link -> !rechosen.contains(link.providerAccountHash()))
                .forEach(link -> taken.add(link.assetId()));
        for (Planned planned : plan) {
            Choice choice = planned.choice();
            if (choice.action() != Action.INVEST) {
                continue;
            }
            if (choice.moveSyncedRows() || choice.syncFrom() != null) {
                throw invalid("an investment syncs no rows", "links");
            }
            if (choice.assetId() == null) {
                String name = choice.name() == null ? "" : choice.name().strip();
                if (name.isEmpty() || name.length() > Asset.NAME_MAX_LENGTH) {
                    throw invalid("a new investment needs a name of 1-60 characters", "name");
                }
                continue;
            }
            Asset asset =
                    assets.findByIdAndHouseholdIdForUpdate(choice.assetId(), householdId)
                            .filter(found -> found.kind() == AssetKind.INVESTMENT)
                            .orElseThrow(() -> new NotFoundException("no such investment"));
            if (asset.soldOn().isPresent()) {
                throw new ConflictException(ErrorCode.ASSET_ALREADY_SOLD, "the asset is sold");
            }
            if (!asset.currency().getCurrencyCode().equals(planned.bank().currency())) {
                throw mismatch();
            }
            if (!taken.add(asset.id())) {
                throw alreadyLinked();
            }
        }
    }

    /**
     * Tracks a bank account as an investment: an existing one, valued by the bank from now on, or a
     * new one. Its first value is recorded at once from the list the owner was shown.
     */
    private BankInvestmentLink track(UUID householdId, BankConnection connection, Planned planned) {
        Choice choice = planned.choice();
        BankFeedStore.ListedAccount bank = planned.bank();
        Currency currency = Currency.getInstance(bank.currency());
        Money balance = money(bank.balance(), bank.currency());
        Instant at = bank.balanceAt() == null ? connection.accountsListedAt() : bank.balanceAt();
        LocalDate day = day(at);
        Asset asset;
        boolean created = choice.assetId() == null;
        if (created) {
            asset =
                    investments.createFromBank(
                            householdId, choice.name().strip(), currency, balance, day);
        } else {
            asset =
                    investments
                            .linkable(householdId, choice.assetId(), currency)
                            .orElseThrow(() -> new NotFoundException("no such investment"));
            investments.valueByBank(asset);
            investments.record(
                    householdId,
                    asset.id(),
                    new InvestmentBankService.BankReport(
                            balance == null || balance.isNegative() ? null : balance,
                            day,
                            Optional.empty(),
                            false));
        }
        BankInvestmentLink link =
                BankInvestmentLink.of(
                        householdId,
                        connection.id(),
                        asset.id(),
                        bank.accountHash(),
                        bank.bankName(),
                        bank.accountName(),
                        created);
        if (balance != null && !balance.isNegative()) {
            link.bankSays(balance, at, 0, 0);
        }
        return link;
    }

    /** Whether the current link goes: unlinked, pointed elsewhere, or replaced by a new account. */
    private static boolean replaces(Planned planned) {
        Choice choice = planned.choice();
        return choice.action() != Action.LINK
                || !planned.current().accountId().equals(choice.accountId());
    }

    private List<Planned> plan(UUID householdId, BankConnection connection, List<Choice> choices) {
        Instant listedAt = connection.accountsListedAt();
        if (listedAt == null || listedAt.plus(LIST_LIFETIME).isBefore(clock.instant())) {
            throw stale();
        }
        Map<String, BankFeedStore.ListedAccount> listed = new LinkedHashMap<>();
        feed.accounts(householdId, connection.id())
                .forEach(account -> listed.put(account.accountHash(), account));
        Map<String, BankAccountLink> linked = new HashMap<>();
        links.findAllByHouseholdId(householdId)
                .forEach(link -> linked.put(link.providerAccountHash(), link));
        Map<String, BankInvestmentLink> tracked = new HashMap<>();
        investmentLinks
                .findAllByHouseholdId(householdId)
                .forEach(link -> tracked.put(link.providerAccountHash(), link));
        Map<String, BankLoanLink> loans = new HashMap<>();
        loanLinks
                .findAllByHouseholdId(householdId)
                .forEach(link -> loans.put(link.providerAccountHash(), link));
        List<Planned> plan = new ArrayList<>();
        Set<String> named = new HashSet<>();
        for (Choice choice : choices) {
            BankFeedStore.ListedAccount bank = listed.get(choice.accountKey());
            if (bank == null) {
                throw stale();
            }
            if (!named.add(choice.accountKey())) {
                throw invalid("an account is chosen for once", "links");
            }
            BankAccountLink current = linked.get(choice.accountKey());
            BankInvestmentLink investment = tracked.get(choice.accountKey());
            BankLoanLink loan = loans.get(choice.accountKey());
            boolean elsewhere =
                    (current != null && !current.connectionId().equals(connection.id()))
                            || (investment != null
                                    && !investment.connectionId().equals(connection.id()))
                            || (loan != null && !loan.connectionId().equals(connection.id()));
            if (elsewhere) {
                if (choice.action() == Action.SKIP) {
                    continue;
                }
                throw alreadyLinked();
            }
            if (choice.action() == Action.CREATE && choice.moveSyncedRows()) {
                // Its opening balance already holds them: moving would count the money twice.
                throw new InvalidRequestException(
                        ErrorCode.MOVE_NEEDS_EXISTING_ACCOUNT,
                        "rows can only be moved to an existing account",
                        Map.of("field", "moveSyncedRows"));
            }
            if (choice.action() != Action.SKIP && bank.currency() == null) {
                throw mismatch();
            }
            plan.add(new Planned(choice, bank, current, investment, loan));
        }
        return plan;
    }

    /** Money already in an opening balance is never moved in on top of it. */
    private void refuseMovingIntoBankOpened(UUID householdId, List<Planned> plan) {
        Set<UUID> opened = feed.openedFromBank(householdId).keySet();
        for (Planned planned : plan) {
            Choice choice = planned.choice();
            if (choice.action() == Action.LINK
                    && choice.moveSyncedRows()
                    && opened.contains(choice.accountId())) {
                throw new InvalidRequestException(
                        ErrorCode.MOVE_INTO_BANK_OPENED_ACCOUNT,
                        "the account opened with a bank balance",
                        Map.of("field", "moveSyncedRows"));
            }
        }
    }

    /** Locked in id order, each resolved through the household: a foreign id is a 404. */
    private Map<UUID, Account> lockTargets(UUID householdId, List<Planned> plan) {
        Map<UUID, Account> locked = new HashMap<>();
        for (Planned planned : plan) {
            if (planned.choice().action() == Action.LINK && planned.choice().accountId() == null) {
                throw invalid("linking names an account", "accountId");
            }
        }
        plan.stream()
                .filter(planned -> planned.choice().action() == Action.LINK)
                .map(planned -> planned.choice().accountId())
                .distinct()
                .sorted()
                .forEach(
                        id ->
                                locked.put(
                                        id,
                                        accounts.findByIdAndHouseholdIdForUpdate(id, householdId)
                                                .orElseThrow(
                                                        () ->
                                                                new NotFoundException(
                                                                        "no such account"))));
        return locked;
    }

    private void requireOneToOne(UUID householdId, List<Planned> plan) {
        Set<UUID> taken = new HashSet<>();
        Set<String> rechosen = new HashSet<>();
        plan.forEach(planned -> rechosen.add(planned.bank().accountHash()));
        links.findAllByHouseholdId(householdId).stream()
                .filter(link -> !rechosen.contains(link.providerAccountHash()))
                .forEach(link -> taken.add(link.accountId()));
        for (Planned planned : plan) {
            if (planned.choice().action() == Action.LINK
                    && !taken.add(planned.choice().accountId())) {
                throw alreadyLinked();
            }
        }
    }

    private BankAccountLink existing(
            UUID householdId,
            BankConnection connection,
            Planned planned,
            Map<UUID, Account> targets) {
        Account account = targets.get(planned.choice().accountId());
        if (account.isArchived()) {
            throw new ConflictException(ErrorCode.ACCOUNT_ARCHIVED, "the account is archived");
        }
        if (!account.currency().getCurrencyCode().equals(planned.bank().currency())) {
            throw mismatch();
        }
        // An account opened from a bank keeps that balance's instant, whichever link is next: what
        // was posted up to then is in its opening balance already.
        Instant cutoff = feed.openedFromBank(householdId).get(account.id());
        LocalDate from = planned.choice().syncFrom();
        if (from == null) {
            from = cutoff == null ? defaultSyncFrom(householdId, account.id()) : day(cutoff);
        } else {
            requireNotBeforeOpening(from, cutoff);
            from = sensible(from);
        }
        return BankAccountLink.of(
                householdId,
                connection.id(),
                account.id(),
                planned.bank().accountHash(),
                planned.bank().bankName(),
                planned.bank().accountName(),
                from,
                cutoff,
                false);
    }

    private void requireNotBeforeOpening(LocalDate from, Instant cutoff) {
        if (cutoff != null && from.isBefore(day(cutoff))) {
            throw new InvalidRequestException(
                    ErrorCode.SYNC_FROM_BEFORE_OPENING,
                    "earlier than the balance the account opened with",
                    Map.of("field", "syncFrom", "openedFromBankOn", day(cutoff).toString()));
        }
    }

    /**
     * A new account opening with the bank's balance. The link remembers the instant of that balance
     * and syncs only rows posted after it, so nothing is counted twice (rule 6).
     */
    private BankAccountLink created(
            UUID actorId, UUID householdId, BankConnection connection, Planned planned) {
        Choice choice = planned.choice();
        BankFeedStore.ListedAccount bank = planned.bank();
        if (choice.syncFrom() != null) {
            throw invalid("a new account starts after its opening balance", "syncFrom");
        }
        String opening = choice.openingBalance();
        if (opening == null && bank.balance() != null) {
            opening = bank.balance().toPlainString();
        }
        if (opening == null || choice.name() == null || choice.type() == null) {
            throw invalid("a new account needs a name, a type and an opening balance", "links");
        }
        AmountText.parse(
                opening,
                Currency.getInstance(bank.currency()),
                AmountText.Sign.SIGNED,
                "openingBalance");
        UUID accountId =
                accountService
                        .create(
                                actorId,
                                new NewAccount(
                                        choice.name(),
                                        choice.lastFour() == null
                                                ? bank.lastFour()
                                                : choice.lastFour(),
                                        accountType(choice.type()),
                                        bank.currency(),
                                        opening,
                                        null,
                                        null,
                                        null,
                                        null))
                        .id();
        Instant cutoff =
                bank.balanceAt() == null ? connection.accountsListedAt() : bank.balanceAt();
        feed.rememberOpenedFromBank(householdId, accountId, cutoff);
        return BankAccountLink.of(
                householdId,
                connection.id(),
                accountId,
                bank.accountHash(),
                bank.bankName(),
                bank.accountName(),
                day(cutoff),
                cutoff,
                true);
    }

    private static String accountType(String type) {
        return Arrays.stream(AccountType.values())
                .map(Enum::name)
                .filter(name -> name.equals(type))
                .findFirst()
                .orElseThrow(() -> invalid("unknown account type", "type"));
    }

    // ------------------------------------------------------------------- one link at a time

    @Transactional
    public BankViews.Connection changeSyncFrom(UUID actorId, UUID linkId, LocalDate syncFrom) {
        UUID householdId = memberships.requireOwnership(actorId).household().id();
        BankConnection connection = lockByLink(householdId, linkId);
        rules.requireConfigured();
        rules.requireStanding(connection);
        BankAccountLink link = requireLink(householdId, linkId);
        if (!syncFrom.equals(link.syncFrom())) {
            changeDate(link, syncFrom);
            links.save(link);
            connection.due();
            event(householdId, connection.id(), actorId, ConnectionEvent.SYNC_FROM_CHANGED);
        }
        return views.view(connection, actorId);
    }

    /** Keeps every synced transaction and drops the link's unanswered questions (rule 9). */
    @Transactional
    public void unlink(UUID actorId, UUID linkId) {
        UUID householdId = memberships.requireOwnership(actorId).household().id();
        BankConnection connection = lockByLink(householdId, linkId);
        rules.requireConfigured();
        links.remove(householdId, requireLink(householdId, linkId).id());
        event(householdId, connection.id(), actorId, ConnectionEvent.UNLINKED);
    }

    /**
     * Stops tracking a bank account as an investment (rule 32a). Its values and positions stay, and
     * it keeps the bank's last value until someone types another.
     */
    @Transactional
    public void unlinkInvestment(UUID actorId, UUID linkId) {
        UUID householdId = memberships.requireOwnership(actorId).household().id();
        UUID connectionId =
                investmentLinks
                        .findConnectionId(householdId, linkId)
                        .orElseThrow(() -> new NotFoundException("no such link"));
        BankConnection connection = rules.lock(connectionId, householdId);
        BankInvestmentLink link =
                investmentLinks
                        .findByIdAndHouseholdId(linkId, householdId)
                        .orElseThrow(() -> new NotFoundException("no such link"));
        investmentLinks.remove(householdId, link.id());
        event(householdId, connection.id(), actorId, ConnectionEvent.UNLINKED);
    }

    /**
     * Stops tracking a bank loan as a debt (rule 32b). The debt and every balance recorded for it
     * stay; the household keeps its balance from then on.
     */
    @Transactional
    public void unlinkLoan(UUID actorId, UUID linkId) {
        UUID householdId = memberships.requireOwnership(actorId).household().id();
        UUID connectionId =
                loanLinks
                        .findConnectionId(householdId, linkId)
                        .orElseThrow(() -> new NotFoundException("no such link"));
        BankConnection connection = rules.lock(connectionId, householdId);
        BankLoanLink link =
                loanLinks
                        .findByIdAndHouseholdId(linkId, householdId)
                        .orElseThrow(() -> new NotFoundException("no such link"));
        loanLinks.remove(householdId, link.id());
        event(householdId, connection.id(), actorId, ConnectionEvent.UNLINKED);
    }

    /** Puts away "1 bank row couldn't be read". */
    @Transactional
    public void dismissUnreadable(UUID actorId, UUID linkId) {
        UUID householdId = memberships.requireWriteAccess(actorId).household().id();
        requireLink(householdId, linkId);
        rules.requireConfigured();
        feed.dismissRejected(householdId, linkId);
    }

    private BankConnection lockByLink(UUID householdId, UUID linkId) {
        UUID connectionId =
                links.findConnectionId(householdId, linkId)
                        .orElseThrow(() -> new NotFoundException("no such link"));
        return rules.lock(connectionId, householdId);
    }

    private BankAccountLink requireLink(UUID householdId, UUID linkId) {
        return links.findByIdAndHouseholdId(linkId, householdId)
                .orElseThrow(() -> new NotFoundException("no such link"));
    }

    private void changeDate(BankAccountLink link, LocalDate syncFrom) {
        if (link.createdAccount()) {
            // Earlier would count again what its opening balance already holds.
            throw invalid("a new account starts after its opening balance", "syncFrom");
        }
        requireNotBeforeOpening(syncFrom, link.cutoffAt().orElse(null));
        link.syncFrom(sensible(syncFrom));
    }

    private LocalDate sensible(LocalDate date) {
        if (date.isAfter(LocalDate.now(clock).plusYears(1))) {
            throw invalid("too far ahead", "syncFrom");
        }
        return CalendarRange.within(date, "syncFrom");
    }

    private void event(UUID householdId, UUID connectionId, UUID actorId, ConnectionEvent event) {
        records.event(
                householdId, connectionId, actorId, event.name(), clock.instant(), 0, 0, 0, 0);
    }

    private static ConflictException stale() {
        return new ConflictException(
                ErrorCode.PROVIDER_LIST_STALE, "not in a current list of the bank's accounts");
    }

    private static ConflictException alreadyLinked() {
        return new ConflictException(ErrorCode.ACCOUNT_ALREADY_LINKED, "one link each way");
    }

    private static InvalidRequestException mismatch() {
        return new InvalidRequestException(
                ErrorCode.LINK_CURRENCY_MISMATCH, "currencies differ", Map.of());
    }

    private static InvalidRequestException invalid(String detail, String field) {
        return new InvalidRequestException(
                ErrorCode.VALIDATION_FAILED, detail, Map.of("field", field));
    }
}
