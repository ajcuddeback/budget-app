package com.budgetowl.envelope.service;

import com.budgetowl.account.domain.Account;
import com.budgetowl.account.persistence.AccountRepository;
import com.budgetowl.bill.domain.BillOccurrence;
import com.budgetowl.bill.persistence.BillOccurrenceRepository;
import com.budgetowl.category.domain.Category;
import com.budgetowl.category.persistence.CategoryRepository;
import com.budgetowl.common.AmountText;
import com.budgetowl.common.Change;
import com.budgetowl.common.ConflictException;
import com.budgetowl.common.ErrorCode;
import com.budgetowl.common.ForbiddenException;
import com.budgetowl.common.InvalidRequestException;
import com.budgetowl.common.Money;
import com.budgetowl.common.MonthTerm;
import com.budgetowl.common.NotFoundException;
import com.budgetowl.common.web.PageResponse;
import com.budgetowl.envelope.domain.Envelope;
import com.budgetowl.envelope.domain.EnvelopeEntry;
import com.budgetowl.envelope.domain.EnvelopeSeries;
import com.budgetowl.envelope.persistence.EnvelopeEntryRepository;
import com.budgetowl.envelope.persistence.EnvelopeRepository;
import com.budgetowl.envelope.persistence.EnvelopeSeriesRepository;
import com.budgetowl.envelope.persistence.EnvelopeSpent;
import com.budgetowl.household.domain.Household;
import com.budgetowl.household.domain.HouseholdMember;
import com.budgetowl.household.service.MembershipService;
import com.budgetowl.income.persistence.IncomeReceiptRepository;
import com.budgetowl.payee.domain.Payee;
import com.budgetowl.payee.persistence.PayeeRepository;
import com.budgetowl.payee.service.PayeeService;
import com.budgetowl.transaction.domain.Transaction;
import com.budgetowl.transaction.persistence.TransactionAccount;
import com.budgetowl.transaction.persistence.TransactionRepository;
import com.budgetowl.transaction.service.NewTransaction;
import com.budgetowl.transaction.service.PlannedSpending;
import com.budgetowl.transaction.service.RecordedTransactionGuard;
import com.budgetowl.transaction.service.TransactionService;
import com.budgetowl.transaction.service.TransactionSplits;
import com.budgetowl.transaction.service.TransactionView;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Currency;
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
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Envelopes: the amounts a household decided on, and what it has spent of them.
 *
 * <p>Scoping and roles work as everywhere else — membership resolved first, every repository call
 * given that household's id, a {@code VIEWER} never writes, another household's row a {@code 404}.
 * The database carries the same rule structurally: the envelope, category, payee and transaction
 * foreign keys are all composite on {@code (id, household_id)}.
 *
 * <p>Four rules are specific to this service:
 *
 * <ul>
 *   <li><b>{@code remaining} is computed here and stored nowhere.</b> It is the number a person
 *       acts on while still standing in the shop, and a stored copy is wrong the instant an entry
 *       lands. It goes negative when an envelope is overspent, and nothing clamps it.
 *   <li><b>An amount alone is a valid entry.</b> Payee and note are optional and the date defaults
 *       to today. This is the action somebody takes eighty times a month.
 *   <li><b>A transaction never files itself.</b> Attaching one is something a person does, and the
 *       resulting entry takes its figure from the transaction so the two cannot disagree.
 *   <li><b>One transaction, at most one entry, ever</b> (ADR-0031). Enforced by a unique index;
 *       this service turns the violation into a message naming the envelope that has it.
 *   <li><b>"Paid with" is one purchase in two places</b> (ADR-0045). The entry and the spending
 *       transaction it records are written in one save, their date, amount and payee are kept the
 *       same, and deleting either deletes both. Deleting the whole envelope leaves its
 *       transactions, as it always has: the money was spent.
 * </ul>
 *
 * <p><b>Nothing here logs an amount, a payee or a note.</b> Audit lines carry ids and counts.
 */
@Service
public class EnvelopeService {

    private static final Logger log = LoggerFactory.getLogger(EnvelopeService.class);

    /** How many envelopes may repeat at once (ADR-0051): it bounds what one read can write. */
    public static final int MAXIMUM_REPEATING_PER_HOUSEHOLD = 100;

    /** How far ahead of the server's month repeats are copied, as the goal plan's lead. */
    public static final int FILL_LEAD_MONTHS = 24;

    private final EnvelopeRepository envelopes;
    private final EnvelopeSeriesRepository series;
    private final AccountRepository accounts;
    private final EnvelopeEntryRepository entries;
    private final CategoryRepository categories;
    private final PayeeRepository payees;
    private final PayeeService payeeService;
    private final TransactionRepository transactions;
    private final TransactionService transactionService;
    private final MembershipService memberships;
    private final BillOccurrenceRepository billOccurrences;
    private final IncomeReceiptRepository incomeReceipts;
    private final RecordedTransactionGuard recordedElsewhere;
    private final EntryPlacement placement;
    private final Clock clock;
    private final TransactionSplits splits;

    public EnvelopeService(
            EnvelopeRepository envelopes,
            EnvelopeSeriesRepository series,
            AccountRepository accounts,
            EnvelopeEntryRepository entries,
            CategoryRepository categories,
            PayeeRepository payees,
            PayeeService payeeService,
            TransactionRepository transactions,
            TransactionService transactionService,
            MembershipService memberships,
            BillOccurrenceRepository billOccurrences,
            IncomeReceiptRepository incomeReceipts,
            RecordedTransactionGuard recordedElsewhere,
            EntryPlacement placement,
            Clock clock,
            TransactionSplits splits) {
        this.envelopes = envelopes;
        this.series = series;
        this.accounts = accounts;
        this.entries = entries;
        this.categories = categories;
        this.payees = payees;
        this.payeeService = payeeService;
        this.transactions = transactions;
        this.transactionService = transactionService;
        this.memberships = memberships;
        this.billOccurrences = billOccurrences;
        this.incomeReceipts = incomeReceipts;
        this.recordedElsewhere = recordedElsewhere;
        this.placement = placement;
        this.clock = clock;
        this.splits = splits;
    }

