package com.budgetowl.bank.service;

import com.budgetowl.account.domain.Account;
import com.budgetowl.account.persistence.AccountRepository;
import com.budgetowl.asset.domain.Asset;
import com.budgetowl.asset.persistence.AssetRepository;
import com.budgetowl.asset.service.InvestmentBankService;
import com.budgetowl.bank.domain.BankAccountLink;
import com.budgetowl.bank.domain.BankConnection;
import com.budgetowl.bank.domain.BankInvestmentLink;
import com.budgetowl.bank.domain.BankKeys;
import com.budgetowl.bank.domain.BankLoanLink;
import com.budgetowl.bank.domain.ConnectionEvent;
import com.budgetowl.bank.domain.InvestmentLinkFlag;
import com.budgetowl.bank.domain.LinkFlag;
import com.budgetowl.bank.domain.LoanBalance;
import com.budgetowl.bank.domain.LoanLinkFlag;
import com.budgetowl.bank.domain.PendingMatch;
import com.budgetowl.bank.domain.ProviderAccount;
import com.budgetowl.bank.domain.ProviderAccounts;
import com.budgetowl.bank.domain.ProviderTransaction;
import com.budgetowl.bank.domain.RejectedRow;
import com.budgetowl.bank.domain.SyncCounts;
import com.budgetowl.bank.persistence.BankAccountLinkRepository;
import com.budgetowl.bank.persistence.BankConnectionRepository;
import com.budgetowl.bank.persistence.BankFeedStore;
import com.budgetowl.bank.persistence.BankInvestmentLinkRepository;
import com.budgetowl.bank.persistence.BankLoanLinkRepository;
import com.budgetowl.bank.persistence.BankPendingStore;
import com.budgetowl.bank.persistence.BankRecords;
import com.budgetowl.bank.persistence.PendingMatchRepository;
import com.budgetowl.common.Money;
import com.budgetowl.debt.service.DebtBankService;
import com.budgetowl.imports.domain.ImportText;
import com.budgetowl.imports.persistence.ImportLedgerRepository;
import com.budgetowl.imports.persistence.ImportedRow;
import com.budgetowl.imports.persistence.LedgerRow;
import com.budgetowl.imports.service.NearestMatcher;
import com.budgetowl.payee.domain.Payee;
import com.budgetowl.transaction.domain.Transaction;
import com.budgetowl.transaction.service.DuplicateCheckService;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Currency;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Writes one sync's answer in one transaction (rules 16 to 24).
 *
 * <p><b>Locks, in one order:</b> the connection row, which every action that changes what this
 * writes to also takes; then each linked account in id order, the lock a file import takes. Inside
 * them it rechecks the lease token, the connection's standing and each link's account and
 * sync-from, so a disconnect, unlink, relink or reconnect made while the bank was being asked
 * leaves nothing of that answer behind.
 */
@Service
public class BankSyncWriter {

    private static final Logger log = LoggerFactory.getLogger(BankSyncWriter.class);
    private static final int WINDOW = DuplicateCheckService.WINDOW_DAYS;

    private final BankConnectionRepository connections;
    private final BankAccountLinkRepository links;
    private final PendingMatchRepository matches;
    private final BankFeedStore feed;
    private final BankRecords records;
    private final AccountRepository accounts;
    private final ImportLedgerRepository ledger;
    private final ConnectionGuard guard;
    private final BankRowWriter rows;
    private final BankInvestmentLinkRepository investmentLinks;
    private final BankLoanLinkRepository loanLinks;
    private final DebtBankService debtsBank;
    private final BankLoanRecorder loans;
    private final AssetRepository assets;
    private final InvestmentBankService investments;
    private final ChangedAmountQuestions changedAmounts;
    private final BankPendingStore pending;
    private final Clock clock;

