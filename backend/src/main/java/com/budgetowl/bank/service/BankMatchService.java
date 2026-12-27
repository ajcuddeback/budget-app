package com.budgetowl.bank.service;

import com.budgetowl.account.domain.Account;
import com.budgetowl.account.persistence.AccountRepository;
import com.budgetowl.bank.domain.BankAccountLink;
import com.budgetowl.bank.domain.BankConnection;
import com.budgetowl.bank.domain.BankKeys;
import com.budgetowl.bank.domain.PendingMatch;
import com.budgetowl.bank.persistence.BankAccountLinkRepository;
import com.budgetowl.bank.persistence.BankFeedStore;
import com.budgetowl.bank.persistence.PendingMatchRepository;
import com.budgetowl.common.ConflictException;
import com.budgetowl.common.ErrorCode;
import com.budgetowl.common.HouseholdDay;
import com.budgetowl.common.InvalidRequestException;
import com.budgetowl.common.Money;
import com.budgetowl.common.NotFoundException;
import com.budgetowl.common.web.PageResponse;
import com.budgetowl.household.service.MembershipService;
import com.budgetowl.imports.persistence.ImportLedgerRepository;
import com.budgetowl.imports.persistence.ImportPayees;
import com.budgetowl.imports.persistence.LedgerDetail;
import com.budgetowl.imports.service.ImportAdopter;
import com.budgetowl.transaction.domain.Transaction;
import com.budgetowl.transaction.persistence.TransactionRepository;
import com.budgetowl.transaction.service.DuplicateCheckService;
import com.budgetowl.transaction.service.TransactionService;
import java.time.Clock;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * "Same one?" for a held bank row (rules 22 to 25), with file import's answers and adopt rules.
 *
 * <p>The recorded row a question is about was chosen when the row was held. It is checked again
 * whenever the question is read or answered: if it no longer qualifies, only New one and Skip are
 * left. The token a client sends back is a digest of what it was shown.
 */
@Service
public class BankMatchService {

    private static final Logger log = LoggerFactory.getLogger(BankMatchService.class);

    public enum Answer {
        SAME,
        NEW,
        SKIP
    }

    private final MembershipService memberships;
    private final PendingMatchRepository matches;
    private final BankAccountLinkRepository links;
    private final BankFeedStore feed;
    private final AccountRepository accounts;
    private final TransactionRepository transactions;
    private final ImportLedgerRepository ledger;
    private final ImportPayees payees;
    private final ImportAdopter adopter;
    private final BankRowWriter rows;
    private final BankRules rules;
    private final BankDateFollowers followers;
    private final ChangedAmountQuestions changedAmounts;
    private final TransactionService transactionService;
    private final Clock clock;

    public BankMatchService(
            MembershipService memberships,
            PendingMatchRepository matches,
            BankAccountLinkRepository links,
            BankFeedStore feed,
            AccountRepository accounts,
            TransactionRepository transactions,
            ImportLedgerRepository ledger,
            ImportPayees payees,
            ImportAdopter adopter,
            BankRowWriter rows,
            BankRules rules,
            BankDateFollowers followers,
            ChangedAmountQuestions changedAmounts,
            TransactionService transactionService,
            Clock clock) {
        this.followers = followers;
        this.changedAmounts = changedAmounts;
        this.transactionService = transactionService;
        this.clock = clock;
        this.memberships = memberships;
        this.matches = matches;
        this.links = links;
        this.feed = feed;
        this.accounts = accounts;
        this.transactions = transactions;
        this.ledger = ledger;
        this.payees = payees;
        this.adopter = adopter;
        this.rows = rows;
        this.rules = rules;
    }

    /**
     * How many "Same one?" questions {@link #list} has over every page ({@code totalElements}), by
     * the same predicate: "Needs you"'s summary (0.9.0). Any member.
     */
    @Transactional(readOnly = true)
    public long openCount(UUID actorId) {
        UUID householdId = memberships.requireMembership(actorId).household().id();
        return matches.countByHouseholdId(householdId);
    }