    // ------------------------------------------------------------------------------- envelopes

    /**
     * One month's envelopes, each with its remaining figure, plus the period's own totals.
     *
     * <p>Not read-only: the month's repeating envelopes are copied into it first (ADR-0051).
     */
    @Transactional
    public EnvelopePage list(
            UUID actorId, YearMonth period, boolean includeArchived, int page, int size) {
        HouseholdMember membership = memberships.requireMembership(actorId);
        Household household = membership.household();
        fillInto(household.id(), period);

        Page<Envelope> found =
                envelopes.findForPeriod(
                        household.id(), period.atDay(1), includeArchived, pageable(page, size));

        List<EnvelopeView> views = views(household, found.getContent());
        Currency currency = household.baseCurrency();
        Money allocated = Money.zero(currency);
        Money spent = Money.zero(currency);
        for (EnvelopeView view : views) {
            // ARCHIVED ENVELOPES ARE NOT PART OF THE PLAN, even when the caller asked for them so
            // it could show them separately. Counting a retired envelope in "set aside this month"
            // would overstate the plan and understate what is left — and the figure would look
            // perfectly reasonable, which is why a UI test is what caught it.
            if (view.archived()) {
                continue;
            }
            allocated = allocated.plus(view.amount());
            spent = spent.plus(view.spent());
        }

        return new EnvelopePage(
                views,
                allocated,
                spent,
                // Not summed from the views' own remaining figures, but derived from the two
                // totals: one subtraction rather than a chain of them, so a rounding difference
                // cannot appear between the headline and the rows it summarises.
                allocated.minus(spent),
                found.getNumber(),
                found.getSize(),
                found.getTotalElements(),
                found.getTotalPages(),
                views(
                        household,
                        envelopes.couldRepeatInto(
                                household.id(), period.minusMonths(1).atDay(1), period.atDay(1))));
    }

    /**
     * Copies every repeating envelope into {@code period} and the months before it that it has not
     * reached yet (ADR-0051). Any member may cause it: it brings the household's own plan into a
     * month and chooses nothing.
     */
    @Transactional
    public void fill(UUID actorId, YearMonth period) {
        fillInto(memberships.requireMembership(actorId).household().id(), period);
    }

    /**
     * The months this household has envelopes for, newest first. The current month's repeats are
     * copied in first, so a client choosing the month to open on sees this one when a repeat
     * reaches it.
     */
    @Transactional
    public List<YearMonth> periods(UUID actorId) {
        HouseholdMember membership = memberships.requireMembership(actorId);
        fillInto(membership.household().id(), YearMonth.now(clock));
        return envelopes.periodsWithEnvelopes(membership.household().id()).stream()
                .map(YearMonth::from)
                .toList();
    }

    /**
     * What one month's envelopes set aside in all — one figure, one query.
     *
     * <p>For the Bills &amp; Income page, whose headline is income minus bills minus this. It is
     * the same definition as {@code list}'s {@code totalAllocated}, archived envelopes excluded,
     * and the repository's Javadoc says why it is a sum rather than a sum of views.
     *
     * <p>Plus every repeat not yet copied into the month, at the amount the copy would have: a
     * caller inside a read-only transaction cannot write the copies, and must count them all the
     * same (ADR-0051, decision 3).
     */
    @Transactional(readOnly = true)
    public Money allocatedFor(UUID actorId, YearMonth period) {
        return EnvelopePlan.allocated(inputsFor(actorId, period));
    }

    /**
     * {@link #allocatedFor} envelope by envelope, with the envelopes that add nothing and why
     * (ADR-0049). A month with no envelopes lists the latest earlier month's as {@code
     * NOTHING_THIS_MONTH}, which is the usual reason the line reads zero, and each repeat that
     * starts in a later month with that month.
     */
    @Transactional(readOnly = true)
    public MonthTerm termFor(UUID actorId, YearMonth period) {
        return EnvelopePlan.term(inputsFor(actorId, period));
    }

    /**
     * The load half of the envelope term: one month's envelopes and the repeats it has not been
     * given, read without writing (ADR-0061). The live term and the planner both compute from it.
     */
    @Transactional(readOnly = true)
    public EnvelopeInputs inputsFor(UUID actorId, YearMonth period) {
        Household household = memberships.requireMembership(actorId).household();
        UUID householdId = household.id();
        List<EnvelopeInputs.EnvelopeRow> month = new ArrayList<>();
        List<Envelope> inMonth = envelopes.findAllForPeriod(householdId, period.atDay(1));
        // One batched query for every envelope's spend, not one per envelope (ADR-0064).
        Map<UUID, BigDecimal> spent = new HashMap<>();
        if (!inMonth.isEmpty()) {
            for (EnvelopeSpent row :
                    envelopes.spentByEnvelope(
                            householdId, inMonth.stream().map(Envelope::id).toList())) {
                spent.put(row.envelopeId(), row.spent());
            }
        }
        for (Envelope envelope : inMonth) {
            month.add(rowOf(envelope, spent.getOrDefault(envelope.id(), BigDecimal.ZERO)));
        }
        List<EnvelopeInputs.SeriesRow> unfilled = new ArrayList<>();
        for (EnvelopeSeries repeat : unfilledInto(householdId, period)) {
            unfilled.add(seriesRowOf(repeat));
        }
        List<EnvelopeInputs.SeriesRow> later = new ArrayList<>();
        for (EnvelopeSeries repeat : this.series.startingAfter(householdId, period.atDay(1))) {
            later.add(seriesRowOf(repeat));
        }
        List<EnvelopeInputs.EnvelopeRow> earlier = new ArrayList<>();
        for (LocalDate other : envelopes.periodsWithEnvelopes(householdId)) {
            if (other.isBefore(period.atDay(1))) {
                for (Envelope envelope : envelopes.findAllForPeriod(householdId, other)) {
                    // Only the names are read from an earlier month, never what was spent.
                    earlier.add(rowOf(envelope, BigDecimal.ZERO));
                }
                break;
            }
        }
        return new EnvelopeInputs(
                household.baseCurrency(),
                period,
                List.copyOf(month),
                List.copyOf(unfilled),
                List.copyOf(later),
                List.copyOf(earlier));
    }

