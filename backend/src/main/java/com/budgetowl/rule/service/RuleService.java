package com.budgetowl.rule.service;

import com.budgetowl.account.persistence.AccountRepository;
import com.budgetowl.category.domain.Category;
import com.budgetowl.category.persistence.CategoryRepository;
import com.budgetowl.checkin.domain.PayeeRule;
import com.budgetowl.checkin.domain.RuleMatchKind;
import com.budgetowl.checkin.persistence.PayeeRuleRepository;
import com.budgetowl.common.ConflictException;
import com.budgetowl.common.ErrorCode;
import com.budgetowl.common.InvalidRequestException;
import com.budgetowl.common.NotFoundException;
import com.budgetowl.household.domain.HouseholdMember;
import com.budgetowl.household.service.MembershipService;
import com.budgetowl.imports.persistence.ImportPayees;
import com.budgetowl.investmove.service.InvestmentMoveService;
import com.budgetowl.rule.domain.RuleMatcher;
import com.budgetowl.rule.domain.RuleMatcher.Candidate;
import com.budgetowl.rule.persistence.RuleLedger;
import com.budgetowl.rule.persistence.RuleLedger.CategoryName;
import com.budgetowl.rule.persistence.RuleLedger.PastRow;
import com.budgetowl.rule.persistence.RuleLedger.Run;
import com.budgetowl.rule.persistence.RuleLedger.RunRow;
import com.budgetowl.rule.service.RuleBook.Book;
import com.budgetowl.rule.service.RuleViews.ApplyPreview;
import com.budgetowl.rule.service.RuleViews.PastRowView;
import com.budgetowl.rule.service.RuleViews.RuleView;
import com.budgetowl.rule.service.RuleViews.RunView;
import com.budgetowl.rule.service.RuleViews.UndoView;
import com.budgetowl.transaction.domain.Transaction;
import com.budgetowl.transaction.persistence.TransactionRepository;
import com.budgetowl.transaction.service.TransactionLocks;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Rules on the Rules screen: listed, created, edited, reordered and removed, and <em>Apply to past
 * rows</em> with its undo (docs/features/transaction-rules.md).
 *
 * <p>The role is checked before anything is looked up, so a {@code VIEWER} sending an unknown id
 * gets {@code 403} and learns nothing about which exist. Every id from a request is resolved
 * through the caller's household: another household's is {@code 404}.
 *
 * <p><b>A rule never moves money.</b> Apply to past rows changes only the category and payee of
 * rows that still need a category, and its undo puts back only rows still as it left them.
 */
@Service
public class RuleService {

    /** One list for the check-in's payee rules and the Rules screen's, with the old cap. */
    public static final int MAXIMUM_PER_HOUSEHOLD = 1_000;

    /** Rows one Apply to past rows files at most (rule 8). */
    public static final int APPLY_LIMIT = 2_000;

    /** Rows the preview lists. */
    static final int PREVIEW_ROWS = 20;

    /** Candidate rows read for one rule, so a preview's count is bounded too. */
    static final int SCAN_LIMIT = 10_000;

    /** The longest payee name, and so the longest text a rule matches or renames to. */
    static final int TEXT_MAX = 80;

    private static final Logger log = LoggerFactory.getLogger(RuleService.class);

    private final MembershipService memberships;
    private final PayeeRuleRepository rules;
    private final RuleBook book;
    private final RuleLedger ledger;
    private final CategoryRepository categories;
    private final AccountRepository accounts;
    private final TransactionRepository transactions;
    private final ImportPayees payees;
    private final InvestmentMoveService investmentMoves;

    public RuleService(
            MembershipService memberships,
            PayeeRuleRepository rules,
            RuleBook book,
            RuleLedger ledger,
            CategoryRepository categories,
            AccountRepository accounts,
            TransactionRepository transactions,
            ImportPayees payees,
            InvestmentMoveService investmentMoves) {
        this.investmentMoves = investmentMoves;
        this.memberships = memberships;
        this.rules = rules;
        this.book = book;
        this.ledger = ledger;
        this.categories = categories;
        this.accounts = accounts;
        this.transactions = transactions;
        this.payees = payees;
    }