    public BankSyncWriter(
            BankConnectionRepository connections,
            BankAccountLinkRepository links,
            PendingMatchRepository matches,
            BankFeedStore feed,
            BankRecords records,
            AccountRepository accounts,
            ImportLedgerRepository ledger,
            ConnectionGuard guard,
            BankRowWriter rows,
            BankInvestmentLinkRepository investmentLinks,
            BankLoanLinkRepository loanLinks,
            DebtBankService debtsBank,
            BankLoanRecorder loans,
            AssetRepository assets,
            InvestmentBankService investments,
            ChangedAmountQuestions changedAmounts,
            BankPendingStore pending,
            Clock clock) {
        this.connections = connections;
        this.links = links;
        this.matches = matches;
        this.feed = feed;
        this.records = records;
        this.accounts = accounts;
        this.ledger = ledger;
        this.guard = guard;
        this.rows = rows;
        this.investmentLinks = investmentLinks;
        this.loanLinks = loanLinks;
        this.debtsBank = debtsBank;
        this.loans = loans;
        this.assets = assets;
        this.investments = investments;
        this.changedAmounts = changedAmounts;
        this.pending = pending;
        this.clock = clock;
    }

    /** What one link's rows came to. */
    private record Outcome(SyncCounts counts, boolean partial) {}

    /**
     * @return the rows written, for the bill matcher once they have been paired (#176, G4)
     */
    @Transactional
    List<UUID> write(BankSyncPlan plan, ProviderAccounts answer) {
        List<UUID> written = new ArrayList<>();
        UUID householdId = plan.householdId();
        BankConnection connection =
                connections
                        .findByIdAndHouseholdIdForUpdate(plan.connectionId(), householdId)
                        .orElse(null);
        if (connection == null || !connection.holdsLease(plan.leaseToken())) {
            return written;
        }
        if (!guard.enforce(connection)) {
            records.endRun(householdId, plan.runId(), "SUSPENDED", 0, 0, 0, 0, clock.instant());
            return written;
        }
        Map<String, ProviderAccount> byHash = new HashMap<>();
        answer.accounts()
                .forEach(account -> byHash.put(BankKeys.accountHash(account.id()), account));
        Map<UUID, BankSyncPlan.PlannedLink> planned = new HashMap<>();
        plan.links().forEach(link -> planned.put(link.linkId(), link));

        SyncCounts total = SyncCounts.NONE;
        boolean partial = !answer.messages().isEmpty() || answer.unreadableAccounts() > 0;
        boolean changed = false;
        // A brokerage tracked as an investment: its value and holdings, never a row (rule 32a).
        // FIRST, while this transaction holds only the connection: each is recorded in its own
        // transaction, which takes the investment's row, and a member's sale holds that row while
        // it waits for the account it pays into. Were an account locked here already, the two
        // would wait on each other across two connections, which Postgres cannot see (#99).
        for (BankInvestmentLink link :
                investmentLinks.findAllOfConnection(householdId, plan.connectionId())) {
            partial |= investment(link, byHash.get(link.providerAccountHash()));
        }
        // A loan tracked as a debt: its balance, never a row (rule 32b). Also first, for the same
        // reason: each is recorded in its own transaction, which takes the debt's row, and a
        // payment
        // takes the account it is paid from before the debt.
        for (BankLoanLink link : loanLinks.findAllOfConnection(householdId, plan.connectionId())) {
            partial |= loan(link, byHash.get(link.providerAccountHash()));
        }

        for (BankAccountLink link :
                lockOrder(links.findAllOfConnection(householdId, plan.connectionId()))) {
            BankSyncPlan.PlannedLink wanted = planned.get(link.id());
            if (wanted == null
                    || !wanted.accountId().equals(link.accountId())
                    || !wanted.syncFrom().equals(link.syncFrom())) {
                // Linked or moved since the bank was asked: the window may not cover it.
                changed = true;
                continue;
            }
            Account account =
                    accounts.findByIdAndHouseholdIdForUpdate(link.accountId(), householdId)
                            .orElse(null);
            if (account == null || account.isArchived()) {
                continue;
            }
            Outcome outcome =
                    link(plan, link, account, byHash.get(link.providerAccountHash()), written);
            total = total.plus(outcome.counts());
            partial |= outcome.partial();
        }

        Instant now = clock.instant();
        connection.succeeded(now, partial, answer.messages());
        if (changed) {
            connection.due();
        }
        connection.release();
        records.endRun(
                householdId,
                plan.runId(),
                partial ? "PARTIAL" : "OK",
                total.written(),
                total.skipped(),
                total.held(),
                total.rejected(),
                now);
        records.event(
                householdId,
                plan.connectionId(),
                plan.actorId(),
                (partial ? ConnectionEvent.SYNC_PARTIAL : ConnectionEvent.SYNCED).name(),
                now,
                total.written(),
                total.skipped(),
                total.held(),
                total.rejected());
        log.info(
                "bank sync done runId={} householdId={} connectionId={} written={} skipped={}"
                        + " held={} rejected={}",
                plan.runId(),
                householdId,
                plan.connectionId(),
                total.written(),
                total.skipped(),
                total.held(),
                total.rejected());
        return written;
    }