    /** What the planner needs to know of an envelope it targets: its name and its version. */
    public record EnvelopeTarget(UUID id, String name, long version) {}

    /**
     * The household's envelopes among {@code ids}, in whatever month they are. An id that is not
     * this household's, or no longer exists, is simply absent.
     */
    @Transactional(readOnly = true)
    public Map<UUID, EnvelopeTarget> targetsOf(UUID actorId, java.util.Collection<UUID> ids) {
        if (ids.isEmpty()) {
            return Map.of();
        }
        UUID householdId = memberships.requireMembership(actorId).household().id();
        Map<UUID, EnvelopeTarget> found = new HashMap<>();
        for (Envelope envelope : envelopes.findAllByHouseholdIdAndIdIn(householdId, ids)) {
            found.put(
                    envelope.id(),
                    new EnvelopeTarget(envelope.id(), envelope.name(), envelope.version()));
        }
        return found;
    }

    private static EnvelopeInputs.EnvelopeRow rowOf(Envelope envelope, BigDecimal spent) {
        return new EnvelopeInputs.EnvelopeRow(
                envelope.id(),
                envelope.name(),
                envelope.amount(),
                envelope.isArchived(),
                envelope.categoryId().orElse(null),
                spent);
    }

    private static EnvelopeInputs.SeriesRow seriesRowOf(EnvelopeSeries repeat) {
        return new EnvelopeInputs.SeriesRow(
                repeat.id(),
                repeat.name(),
                repeat.amount(),
                repeat.firstPeriod(),
                repeat.categoryId().orElse(null));
    }

    @Transactional(readOnly = true)
    public EnvelopeView get(UUID actorId, UUID envelopeId) {
        HouseholdMember membership = memberships.requireMembership(actorId);
        Household household = membership.household();
        return views(household, List.of(require(envelopeId, household.id()))).getFirst();
    }

    /**
     * @throws ForbiddenException for a {@code VIEWER}
     * @throws ConflictException {@code envelope-name-taken}
     */
    @Transactional
    public EnvelopeView create(UUID actorId, NewEnvelope requested) {
        HouseholdMember membership = memberships.requireWriteAccess(actorId);
        Household household = membership.household();

        Envelope envelope =
                Envelope.of(
                        household,
                        requested.name(),
                        requested.period(),
                        money(requested.amount(), household.baseCurrency(), false));
        envelope.fileUnder(requireCategoryOrNull(requested.categoryId(), household.id()));

        Envelope saved = saveDistinctly(envelope);
        if (requested.repeats()) {
            saved = startRepeating(household.id(), saved);
        }
        log.info(
                "envelope created householdId={} envelopeId={} byUserId={} period={} repeats={}",
                household.id(),
                saved.id(),
                actorId,
                saved.period(),
                requested.repeats());
        return views(household, List.of(saved)).getFirst();
    }

    /**
     * Makes an envelope repeat every month from its own month on (ADR-0051): "Repeat this every
     * month?" on last month's envelope, or the switch on an existing one.
     *
     * @throws ConflictException {@code conflict} if it already repeats, {@code
     *     envelope-limit-reached}, {@code envelope-name-taken} when another repeat has its name
     */
    @Transactional
    public EnvelopeView repeat(UUID actorId, UUID envelopeId) {
        HouseholdMember membership = memberships.requireWriteAccess(actorId);
        Household household = membership.household();
        Envelope envelope = require(envelopeId, household.id());
        if (envelope.seriesId().isPresent()) {
            throw new ConflictException(ErrorCode.CONFLICT, "this envelope already repeats");
        }
        Envelope saved = startRepeating(household.id(), envelope);
        log.info(
                "envelope set to repeat householdId={} envelopeId={} seriesId={} byUserId={}",
                household.id(),
                envelopeId,
                saved.seriesId().orElse(null),
                actorId);
        return views(household, List.of(saved)).getFirst();
    }

    /**
     * Stops a repeat from {@code from}, the first month without it. Its copies from then on are
     * deleted when nothing is logged in them and kept, as single envelopes, when something is.
     * Earlier months are not touched.
     *
     * @throws InvalidRequestException {@code envelope-period-past} for a month before this one
     * @throws ConflictException {@code conflict} for an envelope that does not repeat
     */
    @Transactional
    public void stopRepeating(UUID actorId, UUID envelopeId, YearMonth from) {
        HouseholdMember membership = memberships.requireWriteAccess(actorId);
        UUID householdId = membership.household().id();
        Envelope envelope = require(envelopeId, householdId);
        if (from == null) {
            throw new InvalidRequestException(
                    ErrorCode.VALIDATION_FAILED, "a month is required", Map.of("field", "from"));
        }
        if (from.isBefore(YearMonth.now(clock))) {
            throw new InvalidRequestException(
                    ErrorCode.ENVELOPE_PERIOD_PAST,
                    "a repeat stops from this month or a later one",
                    Map.of("field", "from"));
        }
        UUID seriesId =
                envelope.seriesId()
                        .orElseThrow(
                                () ->
                                        new ConflictException(
                                                ErrorCode.CONFLICT,
                                                "this envelope does not repeat"));
        EnvelopeSeries repeat =
                series.lock(seriesId, householdId)
                        .orElseThrow(() -> new NotFoundException("no such envelope"));
        // Stopping never lengthens a repeat that already ends sooner.
        if (repeat.lastPeriod().map(last -> last.isAfter(from.minusMonths(1))).orElse(true)) {
            repeat.stopFrom(from);
            series.saveAndFlush(repeat);
        }
        int deleted = envelopes.deleteEmptyCopiesFrom(householdId, seriesId, from.atDay(1));
        int kept = envelopes.detachCopiesFrom(householdId, seriesId, from.atDay(1));
        log.info(
                "envelope repeat stopped householdId={} seriesId={} from={} deleted={} kept={}"
                        + " byUserId={}",
                householdId,
                seriesId,
                from,
                deleted,
                kept,
                actorId);
    }

