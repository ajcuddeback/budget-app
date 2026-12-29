package com.budgetowl.billmatch.service;

import com.budgetowl.account.domain.Account;
import com.budgetowl.account.persistence.AccountRepository;
import com.budgetowl.bill.domain.Bill;
import com.budgetowl.bill.persistence.BillRepository;
import com.budgetowl.billmatch.domain.BillStatementName;
import com.budgetowl.billmatch.persistence.BillMatchLedger;
import com.budgetowl.billmatch.persistence.BillStatementNameRepository;
import com.budgetowl.checkin.domain.ChargeRule;
import com.budgetowl.checkin.domain.RuleMatchKind;
import com.budgetowl.checkin.persistence.ChargeRuleRepository;
import com.budgetowl.common.ConflictException;
import com.budgetowl.common.ErrorCode;
import com.budgetowl.common.InvalidRequestException;
import com.budgetowl.common.NotFoundException;
import com.budgetowl.household.domain.Household;
import com.budgetowl.household.domain.HouseholdMember;
import com.budgetowl.household.service.MembershipService;
import com.budgetowl.payee.persistence.PayeeRepository;
import com.budgetowl.rule.domain.RuleMatcher;
import com.budgetowl.rule.domain.RuleMatcher.Candidate;
import com.budgetowl.transaction.persistence.TransactionRepository;
import com.budgetowl.transaction.service.TransactionLocks;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * A bill's statement names (ADR-0083, docs/features/bills-and-income.md, "How it shows on your
 * statement"): listing, replacing, adding one from a row, the form's preview, and the copy each
 * charge rule keeps of itself.
 *
 * <p>Every method names the household from the caller's membership; a bill, account or row id from
 * a request is a lookup key, and another household's is a {@code 404}. Writes need {@code OWNER} or
 * {@code MEMBER}, checked before any lookup.
 */
@Service
public class StatementNameService {

    private static final Logger log = LoggerFactory.getLogger(StatementNameService.class);

    /** How far back the form's preview looks, and how many rows it reads and shows. */
    static final int PREVIEW_DAYS = 120;

    static final int PREVIEW_READ = 2_000;

    static final int PREVIEW_SHOWN = 5;

    /** One statement name as a request gives it; {@code kind} null means contains. */
    public record NameInput(RuleMatchKind kind, String text, UUID accountId) {

        @Override
        public String toString() {
            return "NameInput[" + kind + "]";
        }
    }

    /** One statement name, as the clients show it. */
    public record NameView(
            UUID id,
            RuleMatchKind matchKind,
            String matchText,
            UUID accountId,
            String accountName) {

        @Override
        public String toString() {
            return "NameView[" + id + "]";
        }
    }

    /** One row the preview shows. {@code amount} is its size. */
    public record PreviewRow(
            UUID transactionId,
            LocalDate date,
            java.math.BigDecimal amount,
            String payeeName,
            String accountName) {

        @Override
        public String toString() {
            return "PreviewRow[" + transactionId + "]";
        }
    }

    /** What the form's preview shows: the first few rows it matches, and how many in all. */
    public record Preview(List<PreviewRow> rows, int matched) {}

    private final MembershipService memberships;
    private final BillStatementNameRepository names;
    private final BillRepository bills;
    private final AccountRepository accounts;
    private final ChargeRuleRepository chargeRules;
    private final PayeeRepository payees;
    private final BillMatchLedger ledger;
    private final TransactionRepository transactions;
    private final BillMatchDecider decider;
    private final Clock clock;

    public StatementNameService(
            MembershipService memberships,
            BillStatementNameRepository names,
            BillRepository bills,
            AccountRepository accounts,
            ChargeRuleRepository chargeRules,
            PayeeRepository payees,
            BillMatchLedger ledger,
            TransactionRepository transactions,
            BillMatchDecider decider,
            Clock clock) {
        this.memberships = memberships;
        this.names = names;
        this.bills = bills;
        this.accounts = accounts;
        this.chargeRules = chargeRules;
        this.payees = payees;
        this.ledger = ledger;
        this.transactions = transactions;
        this.decider = decider;
        this.clock = clock;
    }