    /**
     * Records the bank's balance as the investment's value for its day, and its holdings, if any.
     * Nothing the bank sends here can fail the sync: what cannot be applied is left out.
     *
     * @return whether the link fell short (missing, another currency, a balance below zero, or not
     *     recorded at all)
     */
    private boolean investment(BankInvestmentLink link, ProviderAccount bank) {
        Asset asset =
                assets.findByIdAndHouseholdId(link.assetId(), link.householdId()).orElse(null);
        if (asset == null) {
            return false;
        }
        if (bank == null) {
            link.flagged(InvestmentLinkFlag.MISSING);
            return true;
        }
        if (bank.currency().filter(asset.currency()::equals).isEmpty()) {
            link.flagged(InvestmentLinkFlag.CURRENCY_MISMATCH);
            return true;
        }
        Money balance = bank.balance().orElse(null);
        Instant at = bank.balanceAt().orElse(clock.instant());
        LocalDate day = LocalDate.ofInstant(at, clock.getZone());
        boolean negative = balance != null && balance.isNegative();
        Optional<List<InvestmentBankService.BankHolding>> holdings =
                bank.holdings()
                        .map(
                                list ->
                                        list.stream()
                                                .map(
                                                        held ->
                                                                new InvestmentBankService
                                                                        .BankHolding(
                                                                        held.symbol(),
                                                                        held.name(),
                                                                        held.shares(),
                                                                        held.marketValue()))
                                                .toList());
        int applied;
        try {
            applied =
                    investments.recordFromSync(
                            link.householdId(),
                            asset.id(),
                            new InvestmentBankService.BankReport(
                                    negative ? null : balance,
                                    day,
                                    holdings,
                                    bank.holdingsSkipped() == 0));
        } catch (RuntimeException failed) {
            // Its own transaction rolled back, and only that: every other account still syncs.
            // Ids only; the exception's text could carry what the bank sent.
            log.warn(
                    "bank investment not recorded householdId={} linkId={} reason={}",
                    link.householdId(),
                    link.id(),
                    failed.getClass().getSimpleName());
            // The holdings as they would have been applied: the same ticker twice is one.
            long sent =
                    holdings.map(
                                    list ->
                                            list.stream()
                                                    .map(InvestmentBankService.BankHolding::symbol)
                                                    .distinct()
                                                    .count())
                            .orElse(0L);
            link.holdingsSeen(0, bank.holdingsSkipped() + (int) Math.min(sent, 1000));
            link.flagged(InvestmentLinkFlag.NOT_RECORDED);
            return true;
        }
        int read = Math.max(applied, 0);
        if (balance != null && !negative) {
            link.bankSays(balance, at, read, bank.holdingsSkipped());
        } else {
            link.holdingsSeen(read, bank.holdingsSkipped());
        }
        if (negative) {
            link.flagged(InvestmentLinkFlag.NEGATIVE_BALANCE);
            return true;
        }
        return false;
    }