    /** Every open question, oldest row first. Any member, a viewer included. */
    @Transactional(readOnly = true)
    public BankViews.Questions list(UUID actorId, int page, int size) {
        UUID householdId = memberships.requireMembership(actorId).household().id();
        Page<PendingMatch> found = matches.findPage(householdId, PageResponse.request(page, size));
        List<BankViews.Question> questions = new ArrayList<>(found.getNumberOfElements());
        for (PendingMatch match : found.getContent()) {
            BankAccountLink link = requireLink(householdId, match.linkId());
            Account account = requireAccount(householdId, link.accountId());
            questions.add(question(match, link, account));
        }
        return new BankViews.Questions(
                questions,
                found.getNumber(),
                found.getSize(),
                found.getTotalElements(),
                found.getTotalPages());
    }

    /**
     * @return the ledger row that now stands for the bank's line, or null for Skip
     * @throws ConflictException {@code bank-match-stale} when what was shown has changed
     */
    @Transactional
    public UUID answer(UUID actorId, UUID matchId, Answer answer, String matchToken) {
        UUID householdId = memberships.requireWriteAccess(actorId).household().id();
        PendingMatch found = require(householdId, matchId);
        BankAccountLink link = requireLink(householdId, found.linkId());
        BankConnection connection = rules.lock(link.connectionId(), householdId);
        rules.requireConfigured();
        rules.requireStanding(connection);
        // Read again under the lock: an answer, a relink or an unlink may have got there first.
        PendingMatch match = require(householdId, matchId);
        if (match.resemblesTransactionId() != null) {
            followers.holdInvestment(householdId, match.resemblesTransactionId());
        }
        Account account =
                accounts.findByIdAndHouseholdIdForUpdate(link.accountId(), householdId)
                        .orElseThrow(() -> new NotFoundException("no such account"));
        UUID written = match.writtenTransactionId().orElse(null);
        // Both rows of a reverse question, in id order, then read what is asked under the locks.
        Stream.of(match.resemblesTransactionId(), written)
                .filter(Objects::nonNull)
                .sorted()
                .forEach(id -> transactions.findByIdAndHouseholdIdForUpdate(id, householdId));
        Transaction recorded =
                transactions
                        .findByIdAndHouseholdId(match.resemblesTransactionId(), householdId)
                        .orElse(null);
        BankViews.Question asked = question(match, link, account);
        if (!asked.matchToken().equals(matchToken)) {
            throw new ConflictException(
                    ErrorCode.BANK_MATCH_STALE, "the question changed since it was read");
        }
        if (written != null) {
            return answerAboutWritten(actorId, match, link, asked, answer, recorded, written);
        }
        UUID row = null;
        boolean wrote = false;
        switch (answer) {
            case SKIP -> {
                // Never written, never asked again.
            }
            case NEW -> {
                if (account.isArchived()) {
                    throw new ConflictException(
                            ErrorCode.ACCOUNT_ARCHIVED, "the account is archived");
                }
                row =
                        rows.write(
                                        account,
                                        List.of(
                                                new BankRowWriter.Line(
                                                        match.date(),
                                                        match.amount(),
                                                        match.payee(),
                                                        match.note(),
                                                        match.externalId())))
                                .getFirst()
                                .id();
                wrote = true;
            }
            case SAME -> row = adopt(householdId, match, asked, recorded);
        }
        remember(match, link, row, wrote);
        matches.delete(match);
        return row;
    }