    /** Any member. */
    @Transactional(readOnly = true)
    public List<NameView> list(UUID actorId, UUID billId) {
        UUID householdId = memberships.requireMembership(actorId).household().id();
        requireBill(billId, householdId);
        return views(householdId, names.findForBill(householdId, billId));
    }

    /**
     * Replaces the bill's names with these. A name that stays (same kind, text and account) keeps
     * its id and its charge rule; a copied one removed takes its charge rule with it.
     *
     * @throws NotFoundException for a bill or account not this household's
     * @throws InvalidRequestException {@code validation-failed}: more than ten, or a bad text
     * @throws ConflictException {@code statement-name-limit-reached} past the household's cap
     */
    @Transactional
    public List<NameView> replace(UUID actorId, UUID billId, List<NameInput> inputs) {
        HouseholdMember member = memberships.requireWriteAccess(actorId);
        UUID householdId = member.household().id();
        // Locked, so two forms saved at once replace one after the other.
        bills.findByIdAndHouseholdIdForUpdate(billId, householdId)
                .orElseThrow(() -> new NotFoundException("no such bill"));
        if (inputs.size() > BillStatementName.MAXIMUM_PER_BILL) {
            throw invalid("names", "a bill has at most " + BillStatementName.MAXIMUM_PER_BILL);
        }
        List<Terms> wanted = new ArrayList<>();
        for (NameInput input : inputs) {
            Terms terms = terms(householdId, input);
            if (!wanted.contains(terms)) {
                wanted.add(terms);
            }
        }
        List<BillStatementName> existing = names.findForBill(householdId, billId);
        List<Terms> kept = new ArrayList<>();
        for (BillStatementName name : existing) {
            Terms terms = Terms.of(name);
            if (wanted.contains(terms) && !kept.contains(terms)) {
                kept.add(terms);
                continue;
            }
            remove(householdId, name);
        }
        long count = names.countByHouseholdId(householdId);
        for (Terms terms : wanted) {
            if (kept.contains(terms)) {
                continue;
            }
            if (count >= BillStatementName.MAXIMUM_PER_HOUSEHOLD) {
                throw limitReached();
            }
            save(
                    BillStatementName.of(
                            householdId,
                            billId,
                            terms.kind(),
                            terms.text(),
                            terms.accountId(),
                            actorId));
            count++;
        }
        log.info(
                "bill statement names replaced householdId={} billId={} count={} byUserId={}",
                householdId,
                billId,
                wanted.size(),
                actorId);
        return views(householdId, names.findForBill(householdId, billId));
    }

    /**
     * Changes one name and nothing else of the bill's (the Rules page, #196). A changed name is a
     * plain one from then on, as the bill form makes it: a copy a charge rule kept goes, and takes
     * that charge rule with it. A change to what another of the bill's names already says folds
     * into that one.
     *
     * @throws com.budgetowl.common.ForbiddenException for a {@code VIEWER}, before any lookup
     * @throws NotFoundException for a bill, name or account not this household's
     * @throws InvalidRequestException {@code validation-failed} for a bad text
     */
    @Transactional
    public NameView edit(UUID actorId, UUID billId, UUID nameId, NameInput input) {
        HouseholdMember member = memberships.requireWriteAccess(actorId);
        UUID householdId = member.household().id();
        List<BillStatementName> existing = lockedNames(householdId, billId);
        BillStatementName name = one(existing, nameId);
        Terms terms = terms(householdId, input);
        if (Terms.of(name).equals(terms)) {
            return views(householdId, List.of(name)).getFirst();
        }
        BillStatementName same =
                existing.stream()
                        .filter(each -> !each.id().equals(nameId))
                        .filter(each -> Terms.of(each).equals(terms))
                        .findFirst()
                        .orElse(null);
        remove(householdId, name);
        BillStatementName kept =
                same != null
                        ? same
                        : save(
                                BillStatementName.of(
                                        householdId,
                                        billId,
                                        terms.kind(),
                                        terms.text(),
                                        terms.accountId(),
                                        actorId));
        log.info(
                "bill statement name changed householdId={} billId={} nameId={} nowId={}"
                        + " byUserId={}",
                householdId,
                billId,
                nameId,
                kept.id(),
                actorId);
        return views(householdId, List.of(kept)).getFirst();
    }