    /**
     * Records what the bank says is owed as the debt's balance for its day. Nothing the bank sends
     * here can fail the sync: what cannot be applied is flagged and left out. Every write, the
     * link's included, is in the debt's own transaction ({@link BankLoanRecorder}): this one never
     * holds a loan link's row, so a debt deleted meanwhile cannot roll the sync back.
     *
     * @return whether the link fell short (missing, another currency, or not recorded)
     */
    private boolean loan(BankLoanLink link, ProviderAccount bank) {
        if (bank == null || bank.balance().isEmpty()) {
            loans.flag(link, LoanLinkFlag.MISSING);
            return true;
        }
        Money balance = bank.balance().get();
        Optional<Currency> currency = bank.currency();
        Optional<Currency> debtCurrency = debtsBank.currencyOf(link.householdId(), link.debtId());
        if (debtCurrency.isEmpty()) {
            return false;
        }
        if (currency.filter(debtCurrency.get()::equals).isEmpty()) {
            loans.flag(link, LoanLinkFlag.CURRENCY_MISMATCH);
            return true;
        }
        Money owed = LoanBalance.owed(balance);
        Instant at = bank.balanceAt().orElse(clock.instant());
        LocalDate day = LocalDate.ofInstant(at, clock.getZone());
        DebtBankService.Recorded recorded;
        try {
            recorded = loans.record(link, owed, day, at);
        } catch (RuntimeException failed) {
            // Its own transaction rolled back, and only that: every other account still syncs.
            // Ids only; the exception's text could carry a figure.
            log.warn(
                    "bank loan not recorded householdId={} linkId={} reason={}",
                    link.householdId(),
                    link.id(),
                    failed.getClass().getSimpleName());
            loans.flag(link, LoanLinkFlag.NOT_RECORDED);
            return true;
        }
        return recorded == DebtBankService.Recorded.NOT_ALLOWED;
    }

    /** Accounts are locked one by one as the links are walked, so their order matters. */
    static List<BankAccountLink> lockOrder(List<BankAccountLink> links) {
        return links.stream().sorted(BankAccountLink.LOCK_ORDER).toList();
    }