    @Transactional
    public EnvelopeView update(UUID actorId, UUID envelopeId, EnvelopeChanges changes) {
        HouseholdMember membership = memberships.requireWriteAccess(actorId);
        Household household = membership.household();
        Envelope envelope = require(envelopeId, household.id());

        requireCurrentVersion(envelope.version(), changes.version(), "envelope");

        Money amount =
                changes.amount() == null
                        ? null
                        : money(changes.amount(), household.baseCurrency(), false);
        UUID categoryId =
                switch (changes.categoryId()) {
                    case Change.Unchanged<UUID> ignored -> null;
                    case Change.Cleared<UUID> ignored -> null;
                    case Change.SetTo<UUID> filed ->
                            requireCategory(filed.value(), household.id()).id();
                };
        boolean recategorised = !(changes.categoryId() instanceof Change.Unchanged<UUID>);

        // The series is locked before any of its months is written: the order fillInto and
        // stopRepeating take them in, so none of the three waits on another holding a month. A
        // fill of the later months then waits for this and copies the new figures, or this waits
        // for the fill and changes the copies it wrote. A copy stopRepeating removed or detached
        // meanwhile fails its version check: 409 stale-version.
        EnvelopeSeries repeat =
                changes.laterMonthsToo() && envelope.seriesId().isPresent()
                        ? series.lock(envelope.seriesId().get(), household.id())
                                .orElseThrow(() -> new NotFoundException("no such envelope"))
                        : null;

        change(envelope, changes.name(), amount, recategorised, categoryId, household);
        Envelope saved = saveDistinctly(envelope);

        int later = 0;
        if (repeat != null) {
            for (Envelope copy :
                    envelopes.findCopiesAfter(
                            household.id(), repeat.id(), saved.period().atDay(1))) {
                change(copy, changes.name(), amount, recategorised, categoryId, household);
                saveDistinctly(copy);
                later++;
            }
            if (changes.name() != null) {
                repeat.rename(saved.name());
            }
            if (amount != null) {
                repeat.setAmount(saved.amount());
            }
            if (recategorised) {
                repeat.fileUnder(categoryId);
            }
            saveSeriesDistinctly(repeat);
        }
        log.info(
                "envelope updated householdId={} envelopeId={} byUserId={} laterCopies={}",
                household.id(),
                envelopeId,
                actorId,
                later);
        return views(household, List.of(saved)).getFirst();
    }

    /** One copy's share of an edit: only what the request named. */
    private static void change(
            Envelope envelope,
            String name,
            Money amount,
            boolean recategorised,
            UUID categoryId,
            Household household) {
        if (name != null) {
            envelope.rename(name);
        }
        if (amount != null) {
            envelope.setAmount(amount, household.baseCurrency());
        }
        if (recategorised) {
            envelope.fileUnder(categoryId);
        }
    }

    /**
     * Starts a repeat from this envelope's month. It is filled through that month, or last month
     * when that is later, so it never copies itself into a month already lived through.
     */
    private Envelope startRepeating(UUID householdId, Envelope envelope) {
        // Counted under the household's lock: two requests at 99 would otherwise both see room.
        series.lockHousehold(householdId);
        if (series.countRepeating(householdId, YearMonth.now(clock).atDay(1))
                >= MAXIMUM_REPEATING_PER_HOUSEHOLD) {
            throw new ConflictException(
                    ErrorCode.ENVELOPE_LIMIT_REACHED,
                    "at most " + MAXIMUM_REPEATING_PER_HOUSEHOLD + " envelopes repeat at once");
        }
        EnvelopeSeries repeat =
                saveSeriesDistinctly(
                        EnvelopeSeries.from(envelope, YearMonth.now(clock).minusMonths(1)));
        envelope.monthOf(repeat);
        return envelopes.saveAndFlush(envelope);
    }

    /** Saves a series, turning its name index's violation into {@code envelope-name-taken}. */
    private EnvelopeSeries saveSeriesDistinctly(EnvelopeSeries repeat) {
        try {
            return series.saveAndFlush(repeat);
        } catch (DataIntegrityViolationException violation) {
            if (mentions(violation, "ux_envelope_series_household_name_repeating")) {
                throw new ConflictException(
                        ErrorCode.ENVELOPE_NAME_TAKEN,
                        "another envelope with this name already repeats");
            }
            throw violation;
        }
    }

    /**
     * Copies the household's repeats into {@code period} and the months before it ({@link
     * EntryPlacement#fill}).
     */
    private void fillInto(UUID householdId, YearMonth period) {
        placement.fill(householdId, period);
    }

    /** What {@link #fillInto} would copy into {@code period} and has not, read without writing. */
    private List<EnvelopeSeries> unfilledInto(UUID householdId, YearMonth period) {
        if (period.isAfter(YearMonth.now(clock).plusMonths(FILL_LEAD_MONTHS))) {
            return List.of();
        }
        return series.unfilledInto(householdId, period.atDay(1));
    }

    @Transactional
    public EnvelopeView archive(UUID actorId, UUID envelopeId) {
        return setArchived(actorId, envelopeId, true);
    }

    @Transactional
    public EnvelopeView unarchive(UUID actorId, UUID envelopeId) {
        return setArchived(actorId, envelopeId, false);
    }