    /**
     * Removes one name and nothing else of the bill's (the Rules page, #196). A copy a charge rule
     * kept takes that charge rule with it, as removing it in the bill form does.
     *
     * @throws com.budgetowl.common.ForbiddenException for a {@code VIEWER}, before any lookup
     * @throws NotFoundException for a bill or name not this household's
     */
    @Transactional
    public void delete(UUID actorId, UUID billId, UUID nameId) {
        HouseholdMember member = memberships.requireWriteAccess(actorId);
        UUID householdId = member.household().id();
        BillStatementName name = one(lockedNames(householdId, billId), nameId);
        remove(householdId, name);
        log.info(
                "bill statement name removed householdId={} billId={} nameId={} byUserId={}",
                householdId,
                billId,
                nameId,
                actorId);
    }

    /** The bill's names, with the bill locked as {@link #replace} locks it. */
    private List<BillStatementName> lockedNames(UUID householdId, UUID billId) {
        bills.findByIdAndHouseholdIdForUpdate(billId, householdId)
                .orElseThrow(() -> new NotFoundException("no such bill"));
        return names.findForBill(householdId, billId);
    }

    private static BillStatementName one(List<BillStatementName> names, UUID nameId) {
        return names.stream()
                .filter(each -> each.id().equals(nameId))
                .findFirst()
                .orElseThrow(() -> new NotFoundException("no such statement name"));
    }

    /** What {@link #add} did: the name, and what was decided about the row it was made from. */
    public record Added(NameView name, BillMatchDecider.Result decided) {}

    /**
     * One more name ("Match to a bill" on a row). With {@code transactionId}, that row is then
     * decided at once, as a new row would be.
     *
     * @throws NotFoundException for a bill, account or row not this household's
     */
    @Transactional
    public Added add(UUID actorId, UUID billId, NameInput input, UUID transactionId) {
        HouseholdMember member = memberships.requireWriteAccess(actorId);
        Household household = member.household();
        UUID householdId = household.id();
        if (transactionId != null
                && !TransactionLocks.lockInOrder(transactions, householdId, List.of(transactionId))
                        .contains(transactionId)) {
            // The row first, as every attach takes it before the bill (bills-and-income.md).
            throw new NotFoundException("no such transaction");
        }
        requireBill(billId, householdId);
        Terms terms = terms(householdId, input);
        List<BillStatementName> existing = names.findForBill(householdId, billId);
        BillStatementName name =
                existing.stream()
                        .filter(each -> Terms.of(each).equals(terms))
                        .findFirst()
                        .orElse(null);
        if (name == null) {
            if (existing.size() >= BillStatementName.MAXIMUM_PER_BILL) {
                throw invalid(
                        "matchText", "a bill has at most " + BillStatementName.MAXIMUM_PER_BILL);
            }
            if (names.countByHouseholdId(householdId) >= BillStatementName.MAXIMUM_PER_HOUSEHOLD) {
                throw limitReached();
            }
            name =
                    save(
                            BillStatementName.of(
                                    householdId,
                                    billId,
                                    terms.kind(),
                                    terms.text(),
                                    terms.accountId(),
                                    actorId));
            log.info(
                    "bill statement name added householdId={} billId={} nameId={} byUserId={}",
                    householdId,
                    billId,
                    name.id(),
                    actorId);
        }
        BillMatchDecider.Result decided =
                transactionId == null
                        ? BillMatchDecider.Result.NONE
                        : decider.decide(
                                actorId,
                                household,
                                transactionId,
                                decider.names(householdId),
                                actorId);
        return new Added(views(householdId, List.of(name)).getFirst(), decided);
    }