    private Outcome link(
            BankSyncPlan plan,
            BankAccountLink link,
            Account account,
            ProviderAccount bank,
            List<UUID> written) {
        if (bank == null) {
            link.flagged(LinkFlag.MISSING);
            log.info(
                    "bank sync link not written runId={} linkId={} reason=MISSING",
                    plan.runId(),
                    link.id());
            // Nothing says what is pending now, so nothing old is shown as if it were (rule 18d).
            pending.clear(plan.householdId(), link.id());
            return new Outcome(SyncCounts.NONE, true);
        }
        if (bank.currency().filter(account.currency()::equals).isEmpty()) {
            log.info(
                    "bank sync link not written runId={} linkId={} reason=CURRENCY_MISMATCH",
                    plan.runId(),
                    link.id());
            link.flagged(LinkFlag.CURRENCY_MISMATCH);
            link.forgetBankBalance();
            // A figure in one currency must never be shown under another (rule 18b).
            pending.clear(plan.householdId(), link.id());
            int refused = bank.transactions().size() + bank.rejected().size();
            return new Outcome(new SyncCounts(0, 0, 0, refused), true);
        }
        if (bank.tooManyRows()) {
            log.info(
                    "bank sync link not written runId={} linkId={} reason=TOO_MANY_ROWS",
                    plan.runId(),
                    link.id());
            link.flagged(LinkFlag.TOO_MANY_ROWS);
            // The parser keeps no pending rows of such an answer; neither are old ones kept.
            pending.clear(plan.householdId(), link.id());
            return new Outcome(SyncCounts.NONE, true);
        }
        bank.balance().ifPresent(balance -> link.bankSays(balance, bank.balanceAt().orElseThrow()));
        int position = 0;
        for (RejectedRow row : bank.rejected()) {
            // Why, by position and reason code: never what the row said (docs/features/logs.md
            // rule 8).
            log.debug(
                    "bank sync row rejected runId={} linkId={} position={} reason={}",
                    plan.runId(),
                    link.id(),
                    position++,
                    row.reason());
            // A repeat of an id is counted, but it is not a row anybody has to type by hand.
            if (row.reason() != RejectedRow.Reason.DUPLICATE_ID) {
                feed.reject(
                        plan.householdId(),
                        link.id(),
                        BankKeys.transactionHash(row.transactionId()),
                        row.reason().name());
            }
        }
        SyncCounts counts = process(link, account, bank, written);
        link.leftOut(leftOut(link, account, bank));
        replacePending(link, account, bank);
        // A bank that has gone stale reports an old balance date; the watermark waits with it.
        bank.balanceAt()
                .ifPresentOrElse(
                        at ->
                                link.fullySynced(
                                        at.isBefore(plan.claimedAt()) ? at : plan.claimedAt()),
                        link::succeededWithoutDate);
        int rejected = bank.rejected().size();
        // One counts-only line per link: what the last sync did, readable in Admin → Logs
        // (docs/features/logs.md rule 8). Never an amount, a payee or an account's name.
        log.info(
                "bank sync link done runId={} connectionId={} linkId={} fetched={} written={}"
                        + " skipped={} held={} rejected={} watermark={}",
                plan.runId(),
                plan.connectionId(),
                link.id(),
                bank.transactions().size(),
                counts.written(),
                counts.skipped(),
                counts.held(),
                rejected,
                link.watermark().orElse(null));
        return new Outcome(counts.plus(new SyncCounts(0, 0, 0, rejected)), rejected > 0);
    }

    private record Row(String transactionHash, BankRowWriter.Line line) {
        @Override
        public String toString() {
            return "Row[redacted]";
        }
    }

    private SyncCounts process(
            BankAccountLink link, Account account, ProviderAccount bank, List<UUID> collected) {
        UUID householdId = account.householdId();
        List<Row> wanted = wanted(link, account, bank);
        if (wanted.isEmpty()) {
            return SyncCounts.NONE;
        }
        Map<String, BankFeedStore.Seen> seen =
                feed.seen(
                        householdId,
                        link.providerAccountHash(),
                        wanted.stream().map(Row::transactionHash).toList());
        List<PendingMatch> open = matches.findAllByHouseholdIdAndLinkId(householdId, link.id());
        Set<String> held = new HashSet<>();
        open.forEach(match -> held.add(match.providerTxnHash()));
        Map<String, UUID> imported = new HashMap<>();
        for (ImportedRow found :
                ledger.findImported(
                        householdId,
                        wanted.stream().map(row -> row.line().externalId()).toList())) {
            imported.put(found.externalId(), found.transactionId());
        }

        // Rows the recorded side of which is spoken for: they are nobody's likely match.
        Set<UUID> claimed = new HashSet<>(imported.values());
        seen.values().forEach(row -> claimed.add(row.transactionId()));
        open.forEach(match -> claimed.add(match.resemblesTransactionId()));

        List<Row> fresh = new ArrayList<>();
        List<BankFeedStore.Seen> already = new ArrayList<>();
        int skipped = 0;
        int stillHeld = 0;
        int alreadySynced = 0;
        for (Row row : wanted) {
            if (held.contains(row.transactionHash())) {
                stillHeld++;
                continue;
            }
            UUID recorded = imported.get(row.line().externalId());
            if (seen.containsKey(row.transactionHash())) {
                alreadySynced++;
                skipped++;
            } else if (recorded != null) {
                already.add(new BankFeedStore.Seen(row.transactionHash(), recorded));
                skipped++;
            } else {
                fresh.add(row);
            }
        }
        // The reasons behind the counts, at DEBUG (docs/features/logs.md rule 8): counts only.
        log.debug(
                "bank sync link rows linkId={} inWindow={} alreadySynced={} alreadyImported={}"
                        + " stillWaitingForAnswer={} new={}",
                link.id(),
                wanted.size(),
                alreadySynced,
                skipped - alreadySynced,
                stillHeld,
                fresh.size());
        feed.remember(householdId, link.providerAccountHash(), already, false);

        Map<Integer, UUID> resembling = resembling(account, fresh, claimed);
        List<Row> written = new ArrayList<>();
        for (int index = 0; index < fresh.size(); index++) {
            Row row = fresh.get(index);
            UUID candidate = resembling.get(index);
            if (candidate == null) {
                written.add(row);
                continue;
            }
            BankRowWriter.Line line = row.line();
            matches.save(
                    PendingMatch.hold(
                            householdId,
                            link.id(),
                            row.transactionHash(),
                            line.externalId(),
                            line.date(),
                            line.amount(),
                            line.payee(),
                            line.note(),
                            candidate));
        }
        List<Transaction> saved =
                rows.write(account, written.stream().map(Row::line).toList(), true);
        saved.forEach(row -> collected.add(row.id()));
        List<BankFeedStore.Seen> remembered = new ArrayList<>(saved.size());
        for (int index = 0; index < saved.size(); index++) {
            remembered.add(
                    new BankFeedStore.Seen(
                            written.get(index).transactionHash(), saved.get(index).id()));
        }
        feed.remember(householdId, link.providerAccountHash(), remembered, true);
        return new SyncCounts(written.size(), skipped, resembling.size(), 0);
    }