    /**
     * Deletes an envelope and its log.
     *
     * <p><b>Its entries go with it, and no transaction does.</b> An entry has no meaning without
     * the envelope it was logged against, while a transaction is a record of something that
     * happened in the world and outlives any plan it was filed under — so an attached transaction
     * is simply detached, and the ledger is untouched.
     */
    @Transactional
    public void delete(UUID actorId, UUID envelopeId) {
        HouseholdMember membership = memberships.requireWriteAccess(actorId);
        UUID householdId = membership.household().id();
        Envelope envelope = require(envelopeId, householdId);

        envelopes.delete(envelope);
        log.info(
                "envelope deleted householdId={} envelopeId={} byUserId={}",
                householdId,
                envelopeId,
                actorId);
    }

    /**
     * Deletes an envelope only if it is still at {@code version}, with its row locked first so
     * nothing can change it between the check and the delete. For the planner's apply-back, which
     * confirmed one version with the person.
     *
     * @throws ConflictException {@code stale-version}
     */
    @Transactional
    public void deleteAtVersion(UUID actorId, UUID envelopeId, long version) {
        HouseholdMember membership = memberships.requireWriteAccess(actorId);
        UUID householdId = membership.household().id();
        Envelope envelope =
                envelopes
                        .findByIdAndHouseholdIdForUpdate(envelopeId, householdId)
                        .orElseThrow(() -> new NotFoundException("no such envelope"));
        requireCurrentVersion(envelope.version(), version, "envelope");
        envelopes.delete(envelope);
        log.info(
                "envelope deleted householdId={} envelopeId={} byUserId={}",
                householdId,
                envelopeId,
                actorId);
    }

    // --------------------------------------------------------------------------------- entries

    @Transactional(readOnly = true)
    public EnvelopeEntryPage log(UUID actorId, UUID envelopeId, int page, int size) {
        HouseholdMember membership = memberships.requireMembership(actorId);
        Household household = membership.household();
        // Resolved first so that an envelope belonging to nobody the caller is a member of is a
        // 404 for the envelope rather than an empty log, which would read as "nothing spent".
        require(envelopeId, household.id());

        Page<EnvelopeEntry> found =
                entries.findLog(household.id(), envelopeId, pageable(page, size));

        return new EnvelopeEntryPage(
                entryViews(household, found.getContent()),
                found.getNumber(),
                found.getSize(),
                found.getTotalElements(),
                found.getTotalPages());
    }

    /**
     * Logs spend against an envelope — typed, or by attaching a transaction.
     *
     * @throws ConflictException {@code envelope-archived}, or {@code
     *     transaction-already-in-envelope} naming the envelope that already has it
     */
    @Transactional
    public EnvelopeEntryView logEntry(UUID actorId, UUID envelopeId, NewEntry requested) {
        HouseholdMember membership = memberships.requireWriteAccess(actorId);
        Household household = membership.household();
        Envelope envelope = require(envelopeId, household.id());

        if (envelope.isArchived()) {
            throw new ConflictException(
                    ErrorCode.ENVELOPE_ARCHIVED,
                    "the envelope is archived; restore it to log against it");
        }

        boolean attaching = requested.transactionId() != null;
        if (attaching == (requested.amount() != null)) {
            throw new InvalidRequestException(
                    ErrorCode.VALIDATION_FAILED,
                    "give either an amount or a transaction to attach, not both and not neither",
                    Map.of("field", "amount"));
        }
        if (attaching && requested.paidFromAccountId() != null) {
            throw new InvalidRequestException(
                    ErrorCode.VALIDATION_FAILED,
                    "a transaction being put in an envelope is already in its account",
                    Map.of("field", "paidFromAccountId"));
        }

        UUID payeeId = resolvePayee(household, requested.payeeName());
        EnvelopeEntry entry;
        if (attaching) {
            entry = attach(household, envelope, requested);
        } else {
            LocalDate date = requested.date() == null ? today() : requested.date();
            Money spent = money(requested.amount(), household.baseCurrency(), true);
            if (requested.paidFromAccountId() == null) {
                entry = EnvelopeEntry.typedInto(envelope, date, spent, household.baseCurrency());
            } else {
                PlannedSpending spending =
                        new PlannedSpending(
                                requested.paidFromAccountId(),
                                date,
                                spent,
                                payeeId,
                                envelope.categoryId().orElse(null));
                Transaction recorded =
                        transactionService.recordSpending(household, spending, "paidFromAccountId");
                entry =
                        EnvelopeEntry.recordedWith(
                                envelope, recorded.id(), date, spent, household.baseCurrency());
            }
        }

        entry.payTo(payeeId);
        entry.annotate(requested.note());

        EnvelopeEntry saved = saveEntryDistinctly(entry);
        log.info(
                "envelope entry logged householdId={} envelopeId={} entryId={} byUserId={}"
                        + " source={}",
                household.id(),
                envelopeId,
                saved.id(),
                actorId,
                saved.source());
        return entryViews(household, List.of(saved)).getFirst();
    }

    @Transactional
    public EnvelopeEntryView updateEntry(
            UUID actorId, UUID envelopeId, UUID entryId, EntryChanges changes) {
        HouseholdMember membership = memberships.requireWriteAccess(actorId);
        Household household = membership.household();
        EnvelopeEntry entry = requireEntry(entryId, envelopeId, household.id());

        requireCurrentVersion(entry.version(), changes.version(), "entry");

        if (changes.date() != null) {
            if (entry.recordedTransaction()) {
                placement.followDate(entry, entry.date(), changes.date());
            } else {
                entry.on(changes.date());
            }
        }
        if (changes.amount() != null) {
            entry.correctAmount(
                    money(changes.amount(), household.baseCurrency(), true),
                    household.baseCurrency());
        }
        switch (changes.payeeName()) {
            case Change.Unchanged<String> ignored -> {
                // Not mentioned.
            }
            case Change.Cleared<String> ignored -> entry.payTo(null);
            case Change.SetTo<String> named -> entry.payTo(resolvePayee(household, named.value()));
        }
        switch (changes.note()) {
            case Change.Unchanged<String> ignored -> {
                // Not mentioned.
            }
            case Change.Cleared<String> ignored -> entry.annotate(null);
            case Change.SetTo<String> written -> entry.annotate(written.value());
        }

        EnvelopeEntry saved = entries.saveAndFlush(entry);
        boolean purchaseChanged =
                changes.date() != null
                        || changes.amount() != null
                        || !(changes.payeeName() instanceof Change.Unchanged<String>);
        if (saved.recordedTransaction() && purchaseChanged) {
            transactionService.amendRecorded(
                    household.id(),
                    saved.transactionId().orElseThrow(),
                    saved.date(),
                    Money.of(saved.amount(), household.baseCurrency()),
                    saved.payeeId().orElse(null));
        }
        log.info(
                "envelope entry corrected householdId={} envelopeId={} entryId={} byUserId={}",
                household.id(),
                envelopeId,
                entryId,
                actorId);
        return entryViews(household, List.of(saved)).getFirst();
    }