    /**
     * What a rule matches and does, as a request states it. Text is checked here, after trimming.
     */
    public record RuleInput(
            RuleMatchKind matchKind,
            String matchText,
            UUID accountId,
            BigDecimal amountMin,
            BigDecimal amountMax,
            UUID categoryId,
            String renameTo,
            UUID investmentId) {

        /** The same terms, moving money to this investment (or to none). */
        public RuleInput withInvestment(UUID investment) {
            return new RuleInput(
                    matchKind,
                    matchText,
                    accountId,
                    amountMin,
                    amountMax,
                    categoryId,
                    renameTo,
                    investment);
        }

        @Override
        public String toString() {
            return "RuleInput[" + matchKind + "]";
        }
    }

    // ------------------------------------------------------------------------------- the list

    /** In order. A {@code VIEWER} may read. */
    @Transactional(readOnly = true)
    public List<RuleView> list(UUID actorId) {
        UUID householdId = memberships.requireMembership(actorId).household().id();
        return views(householdId, rules.findOrdered(householdId));
    }

    /**
     * A new rule, first in the order (rule 3).
     *
     * @throws ConflictException {@code rule-limit-reached} past the cap
     */
    @Transactional
    public RuleView create(UUID actorId, RuleInput input) {
        HouseholdMember membership = memberships.requireWriteAccess(actorId);
        UUID householdId = membership.household().id();
        PayeeRule.Terms terms = terms(householdId, input);
        if (rules.countByHouseholdId(householdId) >= MAXIMUM_PER_HOUSEHOLD) {
            throw new ConflictException(
                    ErrorCode.RULE_LIMIT_REACHED,
                    "a household is limited to " + MAXIMUM_PER_HOUSEHOLD + " rules");
        }
        PayeeRule rule = PayeeRule.matching(householdId, terms, top(householdId), actorId);
        PayeeRule saved = save(rule);
        log.info(
                "rule created householdId={} ruleId={} byUserId={}",
                householdId,
                saved.id(),
                actorId);
        return view(householdId, saved);
    }

    /**
     * Replaces every field. A payee rule whose match is still exactly its payee keeps following the
     * payee; any other match makes it a text rule.
     */
    @Transactional
    public RuleView replace(UUID actorId, UUID ruleId, RuleInput input, long expectedVersion) {
        return replace(actorId, ruleId, input, true, expectedVersion);
    }

    /**
     * As {@link #replace(UUID, UUID, RuleInput, long)}, for a body that may not name the
     * investment: a client a release behind keeps the rule's investment (rule 11), unless it files
     * the rule under a category, which a rule moving money cannot also do.
     *
     * @param investmentMentioned whether the body named {@code investmentId}, null included
     */
    @Transactional
    public RuleView replace(
            UUID actorId,
            UUID ruleId,
            RuleInput input,
            boolean investmentMentioned,
            long expectedVersion) {
        HouseholdMember membership = memberships.requireWriteAccess(actorId);
        UUID householdId = membership.household().id();
        PayeeRule rule = require(ruleId, householdId);
        if (rule.version() != expectedVersion) {
            throw new ConflictException(ErrorCode.STALE_VERSION, "the rule changed");
        }
        RuleInput effective =
                investmentMentioned
                        ? input
                        : input.withInvestment(
                                input.categoryId() == null ? rule.investmentAssetId() : null);
        PayeeRule.Terms terms =
                terms(
                        householdId,
                        effective,
                        investmentMentioned ? null : rule.investmentAssetId());
        boolean keepPayee = false;
        if (rule.payeeId() != null && terms.matchKind() == RuleMatchKind.EXACT) {
            String name =
                    ledger.payeeNames(householdId, Set.of(rule.payeeId())).get(rule.payeeId());
            keepPayee =
                    name != null
                            && RuleMatcher.fold(name).equals(RuleMatcher.fold(terms.matchText()));
        }
        rule.replace(terms, keepPayee, actorId);
        PayeeRule saved = save(rule);
        log.info(
                "rule replaced householdId={} ruleId={} byUserId={}", householdId, ruleId, actorId);
        return view(householdId, saved);
    }