    /**
     * Rows the bank sent dated before the sync-from (rule 8), that are not in the ledger already: a
     * count, so the account can say why nothing arrived. Not for an account opened with the bank's
     * balance, whose earlier rows that balance already counts (rule 6).
     */
    private int leftOut(BankAccountLink link, Account account, ProviderAccount bank) {
        if (link.cutoffAt().isPresent()) {
            return 0;
        }
        List<String> before = new ArrayList<>();
        for (ProviderTransaction row : bank.transactions()) {
            if (LocalDate.ofInstant(row.postedAt(), clock.getZone()).isBefore(link.syncFrom())) {
                before.add(BankKeys.transactionHash(row.id()));
            }
        }
        if (before.isEmpty()) {
            return 0;
        }
        int seen = feed.seen(account.householdId(), link.providerAccountHash(), before).size();
        return before.size() - seen;
    }

    /**
     * The link's pending rows become what the bank sent this time (rule 18d): one that posted is
     * gone, and arrives as a posted row; one the bank dropped is gone too. Kept outside the ledger:
     * nothing here moves a balance. A row already processed is never listed as pending again.
     */
    private void replacePending(BankAccountLink link, Account account, ProviderAccount bank) {
        UUID householdId = account.householdId();
        if (bank.pending().isEmpty()) {
            pending.clear(householdId, link.id());
            return;
        }
        List<String> hashes =
                bank.pending().stream().map(row -> BankKeys.transactionHash(row.id())).toList();
        Map<String, BankFeedStore.Seen> seen =
                feed.seen(householdId, link.providerAccountHash(), hashes);
        List<BankPendingStore.Row> rows = new ArrayList<>();
        for (int index = 0; index < hashes.size(); index++) {
            String hash = hashes.get(index);
            if (seen.containsKey(hash)) {
                continue;
            }
            ProviderTransaction row = bank.pending().get(index);
            LocalDate date = LocalDate.ofInstant(row.postedAt(), clock.getZone());
            BankRowWriter.Line line = line(account.id(), bank.id(), row, date);
            rows.add(
                    new BankPendingStore.Row(hash, date, line.amount(), line.payee(), line.note()));
        }
        pending.replace(householdId, link.id(), rows);
    }