    /**
     * Up to five money-out rows of the last 120 days this name matches, newest first, and how many
     * of those it matches. Any member; writes nothing.
     */
    @Transactional(readOnly = true)
    public Preview preview(UUID actorId, NameInput input) {
        Household household = memberships.requireMembership(actorId).household();
        Terms terms = terms(household.id(), input);
        RuleMatcher one =
                RuleMatcher.of(
                        List.of(
                                new Candidate(
                                        UUID.randomUUID(),
                                        terms.kind(),
                                        RuleMatcher.fold(terms.text()),
                                        terms.accountId(),
                                        null,
                                        null,
                                        null,
                                        null)));
        LocalDate from = LocalDate.now(clock).minusDays(PREVIEW_DAYS);
        List<PreviewRow> shown = new ArrayList<>();
        int matched = 0;
        for (BillMatchLedger.Row row :
                ledger.recentOutflows(
                        household.id(),
                        household.baseCurrency().getCurrencyCode(),
                        from,
                        PageRequest.of(0, PREVIEW_READ))) {
            if (one.first(row.payeeName(), row.accountId(), row.amount()).isPresent()) {
                matched++;
                if (shown.size() < PREVIEW_SHOWN) {
                    shown.add(
                            new PreviewRow(
                                    row.transactionId(),
                                    row.date(),
                                    row.amount().abs(),
                                    row.payeeName(),
                                    row.accountName()));
                }
            }
        }
        return new Preview(List.copyOf(shown), matched);
    }

    /**
     * A charge rule was written or moved to another bill: its copy is made, or follows it. Runs in
     * the rule's own transaction, with ids it has resolved through the household.
     */
    @Transactional
    public void copyChargeRule(UUID householdId, UUID chargeRuleId) {
        ChargeRule rule =
                chargeRules.findByIdAndHouseholdId(chargeRuleId, householdId).orElse(null);
        if (rule == null) {
            return;
        }
        BillStatementName copy = names.findCopyOf(householdId, chargeRuleId).orElse(null);
        if (copy != null) {
            if (!copy.billId().equals(rule.billId())) {
                keepForTheBillItLeaves(householdId, copy, rule.createdBy());
                // A plain twin the bill kept from an earlier move gives way to the copy.
                for (BillStatementName twin : names.findForBill(householdId, rule.billId())) {
                    if (sameName(twin, copy) && twin.chargeRuleId().isEmpty()) {
                        names.delete(twin);
                    }
                }
                copy.moveTo(rule.billId());
                save(copy);
            }
            return;
        }
        String payee =
                payees.findByIdAndHouseholdId(rule.payeeId(), householdId)
                        .map(found -> found.name().strip())
                        .orElse(null);
        if (payee == null
                || payee.isEmpty()
                || payee.codePointCount(0, payee.length()) > BillStatementName.TEXT_MAX
                || names.countByHouseholdId(householdId)
                        >= BillStatementName.MAXIMUM_PER_HOUSEHOLD) {
            return;
        }
        save(
                BillStatementName.copyOf(
                        householdId,
                        rule.billId(),
                        payee,
                        rule.accountId(),
                        rule.id(),
                        rule.createdBy()));
    }

    /**
     * One payee can bill two things to one card (0.8.2: Tesla Motors for a subscription and for
     * Full Self-Driving). A charge rule holds one bill per payee and account, so remembering the
     * payee for the second bill moves the rule; the first bill keeps the same name as a plain one,
     * so both are still found by name and the amount tells them apart ({@code
     * StatementMatch.decideAmong}). Before 0.8.2 the copy moved alone and the first bill silently
     * stopped matching. Skipped when the bill already has that name or is at its limit.
     */
    private void keepForTheBillItLeaves(UUID householdId, BillStatementName copy, UUID createdBy) {
        List<BillStatementName> left = names.findForBill(householdId, copy.billId());
        boolean already =
                left.stream()
                        .anyMatch(name -> !name.id().equals(copy.id()) && sameName(name, copy));
        if (already
                || left.size() >= BillStatementName.MAXIMUM_PER_BILL
                || names.countByHouseholdId(householdId)
                        >= BillStatementName.MAXIMUM_PER_HOUSEHOLD) {
            return;
        }
        save(
                BillStatementName.of(
                        householdId,
                        copy.billId(),
                        copy.matchKind(),
                        copy.matchText(),
                        copy.accountId().orElse(null),
                        createdBy));
    }