    @Transactional
    public void delete(UUID actorId, UUID ruleId) {
        HouseholdMember membership = memberships.requireWriteAccess(actorId);
        UUID householdId = membership.household().id();
        rules.delete(require(ruleId, householdId));
        log.info("rule removed householdId={} ruleId={} byUserId={}", householdId, ruleId, actorId);
    }

    /**
     * The new order: every rule's id, once each. Anything else (one missing, one extra, a rule
     * added or removed since the list was read) is {@code 409 stale-version}.
     */
    @Transactional
    public List<RuleView> reorder(UUID actorId, List<UUID> ids) {
        HouseholdMember membership = memberships.requireWriteAccess(actorId);
        UUID householdId = membership.household().id();
        List<PayeeRule> current = rules.findOrdered(householdId);
        Map<UUID, PayeeRule> byId = new HashMap<>();
        current.forEach(rule -> byId.put(rule.id(), rule));
        if (ids.size() != current.size() || !byId.keySet().equals(new HashSet<>(ids))) {
            throw new ConflictException(
                    ErrorCode.STALE_VERSION, "the rules changed since the list was read");
        }
        List<PayeeRule> ordered = new ArrayList<>(ids.size());
        for (int position = 0; position < ids.size(); position++) {
            PayeeRule rule = byId.get(ids.get(position));
            if (rule.position() != position) {
                rule.moveTo(position);
                rule = rules.saveAndFlush(rule);
            }
            ordered.add(rule);
        }
        log.info(
                "rules reordered householdId={} count={} byUserId={}",
                householdId,
                ids.size(),
                actorId);
        return views(householdId, ordered);
    }

    // ------------------------------------------------------------------ apply to past rows

    /** How many past rows this rule would file, and up to twenty of them. Writes nothing. */
    @Transactional(readOnly = true)
    public ApplyPreview previewApply(UUID actorId, UUID ruleId) {
        HouseholdMember membership = memberships.requireWriteAccess(actorId);
        UUID householdId = membership.household().id();
        require(ruleId, householdId);
        List<PastRow> rows = applicable(householdId, ruleId);
        List<PastRowView> shown = new ArrayList<>();
        for (PastRow row : rows.subList(0, Math.min(PREVIEW_ROWS, rows.size()))) {
            shown.add(
                    new PastRowView(
                            row.id(),
                            row.accountId(),
                            row.date(),
                            RuleViews.plain(row.amount()),
                            row.payeeName()));
        }
        return new ApplyPreview(
                Math.min(rows.size(), APPLY_LIMIT), rows.size() > APPLY_LIMIT, APPLY_LIMIT, shown);
    }