    /** Posted on or after the sync-from date, and after the cutoff (rules 6, 8 and 18a). */
    private List<Row> wanted(BankAccountLink link, Account account, ProviderAccount bank) {
        List<Row> wanted = new ArrayList<>();
        Instant cutoff = link.cutoffAt().orElse(null);
        for (ProviderTransaction row : bank.transactions()) {
            LocalDate date = LocalDate.ofInstant(row.postedAt(), clock.getZone());
            if (date.isBefore(link.syncFrom())
                    || cutoff != null && !row.postedAt().isAfter(cutoff)) {
                continue;
            }
            wanted.add(
                    new Row(
                            BankKeys.transactionHash(row.id()),
                            line(account.id(), bank.id(), row, date)));
        }
        return wanted;
    }

    /** Payee and note, filled and normalised as file import rule 8 does. */
    private static BankRowWriter.Line line(
            UUID accountId, String bankAccountId, ProviderTransaction row, LocalDate date) {
        String payeeSource = row.payee().isBlank() ? row.description() : row.payee();
        String noteSource =
                row.memo().isBlank() ? row.payee().isBlank() ? "" : row.description() : row.memo();
        String payeeFull = ImportText.normalise(payeeSource);
        String noteFull = ImportText.normalise(noteSource);
        if (noteFull.toLowerCase(Locale.ROOT).equals(payeeFull.toLowerCase(Locale.ROOT))) {
            noteFull = "";
        }
        String payee = ImportText.cut(payeeFull, Payee.NAME_MAX_LENGTH);
        String note = ImportText.cut(noteFull, Transaction.NOTE_MAX_LENGTH);
        return new BankRowWriter.Line(
                date,
                row.amount().amount(),
                payee.isEmpty() ? null : payee,
                note.isEmpty() ? null : note,
                BankKeys.externalId(accountId, bankAccountId, row.id()));
    }

    /**
     * File import's tier 2: same account, equal amount, within 3 days, one to one (rule 22); then,
     * for the rows it left, a changed amount with a matching payee (rule 22a).
     */
    private Map<Integer, UUID> resembling(Account account, List<Row> fresh, Set<UUID> claimed) {
        if (fresh.isEmpty()) {
            return Map.of();
        }
        LocalDate from = fresh.getFirst().line().date();
        LocalDate to = from;
        List<NearestMatcher.Item> incoming = new ArrayList<>(fresh.size());
        for (int index = 0; index < fresh.size(); index++) {
            BankRowWriter.Line line = fresh.get(index).line();
            from = line.date().isBefore(from) ? line.date() : from;
            to = line.date().isAfter(to) ? line.date() : to;
            incoming.add(new NearestMatcher.Item(index, line.date(), line.amount()));
        }
        List<LedgerRow> candidates =
                ledger
                        .findInAccountBetween(
                                account.householdId(),
                                account.id(),
                                from.minusDays(WINDOW),
                                to.plusDays(WINDOW))
                        .stream()
                        .filter(row -> !claimed.contains(row.transactionId()))
                        .toList();
        List<NearestMatcher.Item> recorded = new ArrayList<>(candidates.size());
        for (int position = 0; position < candidates.size(); position++) {
            LedgerRow row = candidates.get(position);
            recorded.add(new NearestMatcher.Item(position, row.date(), row.amount()));
        }
        Map<Integer, UUID> matched = new HashMap<>();
        NearestMatcher.match(incoming, recorded, WINDOW)
                .forEach(
                        (row, candidate) ->
                                matched.put(row, candidates.get(candidate).transactionId()));
        // Rule 22a: what tier 2 left, asked about a recorded row whose amount differs.
        Set<UUID> taken = new HashSet<>(claimed);
        taken.addAll(matched.values());
        Map<Integer, BankRowWriter.Line> rest = new HashMap<>();
        for (int index = 0; index < fresh.size(); index++) {
            if (!matched.containsKey(index)) {
                rest.put(index, fresh.get(index).line());
            }
        }
        matched.putAll(changedAmounts.resembling(account, rest, taken));
        return matched;
    }
}