    /**
     * The same three answers when the bank's row is already in the ledger. Each leaves the ledger
     * as it would be had the question been asked before the row was written: Same one leaves the
     * recorded row, adopting the bank's line; Skip leaves it without; New one keeps both.
     */
    private UUID answerAboutWritten(
            UUID actorId,
            PendingMatch match,
            BankAccountLink link,
            BankViews.Question asked,
            Answer answer,
            Transaction recorded,
            UUID written) {
        UUID householdId = match.householdId();
        if (answer == Answer.NEW) {
            remember(match, link, written, true);
            matches.delete(match);
            return written;
        }
        // Removing the bank's row is only offered while both rows are still what was asked about.
        if (asked.match() == null || answer == Answer.SAME && !asked.match().sameOffered()) {
            throw notOffered();
        }
        Transaction bankRow =
                transactions.findByIdAndHouseholdId(written, householdId).orElseThrow();
        // The question first: deleting its row would otherwise cascade it away underneath us.
        matches.delete(match);
        transactions.delete(bankRow);
        UUID row = answer == Answer.SAME ? adopt(householdId, match, asked, recorded) : null;
        remember(match, link, row, false);
        // Last, so it only says what happened.
        log.info(
                "bank question answered householdId={} matchId={} answer={}"
                        + " removedTransactionId={} byUserId={}",
                householdId,
                match.id(),
                answer,
                written,
                actorId);
        return row;
    }

    private void remember(PendingMatch match, BankAccountLink link, UUID row, boolean wrote) {
        feed.answered(
                match.householdId(),
                link.providerAccountHash(),
                new BankFeedStore.Seen(match.providerTxnHash(), row),
                wrote);
    }

    private static InvalidRequestException notOffered() {
        return new InvalidRequestException(
                ErrorCode.VALIDATION_FAILED,
                "that answer is not offered for this row",
                Map.of("field", "answer"));
    }

    private UUID adopt(
            UUID householdId, PendingMatch match, BankViews.Question asked, Transaction recorded) {
        if (asked.match() == null || !asked.match().sameOffered() || recorded == null) {
            throw notOffered();
        }
        UUID payee = null;
        if (asked.match().adoptsPayee()) {
            payee = payees.getOrCreate(householdId, List.of(match.payee())).get(match.payee());
        }
        LedgerDetail now = ledger.details(householdId, List.of(recorded.id())).getFirst();
        if (asked.match().adoptsAmount()) {
            // Rule 22a: the bank's amount, as an edit would set it; an envelope entry follows.
            transactionService.takeBankAmount(
                    householdId, recorded, Money.of(match.amount(), asked.amount().currency()));
        }
        LocalDate date = asked.match().adoptsDate() ? match.date() : recorded.date();
        LocalDate recordedOn = recorded.date();
        if (!date.equals(recorded.date())) {
            // Whatever the plan says was paid by this row moves to the bank's day with it.
            followers.follow(householdId, recorded.id(), date);
        }
        if (adopter.take(recorded, now, match.externalId(), date, payee) == null) {
            throw new ConflictException(
                    ErrorCode.BANK_MATCH_STALE, "that row already has a bank identity");
        }
        if (!recorded.date().equals(recordedOn)) {
            followers.followMoved(householdId, recorded);
        }
        return recorded.id();
    }

    private BankViews.Question question(PendingMatch match, BankAccountLink link, Account account) {
        UUID householdId = match.householdId();
        UUID written = match.writtenTransactionId().orElse(null);
        Transaction bankRow =
                written == null
                        ? null
                        : transactions.findByIdAndHouseholdId(written, householdId).orElse(null);
        // A reverse question offers to remove the bank's row, so it is only about the row it was
        // raised for while that row is still what was shown and nothing uses it.
        BankViews.Candidate candidate =
                written == null || unchanged(match, account, bankRow)
                        ? candidate(match, account)
                        : null;
        String token =
                BankKeys.sha256(
                        match.id().toString(),
                        account.id().toString(),
                        bankRow == null
                                ? "held"
                                : bankRow.date() + "|" + bankRow.amount().toPlainString(),
                        candidate == null
                                ? "none"
                                : candidate.transactionId()
                                        + "|"
                                        + candidate.date()
                                        + "|"
                                        + candidate.amount().amount().toPlainString()
                                        + "|"
                                        + candidate.sameOffered()
                                        + candidate.adoptsDate()
                                        + candidate.adoptsPayee()
                                        // Only a changed amount adds to it, so the token of an
                                        // exact match is the one it was before rule 22a.
                                        + (candidate.amount().amount().compareTo(match.amount())
                                                        == 0
                                                ? ""
                                                : "|amount|"
                                                        + candidate.adoptsAmount()
                                                        + candidate.amountHeldBy()),
                        householdId.toString());
        return new BankViews.Question(
                match.id(),
                link.connectionId(),
                link.id(),
                account.id(),
                account.name(),
                match.date(),
                Money.of(match.amount(), account.currency()),
                match.payee(),
                match.note(),
                candidate,
                written,
                token,
                match.createdAt());
    }