    /**
     * Files the past rows this rule is the first to meet and that still need a category, newest
     * first, at most {@link #APPLY_LIMIT}. Each row is locked, in the app's one order, and checked
     * again under its lock: a row someone filed or moved in the meantime is left alone.
     *
     * @return the run, with how many rows it filed; a run that filed none is not recorded
     */
    @Transactional
    public RunView apply(UUID actorId, UUID ruleId) {
        HouseholdMember membership = memberships.requireWriteAccess(actorId);
        UUID householdId = membership.household().id();
        require(ruleId, householdId);
        Book loaded = book.load(householdId);
        Candidate rule = loaded.byId().get(ruleId);
        if (rule == null || !rule.acts()) {
            return new RunView(null, 0, Instant.now());
        }
        // The investment a rule moves money to is locked before any row (#161, ADR-0079).
        UUID investment = rule.investmentId();
        if (investment != null && !investmentMoves.holdForRule(householdId, investment)) {
            return new RunView(null, 0, Instant.now());
        }
        List<PastRow> found = applicable(householdId, ruleId, loaded);
        List<PastRow> chosen = found.subList(0, Math.min(APPLY_LIMIT, found.size()));
        UUID renamed = null;
        if (rule.renameTo() != null) {
            renamed =
                    payees.getOrCreate(householdId, List.of(rule.renameTo())).get(rule.renameTo());
        }
        // Every row locked first, in the app's one order (TransactionLocks, #149), then read again.
        List<UUID> ids = new ArrayList<>(chosen.size());
        chosen.forEach(row -> ids.add(row.id()));
        Set<UUID> held = TransactionLocks.lockInOrder(transactions, householdId, ids);
        List<RunRow> changed = new ArrayList<>();
        List<Transaction> toFile = new ArrayList<>();
        for (PastRow row : chosen) {
            Optional<Transaction> locked =
                    held.contains(row.id())
                            ? transactions.findByIdAndHouseholdId(row.id(), householdId)
                            : Optional.empty();
            if (locked.isEmpty() || !stillNeedsACategory(householdId, locked.get(), row)) {
                continue;
            }
            Transaction transaction = locked.get();
            boolean file = investment != null;
            if (file && !investmentMoves.fileableByRule(householdId, investment, transaction)) {
                continue;
            }
            UUID previousPayee = transaction.payeeId().orElse(null);
            UUID setCategory = null;
            UUID setPayee = null;
            if (rule.categoryId() != null) {
                transaction.fileUnder(rule.categoryId());
                setCategory = rule.categoryId();
            }
            if (renamed != null && !renamed.equals(previousPayee)) {
                transaction.payTo(renamed);
                setPayee = renamed;
            }
            if (setCategory == null && setPayee == null && !file) {
                continue;
            }
            if (setCategory != null || setPayee != null) {
                transactions.saveAndFlush(transaction);
            }
            changed.add(new RunRow(transaction.id(), previousPayee, setCategory, setPayee));
            if (file) {
                toFile.add(transaction);
            }
        }
        if (changed.isEmpty()) {
            return new RunView(null, 0, Instant.now());
        }
        UUID runId = UUID.randomUUID();
        ledger.recordRun(householdId, runId, ruleId, actorId, changed);
        // After the run, which each move names so the run's undo can take it back.
        for (Transaction transaction : toFile) {
            investmentMoves.fileByRule(householdId, investment, transaction, runId, true);
        }
        log.info(
                "rule applied to past rows householdId={} ruleId={} runId={} filed={} byUserId={}",
                householdId,
                ruleId,
                runId,
                changed.size(),
                actorId);
        return new RunView(runId, changed.size(), Instant.now());
    }

    /**
     * Puts back each row the run changed, if it is still as the run left it. A row changed since is
     * left alone and counted.
     *
     * @throws ConflictException {@code conflict} when the run was already undone
     */
    @Transactional
    public UndoView undo(UUID actorId, UUID runId) {
        HouseholdMember membership = memberships.requireWriteAccess(actorId);
        UUID householdId = membership.household().id();
        Run run =
                ledger.runForUpdate(householdId, runId)
                        .orElseThrow(() -> new NotFoundException("no such run"));
        if (run.undoneAt() != null) {
            throw new ConflictException(ErrorCode.CONFLICT, "the run was already undone");
        }
        // The moves it filed first: their investments are locked before any row (#161).
        investmentMoves.undoRuleRun(householdId, runId);
        int restored = 0;
        int leftAlone = 0;
        List<RunRow> runRows = ledger.runRows(householdId, runId);
        List<UUID> ids = new ArrayList<>(runRows.size());
        runRows.forEach(row -> ids.add(row.transactionId()));
        Set<UUID> held = TransactionLocks.lockInOrder(transactions, householdId, ids);
        for (RunRow row : runRows) {
            Optional<Transaction> locked =
                    held.contains(row.transactionId())
                            ? transactions.findByIdAndHouseholdId(row.transactionId(), householdId)
                            : Optional.empty();
            if (locked.isEmpty()) {
                continue;
            }
            Transaction transaction = locked.get();
            boolean categoryAsLeft =
                    row.setCategoryId() == null
                            || Objects.equals(
                                    transaction.categoryId().orElse(null), row.setCategoryId());
            boolean payeeAsLeft =
                    row.setPayeeId() == null
                            || Objects.equals(transaction.payeeId().orElse(null), row.setPayeeId());
            // As Apply checks: a row that has since joined a transfer, a card payment or an
            // envelope, or become a balance correction, is someone else's now.
            if (!categoryAsLeft
                    || !payeeAsLeft
                    || transaction.isTransfer()
                    || transaction.cardPaymentGroupId().isPresent()
                    || transaction.isBalanceCorrection()
                    || ledger.filedInAnEnvelope(householdId, transaction.id())) {
                leftAlone++;
                continue;
            }
            if (row.setCategoryId() != null) {
                transaction.fileUnder(null);
            }
            if (row.setPayeeId() != null) {
                transaction.payTo(row.previousPayeeId());
            }
            transactions.saveAndFlush(transaction);
            restored++;
        }
        ledger.markUndone(householdId, runId);
        log.info(
                "rule run undone householdId={} runId={} restored={} leftAlone={} byUserId={}",
                householdId,
                runId,
                restored,
                leftAlone,
                actorId);
        return new UndoView(restored, leftAlone);
    }