    /**
     * Removes one entry. A transaction it recorded ("Paid with") goes with it; one it was merely
     * attached to stays in its account, no longer in an envelope.
     */
    @Transactional
    public void deleteEntry(UUID actorId, UUID envelopeId, UUID entryId) {
        HouseholdMember membership = memberships.requireWriteAccess(actorId);
        UUID householdId = membership.household().id();
        EnvelopeEntry entry = requireEntry(entryId, envelopeId, householdId);

        entries.delete(entry);
        if (entry.recordedTransaction()) {
            transactionService.deleteRecordedUnlessSettled(
                    householdId,
                    entry.transactionId().orElseThrow(),
                    ErrorCode.ENVELOPE_ENTRY_TRANSACTION_LINKED);
        }
        log.info(
                "envelope entry deleted householdId={} envelopeId={} entryId={} byUserId={}",
                householdId,
                envelopeId,
                entryId,
                actorId);
    }

    /**
     * Records a transaction and files it in this envelope, in one save — "Envelope" on the
     * record-a-transaction form. Either both are written or neither is.
     *
     * <p>The entry is attached exactly as "Put in envelope" attaches an existing transaction, so
     * the same rules refuse the same things: an archived envelope, money arriving, a foreign
     * currency. Deleting the entry later takes the transaction out of the envelope and leaves it
     * recorded.
     */
    @Transactional
    public TransactionView recordInto(UUID actorId, UUID envelopeId, NewTransaction requested) {
        TransactionView created = transactionService.createForOwner(actorId, requested);
        logEntry(
                actorId,
                envelopeId,
                new NewEntry(
                        null, created.id(), null, requested.payeeName(), requested.note(), null));
        return transactionService.get(actorId, created.id());
    }

    // ------------------------------------------------------------------------------- internals

    /**
     * Builds the entry for an attached transaction.
     *
     * <p>The figure comes from the transaction and the caller cannot override it. That is what
     * makes the two agree, and what makes marking the entry {@code SYNCED} mean anything: a
     * "synced" entry whose amount somebody could type would be a manual entry wearing a badge.
     */
    private EnvelopeEntry attach(Household household, Envelope envelope, NewEntry requested) {
        // Locked, so a pairing racing this filing waits and then sees the entry, or this waits
        // and then sees the row is a transfer leg (TransferService.pair takes the same lock).
        Transaction transaction =
                transactions
                        .findByIdAndHouseholdIdForUpdate(requested.transactionId(), household.id())
                        .orElseThrow(() -> new NotFoundException("no such transaction"));

        // One message, not two. An earlier version said "already in this envelope" or "already in
        // another one" depending on where it was — but the problem body renders from the error
        // CODE and its params (docs/guides/api-style.md), so neither sentence ever reached a
        // client. A branch whose output nothing can observe reads as a feature and is not one.
        if (entries.findByTransaction(household.id(), transaction.id()).isPresent()) {
            throw new ConflictException(
                    ErrorCode.TRANSACTION_ALREADY_IN_ENVELOPE,
                    "this transaction is already in an envelope");
        }
        // An envelope holds the whole of a row; a split's lines already divide it (#96).
        splits.requireNotSplit(transaction);

        // One plan item per recorded transaction. Undoing or moving the bill payment that recorded
        // it deletes it, and an entry attached to it would go on counting money nothing records.
        if (billOccurrences
                .findByTransaction(household.id(), transaction.id())
                .filter(BillOccurrence::recordedTransaction)
                .isPresent()) {
            throw new ConflictException(
                    ErrorCode.TRANSACTION_RECORDED_BY_BILL,
                    "a bill payment recorded this transaction");
        }
        if (incomeReceipts.existsRecordedBy(household.id(), transaction.id())) {
            throw new ConflictException(
                    ErrorCode.TRANSACTION_RECORDED_BY_INCOME,
                    "a paycheck recorded this transaction");
        }
        recordedElsewhere.requireNotRecordedByDebtPaymentOrGoal(household.id(), transaction.id());
        // Locked above, so an attach to a bill or paycheck racing this one waits and is seen
        // (#112).
        recordedElsewhere.requireNotLinkedToBillOrPaycheck(household.id(), transaction.id());

        // A TRANSFER IS NOT SPENDING. Moving £250 from Current to Savings produces a negative
        // leg that looks exactly like a purchase, so without this the envelope's spent total
        // would include money that never left the household — understating what is left, with a
        // SYNCED badge claiming a real transaction backs it. It would also outlive the transfer:
        // fk_envelope_entries_transaction is ON DELETE SET NULL, so deleting the transfer leaves
        // a phantom entry with nothing to trace it to.
        //
        // Unreachable before slice 8 — TransactionService.delete's comment said as much — and
        // reachable the moment transfers could be created. A security review caught it.
        if (transaction.isTransfer()) {
            throw new InvalidRequestException(
                    ErrorCode.VALIDATION_FAILED,
                    "a transfer is not spending, so it cannot be logged against an envelope",
                    Map.of("field", "transactionId"));
        }

        // A balance correction is neither spending nor income (#133).
        if (transaction.isBalanceCorrection()) {
            throw new InvalidRequestException(
                    ErrorCode.VALIDATION_FAILED,
                    "a balance correction is not spending, so it cannot be logged against an"
                            + " envelope",
                    Map.of("field", "transactionId"));
        }

        // Money OUT of an account is a negative transaction; an entry records how much of a
        // decided amount was used, which only goes one way. Income filed against an envelope is
        // refused rather than silently flipped: it is not spending, and counting it as such would
        // make the envelope look emptier than it is.
        if (transaction.amount().signum() > 0) {
            throw new InvalidRequestException(
                    ErrorCode.VALIDATION_FAILED,
                    "only money leaving an account can be logged against an envelope",
                    Map.of("field", "transactionId"));
        }

        // An envelope is denominated in the household's base currency, and a transaction is in
        // its account's. Relabelling one as the other is a conversion at a rate of 1.0 — a
        // number nobody agreed to, which is exactly what ADR-0022 forbids. Refused rather than
        // converted, because there is no rate to convert with and inventing one is the defect.
        Account account =
                accounts.findByIdAndHouseholdId(transaction.accountId(), household.id())
                        .orElseThrow(
                                () -> new IllegalStateException("a transaction has no account"));
        if (!account.currency().equals(household.baseCurrency())) {
            throw new InvalidRequestException(
                    ErrorCode.VALIDATION_FAILED,
                    "this account is not in the household's currency, so its transactions cannot"
                            + " be logged against an envelope",
                    Map.of("field", "transactionId"));
        }

        return EnvelopeEntry.attachedTo(
                envelope,
                transaction.id(),
                requested.date() == null ? transaction.date() : requested.date(),
                Money.of(transaction.amount().negate(), household.baseCurrency()),
                household.baseCurrency());
    }