    private boolean unchanged(PendingMatch match, Account account, Transaction bankRow) {
        return bankRow != null
                && bankRow.accountId().equals(account.id())
                && bankRow.amount().compareTo(match.amount()) == 0
                && bankRow.date().equals(match.date())
                && bankRow.externalId().filter(match.externalId()::equals).isPresent()
                && feed.unused(
                        match.householdId(), bankRow.id(), account.currency().getCurrencyCode());
    }

    private BankViews.Candidate candidate(PendingMatch match, Account account) {
        UUID householdId = match.householdId();
        Transaction row =
                transactions
                        .findByIdAndHouseholdId(match.resemblesTransactionId(), householdId)
                        .orElse(null);
        if (row == null || !row.accountId().equals(account.id()) || row.isBalanceCorrection()) {
            return null;
        }
        boolean sameAmount = row.amount().compareTo(match.amount()) == 0;
        boolean tierTwo =
                sameAmount
                        && Math.abs(ChronoUnit.DAYS.between(row.date(), match.date()))
                                <= DuplicateCheckService.WINDOW_DAYS;
        LedgerDetail detail = ledger.details(householdId, List.of(row.id())).getFirst();
        String heldBy = null;
        if (!tierTwo) {
            // Rule 22a, read as the rows are now: still close, the payee still matching, and
            // still a row of the household's own with no bank line.
            if (!detail.sameOffered()
                    || !changedAmounts.stillClose(
                            householdId,
                            account.id(),
                            match.date(),
                            match.amount(),
                            match.payee(),
                            row.date(),
                            row.amount(),
                            detail.payeeName())) {
                return null;
            }
            heldBy = sameAmount ? null : changedAmounts.amountHeldBy(householdId, row.id());
        }
        boolean adoptsAmount = !sameAmount && heldBy == null;
        return new BankViews.Candidate(
                row.id(),
                row.date(),
                Money.of(row.amount(), account.currency()),
                detail.payeeName(),
                // A day that has not come yet is no day for money to have moved: neither the row
                // nor what it paid takes it.
                detail.dateAdoptable()
                        && !match.date().isAfter(HouseholdDay.latestToday(clock.instant())),
                detail.payeeId() == null
                        && detail.transferGroupId() == null
                        && match.payee() != null,
                detail.sameOffered() && heldBy == null,
                adoptsAmount,
                heldBy);
    }

    private PendingMatch require(UUID householdId, UUID matchId) {
        return matches.findByIdAndHouseholdId(matchId, householdId)
                .orElseThrow(() -> new NotFoundException("no such question"));
    }

    private BankAccountLink requireLink(UUID householdId, UUID linkId) {
        return links.findByIdAndHouseholdId(linkId, householdId)
                .orElseThrow(() -> new NotFoundException("no such question"));
    }

    private Account requireAccount(UUID householdId, UUID accountId) {
        return accounts.findByIdAndHouseholdId(accountId, householdId)
                .orElseThrow(() -> new NotFoundException("no such account"));
    }
}