    // ------------------------------------------------------------------------------ internals

    private List<PastRow> applicable(UUID householdId, UUID ruleId) {
        return applicable(householdId, ruleId, book.load(householdId));
    }

    /** Rows that still need a category and whose first rule is this one, newest first. */
    private List<PastRow> applicable(UUID householdId, UUID ruleId, Book loaded) {
        Candidate rule = loaded.byId().get(ruleId);
        if (rule == null || !rule.acts()) {
            return List.of();
        }
        List<PastRow> found = new ArrayList<>();
        for (PastRow row :
                ledger.needingACategory(
                        householdId,
                        rule.kind(),
                        rule.text(),
                        rule.accountId(),
                        rule.amountMin(),
                        rule.amountMax(),
                        SCAN_LIMIT)) {
            Optional<Candidate> first =
                    loaded.first(row.payeeName(), row.accountId(), row.amount());
            if (first.isPresent() && first.get().id().equals(ruleId)) {
                found.add(row);
            }
        }
        return found;
    }

    /** Checked again under the row's lock: nobody has filed, paired or changed it since. */
    private boolean stillNeedsACategory(UUID householdId, Transaction row, PastRow seen) {
        return row.categoryId().isEmpty()
                && !row.isTransfer()
                && row.cardPaymentGroupId().isEmpty()
                && !row.isBalanceCorrection()
                && Objects.equals(row.payeeId().orElse(null), seen.payeeId())
                && row.accountId().equals(seen.accountId())
                && row.amount().compareTo(seen.amount()) == 0
                && !ledger.filedInAnEnvelope(householdId, row.id())
                && !ledger.split(householdId, row.id())
                && !investmentMoves.isFiled(householdId, row.id());
    }

    private PayeeRule require(UUID ruleId, UUID householdId) {
        return rules.findByIdAndHouseholdId(ruleId, householdId)
                .orElseThrow(() -> new NotFoundException("no such rule"));
    }

    private int top(UUID householdId) {
        Integer top = rules.topPosition(householdId);
        return top == null ? 0 : top - 1;
    }

    private PayeeRule save(PayeeRule rule) {
        try {
            return rules.saveAndFlush(rule);
        } catch (DataIntegrityViolationException violation) {
            // Never logged with its message: a constraint's DETAIL carries the row.
            throw new ConflictException(ErrorCode.CONFLICT, "a rule was written a moment ago");
        }
    }

    /** Checks a request's fields against the household and the limits the database also holds. */
    private PayeeRule.Terms terms(UUID householdId, RuleInput input) {
        return terms(householdId, input, null);
    }