    private EnvelopeView setArchived(UUID actorId, UUID envelopeId, boolean archived) {
        HouseholdMember membership = memberships.requireWriteAccess(actorId);
        Household household = membership.household();
        Envelope envelope = require(envelopeId, household.id());

        if (archived) {
            envelope.archive();
        } else {
            envelope.unarchive();
        }

        Envelope saved = envelopes.saveAndFlush(envelope);
        log.info(
                "envelope {} householdId={} envelopeId={} byUserId={}",
                archived ? "archived" : "unarchived",
                household.id(),
                envelopeId,
                actorId);
        return views(household, List.of(saved)).getFirst();
    }

    private UUID resolvePayee(Household household, String typedName) {
        if (typedName == null || typedName.isBlank()) {
            return null;
        }
        return payeeService.getOrCreate(household, typedName).id();
    }

    private Envelope require(UUID envelopeId, UUID householdId) {
        return envelopes
                .findByIdAndHouseholdId(envelopeId, householdId)
                .orElseThrow(() -> new NotFoundException("no such envelope"));
    }

    private EnvelopeEntry requireEntry(UUID entryId, UUID envelopeId, UUID householdId) {
        return entries.findInEnvelope(entryId, envelopeId, householdId)
                .orElseThrow(() -> new NotFoundException("no such entry"));
    }

    private Category requireCategory(UUID categoryId, UUID householdId) {
        return categories
                .findByIdAndHouseholdId(categoryId, householdId)
                .orElseThrow(() -> new NotFoundException("no such category"));
    }

    private UUID requireCategoryOrNull(UUID categoryId, UUID householdId) {
        return categoryId == null ? null : requireCategory(categoryId, householdId).id();
    }

    /** See {@code AccountService.requireCurrentVersion} — the clear message, not the control. */
    private static void requireCurrentVersion(long actual, long expected, String what) {
        if (actual != expected) {
            throw new ConflictException(
                    ErrorCode.STALE_VERSION, "the " + what + " changed since it was read");
        }
    }

    /** Saves, turning the name index's violation into {@code 409 envelope-name-taken}. */
    private Envelope saveDistinctly(Envelope envelope) {
        try {
            return envelopes.saveAndFlush(envelope);
        } catch (DataIntegrityViolationException violation) {
            if (mentions(violation, "ux_envelopes_household_period_name")) {
                throw new ConflictException(
                        ErrorCode.ENVELOPE_NAME_TAKEN,
                        "an envelope with this name already exists for that month");
            }
            throw violation;
        }
    }

    /**
     * Saves an entry, turning the transaction index's violation into a {@code 409}.
     *
     * <p>The look-before-you-leap check in {@link #attach} is the good message; this is the
     * control. Two members attaching the same transaction at the same moment both pass that check
     * and one of them still has to be told.
     */
    private EnvelopeEntry saveEntryDistinctly(EnvelopeEntry entry) {
        try {
            return entries.saveAndFlush(entry);
        } catch (DataIntegrityViolationException violation) {
            if (mentions(violation, "ux_envelope_entries_transaction_id")) {
                throw new ConflictException(
                        ErrorCode.TRANSACTION_ALREADY_IN_ENVELOPE,
                        "this transaction is already in an envelope");
            }
            throw violation;
        }
    }