    private static boolean sameName(BillStatementName one, BillStatementName other) {
        return one.matchKind() == other.matchKind()
                && one.matchText().equalsIgnoreCase(other.matchText())
                && one.accountId().equals(other.accountId());
    }

    private void remove(UUID householdId, BillStatementName name) {
        UUID ruleId = name.chargeRuleId().orElse(null);
        // The copy first: the rule's delete would take it with it in the database
        // (fk_bill_statement_names_charge_rule, ON DELETE CASCADE), and a versioned delete of a
        // row already gone is a stale-state failure.
        names.delete(name);
        if (ruleId != null) {
            // The two are one link: removing the copy removes the rule.
            chargeRules.findByIdAndHouseholdId(ruleId, householdId).ifPresent(chargeRules::delete);
        }
    }

    private BillStatementName save(BillStatementName name) {
        try {
            return names.saveAndFlush(name);
        } catch (DataIntegrityViolationException violation) {
            // Never logged with its message: a constraint's DETAIL carries the row.
            throw new ConflictException(
                    ErrorCode.CONFLICT, "a statement name was written a moment ago");
        }
    }

    private Bill requireBill(UUID billId, UUID householdId) {
        return bills.findByIdAndHouseholdId(billId, householdId)
                .orElseThrow(() -> new NotFoundException("no such bill"));
    }

    /** Checked against the household and the limits the database also holds. */
    private Terms terms(UUID householdId, NameInput input) {
        String text = input.text() == null ? "" : input.text().strip();
        if (text.isEmpty()) {
            throw invalid("matchText", "is required");
        }
        if (text.codePointCount(0, text.length()) > BillStatementName.TEXT_MAX) {
            throw invalid(
                    "matchText", "must be at most " + BillStatementName.TEXT_MAX + " characters");
        }
        if (input.accountId() != null
                && accounts.findByIdAndHouseholdId(input.accountId(), householdId).isEmpty()) {
            throw new NotFoundException("no such account");
        }
        return new Terms(
                input.kind() == null ? RuleMatchKind.CONTAINS : input.kind(),
                text,
                input.accountId());
    }

    private List<NameView> views(UUID householdId, List<BillStatementName> found) {
        Set<UUID> accountIds = new HashSet<>();
        found.forEach(name -> name.accountId().ifPresent(accountIds::add));
        Map<UUID, String> accountNames = new HashMap<>();
        if (!accountIds.isEmpty()) {
            for (Account account : accounts.findAllByHouseholdIdAndIdIn(householdId, accountIds)) {
                accountNames.put(account.id(), account.name());
            }
        }
        return found.stream()
                .map(
                        name ->
                                new NameView(
                                        name.id(),
                                        name.matchKind(),
                                        name.matchText(),
                                        name.accountId().orElse(null),
                                        name.accountId().map(accountNames::get).orElse(null)))
                .toList();
    }

    private static InvalidRequestException invalid(String field, String detail) {
        return new InvalidRequestException(
                ErrorCode.VALIDATION_FAILED, detail, Map.of("field", field));
    }

    private static ConflictException limitReached() {
        return new ConflictException(
                ErrorCode.STATEMENT_NAME_LIMIT_REACHED,
                "a household is limited to "
                        + BillStatementName.MAXIMUM_PER_HOUSEHOLD
                        + " statement names");
    }

    /** A name's meaning: two with the same kind, folded text and account are the same name. */
    private record Terms(RuleMatchKind kind, String text, UUID accountId) {

        static Terms of(BillStatementName name) {
            return new Terms(name.matchKind(), name.matchText(), name.accountId().orElse(null));
        }

        @Override
        public boolean equals(Object other) {
            return other instanceof Terms that
                    && kind == that.kind
                    && RuleMatcher.fold(text).equals(RuleMatcher.fold(that.text))
                    && Objects.equals(accountId, that.accountId);
        }

        @Override
        public int hashCode() {
            return Objects.hash(kind, RuleMatcher.fold(text), accountId);
        }

        @Override
        public String toString() {
            return "Terms[" + kind + "]";
        }
    }
}