    /**
     * @param held the investment the rule already moves money to, kept for a client that did not
     *     name it: not checked again, so a sold investment does not stop an older client's edit
     */
    private PayeeRule.Terms terms(UUID householdId, RuleInput input, UUID held) {
        if (input.matchKind() == null) {
            throw invalid("matchKind", "is required");
        }
        String text = text(input.matchText(), "matchText");
        if (text == null) {
            throw invalid("matchText", "is required");
        }
        String rename = text(input.renameTo(), "renameTo");
        if (input.accountId() != null
                && accounts.findByIdAndHouseholdId(input.accountId(), householdId).isEmpty()) {
            throw new NotFoundException("no such account");
        }
        if (input.amountMin() != null
                && input.amountMax() != null
                && input.amountMin().compareTo(input.amountMax()) > 0) {
            throw invalid("amountMax", "must not be below amountMin");
        }
        if (input.categoryId() != null) {
            Category category =
                    categories
                            .findByIdAndHouseholdId(input.categoryId(), householdId)
                            .orElseThrow(() -> new NotFoundException("no such category"));
            if (category.isArchived()) {
                throw invalid("categoryId", "an archived category takes no new rules");
            }
        }
        if (input.investmentId() != null) {
            // Money moved to an investment is not spending, so it takes no category (#161).
            if (input.categoryId() != null) {
                throw invalid(
                        "investmentId",
                        "a rule moves money to an investment or files under a category, not both");
            }
            if (!input.investmentId().equals(held)
                    && !ledger.isInvestment(householdId, input.investmentId())) {
                throw new NotFoundException("no such investment");
            }
        }
        if (input.categoryId() == null && rename == null && input.investmentId() == null) {
            throw invalid("categoryId", "a rule files under a category, renames, or both");
        }
        return new PayeeRule.Terms(
                input.matchKind(),
                text,
                input.accountId(),
                input.amountMin(),
                input.amountMax(),
                input.categoryId(),
                rename,
                input.investmentId());
    }

    /** Trimmed; null when blank; refused past {@link #TEXT_MAX} code points. */
    private static String text(String value, String field) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String trimmed = value.strip();
        if (trimmed.codePointCount(0, trimmed.length()) > TEXT_MAX) {
            throw invalid(field, "must be at most " + TEXT_MAX + " characters");
        }
        return trimmed;
    }

    private static InvalidRequestException invalid(String field, String detail) {
        return new InvalidRequestException(
                ErrorCode.VALIDATION_FAILED, detail, Map.of("field", field));
    }

    private RuleView view(UUID householdId, PayeeRule rule) {
        return views(householdId, List.of(rule)).getFirst();
    }

    private List<RuleView> views(UUID householdId, List<PayeeRule> found) {
        if (found.isEmpty()) {
            return List.of();
        }
        Set<UUID> payeeIds = new HashSet<>();
        for (PayeeRule rule : found) {
            if (rule.payeeId() != null) {
                payeeIds.add(rule.payeeId());
            }
        }
        Map<UUID, String> payeeNames = ledger.payeeNames(householdId, payeeIds);
        Map<UUID, CategoryName> categoryNames = ledger.categories(householdId);
        Map<UUID, String> accountNames = ledger.accountNames(householdId);
        Map<UUID, Run> runs = ledger.latestRuns(householdId);
        Map<UUID, String> investmentNames = ledger.investmentNames(householdId);
        List<RuleView> views = new ArrayList<>(found.size());
        for (PayeeRule rule : found) {
            CategoryName category =
                    rule.categoryId() == null ? null : categoryNames.get(rule.categoryId());
            Run run = runs.get(rule.id());
            boolean followsPayee = rule.matchKind() == null;
            views.add(
                    new RuleView(
                            rule.id(),
                            rule.position(),
                            followsPayee ? RuleMatchKind.EXACT : rule.matchKind(),
                            followsPayee ? payeeNames.get(rule.payeeId()) : rule.matchText(),
                            rule.payeeId(),
                            rule.accountId(),
                            rule.accountId() == null ? null : accountNames.get(rule.accountId()),
                            RuleViews.plain(rule.amountMin()),
                            RuleViews.plain(rule.amountMax()),
                            rule.categoryId(),
                            category == null ? null : category.name(),
                            category != null && category.archived(),
                            rule.renameTo(),
                            run == null
                                    ? null
                                    : new RunView(run.id(), run.filed(), run.createdAt()),
                            rule.version(),
                            rule.investmentAssetId(),
                            rule.investmentAssetId() == null
                                    ? null
                                    : investmentNames.get(rule.investmentAssetId())));
        }
        return views;
    }
}