    /**
     * Whether this violation names a particular constraint.
     *
     * <p>Matched on the constraint name, which is ours and is stable, rather than on the driver's
     * message text. Anything else is re-thrown: reporting an unrelated constraint as a name
     * collision would send somebody round a loop renaming a thing that was never the problem.
     */
    private static boolean mentions(DataIntegrityViolationException violation, String constraint) {
        for (Throwable cause = violation; cause != null; cause = cause.getCause()) {
            String message = cause.getMessage();
            if (message != null && message.contains(constraint)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Builds the views, resolving each envelope's spend in <b>one batched query</b> and its
     * category name in one more.
     *
     * <p>{@code remaining} is the subtraction below and exists nowhere else. An envelope absent
     * from the spend map has no entries, which is why the map is defaulted rather than required to
     * be complete.
     */
    private List<EnvelopeView> views(Household household, List<Envelope> found) {
        if (found.isEmpty()) {
            return List.of();
        }
        Currency currency = household.baseCurrency();
        List<UUID> ids = found.stream().map(Envelope::id).toList();

        Map<UUID, EnvelopeSpent> spentById = new HashMap<>();
        for (EnvelopeSpent row : envelopes.spentByEnvelope(household.id(), ids)) {
            spentById.put(row.envelopeId(), row);
        }

        Map<UUID, Category> categoriesById = categoriesFor(household.id(), found);

        Set<UUID> seriesIds = new HashSet<>();
        for (Envelope envelope : found) {
            envelope.seriesId().ifPresent(seriesIds::add);
        }
        Map<UUID, EnvelopeSeries> seriesById = new HashMap<>();
        if (!seriesIds.isEmpty()) {
            for (EnvelopeSeries repeat :
                    series.findAllByHouseholdIdAndIdIn(household.id(), seriesIds)) {
                seriesById.put(repeat.id(), repeat);
            }
        }

        List<EnvelopeView> views = new ArrayList<>(found.size());
        for (Envelope envelope : found) {
            EnvelopeSpent row = spentById.get(envelope.id());
            Money amount = Money.of(envelope.amount(), currency);
            Money spent = row == null ? Money.zero(currency) : Money.of(row.spent(), currency);
            Category category = envelope.categoryId().map(categoriesById::get).orElse(null);
            String parentName =
                    category == null
                            ? null
                            : category.parentId()
                                    .map(categoriesById::get)
                                    .map(Category::name)
                                    .orElse(null);
            EnvelopeSeries repeat = envelope.seriesId().map(seriesById::get).orElse(null);

            views.add(
                    new EnvelopeView(
                            envelope.id(),
                            envelope.name(),
                            envelope.period(),
                            category == null ? null : category.id(),
                            category == null ? null : category.name(),
                            parentName,
                            amount,
                            spent,
                            amount.minus(spent),
                            row == null ? 0L : row.entryCount(),
                            row == null,
                            envelope.isArchived(),
                            envelope.createdAt(),
                            envelope.updatedAt(),
                            envelope.version(),
                            repeat != null,
                            repeat == null ? null : repeat.lastPeriod().orElse(null)));
        }
        return views;
    }

    /** The categories these envelopes name, and their parents, in at most two queries. */
    private Map<UUID, Category> categoriesFor(UUID householdId, List<Envelope> found) {
        Set<UUID> categoryIds = new HashSet<>();
        for (Envelope envelope : found) {
            envelope.categoryId().ifPresent(categoryIds::add);
        }
        Map<UUID, Category> byId = new HashMap<>();
        if (categoryIds.isEmpty()) {
            return byId;
        }
        for (Category category : categories.findAllByHouseholdIdAndIdIn(householdId, categoryIds)) {
            byId.put(category.id(), category);
        }
        Set<UUID> parentIds = new HashSet<>();
        for (Category category : byId.values()) {
            category.parentId().filter(id -> !byId.containsKey(id)).ifPresent(parentIds::add);
        }
        if (!parentIds.isEmpty()) {
            for (Category parent : categories.findAllByHouseholdIdAndIdIn(householdId, parentIds)) {
                byId.put(parent.id(), parent);
            }
        }
        return byId;
    }

    private List<EnvelopeEntryView> entryViews(Household household, List<EnvelopeEntry> found) {
        if (found.isEmpty()) {
            return List.of();
        }
        Currency currency = household.baseCurrency();

        Set<UUID> payeeIds = new HashSet<>();
        for (EnvelopeEntry entry : found) {
            entry.payeeId().ifPresent(payeeIds::add);
        }
        Map<UUID, String> payeeNames = new HashMap<>();
        if (!payeeIds.isEmpty()) {
            for (Payee payee : payees.findAllByHouseholdIdAndIdIn(household.id(), payeeIds)) {
                payeeNames.put(payee.id(), payee.name());
            }
        }
        Map<UUID, TransactionAccount> paidFrom =
                transactionService.accountsOf(
                        household.id(),
                        found.stream()
                                .map(entry -> entry.transactionId().orElse(null))
                                .filter(Objects::nonNull)
                                .toList());

        List<EnvelopeEntryView> views = new ArrayList<>(found.size());
        for (EnvelopeEntry entry : found) {
            TransactionAccount account = entry.transactionId().map(paidFrom::get).orElse(null);
            views.add(
                    new EnvelopeEntryView(
                            entry.id(),
                            entry.envelopeId(),
                            entry.date(),
                            Money.of(entry.amount(), currency),
                            entry.payeeId().orElse(null),
                            entry.payeeId().map(payeeNames::get).orElse(null),
                            entry.note().orElse(null),
                            entry.source(),
                            entry.transactionId().orElse(null),
                            account == null ? null : account.accountId(),
                            account == null ? null : account.accountName(),
                            entry.recordedTransaction(),
                            entry.createdAt(),
                            entry.updatedAt(),
                            entry.version()));
        }
        return views;
    }

    private LocalDate today() {
        return LocalDate.now(clock);
    }

    private static Pageable pageable(int page, int size) {
        int clamped =
                Math.clamp(
                        size <= 0 ? PageResponse.DEFAULT_SIZE : size, 1, PageResponse.MAXIMUM_SIZE);
        return PageRequest.of(Math.max(page, 0), clamped);
    }

    /**
     * See {@link AmountText}: the shape and precision rules live there, once.
     *
     * @param mustBePositive true for an entry, where zero used nothing; false for an envelope,
     *     where deciding to spend nothing is a real decision
     */
    private static Money money(String text, Currency currency, boolean mustBePositive) {
        return AmountText.parse(
                text,
                currency,
                mustBePositive ? AmountText.Sign.POSITIVE : AmountText.Sign.NOT_NEGATIVE,
                "amount");
    }
}
