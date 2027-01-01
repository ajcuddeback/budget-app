package com.budgetowl.debt.service;

import com.budgetowl.account.domain.Account;
import com.budgetowl.card.domain.CreditUsage;
import com.budgetowl.card.domain.UsageThresholds;
import com.budgetowl.card.service.CardUsageService;
import com.budgetowl.common.AmountText;
import com.budgetowl.common.BankCheck;
import com.budgetowl.common.CalendarRange;
import com.budgetowl.common.Change;
import com.budgetowl.common.ConflictException;
import com.budgetowl.common.ErrorCode;
import com.budgetowl.common.InvalidRequestException;
import com.budgetowl.common.Money;
import com.budgetowl.common.MonthTerm;
import com.budgetowl.common.NotFoundException;
import com.budgetowl.common.RateText;
import com.budgetowl.debt.domain.BalanceSource;
import com.budgetowl.debt.domain.Debt;
import com.budgetowl.debt.domain.DebtKind;
import com.budgetowl.debt.domain.DebtPayment;
import com.budgetowl.debt.domain.DebtPlannedExtra;
import com.budgetowl.debt.domain.DebtTermsRow;
import com.budgetowl.debt.domain.DebtType;
import com.budgetowl.debt.domain.PaymentProvenance;
import com.budgetowl.debt.persistence.DebtPaymentRepository;
import com.budgetowl.debt.persistence.DebtPlannedExtraRepository;
import com.budgetowl.debt.persistence.DebtRepository;
import com.budgetowl.household.domain.Household;
import com.budgetowl.household.domain.HouseholdMember;
import com.budgetowl.household.service.MembershipService;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Currency;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.function.Function;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Debts: what a household owes, on what terms, and what it has paid.
 *
 * <p>Scoping and roles work as everywhere else — membership resolved first, every repository call
 * given that household's id, a {@code VIEWER} never writes, another household's row a {@code 404}
 * and never a {@code 403}. The database carries the same rule structurally: the account, bill,
 * transaction and occurrence foreign keys are all composite on {@code (id, household_id)}.
 *
 * <p>Five rules are specific to this service:
 *
 * <ul>
 *   <li><b>Only entered terms are stored.</b> A solved field is {@code NULL} in the row and derived
 *       on every read, so nullability is the entered/solved flag and there is no second copy of a
 *       derivable fact to drift.
 *   <li><b>An over-determined set is refused, never trimmed</b> ({@code 422
 *       terms-over-determined}). A number the household typed must not be quietly replaced by a
 *       computed one; the client is what releases a field.
 *   <li><b>A minimum that never clears the balance is accepted and stored.</b> Refusing to record a
 *       debt because its minimum is too small tells somebody in trouble that their situation is
 *       invalid input. The projection comes back absent with {@code never-clears} beside it.
 *   <li><b>A per-household cap</b> on debts, enforced the way {@code CategoryService} enforces its
 *       200: {@code countByHouseholdId} before the insert. An unbounded number of debts turns a
 *       loop of cheap {@code POST}s into an expensive {@code GET} of two projections.
 *   <li><b>Nothing here writes a transaction</b> (ADR-0035).
 * </ul>
 *
 * <p><b>Nothing here logs an amount, a rate, a name or a servicer.</b> A servicer is the sharpest
 * field this app holds: one string, no amount attached, and <em>Nelnet</em> still says this
 * household has student debt. Audit lines carry ids.
 */
@Service
public class DebtService {

    /**
     * The cap on a household's debts.
     *
     * <p>A threat-model control (docs/features/debt-plan.md, Security considerations): {@code GET
     * /api/debt-plan} projects <b>both</b> strategies over every debt, at O(debts × months) each,
     * from a single cheap request — so an unbounded number of debts is a remote amplification of a
     * {@code POST} loop into an expensive {@code GET}. Fifty is far more than the designs' three
     * and far more than any real household, and it is small enough to be a bound.
     */
    public static final int MAXIMUM_PER_HOUSEHOLD = 50;

    /**
     * The cap on payments recorded against one debt.
     *
     * <p>Logging a payment is an unbounded write otherwise: a caller holding write access could
     * walk dates and add a row per request until the disk filled — on a machine in somebody's
     * house. Two thousand is a monthly payment for 166 years, and it is also what makes the detail
     * page's unpaged read of the history safe.
     */
    public static final int MAXIMUM_PAYMENTS_PER_DEBT = 2_000;

    private static final Logger log = LoggerFactory.getLogger(DebtService.class);

    /** Places on the progress percentage. A ratio beside two exact figures, not money. */
    private static final int PERCENT_SCALE = 1;

    private static final BigDecimal ONE_HUNDRED = new BigDecimal("100");

    private final MembershipService memberships;
    private final DebtRepository debts;
    private final DebtPaymentRepository payments;
    private final DebtBalanceService balances;
    private final PayoffPlanService plans;
    private final DebtLinks links;
    private final DebtLocks locks;
    private final DebtTermsHistoryService termHistory;
    private final PlannedExtraLedger plannedExtras;
    private final CardUsageService cardUsage;
    private final DebtBankFeed bankFeed;
    private final DebtPlannedExtraRepository plannedExtraRows;

    public DebtService(
            MembershipService memberships,
            DebtRepository debts,
            DebtPaymentRepository payments,
            DebtBalanceService balances,
            PayoffPlanService plans,
            DebtLinks links,
            DebtLocks locks,
            DebtTermsHistoryService termHistory,
            PlannedExtraLedger plannedExtras,
            CardUsageService cardUsage,
            DebtBankFeed bankFeed,
            DebtPlannedExtraRepository plannedExtraRows) {
        this.memberships = memberships;
        this.debts = debts;
        this.payments = payments;
        this.balances = balances;
        this.plans = plans;
        this.links = links;
        this.locks = locks;
        this.termHistory = termHistory;
        this.plannedExtras = plannedExtras;
        this.cardUsage = cardUsage;
        this.bankFeed = bankFeed;
        this.plannedExtraRows = plannedExtraRows;
    }

    // ----------------------------------------------------------------------------------- debts

    /** Every debt, with its derived balance, its rung and what the plan has it paying. */
    @Transactional(readOnly = true)
    public DebtsView list(UUID actorId, boolean includeArchived) {
        HouseholdMember membership = memberships.requireMembership(actorId);
        Household household = membership.household();
        List<DebtFacts> facts = balances.factsFor(household.id(), includeArchived);
        Map<UUID, PlanAllocation> allocations = plans.allocationsFor(household, facts);

        CardLimits limits =
                cardLimits(household.id(), facts.stream().map(DebtFacts::debt).toList());
        List<DebtView> views = new ArrayList<>(facts.size());
        for (DebtFacts debt : facts) {
            views.add(view(debt, allocations.get(debt.id()), limits));
        }
        // Three figures, not four: the split of the minimums depends on which bills a given
        // month's bills term carries, and this request names no month. See DebtsView.
        // No plan extra either: the list reports none, so it is not computed for it.
        DebtFigures figures =
                figures(
                        facts,
                        household.baseCurrency(),
                        YearMonth.from(balances.today()),
                        Set.of(),
                        null,
                        List.of(),
                        Set.of(),
                        PlanPayoffs.NONE);
        return new DebtsView(
                List.copyOf(views),
                plans.selectedStrategyFor(household.id()),
                household.baseCurrency().getCurrencyCode(),
                figures.owed(),
                figures.minimums(),
                figures.count());
    }

    /** One debt, with the two lines its chart draws. */
    @Transactional(readOnly = true)
    public DebtDetailView get(UUID actorId, UUID debtId) {
        HouseholdMember membership = memberships.requireMembership(actorId);
        Household household = membership.household();
        Debt debt = require(debtId, household.id());
        return detail(household, debt);
    }

    /**
     * When the plan clears each base-currency debt, from loaded inputs (ADR-0081): the projection
     * {@code /debt-plan} draws, with the inputs' plan, so a scenario's extra moves the months.
     */
    public PlanPayoffs payoffsFor(DebtInputs inputs) {
        return plans.payoffsFor(inputs.plan(), inputs.base(), inputs.facts(), inputs.book());
    }

    /**
     * The load half of the debt term: every debt's facts, the archived ones, the plan row and the
     * planned extras (ADR-0061). The live figures and the planner both compute from it.
     */
    @Transactional(readOnly = true)
    public DebtInputs inputsFor(UUID actorId) {
        HouseholdMember membership = memberships.requireMembership(actorId);
        Household household = membership.household();
        List<DebtFacts> facts = balances.factsFor(household.id(), false);
        List<MonthTerm.NotCounted> archived = new ArrayList<>();
        for (Debt debt : debts.findAllForHousehold(household.id(), true)) {
            if (debt.isArchived()) {
                archived.add(
                        new MonthTerm.NotCounted(
                                debt.id(), debt.name(), MonthTerm.Reason.ARCHIVED));
            }
        }
        return new DebtInputs(
                household.baseCurrency(),
                List.copyOf(facts),
                List.copyOf(archived),
                plans.planOf(household.id()).map(PlanRow::of).orElse(null),
                plannedExtras.book(household.id(), YearMonth.from(balances.today())));
    }

    /**
     * The four debt figures the Bills &amp; Income summary carries, from loaded inputs, with no
     * repository read: the compute half, which the planner calls on inputs carrying a scenario's
     * plan.
     *
     * <p>Composed by {@code PeriodSummaryService} rather than queried there, so there is one
     * definition of "what the household owes" and the page's headline cannot drift from the Owed
     * card printed beside it.
     *
     * @param billsAlreadyCounted the ids of the bills whose amounts the <b>same month's</b> bills
     *     term already carries — taken from the very {@code BillsForPeriod} that term is summed
     *     from, never re-derived here. That is what makes the counted-once rule true by
     *     construction instead of by two services agreeing: a retired bill, a yearly one outside
     *     its month and a skipped occurrence are all absent from this set, and the minimum
     *     therefore counts, which is right in all three cases
     * @param payoffs when the plan clears each debt: one it cleared before {@code month} asks for
     *     no minimum, and its own payment rolls on in the plan's extra (ADR-0081)
     */
    public DebtFigures figuresFor(
            DebtInputs inputs,
            YearMonth month,
            Set<UUID> billsAlreadyCounted,
            PlanPayoffs payoffs) {
        List<DebtFacts> facts = inputs.facts();
        DebtFigures figures =
                figures(
                        facts,
                        inputs.base(),
                        month,
                        billsAlreadyCounted,
                        plans.extraFor(inputs.plan(), inputs.base(), facts, month, payoffs)
                                .orElse(null),
                        inputs.archived(),
                        inputs.goneDebts(),
                        payoffs);
        return new DebtFigures(
                figures.owed(),
                figures.count(),
                figures.minimums(),
                figures.minimumsNotInBills(),
                figures.planExtra(),
                figures.shares(),
                figures.notCounted(),
                plannedExtrasIn(inputs, month));
    }

    /**
     * The planned extras for {@code month} that the budget shows, in the base currency (ADR-0057):
     * each with what the plan counts of it. Only that month's, so another month is unaffected; a
     * past month counts nothing, because its logged payments already moved the balance.
     */
    private List<PlannedExtraView> plannedExtrasIn(DebtInputs inputs, YearMonth month) {
        PlannedExtraBook book = inputs.book();
        if (book.isEmpty()) {
            return List.of();
        }
        Map<UUID, DebtFacts> byId = new HashMap<>();
        for (DebtFacts debt : inputs.facts()) {
            byId.put(debt.id(), debt);
        }
        Currency base = inputs.base();
        List<PlannedExtraView> shown = new ArrayList<>();
        for (PlannedExtraView view :
                PlannedExtraViews.of(
                        book,
                        base,
                        byId,
                        plans.poolTargets(inputs.plan(), base, inputs.facts(), book),
                        null,
                        false)) {
            if (view.month().equals(month) && view.amount().currency().equals(base)) {
                shown.add(view);
            }
        }
        return List.copyOf(shown);
    }

    /**
     * Records a debt.
     *
     * @throws com.budgetowl.common.ForbiddenException for a {@code VIEWER}
     * @throws ConflictException {@code debt-limit-reached}
     * @throws NotFoundException if the account or the bill is not this household's
     * @throws InvalidRequestException {@code terms-over-determined} ({@code 422}), {@code
     *     terms-unsolvable} ({@code 422}), or {@code validation-failed} naming the field
     */
    @Transactional
    public DebtDetailView create(UUID actorId, NewDebt requested) {
        HouseholdMember membership = memberships.requireWriteAccess(actorId);
        Household household = membership.household();

        if (debts.countByHouseholdId(household.id()) >= MAXIMUM_PER_HOUSEHOLD) {
            throw new ConflictException(
                    ErrorCode.DEBT_LIMIT_REACHED,
                    "a household is limited to " + MAXIMUM_PER_HOUSEHOLD + " debts");
        }

        Account account =
                requested.accountId() == null
                        ? null
                        : links.requireAccount(requested.accountId(), household.id());
        if (account != null) {
            // Any account is accepted (#176 review, L4): an older phone lists every account, and
            // the API only grows. Net worth counts a debt held anywhere but a card (NetWorthRules);
            // the current clients offer cards only.
            requireCardNotInThePlan(household.id(), account);
        }
        Currency currency = currencyFor(requested.currency(), account, household);

        Money balance =
                AmountText.parse(
                        requested.balance(), currency, AmountText.Sign.NOT_NEGATIVE, "balance");
        if (!balance.isPositive()) {
            // A debt CREATED at zero is nothing to reduce. Distinct from a debt that has REACHED
            // zero, which is how one is paid off — and from an overpaid one, which is negative and
            // must still be renderable. The solver answers the same way about the same figure.
            throw new InvalidRequestException(
                    ErrorCode.TERMS_UNSOLVABLE,
                    "a debt starts from a positive balance",
                    Map.of("field", "balance"));
        }
        LocalDate balanceDate = requireNotInTheFuture(requested.balanceDate(), "balanceDate");

        Money minimumPayment =
                AmountText.parse(
                        requested.minimumPayment(),
                        currency,
                        AmountText.Sign.NOT_NEGATIVE,
                        "minimumPayment");
        Debt debt =
                Debt.of(
                        household,
                        requested.name(),
                        kindNamed(requested.kind()),
                        balance,
                        balanceDate,
                        minimumPayment);
        // The terms are drafted beside the debt, validated as a row, and written as its first,
        // undated one (ADR-0056); the debt's own columns are their mirror.
        DebtTermsRow first = DebtTermsRow.startingWith(household.id(), minimumPayment.amount());
        if (requested.type() != null) {
            debt.retype(typeOf(requested.type(), debt.kind()));
        }
        debt.servicedBy(requested.servicer());
        if (requested.originalBalance() != null) {
            debt.setOriginalBalance(
                    AmountText.parse(
                            requested.originalBalance(),
                            currency,
                            AmountText.Sign.POSITIVE,
                            "originalBalance"));
        }
        if (requested.apr() != null) {
            first.enterApr(rate(requested.apr()));
        }
        if (requested.payment() != null) {
            first.enterPayment(
                    AmountText.parse(
                                    requested.payment(),
                                    currency,
                                    AmountText.Sign.POSITIVE,
                                    "payment")
                            .amount());
        }
        enterHorizon(first, requested.monthsLeft(), requested.payoffMonth());
        if (account != null) {
            debt.heldAt(account.id());
        }
        if (requested.creditLimit() != null) {
            requireOwnLimitAllowed(debt, account);
            debt.setCreditLimit(
                    AmountText.parse(
                            requested.creditLimit(),
                            currency,
                            AmountText.Sign.POSITIVE,
                            "creditLimit"));
        }
        if (requested.billId() != null) {
            debt.minimumPaidBy(links.requireBill(requested.billId(), household.id()));
        }
        debt.payAt(requested.payUrl());
        applyOptional(debt, first, requested.optional(), currency);

        requireWithinDegreesOfFreedom(first);
        requireDeterminedAtCreation(first);

        termHistory.mirror(debt, first);
        Debt saved = save(debt);
        termHistory.writeFirst(saved, first);
        requireSolvableTerms(saved, first);
        log.info(
                "debt created householdId={} debtId={} byUserId={} kind={}",
                household.id(),
                saved.id(),
                actorId,
                saved.kind());
        return detail(household, saved);
    }

    /**
     * <b>Add to debt plan</b> on a card: a debt held at the card that takes its balance from the
     * card's ledger (docs/features/money-flow.md, "Cards and the debt plan"). Named after the card,
     * in its currency, owing what the card owes today.
     *
     * @param aprText the rate, or null to take the card's own APR; one of the two is required
     * @throws com.budgetowl.common.ForbiddenException for a {@code VIEWER}
     * @throws NotFoundException if the account is not this household's card
     * @throws ConflictException {@code card-in-debt-plan}, {@code account-archived}, {@code
     *     debt-limit-reached}
     * @throws InvalidRequestException {@code terms-unsolvable} for a card that owes nothing, or
     *     {@code validation-failed} naming the field
     */
    @Transactional
    public DebtDetailView addCard(
            UUID actorId, UUID accountId, String minimumPayment, String aprText) {
        HouseholdMember membership = memberships.requireWriteAccess(actorId);
        Household household = membership.household();

        // Held until the transaction ends (L1): two adds, a follow or a put-back at one card queue
        // here, cards before debts as every card path takes them.
        Account card = links.lockAccount(accountId, household.id());
        if (!card.isCard()) {
            throw new NotFoundException("no such card");
        }
        if (card.isArchived()) {
            throw new ConflictException(
                    ErrorCode.ACCOUNT_ARCHIVED, "the card is archived; un-archive it first");
        }
        if (debts.existsByHouseholdIdAndAccountIdAndBalanceFromAccountTrue(
                household.id(), card.id())) {
            throw new ConflictException(
                    ErrorCode.CARD_IN_DEBT_PLAN, "this card is already in the debt plan");
        }
        if (debts.countByHouseholdId(household.id()) >= MAXIMUM_PER_HOUSEHOLD) {
            throw new ConflictException(
                    ErrorCode.DEBT_LIMIT_REACHED,
                    "a household is limited to " + MAXIMUM_PER_HOUSEHOLD + " debts");
        }
        if (debts.findHeldAt(household.id(), card.id()).stream()
                .anyMatch(held -> !held.isArchived() && !held.isBalanceFromAccount())) {
            // A manually tracked debt held at the card already counts its payments; the card's own
            // ledger beside it would count each one twice (ADR-0058).
            throw new ConflictException(
                    ErrorCode.CARD_HAS_DEBT,
                    "a debt is already tracked at this card; archive or delete it first");
        }
        Currency currency = card.currency();
        Money owed = balances.owedByCard(card);
        if (!owed.isPositive()) {
            throw new InvalidRequestException(
                    ErrorCode.TERMS_UNSOLVABLE,
                    "the card owes nothing to plan for",
                    Map.of("field", "balance"));
        }
        BigDecimal apr = aprText != null ? rate(aprText) : card.cardTerms().apr();
        if (apr == null) {
            throw new InvalidRequestException(
                    ErrorCode.VALIDATION_FAILED,
                    "the card has no APR; give one",
                    Map.of("field", "apr"));
        }

        String name =
                card.name().length() > Debt.NAME_MAX_LENGTH
                        ? card.name().substring(0, Debt.NAME_MAX_LENGTH).strip()
                        : card.name();
        Money minimum =
                AmountText.parse(
                        minimumPayment, currency, AmountText.Sign.NOT_NEGATIVE, "minimumPayment");
        Debt debt = cardBacked(household, card, name, owed, minimum);
        DebtTermsRow first = DebtTermsRow.startingWith(household.id(), minimum.amount());
        first.enterApr(apr);
        Debt saved = saveNew(debt, first);
        log.info(
                "card added to the debt plan householdId={} debtId={} accountId={} byUserId={}",
                household.id(),
                saved.id(),
                card.id(),
                actorId);
        return detail(household, saved);
    }

    /**
     * <b>Follow the linked card</b> (ADR-0092): a hand-kept card debt becomes one that reads its
     * balance from the household's card account, in one transaction.
     *
     * <p>The hand-kept debt is <b>archived, not rewritten</b>: its payments, kept balances, terms
     * and paid planned extras stay on it exactly as they were, so every figure it ever showed still
     * means what it meant, and it leaves the plan and net worth as any archived debt does. A new
     * debt is created as <b>Add to debt plan</b> creates one (held at the card, balance from its
     * ledger, {@code CONFIRMED} today), with the old debt's name, type, servicer, pay address,
     * place in a custom order, roll-over choice, and the minimum, APR and extra per month in force
     * this month. It names the old debt in {@code replaces_debt_id}.
     *
     * <p>What moves, explicitly:
     *
     * <ul>
     *   <li>the <b>bill link</b> moves to the new debt (a card-backed debt may name a bill,
     *       ADR-0058) and is cleared on the old one, which {@code ux_debts_bill_id} requires;
     *   <li><b>planned extras</b> of this month or later with nothing paid against them move to the
     *       new debt. One with a payment linked stays with the old debt, as the planned-extra rules
     *       already hold such a row to its debt; it is archived with it and counts for nothing, so
     *       the payment and the plan never count it twice (ADR-0058);
     *   <li><b>logged payments</b> stay on the old debt. The card's ledger already holds the money
     *       that reached the card, so nothing is copied.
     * </ul>
     *
     * @param version the hand-kept debt's version, as read
     * @throws com.budgetowl.common.ForbiddenException for a {@code VIEWER}
     * @throws NotFoundException if the debt or the card is not this household's, or the account is
     *     not a card
     * @throws ConflictException {@code stale-version}, {@code debt-archived}, {@code
     *     debt-paid-off}, {@code card-in-debt-plan} (the debt already reads its card, or the card
     *     already has a card-backed debt), {@code card-has-debt} (another hand-kept debt is held at
     *     the card), {@code account-archived}, {@code debt-limit-reached}
     * @throws InvalidRequestException {@code validation-failed} naming {@code accountId} (not a
     *     card debt, another currency) or {@code apr} (no rate to carry), {@code terms-unsolvable}
     *     for a card that owes nothing
     */
    @Transactional
    public DebtDetailView followCard(UUID actorId, UUID debtId, UUID accountId, long version) {
        HouseholdMember membership = memberships.requireWriteAccess(actorId);
        Household household = membership.household();
        // The debt is read first, unlocked, so another household's debt is a 404 before any card is
        // looked at. Then the card is held, and then the debt, in the order every card path takes
        // them (cards, then debts): a payment logged on the old debt while it is archived would
        // land
        // on a debt that has just left the plan, and two follows of one card would both pass.
        require(debtId, household.id());
        Account card = links.lockAccount(accountId, household.id());
        Debt handKept = locks.lock(debtId, household.id());
        requireCurrentVersion(handKept.version(), version);
        if (handKept.isBalanceFromAccount()) {
            throw new ConflictException(
                    ErrorCode.CARD_IN_DEBT_PLAN, "this debt already reads its card");
        }
        if (handKept.isArchived()) {
            throw new ConflictException(
                    ErrorCode.DEBT_ARCHIVED, "this debt is archived; put it back first");
        }
        requireNotSettled(handKept);
        if (handKept.kind() != DebtKind.CREDIT_CARD) {
            throw new InvalidRequestException(
                    ErrorCode.VALIDATION_FAILED,
                    "only a card or line of credit can follow a card",
                    Map.of("field", "accountId", "reason", "not-a-card-debt"));
        }

        if (!card.isCard()) {
            throw new NotFoundException("no such card");
        }
        if (card.isArchived()) {
            throw new ConflictException(
                    ErrorCode.ACCOUNT_ARCHIVED, "the card is archived; un-archive it first");
        }
        Currency currency = handKept.currency();
        if (!card.currency().equals(currency)) {
            throw new InvalidRequestException(
                    ErrorCode.VALIDATION_FAILED,
                    "this card is in a different currency from this debt",
                    Map.of("field", "accountId", "reason", "currency-mismatch"));
        }
        if (debts.existsByHouseholdIdAndAccountIdAndBalanceFromAccountTrue(
                household.id(), card.id())) {
            throw new ConflictException(
                    ErrorCode.CARD_IN_DEBT_PLAN, "this card is already in the debt plan");
        }
        if (debts.findHeldAt(household.id(), card.id()).stream()
                .anyMatch(held -> !held.isArchived() && !held.id().equals(handKept.id()))) {
            throw new ConflictException(
                    ErrorCode.CARD_HAS_DEBT, "another debt is already tracked at this card");
        }
        if (debts.countByHouseholdId(household.id()) >= MAXIMUM_PER_HOUSEHOLD) {
            throw new ConflictException(
                    ErrorCode.DEBT_LIMIT_REACHED,
                    "a household is limited to " + MAXIMUM_PER_HOUSEHOLD + " debts");
        }
        Money owed = balances.owedByCard(card);
        if (!owed.isPositive()) {
            throw new InvalidRequestException(
                    ErrorCode.TERMS_UNSOLVABLE,
                    "the card owes nothing to plan for",
                    Map.of("field", "balance"));
        }

        YearMonth month = YearMonth.from(balances.today());
        DebtTermsRow inForce = termHistory.inForce(handKept, month);
        BigDecimal apr = inForce.apr().orElse(card.cardTerms().apr());
        if (apr == null) {
            throw new InvalidRequestException(
                    ErrorCode.VALIDATION_FAILED,
                    "neither the debt nor the card has an APR; enter one on the debt first",
                    Map.of("field", "apr"));
        }
        Money minimum = Money.of(inForce.minimumPayment(), currency);
        UUID bill = handKept.billId().orElse(null);

        // The old debt leaves the plan first, and gives up its bill, so the bill's unique link is
        // free when the new debt takes it in the same flush.
        handKept.minimumPaidBy(null);
        handKept.archive(balances.now());
        save(handKept);

        Debt followed = cardBacked(household, card, handKept.name(), owed, minimum);
        followed.retype(handKept.type());
        handKept.servicer().ifPresent(followed::servicedBy);
        handKept.payUrl().ifPresent(followed::payAt);
        handKept.customOrder().ifPresent(followed::placeAt);
        followed.takeNoRollOver(handKept.noRollOver());
        followed.takeOverFrom(handKept);
        followed.minimumPaidBy(bill);
        DebtTermsRow first = DebtTermsRow.startingWith(household.id(), minimum.amount());
        first.enterApr(apr);
        inForce.extraPerMonth().ifPresent(first::setExtraPerMonth);
        Debt saved = saveNew(followed, first);

        int moved = moveUnpaidPlannedExtras(household.id(), handKept.id(), saved.id(), month);
        if (moved > 0) {
            plans.snapshotAfterPlannedExtraChange(household);
        }
        log.info(
                "debt follows its card householdId={} debtId={} replacedDebtId={} accountId={}"
                        + " plannedExtrasMoved={} byUserId={}",
                household.id(),
                saved.id(),
                handKept.id(),
                card.id(),
                moved,
                actorId);
        return detail(household, saved);
    }

    /**
     * Moves the old debt's planned extras of {@code current} or later with nothing paid against
     * them to the new debt. A row with a payment linked keeps its debt, as {@code
     * PlannedExtraService} holds it there, and a past row is history.
     *
     * @return how many moved
     */
    private int moveUnpaidPlannedExtras(
            UUID householdId, UUID fromDebtId, UUID toDebtId, YearMonth current) {
        int moved = 0;
        for (PlannedExtraBook.Row row : plannedExtras.book(householdId, current).rows()) {
            if (fromDebtId.equals(row.debtId())
                    && !row.month().isBefore(current)
                    && row.paid().signum() == 0) {
                DebtPlannedExtra extra =
                        plannedExtraRows
                                .findOne(householdId, row.id())
                                .orElseThrow(() -> new NotFoundException("no such planned extra"));
                extra.retarget(toDebtId);
                plannedExtraRows.saveAndFlush(extra);
                moved++;
            }
        }
        return moved;
    }

    /** A new debt held at {@code card} that reads its balance from the card's ledger. */
    private Debt cardBacked(
            Household household, Account card, String name, Money owed, Money minimum) {
        Debt debt = Debt.of(household, name, DebtKind.CREDIT_CARD, owed, balances.today(), minimum);
        debt.heldAt(card.id());
        debt.takeBalanceFromAccount();
        return debt;
    }

    /** Saves a new debt with its first terms row, refusing terms that cannot be solved. */
    private Debt saveNew(Debt debt, DebtTermsRow first) {
        requireWithinDegreesOfFreedom(first);
        requireDeterminedAtCreation(first);
        termHistory.mirror(debt, first);
        Debt saved = save(debt);
        termHistory.writeFirst(saved, first);
        requireSolvableTerms(saved, first);
        return saved;
    }

    /**
     * The terms editor: a three-way change per solver field.
     *
     * <p>Absent leaves a field alone, an explicit null <b>releases</b> it to the solver, and a
     * value enters it. It never infers "absent means release": a field dropped by accident would
     * silently change what the household believes about its own payoff date.
     *
     * @throws ConflictException {@code stale-version}, {@code debt-paid-off}
     * @throws InvalidRequestException {@code terms-over-determined}, {@code terms-unsolvable}
     */
    @Transactional
    public DebtDetailView update(UUID actorId, UUID debtId, DebtChanges changes) {
        HouseholdMember membership = memberships.requireWriteAccess(actorId);
        Household household = membership.household();
        Debt debt = require(debtId, household.id());
        Currency currency = debt.currency();

        requireCurrentVersion(debt.version(), changes.version());
        requireNotSettled(debt);

        // The dated terms are changed on a copy of the row in force in the month the change starts
        // in (ADR-0056); an older client names no month, so its edit starts this one and never
        // touches an earlier month.
        YearMonth currentMonth = YearMonth.from(balances.today());
        YearMonth from =
                changes.effectiveMonth() == null
                        ? currentMonth
                        : CalendarRange.within(changes.effectiveMonth(), "effectiveMonth");
        if (changes.effectiveMonth() != null && !mentionsDatedTerms(changes)) {
            // Refused rather than ignored, as a bill's effectiveFrom is: the household would
            // believe it had scheduled a change.
            throw new InvalidRequestException(
                    ErrorCode.VALIDATION_FAILED,
                    "send the terms that take effect",
                    Map.of("field", "effectiveMonth"));
        }
        DebtTermsRow base = termHistory.inForce(debt, from);
        DebtTermsRow draft = DebtTermsRow.copyFrom(base, from);

        if (changes.name() != null) {
            debt.rename(changes.name());
        }
        if (changes.kind() != null) {
            debt.reclassify(kindNamed(changes.kind()));
        }
        if (changes.type() != null) {
            debt.retype(typeOf(changes.type(), changes.kind() == null ? null : debt.kind()));
        }
        switch (changes.servicer()) {
            case Change.Unchanged<String> ignored -> {
                // Not mentioned.
            }
            case Change.Cleared<String> ignored -> debt.servicedBy(null);
            case Change.SetTo<String> named -> debt.servicedBy(named.value());
        }
        if (changes.minimumPayment() != null) {
            draft.setMinimumPayment(
                    AmountText.parse(
                                    changes.minimumPayment(),
                                    currency,
                                    AmountText.Sign.NOT_NEGATIVE,
                                    "minimumPayment")
                            .amount());
        }
        switch (changes.originalBalance()) {
            case Change.Unchanged<String> ignored -> {
                // Not mentioned.
            }
            case Change.Cleared<String> ignored -> debt.setOriginalBalance(null);
            case Change.SetTo<String> baseline ->
                    debt.setOriginalBalance(
                            AmountText.parse(
                                    baseline.value(),
                                    currency,
                                    AmountText.Sign.POSITIVE,
                                    "originalBalance"));
        }

        boolean termsTouched = applyTerms(draft, changes, currency);

        if (debt.isBalanceFromAccount()
                && !(changes.accountId() instanceof Change.Unchanged<UUID>)) {
            // Its account is the record of what it owes. A bill may be linked (ADR-0058): it is
            // then marked paid by card payments, and writes no payment of its own.
            throw fromItsCard();
        }
        switch (changes.accountId()) {
            case Change.Unchanged<UUID> ignored -> {
                // Not mentioned.
            }
            case Change.Cleared<UUID> ignored -> debt.heldAt(null);
            case Change.SetTo<UUID> held -> {
                Account account = links.requireAccount(held.value(), household.id());
                if (!account.currency().equals(currency)) {
                    // The account owns the currency of anything held at it, and a debt's currency
                    // is not independently settable. Refused rather than silently reinterpreting
                    // every figure already recorded against this debt.
                    throw new InvalidRequestException(
                            ErrorCode.VALIDATION_FAILED,
                            "this account is in a different currency from this debt",
                            Map.of("field", "accountId"));
                }
                if (!account.id().equals(debt.accountId().orElse(null))) {
                    requireCardNotInThePlan(household.id(), account);
                }
                debt.heldAt(account.id());
            }
        }
        switch (changes.creditLimit()) {
            case Change.Unchanged<String> ignored -> {
                // Not mentioned. A limit kept while the debt moved to a card is ignored, not lost.
            }
            case Change.Cleared<String> ignored -> debt.setCreditLimit(null);
            case Change.SetTo<String> limit -> {
                requireOwnLimitAllowed(
                        debt,
                        debt.accountId()
                                .map(held -> links.requireAccount(held, household.id()))
                                .orElse(null));
                debt.setCreditLimit(
                        AmountText.parse(
                                limit.value(), currency, AmountText.Sign.POSITIVE, "creditLimit"));
            }
        }
        switch (changes.billId()) {
            case Change.Unchanged<UUID> ignored -> {
                // Not mentioned.
            }
            case Change.Cleared<UUID> ignored -> debt.minimumPaidBy(null);
            case Change.SetTo<UUID> paidBy ->
                    debt.minimumPaidBy(links.requireBill(paidBy.value(), household.id()));
        }
        switch (changes.customOrder()) {
            case Change.Unchanged<Integer> ignored -> {
                // Not mentioned.
            }
            case Change.Cleared<Integer> ignored -> debt.placeAt(null);
            case Change.SetTo<Integer> placed -> debt.placeAt(placed.value());
        }
        switch (changes.payUrl()) {
            case Change.Unchanged<String> ignored -> {
                // Not mentioned.
            }
            case Change.Cleared<String> ignored -> debt.payAt(null);
            case Change.SetTo<String> url -> debt.payAt(url.value());
        }
        applyOptional(debt, draft, changes.optional(), currency);

        requireWithinDegreesOfFreedom(draft);
        boolean termsWritten = termHistory.replaceFrom(debt, from, base, draft);
        if (termsWritten) {
            // The version must move although only terms rows may have changed, or a writer
            // holding the old one would be let through.
            debt.touch();
        }
        Debt saved = save(debt);
        if (termsTouched && !from.isAfter(currentMonth)) {
            // Only when the terms moved, and only when they apply now: a change scheduled for a
            // later month is checked against the balance of a month that has not come. A debt
            // whose balance has fallen past its entered horizon can be legitimately unsolvable,
            // and refusing to rename it would make the row unmaintainable.
            requireSolvableTerms(saved, draft);
        }
        log.info(
                "debt updated householdId={} debtId={} byUserId={}",
                household.id(),
                debtId,
                actorId);
        return detail(household, saved);
    }

    /**
     * Names the bill whose occurrence pays this debt, from the bill form ({@code BillDebts}).
     *
     * @throws ConflictException {@code debt-paid-off}, or {@code conflict} when the bill already
     *     pays another debt. A card in the plan may link a bill (ADR-0058)
     */
    @Transactional
    public void linkToBill(UUID actorId, UUID debtId, UUID billId) {
        HouseholdMember membership = memberships.requireWriteAccess(actorId);
        Household household = membership.household();
        Debt debt = require(debtId, household.id());
        requireNotSettled(debt);
        debt.minimumPaidBy(links.requireBill(billId, household.id()));
        save(debt);
        log.info(
                "debt linked to a bill householdId={} debtId={} billId={} byUserId={}",
                household.id(),
                debtId,
                billId,
                actorId);
    }

    /** Takes the debt and its own payment history. No transactions, ever. */
    @Transactional
    public void delete(UUID actorId, UUID debtId) {
        HouseholdMember membership = memberships.requireWriteAccess(actorId);
        UUID householdId = membership.household().id();
        Debt debt = require(debtId, householdId);
        // The DELETE takes the row lock a payment writer may hold; the wait is bounded like theirs.
        locks.boundWaits();
        debts.delete(debt);
        log.info("debt deleted householdId={} debtId={} byUserId={}", householdId, debtId, actorId);
    }

    /** Idempotent: archiving an archived debt is the state the caller asked for. */
    @Transactional
    public DebtDetailView archive(UUID actorId, UUID debtId) {
        return setArchived(actorId, debtId, true);
    }

    @Transactional
    public DebtDetailView unarchive(UUID actorId, UUID debtId) {
        return setArchived(actorId, debtId, false);
    }

    /**
     * Confirms or corrects the balance from a statement.
     *
     * <p><b>A statement wins</b>, and the gap is logged rather than applied silently: where the
     * figure disagrees with the arithmetic, a {@code STATEMENT_CORRECTION} row records the
     * difference and the anchor moves to the confirmed figure. History is never adjusted to agree
     * with the present.
     *
     * <p>This is also the one write a settled debt accepts: a correction is how a household says
     * the balance came back.
     */
    @Transactional
    public DebtDetailView confirmBalance(
            UUID actorId, UUID debtId, BalanceConfirmation confirmation) {
        HouseholdMember membership = memberships.requireWriteAccess(actorId);
        Household household = membership.household();
        // Locked as every payment write is: the correction is taken against the derived balance,
        // and a payment logged in between would leave the anchor disagreeing with the statement.
        Debt debt = locks.lock(debtId, household.id());
        if (debt.isBalanceFromAccount()) {
            throw fromItsCard();
        }
        Currency currency = debt.currency();

        Money confirmed =
                AmountText.parse(
                        confirmation.balance(), currency, AmountText.Sign.NOT_NEGATIVE, "balance");
        LocalDate asOf = requireNotInTheFuture(confirmation.balanceDate(), "balanceDate");
        boolean corrected =
                reanchor(
                        household.id(),
                        debt,
                        confirmed,
                        asOf,
                        BalanceSource.CONFIRMED,
                        confirmation.note());
        Debt saved = save(debt);
        log.info(
                "debt balance confirmed householdId={} debtId={} byUserId={} corrected={}",
                household.id(),
                debtId,
                actorId,
                corrected);
        return detail(household, saved);
    }

    /**
     * The debt's amortization schedule: its rows in the plan, or its own projection where the plan
     * does not rank it. Read-only, household-scoped, and a {@code VIEWER} may read it.
     *
     * @throws NotFoundException for a debt that is not this household's, as everywhere
     */
    @Transactional(readOnly = true)
    public ScheduleView schedule(UUID actorId, UUID debtId) {
        Household household = memberships.requireMembership(actorId).household();
        List<DebtFacts> all = balances.factsFor(household.id(), true);
        DebtFacts facts = null;
        for (DebtFacts candidate : all) {
            if (candidate.id().equals(debtId)) {
                facts = candidate;
            }
        }
        if (facts == null) {
            throw new NotFoundException("no such debt");
        }
        Currency currency = facts.debt().currency();
        if (!facts.balance().isPositive()) {
            return ScheduleView.of("OWN", currency, List.of(), "paid-off");
        }
        PlanAllocation allocation = plans.allocationsFor(household, all).get(facts.id());
        if (allocation != null && !allocation.months().isEmpty()) {
            return ScheduleView.of(
                    "PLAN",
                    currency,
                    allocation.months(),
                    allocation.payoffMonth() == null ? NEVER_CLEARS : null);
        }
        Terms terms = terms(facts, allocation);
        return ScheduleView.of(
                "OWN", currency, terms.months(), terms.months().isEmpty() ? terms.reason() : null);
    }

    private static final String NEVER_CLEARS = Projection.Reason.NEVER_CLEARS.code();

    // ------------------------------------------------------------------------ view assembly

    /**
     * One debt's page.
     *
     * <p>The allocation comes from the <b>whole</b> ladder, never from this debt alone: a ladder of
     * one would hand it the entire surplus and the page would promise a payment the plan does not
     * make. That mistake is invisible on a household with one debt, which is exactly the shape of
     * the test somebody writes first.
     */
    private DebtDetailView detail(Household household, Debt debt) {
        List<DebtFacts> all = balances.factsFor(household.id(), true);
        DebtFacts facts = null;
        for (DebtFacts candidate : all) {
            if (candidate.id().equals(debt.id())) {
                facts = candidate;
            }
        }
        if (facts == null) {
            throw new NotFoundException("no such debt");
        }
        PlanAllocation allocation = plans.allocationsFor(household, all).get(facts.id());
        Terms terms = terms(facts, allocation);

        BalanceSeries.Series pace =
                terms.months().isEmpty()
                        ? BalanceSeries.Series.empty()
                        : BalanceSeries.of(
                                facts.firstPaymentMonth(),
                                BalanceSeries.openings(terms.months()),
                                PayoffPlanService.MAXIMUM_SERIES_POINTS);
        BalanceSeries.Series atMinimum = minimumSeries(facts);

        // Against "each debt at its own minimum", from the debt's next payment month, where Gone by
        // starts too, exactly as the plan compares it: only for a debt the plan ranks, and never
        // for one with no rate, which is ranked at 0% and would show a $0 saving.
        InterestSaved saved = null;
        PlanView.BeforeAfter beforeAfter = null;
        if (allocation != null && facts.balance().isPositive() && !facts.aprDerivable()) {
            saved = InterestSaved.rateUnknown();
        } else if (allocation != null && facts.balance().isPositive()) {
            Projection baseline = plans.baseline(facts);
            saved =
                    InterestSaved.of(
                            baseline, allocation.totalInterest(), allocation.payoffMonth());
            if (baseline instanceof Projection.Cleared cleared && !allocation.months().isEmpty()) {
                beforeAfter =
                        beforeAfterOf(
                                YearMonth.from(balances.today()),
                                cleared.months(),
                                allocation.months(),
                                debt.currency());
            }
        }
        BalanceSeries.Series inYourPlan = inYourPlanSeries(allocation);
        return new DebtDetailView(
                view(facts, allocation, terms, cardLimits(debt.householdId(), List.of(debt))),
                pace.points(),
                atMinimum.points(),
                Math.max(Math.max(pace.stride(), atMinimum.stride()), inYourPlan.stride()),
                terms.payment() != null && terms.payment().equals(facts.terms().minimumPayment()),
                saved,
                beforeAfter,
                inYourPlan.points());
    }

    /**
     * The plan's allocation for this debt, drawn only when a planned extra reaches it (#126). From
     * the plan's month 1, as {@code beforeAfterOf} draws the plan line. Empty otherwise, so a
     * household without planned extras sees nothing new.
     */
    private BalanceSeries.Series inYourPlanSeries(PlanAllocation allocation) {
        if (allocation == null || allocation.months().isEmpty()) {
            return BalanceSeries.Series.empty();
        }
        boolean reached = false;
        for (ProjectionMonth month : allocation.months()) {
            reached |= month.plannedExtra().isPositive();
        }
        return reached
                ? BalanceSeries.of(
                        YearMonth.from(balances.today()),
                        BalanceSeries.openings(allocation.months()),
                        PayoffPlanService.MAXIMUM_SERIES_POINTS)
                : BalanceSeries.Series.empty();
    }

    private static PlanView.BeforeAfter beforeAfterOf(
            YearMonth first,
            List<ProjectionMonth> baseline,
            List<ProjectionMonth> plan,
            Currency currency) {
        // Each line from its own first month: the plan's from the plan's month 1, the baseline's
        // from the debt's next payment month.
        int cap = PayoffPlanService.MAXIMUM_SERIES_POINTS;
        YearMonth baselineFirst = baseline.get(0).month();
        BalanceSeries.Series baselineBalance =
                BalanceSeries.of(baselineFirst, BalanceSeries.openings(baseline), cap);
        BalanceSeries.Series planBalance =
                BalanceSeries.of(first, BalanceSeries.openings(plan), cap);
        return new PlanView.BeforeAfter(
                baselineBalance.points(),
                planBalance.points(),
                BalanceSeries.of(
                                baselineFirst,
                                InterestSaved.cumulativeInterest(
                                        baselineFirst, List.of(baseline), currency),
                                cap)
                        .points(),
                BalanceSeries.of(
                                first,
                                InterestSaved.cumulativeInterest(first, List.of(plan), currency),
                                cap)
                        .points(),
                Math.max(baselineBalance.stride(), planBalance.stride()));
    }

    /**
     * The <em>"if you'd paid the minimum"</em> line.
     *
     * <p>Empty where the minimum never clears the balance — the common real case for a card, since
     * a real minimum is a percentage of the balance and a household entering last month's flat
     * figure hits it legitimately. A line that is not there is the honest rendering of a comparison
     * that does not exist.
     */
    private BalanceSeries.Series minimumSeries(DebtFacts facts) {
        if (!facts.balance().isPositive()) {
            return BalanceSeries.Series.empty();
        }
        MonthlyTerms monthly = facts.monthly();
        Projection projection =
                monthly.changesAfter(facts.currentMonth())
                        ? balances.solver()
                                .project(
                                        facts.balance(),
                                        monthly::aprIn,
                                        monthly::minimumIn,
                                        facts.firstPaymentMonth(),
                                        facts.firstMonth())
                        : balances.solver()
                                .project(
                                        facts.balance(),
                                        facts.apr(),
                                        facts.terms().minimumPayment(),
                                        facts.firstPaymentMonth(),
                                        facts.firstMonth());
        if (projection instanceof Projection.Cleared cleared) {
            return BalanceSeries.of(
                    facts.firstPaymentMonth(),
                    BalanceSeries.openings(cleared.months()),
                    PayoffPlanService.MAXIMUM_SERIES_POINTS);
        }
        return BalanceSeries.Series.empty();
    }

    /**
     * A debt's own limit is for a revolving debt with no card behind it (#64): a debt held at a
     * card uses the card's, so the limit is entered once.
     */
    private static void requireOwnLimitAllowed(Debt debt, Account heldAt) {
        if (debt.kind() != DebtKind.CREDIT_CARD) {
            throw new InvalidRequestException(
                    ErrorCode.VALIDATION_FAILED,
                    "only a card or a line of credit has a credit limit",
                    Map.of("field", "creditLimit", "reason", "not-revolving"));
        }
        if (heldAt != null && heldAt.isCard()) {
            throw new InvalidRequestException(
                    ErrorCode.VALIDATION_FAILED,
                    "this debt is held at a card; set the limit on the card",
                    Map.of("field", "creditLimit", "reason", "limit-on-card"));
        }
    }

    /**
     * What a request needs to say how full each revolving debt's limit is, read once per request
     * rather than once per debt (#64): the household's thresholds, and the card accounts the
     * request's revolving debts are held at, in one query.
     */
    /**
     * What the views of a set of debts look up once: the cards they are held at, with the usage
     * thresholds, and when the bank behind each loan it keeps was last reached (#174, rule 33b).
     */
    private record CardLimits(
            UsageThresholds thresholds, Map<UUID, Account> cards, Map<UUID, BankCheck> bankChecks) {

        /** The card [debt] is held at, whose limit is the debt's. */
        Optional<Account> heldAt(Debt debt) {
            return debt.kind() != DebtKind.CREDIT_CARD
                    ? Optional.empty()
                    : debt.accountId().map(cards::get);
        }
    }

    private CardLimits cardLimits(UUID householdId, List<Debt> debts) {
        Set<UUID> held = new HashSet<>();
        for (Debt debt : debts) {
            if (debt.kind() == DebtKind.CREDIT_CARD) {
                debt.accountId().ifPresent(held::add);
            }
        }
        return new CardLimits(
                cardUsage.thresholds(householdId),
                links.cardsAmong(householdId, held),
                bankFeed.checks(householdId));
    }

    /**
     * How much of a revolving debt's limit its balance uses: the card's limit when it is held at a
     * card, its own otherwise; null for an installment debt or with no limit.
     */
    private static CreditUsage creditUsage(
            Debt debt, Optional<Account> card, Money balance, UsageThresholds thresholds) {
        if (debt.kind() != DebtKind.CREDIT_CARD) {
            return null;
        }
        Money limit =
                card.isPresent()
                        ? Optional.ofNullable(card.get().cardTerms().creditLimit())
                                .map(figure -> Money.of(figure, balance.currency()))
                                .orElse(null)
                        : debt.creditLimit().orElse(null);
        return limit == null ? null : CreditUsage.of(balance, limit, thresholds);
    }

    private DebtView view(DebtFacts facts, PlanAllocation allocation, CardLimits limits) {
        return view(facts, allocation, terms(facts, allocation), limits);
    }

    private DebtView view(
            DebtFacts facts, PlanAllocation allocation, Terms terms, CardLimits limits) {
        Debt debt = facts.debt();
        Money paidOff = facts.paidOffSoFar().orElse(null);
        Optional<Account> card = limits.heldAt(debt);
        return new DebtView(
                debt.id(),
                debt.name(),
                debt.kind().name(),
                debt.type().name(),
                debt.servicer().orElse(null),
                debt.currency().getCurrencyCode(),
                facts.balance(),
                facts.balanceSource().name(),
                facts.balanceAsOf(),
                facts.estimatedMonths(),
                facts.stale(),
                facts.anchoredBalance(),
                debt.anchorDate(),
                facts.aprDerivable() ? facts.apr() : null,
                facts.aprSource(),
                facts.aprDerivable(),
                facts.terms().minimumPayment(),
                debt.originalBalance().orElse(null),
                paidOff,
                progressPercent(debt.originalBalance().orElse(null), facts.balance()),
                terms.payment(),
                terms.paymentSource(),
                terms.monthsLeft(),
                terms.payoffMonth(),
                terms.horizonSource(),
                terms.totalInterest(),
                terms.reason(),
                allocation == null ? null : allocation.rung(),
                allocation == null ? null : allocation.minimum(),
                allocation == null ? null : allocation.extra(),
                debt.accountId().orElse(null),
                debt.isBalanceFromAccount(),
                debt.billId().orElse(null),
                debt.payUrl().orElse(null),
                // A linked bill and debt share an address when only one has it.
                debt.payUrl()
                        .or(
                                () ->
                                        debt.billId()
                                                .flatMap(
                                                        bill ->
                                                                links.billPayUrl(
                                                                        bill, debt.householdId())))
                        .orElse(null),
                debt.customOrder().orElse(null),
                debt.isArchived(),
                debt.paidOffAt().orElse(null),
                facts.paymentCount(),
                facts.terms().escrowPerPayment().orElse(null),
                facts.terms().insurancePerPayment().orElse(null),
                facts.terms().feesPerPayment().orElse(null),
                facts.terms().extraPerMonth().orElse(null),
                debt.billSplitConfirmed(),
                facts.own().split(),
                facts.terms().originalTermMonths().orElse(null),
                OriginationCheck.of(facts),
                debt.noRollOver(),
                allocation == null ? null : allocation.payoffMonth(),
                allocation == null ? null : allocation.rollOver(),
                facts.monthly().nextChangeAfter(facts.currentMonth()).orElse(null),
                debt.creditLimit().orElse(null),
                card.isPresent(),
                creditUsage(debt, card, facts.balance(), limits.thresholds()),
                limits.bankChecks().get(debt.id()),
                debt.version(),
                debt.replacesDebtId().orElse(null));
    }

    /**
     * Fills in whichever solver field is not supplied, and says where each figure came from.
     *
     * <p>Three cases, which are the three the feature doc sets out:
     *
     * <ol>
     *   <li>a payment and a horizon entered: the <b>rate</b> was the target, and it is already
     *       solved in the facts — the installment-loan case;
     *   <li>a horizon entered and no payment: the <b>payment</b> is the target, so the plan shows
     *       this debt's <em>required</em> payment rather than its allocation;
     *   <li>otherwise the <b>horizon</b> is the target, paid with the entered payment, the plan's
     *       allocation, or — with no plan yet — the minimum, which is what makes "enough to rank
     *       them" true for a debt one minute old.
     * </ol>
     */
    private Terms terms(DebtFacts facts, PlanAllocation allocation) {
        DebtTermsInForce held = facts.terms();
        Money balance = facts.balance();
        Money entered = held.payment().orElse(null);
        Horizon horizon = DebtBalanceService.horizonOf(held, facts.firstPaymentMonth());
        // A change of terms scheduled for a later month is read month by month (ADR-0056); with
        // none, the recurrence below is the one it always was.
        MonthlyTerms monthly = facts.monthly();
        boolean dated = monthly.changesAfter(facts.currentMonth());

        if (!balance.isPositive()) {
            // Nothing to project: a settled or overpaid debt has no horizon, and its payment is
            // whatever the household last said it was.
            return new Terms(
                    entered,
                    entered == null ? TermSource.FROM_PLAN : TermSource.ENTERED,
                    held.monthsLeft().orElse(null),
                    held.payoffMonth().orElse(null),
                    held.hasEnteredHorizon() ? TermSource.ENTERED : TermSource.SOLVED,
                    null,
                    null,
                    List.of());
        }

        if (entered != null && horizon != null) {
            Projection projection =
                    dated
                            ? balances.solver()
                                    .project(
                                            balance,
                                            monthly::aprIn,
                                            month -> monthly.paymentIn(month).orElse(entered),
                                            facts.firstPaymentMonth(),
                                            facts.firstMonth())
                            : balances.solver()
                                    .project(
                                            balance,
                                            facts.apr(),
                                            entered,
                                            facts.firstPaymentMonth(),
                                            facts.firstMonth());
            return horizonEntered(held, entered, TermSource.ENTERED, projection);
        }
        if (horizon != null) {
            TermsSolution solution =
                    balances.solver()
                            .solve(
                                    DebtTerms.solvingPayment(
                                                    balance,
                                                    facts.apr(),
                                                    horizon,
                                                    facts.firstPaymentMonth())
                                            .withFirstMonth(facts.firstMonth()));
            return switch (solution) {
                case TermsSolution.Solved solved ->
                        horizonEntered(
                                held,
                                solved.terms().payment(),
                                TermSource.SOLVED,
                                solved.projection());
                case TermsSolution.Unsolvable ignored ->
                        new Terms(
                                null,
                                TermSource.SOLVED,
                                held.monthsLeft().orElse(null),
                                held.payoffMonth().orElse(null),
                                TermSource.ENTERED,
                                null,
                                ErrorCode.TERMS_UNSOLVABLE.code(),
                                List.of());
            };
        }

        Money paying = entered;
        TermSource payingSource = TermSource.ENTERED;
        Function<YearMonth, Money> byMonth = null;
        Money planShare = allocation == null ? Money.zero(held.currency()) : allocation.planExtra();
        if (paying == null) {
            // From the plan, and the minimum where the plan has no order to give — the debt is
            // not in the ladder, or the ladder pays nothing at all.
            paying = allocation == null ? held.minimumPayment() : allocation.monthlyAmount();
            payingSource = TermSource.FROM_PLAN;
            OwnPayments own = facts.own();
            if (!own.isMinimumOnly()) {
                // Paid on its bill's dates, or with its own extra (ADR-0047): its own payment in
                // each month, plus the plan's share, which is the same every month.
                byMonth = month -> monthly.ownIn(month).paymentIn(month).plus(planShare);
                paying = byMonth.apply(facts.firstPaymentMonth());
            }
        }
        if (dated) {
            // Each month pays what that month's terms say: an entered payment, the debt's own
            // payment with the plan's share, or the allocation moved by what the minimum moved.
            Money standing = paying;
            Money minimumNow = held.minimumPayment();
            Money zero = Money.zero(held.currency());
            byMonth =
                    month -> {
                        Optional<Money> enteredThen = monthly.paymentIn(month);
                        if (enteredThen.isPresent()) {
                            return enteredThen.get();
                        }
                        OwnPayments own = monthly.ownIn(month);
                        if (own.isMinimumOnly() && facts.own().isMinimumOnly()) {
                            Money moved = standing.plus(own.minimum().minus(minimumNow));
                            return moved.isNegative() ? zero : moved;
                        }
                        return own.paymentIn(month).plus(planShare);
                    };
            paying = byMonth.apply(facts.firstPaymentMonth());
        }
        Projection projection =
                dated
                        ? balances.solver()
                                .project(
                                        balance,
                                        monthly::aprIn,
                                        byMonth,
                                        facts.firstPaymentMonth(),
                                        facts.firstMonth())
                        : byMonth == null
                                ? balances.solver()
                                        .project(
                                                balance,
                                                facts.apr(),
                                                paying,
                                                facts.firstPaymentMonth(),
                                                facts.firstMonth())
                                : balances.solver()
                                        .project(
                                                balance,
                                                facts.apr(),
                                                byMonth,
                                                facts.firstPaymentMonth(),
                                                facts.firstMonth());
        if (projection instanceof Projection.Cleared cleared) {
            return new Terms(
                    paying,
                    payingSource,
                    cleared.monthsLeft(),
                    cleared.payoffMonth(),
                    TermSource.SOLVED,
                    cleared.totalInterest(),
                    null,
                    cleared.months());
        }
        return new Terms(
                paying,
                payingSource,
                null,
                null,
                TermSource.SOLVED,
                null,
                ((Projection.None) projection).reason().code(),
                List.of());
    }

    /** The two cases where the household entered the horizon, so both faces are reported. */
    private static Terms horizonEntered(
            DebtTermsInForce held, Money paying, TermSource payingSource, Projection projection) {
        Integer monthsLeft = held.monthsLeft().orElse(null);
        YearMonth payoffMonth = held.payoffMonth().orElse(null);
        if (projection instanceof Projection.Cleared cleared) {
            return new Terms(
                    paying,
                    payingSource,
                    monthsLeft == null ? Integer.valueOf(cleared.monthsLeft()) : monthsLeft,
                    payoffMonth == null ? cleared.payoffMonth() : payoffMonth,
                    TermSource.ENTERED,
                    cleared.totalInterest(),
                    null,
                    cleared.months());
        }
        return new Terms(
                paying,
                payingSource,
                monthsLeft,
                payoffMonth,
                TermSource.ENTERED,
                null,
                ((Projection.None) projection).reason().code(),
                List.of());
    }

    /**
     * How much of the original balance has gone.
     *
     * <p>Absent when there is no baseline, rather than 0%: a progress bar at zero on a revolving
     * card is a claim nobody made. {@code HALF_UP} rather than money's {@code HALF_EVEN} for the
     * reason {@code TransferService}'s implied rate gives — this is a ratio printed beside two
     * exact figures, nothing sums it, and no balance depends on it.
     */
    private static BigDecimal progressPercent(Money original, Money balance) {
        if (original == null || !original.isPositive()) {
            return null;
        }
        return original.minus(balance)
                .amount()
                .multiply(ONE_HUNDRED)
                .divide(original.amount(), PERCENT_SCALE, RoundingMode.HALF_UP);
    }

    private static DebtFigures figures(
            List<DebtFacts> facts,
            Currency base,
            YearMonth month,
            Set<UUID> billsAlreadyCounted,
            Money planExtra,
            List<MonthTerm.NotCounted> archived,
            Set<UUID> goneDebts,
            PlanPayoffs payoffs) {
        Money owed = Money.zero(base);
        Money minimums = Money.zero(base);
        Money notInBills = Money.zero(base);
        int count = 0;
        List<DebtFigures.Share> shares = new ArrayList<>();
        List<MonthTerm.NotCounted> notCounted = new ArrayList<>(archived);
        for (DebtFacts debt : facts) {
            // The plan's own test, so this summary and the plan count the same minimums.
            if (!debt.isInThePlan()) {
                continue;
            }
            count++;
            if (!debt.debt().currency().equals(base)) {
                // Counted, listed, and not added in: a combined figure across currencies would
                // need a rate the instance may not have (ADR-0022).
                notCounted.add(
                        new MonthTerm.NotCounted(
                                debt.id(), debt.debt().name(), MonthTerm.Reason.OTHER_CURRENCY));
                continue;
            }
            owed = owed.plus(debt.balance());
            if (payoffs.clearedBefore(debt.id(), month)) {
                // The plan pays it off before this month (ADR-0081): no minimum, no share, and
                // its bill stopped with it. What it paid rolls on in the plan's extra.
                notCounted.add(
                        new MonthTerm.NotCounted(
                                debt.id(), debt.debt().name(), MonthTerm.Reason.PAID_OFF_BY_PLAN));
                continue;
            }
            if (goneDebts.contains(debt.id())) {
                // A scenario says this debt is gone (#135): it still counts as owed and in the
                // plan, but it asks for no minimum this month and has no share.
                continue;
            }
            // The minimum the row in force in this month says (ADR-0056): a past month keeps the
            // minimum it had, and next January's change does not touch this one.
            Money minimum = debt.monthly().minimumIn(month);
            minimums = minimums.plus(minimum);
            // "In bills" means THIS MONTH'S BILLS TERM ACTUALLY CARRIED IT — not that the debt
            // names a bill. Retired, yearly-and-not-due, and skipped all leave the link in place
            // while contributing nothing to the total, and treating the debt as covered would
            // leave that minimum counted in neither term, raising `left` by it silently.
            UUID carriedBy =
                    debt.debt().billId().filter(billsAlreadyCounted::contains).orElse(null);
            // A month a yearly or every-few-months bill skips (#210): the bill pays the debt on
            // its own dates, so the minimum it stands for asks nothing this month.
            // The rules in force in THAT month (ADR-0056), as the payoff ladder reads them: a
            // minimum raised from January is judged against the bill from January on.
            boolean skipped = carriedBy == null && debt.monthly().ownIn(month).skips(month);
            Money counted = skipped ? Money.zero(base) : minimum;
            if (carriedBy == null) {
                notInBills = notInBills.plus(counted);
            }
            shares.add(new DebtFigures.Share(debt.id(), debt.debt().name(), counted, carriedBy));
        }
        shares.sort(
                Comparator.comparing(
                                (DebtFigures.Share share) -> share.name().toLowerCase(Locale.ROOT))
                        .thenComparing(DebtFigures.Share::debtId));
        return new DebtFigures(owed, count, minimums, notInBills, planExtra, shares, notCounted);
    }

    // ------------------------------------------------------------------------------- internals

    /**
     * The optional figures (ADR-0047). After the bill link, because linking another bill asks for
     * its split again: giving a part, or saying the split is confirmed, answers it.
     */
    private static void applyOptional(
            Debt debt, DebtTermsRow terms, OptionalTerms optional, Currency currency) {
        boolean answered =
                applyAmount(
                                optional.escrowPerPayment(),
                                "escrowPerPayment",
                                currency,
                                terms::setEscrowPerPayment)
                        | applyAmount(
                                optional.insurancePerPayment(),
                                "insurancePerPayment",
                                currency,
                                terms::setInsurancePerPayment)
                        | applyAmount(
                                optional.feesPerPayment(),
                                "feesPerPayment",
                                currency,
                                terms::setFeesPerPayment);
        applyAmount(optional.extraPerMonth(), "extraPerMonth", currency, terms::setExtraPerMonth);
        switch (optional.originalTermMonths()) {
            case Change.Unchanged<Integer> ignored -> {
                // Not mentioned.
            }
            case Change.Cleared<Integer> ignored -> terms.setOriginalTermMonths(null);
            case Change.SetTo<Integer> term -> terms.setOriginalTermMonths(term.value());
        }
        if (optional.noRollOver() != null) {
            debt.takeNoRollOver(optional.noRollOver());
        }
        if (answered || Boolean.TRUE.equals(optional.billSplitConfirmed())) {
            debt.confirmBillSplit();
        }
    }

    /**
     * @return whether the change mentioned the field at all
     */
    private static boolean applyAmount(
            Change<String> change,
            String field,
            Currency currency,
            java.util.function.Consumer<BigDecimal> set) {
        switch (change) {
            case Change.Unchanged<String> ignored -> {
                return false;
            }
            case Change.Cleared<String> ignored -> set.accept(null);
            case Change.SetTo<String> value ->
                    set.accept(
                            AmountText.parse(
                                            value.value(),
                                            currency,
                                            AmountText.Sign.NOT_NEGATIVE,
                                            field)
                                    .amount());
        }
        return true;
    }

    private DebtDetailView setArchived(UUID actorId, UUID debtId, boolean archived) {
        HouseholdMember membership = memberships.requireWriteAccess(actorId);
        Household household = membership.household();
        Debt read = require(debtId, household.id());
        // A debt at a card holds the card first (L1), as every card path does, so a put-back and a
        // follow or an Add to debt plan at the same card queue rather than both passing the checks.
        // Putting back holds the other half of its follow too (ADR-0092): that debt's card, then
        // both rows. Two members putting back both halves at once then queue at the card, and the
        // second reads the first in the plan and is refused, even when this debt is at no card.
        List<Debt> chain = archived ? List.of() : followChain(household.id(), read);
        Set<UUID> accounts = new TreeSet<>();
        read.accountId().ifPresent(accounts::add);
        for (Debt other : chain) {
            other.accountId().ifPresent(accounts::add);
        }
        // Accounts in UUID order, as a transfer and a check-in take more than one; then the debts.
        for (UUID account : accounts) {
            links.lockAccount(account, household.id());
        }
        List<UUID> rows = new ArrayList<>();
        rows.add(debtId);
        chain.forEach(other -> rows.add(other.id()));
        locks.lockInOrder(household.id(), rows);
        Debt debt = locks.lock(debtId, household.id());
        if (archived) {
            debt.archive(balances.now());
        } else {
            if (debt.isArchived()) {
                requireAloneAtItsCard(household.id(), debt);
                takeBackItsBill(household.id(), debt);
            }
            debt.unarchive();
        }
        Debt saved = save(debt);
        log.info(
                "debt {} householdId={} debtId={} byUserId={}",
                archived ? "archived" : "unarchived",
                household.id(),
                debtId,
                actorId);
        return detail(household, saved);
    }

    /**
     * Applies the three-way change to each solver field.
     *
     * @return whether any of them moved, which is what decides if the result has to solve
     */
    private boolean applyTerms(DebtTermsRow debt, DebtChanges changes, Currency currency) {
        boolean touched = false;
        switch (changes.apr()) {
            case Change.Unchanged<String> ignored -> {
                // Not mentioned: left exactly as it was, entered or solved.
            }
            case Change.Cleared<String> ignored -> {
                debt.releaseApr();
                touched = true;
            }
            case Change.SetTo<String> rate -> {
                debt.enterApr(rate(rate.value()));
                touched = true;
            }
        }
        switch (changes.payment()) {
            case Change.Unchanged<String> ignored -> {
                // Not mentioned.
            }
            case Change.Cleared<String> ignored -> {
                debt.releasePayment();
                touched = true;
            }
            case Change.SetTo<String> made -> {
                debt.enterPayment(
                        AmountText.parse(
                                        made.value(), currency, AmountText.Sign.POSITIVE, "payment")
                                .amount());
                touched = true;
            }
        }

        boolean monthsMentioned = !(changes.monthsLeft() instanceof Change.Unchanged<Integer>);
        boolean monthMentioned = !(changes.payoffMonth() instanceof Change.Unchanged<YearMonth>);
        if (changes.monthsLeft() instanceof Change.SetTo<Integer> months
                && changes.payoffMonth() instanceof Change.SetTo<YearMonth>) {
            throw new InvalidRequestException(
                    ErrorCode.VALIDATION_FAILED,
                    "monthsLeft and payoffMonth are one unknown with two faces; send one",
                    Map.of("field", "payoffMonth", "months", months.value()));
        }
        if (changes.monthsLeft() instanceof Change.SetTo<Integer> months) {
            debt.enterMonthsLeft(months.value());
            touched = true;
        } else if (changes.payoffMonth() instanceof Change.SetTo<YearMonth> month) {
            debt.enterPayoffMonth(month.value());
            touched = true;
        } else if (monthsMentioned || monthMentioned) {
            // Either face released releases the horizon: they are one unknown.
            debt.releaseHorizon();
            touched = true;
        }
        return touched;
    }

    private static void enterHorizon(DebtTermsRow debt, Integer monthsLeft, YearMonth payoffMonth) {
        if (monthsLeft != null && payoffMonth != null) {
            throw new InvalidRequestException(
                    ErrorCode.VALIDATION_FAILED,
                    "monthsLeft and payoffMonth are one unknown with two faces; send one",
                    Map.of("field", "payoffMonth"));
        }
        if (monthsLeft != null) {
            debt.enterMonthsLeft(monthsLeft);
        } else if (payoffMonth != null) {
            debt.enterPayoffMonth(payoffMonth);
        }
    }

    /**
     * Refuses an over-determined set, <b>naming the fields</b>.
     *
     * <p>Never by dropping one: a number the household typed must not be quietly replaced by a
     * computed one. {@code ck_debts_degrees_of_freedom} says the same thing where no caller can
     * bypass it, and {@link #save} turns its violation into this same answer.
     */
    private static void requireWithinDegreesOfFreedom(DebtTermsRow debt) {
        if (debt.isOverDetermined()) {
            throw new InvalidRequestException(
                    ErrorCode.TERMS_OVER_DETERMINED,
                    "apr, payment and the horizon are three values for a two-value equation",
                    Map.of("fields", List.of("apr", "payment", "payoffMonth")));
        }
        if (debt.hasBothFacesOfTheHorizon()) {
            throw new InvalidRequestException(
                    ErrorCode.VALIDATION_FAILED,
                    "monthsLeft and payoffMonth are one unknown with two faces; send one",
                    Map.of("field", "payoffMonth"));
        }
    }

    /**
     * A new debt needs enough to project from: a rate, or a payment and a horizon together.
     *
     * <p>A rate on its own is <b>enough</b> — the payment then comes from the plan, or falls back
     * to the minimum — which is what makes onboarding's three fields (balance, APR, minimum) a
     * complete debt.
     */
    private static void requireDeterminedAtCreation(DebtTermsRow debt) {
        if (debt.apr().isEmpty() && !(debt.payment().isPresent() && debt.hasEnteredHorizon())) {
            throw new InvalidRequestException(
                    ErrorCode.VALIDATION_FAILED,
                    "a rate is required unless a payment and a horizon are both given",
                    Map.of("field", "apr"));
        }
    }

    /**
     * Refuses terms with no answer in them, naming the field at fault.
     *
     * <p>A horizon the balance cannot reach at any non-negative rate, a payoff month in the past, a
     * payment that clears at every rate. Distinct from {@code never-clears}, which is a term set
     * that is <b>accepted and stored</b> with its projection reported absent.
     */
    private void requireSolvableTerms(Debt saved, DebtTermsRow row) {
        DebtFacts facts = balances.factsFor(saved);
        // The terms just written, as money: the row in force now is this one wherever this runs.
        DebtTermsInForce debt = new DebtTermsInForce(saved.currency(), row);
        YearMonth firstPaymentMonth = facts.firstPaymentMonth();
        if (debt.payoffMonth().isPresent()
                && !Horizon.isSolvableSpan(debt.payoffMonth().orElseThrow(), firstPaymentMonth)) {
            // Both directions, from one predicate. A payoff month in the past and one eleven
            // billion months out are the same answer — a well-formed request the solver cannot
            // answer — and bounding only the near side left the far side to overflow into a 500.
            throw unsolvable(
                    "payoffMonth",
                    "a payoff month outside the "
                            + DebtTermsSolver.MAX_MONTHS
                            + " months a projection covers");
        }
        if (!facts.aprDerivable() && debt.apr().isEmpty()) {
            throw unsolvable(
                    "apr", "no rate follows from this balance, payment and horizon together");
        }
        if (debt.payment().isEmpty() && debt.hasEnteredHorizon()) {
            Horizon horizon = DebtBalanceService.horizonOf(debt, firstPaymentMonth);
            if (horizon == null) {
                throw unsolvable(
                        "monthsLeft", "a horizon beyond " + DebtTermsSolver.MAX_MONTHS + " months");
            }
            TermsSolution solution =
                    balances.solver()
                            .solve(
                                    DebtTerms.solvingPayment(
                                                    facts.balance(),
                                                    facts.apr(),
                                                    horizon,
                                                    firstPaymentMonth)
                                            .withFirstMonth(facts.firstMonth()));
            if (solution instanceof TermsSolution.Unsolvable refused) {
                throw unsolvable(refused.field().code(), refused.detail());
            }
        }
    }

    private static InvalidRequestException unsolvable(String field, String detail) {
        return new InvalidRequestException(
                ErrorCode.TERMS_UNSOLVABLE, detail, Map.of("field", field));
    }

    /**
     * The currency a debt is denominated in.
     *
     * <p>The account's where it is held at one — the account owns that fact, exactly as it does for
     * a transaction — otherwise the household's base currency, or whatever the caller asked for.
     * Asking for one that disagrees with the account is refused rather than ignored: a client that
     * believed it had set a currency and had not would be reading every figure in the wrong unit.
     */
    private static Currency currencyFor(String requested, Account account, Household household) {
        if (account != null) {
            if (requested != null
                    && !requested.equalsIgnoreCase(account.currency().getCurrencyCode())) {
                throw new InvalidRequestException(
                        ErrorCode.VALIDATION_FAILED,
                        "a debt held at an account is in that account's currency",
                        Map.of("field", "currency"));
            }
            return account.currency();
        }
        if (requested == null) {
            return household.baseCurrency();
        }
        try {
            return Currency.getInstance(requested.strip().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException unknown) {
            throw new InvalidRequestException(
                    ErrorCode.VALIDATION_FAILED, "unknown currency", Map.of("field", "currency"));
        }
    }

    private static BigDecimal rate(String text) {
        return RateText.parse(text, "apr");
    }

    private static DebtKind kindNamed(String name) {
        if (name == null) {
            throw new InvalidRequestException(
                    ErrorCode.VALIDATION_FAILED, "a debt has a kind", Map.of("field", "kind"));
        }
        try {
            return DebtKind.valueOf(name.strip().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException unknown) {
            throw new InvalidRequestException(
                    ErrorCode.VALIDATION_FAILED, "unknown debt kind", Map.of("field", "kind"));
        }
    }

    /**
     * The type named, which must be one of {@code kind}'s where a kind was sent beside it.
     *
     * @param kind the kind the same request named, or null where it named none
     */
    private static DebtType typeOf(String name, DebtKind kind) {
        DebtType type;
        try {
            type = DebtType.valueOf(name.strip().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException unknown) {
            throw new InvalidRequestException(
                    ErrorCode.VALIDATION_FAILED, "unknown debt type", Map.of("field", "type"));
        }
        if (kind != null && type.kind() != kind) {
            throw new InvalidRequestException(
                    ErrorCode.VALIDATION_FAILED,
                    "a credit card and a line of credit are the only revolving types",
                    Map.of("field", "type"));
        }
        return type;
    }

    /**
     * Moves a locked debt's anchor to a figure somebody (or the bank) stated (rule: <b>a statement
     * wins</b>, and the gap is logged rather than applied silently). Shared by Confirm balance and
     * a bank-linked loan (bank-connections.md rule 32b), which differ only in the source recorded.
     *
     * @return whether the figure disagreed with the arithmetic, so a correction row was written
     */
    boolean reanchor(
            UUID householdId,
            Debt debt,
            Money confirmed,
            LocalDate asOf,
            BalanceSource source,
            String note) {
        Currency currency = debt.currency();

        DebtFacts before = balances.factsFor(debt);
        Money derived = before.balance();
        Money difference = confirmed.minus(derived);
        if (source == BalanceSource.LINKED_STATEMENT) {
            bankCorrection(householdId, debt, asOf, difference, derived);
        } else if (!difference.isZero()) {
            // This writes a payment row, so it is bound by the same cap as logging one. Checked
            // only inside the `if`: a confirmation that agrees with the derived figure writes
            // nothing, and refusing it at the cap would make a debt at 2,000 payments impossible
            // to confirm the balance of.
            DebtPaymentService.requireRoomForAPayment(payments, householdId, debt.id());

            // The row runs the other way to a payment: a statement that says the balance is
            // HIGHER is a negative amount against a rising balance, which is why no sign
            // constraint exists on these columns.
            payments.saveAndFlush(
                    annotated(
                            DebtPayment.of(
                                    debt,
                                    asOf,
                                    difference.negated(),
                                    Money.zero(currency),
                                    derived,
                                    PaymentProvenance.STATEMENT_CORRECTION),
                            note));
        }

        // The anchor is the figure as at the START of its date, and the derivation re-applies the
        // payments recorded on that date. So the anchor has to absorb them, or the balance on
        // screen would differ from the statement figure by exactly the payments the household
        // logged that day — which is the one case where "the anchor is the statement" and "a
        // payment made today moves the balance" cannot both be literally true.
        debt.anchorAt(confirmed.plus(sameDayPrincipal(debt, asOf)), asOf, source);
        if (confirmed.isPositive()) {
            debt.reopen();
        } else {
            // A debt the estimate had already cleared left the ladder then, not now.
            debt.settle(before.clearedAt().orElseGet(balances::now));
        }
        return !difference.isZero();
    }

    /**
     * The bank's correction for its day (rule 32b): at most one row per debt per day, so a second
     * differing figure that day amends the first rather than adding to it, and a figure that comes
     * back to the arithmetic removes it. Outside the payments cap, so no bank fills it.
     */
    private void bankCorrection(
            UUID householdId, Debt debt, LocalDate asOf, Money difference, Money derived) {
        Currency currency = debt.currency();
        Optional<DebtPayment> sameDay =
                payments.findByHouseholdIdAndDebtIdAndPaidDateAndFromBankTrue(
                        householdId, debt.id(), asOf);
        if (sameDay.isEmpty()) {
            if (!difference.isZero()) {
                payments.saveAndFlush(
                        DebtPayment.of(
                                        debt,
                                        asOf,
                                        difference.negated(),
                                        Money.zero(currency),
                                        derived,
                                        PaymentProvenance.STATEMENT_CORRECTION)
                                .fromTheBank());
            }
            return;
        }
        if (difference.isZero()) {
            return;
        }
        DebtPayment row = sameDay.get();
        Money amended = Money.of(row.amount(), currency).minus(difference);
        if (amended.isZero()) {
            // Flushed by the anchor's own query below, which reads this table.
            payments.delete(row);
        } else {
            row.correctAmount(amended);
            payments.saveAndFlush(row);
        }
    }

    /** A balance's date: see {@link DebtDates} — not before 1900, not after today anywhere. */
    private LocalDate requireNotInTheFuture(LocalDate date, String field) {
        return DebtDates.requirePlausible(date, field, balances.now());
    }

    /**
     * The principal the anchor's own date will re-apply, which the anchor therefore has to carry.
     *
     * <p>Zero in the ordinary case — a statement dated after the last payment — so the anchor is
     * the statement figure exactly.
     */
    private Money sameDayPrincipal(Debt debt, LocalDate asOf) {
        BigDecimal paid = payments.principalPaidOnOrAfter(debt.householdId(), debt.id(), asOf);
        return paid == null ? Money.zero(debt.currency()) : Money.of(paid, debt.currency());
    }

    private static DebtPayment annotated(DebtPayment payment, String note) {
        payment.annotate(note);
        return payment;
    }

    private Debt require(UUID debtId, UUID householdId) {
        return debts.findByIdAndHouseholdId(debtId, householdId)
                .orElseThrow(() -> new NotFoundException("no such debt"));
    }

    /** See {@code AccountService.requireCurrentVersion} — the clear message, not the control. */
    private static void requireCurrentVersion(long actual, long expected) {
        if (actual != expected) {
            throw new ConflictException(
                    ErrorCode.STALE_VERSION, "the debt changed since it was read");
        }
    }

    /** Whether the change names any field a month dates (ADR-0056). */
    private static boolean mentionsDatedTerms(DebtChanges changes) {
        OptionalTerms optional = changes.optional();
        return changes.minimumPayment() != null
                || !(changes.apr() instanceof Change.Unchanged<String>)
                || !(changes.payment() instanceof Change.Unchanged<String>)
                || !(changes.monthsLeft() instanceof Change.Unchanged<Integer>)
                || !(changes.payoffMonth() instanceof Change.Unchanged<YearMonth>)
                || !(optional.escrowPerPayment() instanceof Change.Unchanged<String>)
                || !(optional.insurancePerPayment() instanceof Change.Unchanged<String>)
                || !(optional.feesPerPayment() instanceof Change.Unchanged<String>)
                || !(optional.extraPerMonth() instanceof Change.Unchanged<String>)
                || !(optional.originalTermMonths() instanceof Change.Unchanged<Integer>);
    }

    /**
     * A settled debt takes no new terms.
     *
     * <p>Confirming a balance is the way back: it is the one write that reopens one, because a
     * correction is a household saying the balance came back rather than editing a plan.
     */
    static void requireNotSettled(Debt debt) {
        if (debt.isPaidOff()) {
            throw new ConflictException(
                    ErrorCode.DEBT_PAID_OFF,
                    "this debt is paid off; confirm a balance to reopen it");
        }
    }

    /**
     * A manually tracked debt may not be held at a card that is in the plan: the plan counts every
     * payment into the card, and the debt would count it again. New writes only; a debt held there
     * before stays as it is.
     */
    private void requireCardNotInThePlan(UUID householdId, Account account) {
        if (account.isCard()
                && debts.findHeldAt(householdId, account.id()).stream()
                        .anyMatch(held -> !held.isArchived() && held.isBalanceFromAccount())) {
            throw new ConflictException(
                    ErrorCode.CARD_HAS_DEBT,
                    "this card is in the debt plan and is tracked by its own ledger");
        }
    }

    /**
     * Putting a debt back must not make two records of one card (ADR-0058, ADR-0092): a hand-kept
     * debt and the card-backed debt that took it over, or a hand-kept debt and a card-backed debt
     * held at the same card. Refused rather than counted twice; the person removes one first.
     */
    private void requireAloneAtItsCard(UUID householdId, Debt debt) {
        if (debts.existsByHouseholdIdAndReplacesDebtIdAndArchivedFalse(householdId, debt.id())) {
            throw new ConflictException(
                    ErrorCode.DEBT_FOLLOWS_CARD,
                    "the card-backed debt that took this one over is in the plan");
        }
        Optional<UUID> replaced = debt.replacesDebtId();
        if (replaced.isPresent()
                && debts.findByIdAndHouseholdId(replaced.get(), householdId)
                        .filter(other -> !other.isArchived())
                        .isPresent()) {
            throw new ConflictException(
                    ErrorCode.DEBT_FOLLOWS_CARD, "the debt this one took over is in the plan");
        }
        Optional<UUID> account = debt.accountId();
        if (account.isPresent()
                && debts.findHeldAt(householdId, account.get()).stream()
                        .anyMatch(
                                held ->
                                        !held.id().equals(debt.id())
                                                && !held.isArchived()
                                                && (held.isBalanceFromAccount()
                                                        || debt.isBalanceFromAccount()))) {
            throw new ConflictException(
                    ErrorCode.CARD_HAS_DEBT, "another debt in the plan already tracks this card");
        }
    }

    /**
     * Putting back one half of a follow gives it back the bill the other half holds (M1, ADR-0092):
     * the other half is out of the plan, so its bill link would otherwise leave the bill paying a
     * debt nobody plans, the minimum counted beside the bill, and payments no longer marking it.
     * Both ways: the old debt takes it back from a card-backed debt that followed it, and a
     * card-backed debt put back takes it back from the old debt it replaced. Only from a debt out
     * of the plan, and only when this debt names no bill of its own. The rows are held: {@link
     * #setArchived} locked the whole chain.
     */
    private void takeBackItsBill(UUID householdId, Debt debt) {
        if (debt.billId().isPresent()) {
            return;
        }
        List<Debt> chain = new ArrayList<>(followChain(householdId, debt));
        // The one most recently removed first: it held the bill last.
        chain.sort(
                Comparator.comparing(
                                (Debt other) -> other.archivedAt().orElse(Instant.MIN),
                                Comparator.reverseOrder())
                        .thenComparing(other -> other.id().toString()));
        for (Debt other : chain) {
            Optional<UUID> bill = other.billId();
            if (other.isArchived() && bill.isPresent()) {
                other.minimumPaidBy(null);
                save(other);
                debt.minimumPaidBy(bill.get());
                return;
            }
        }
    }

    /**
     * The other debts of this debt's follow (ADR-0092): the card-backed debts that took it over,
     * archived ones included, and the debt it took over, if it did. A chain is one step long, as a
     * card-backed debt cannot follow a card.
     */
    private List<Debt> followChain(UUID householdId, Debt debt) {
        List<Debt> chain =
                new ArrayList<>(debts.findByHouseholdIdAndReplacesDebtId(householdId, debt.id()));
        debt.replacesDebtId()
                .flatMap(replaced -> debts.findByIdAndHouseholdId(replaced, householdId))
                .ifPresent(chain::add);
        return List.copyOf(chain);
    }

    /** A card in the plan is paid, and its balance moved, from the card's own page. */
    static ConflictException fromItsCard() {
        return new ConflictException(
                ErrorCode.DEBT_BALANCE_FROM_ACCOUNT,
                "this debt's balance comes from its card; record the change there");
    }

    /**
     * Saves and flushes, turning the degrees-of-freedom constraint's violation into the same {@code
     * 422} the edge gives.
     *
     * <p>The edge check above is the good path; this is the control. {@code
     * ck_debts_degrees_of_freedom} is what still holds for an importer or a caller nobody has
     * written yet, and a {@code 500} is the wrong way to report a rule the API documents.
     */
    private Debt save(Debt debt) {
        try {
            return debts.saveAndFlush(debt);
        } catch (DataIntegrityViolationException violation) {
            if (mentions(violation, "ck_debts_degrees_of_freedom")) {
                throw new InvalidRequestException(
                        ErrorCode.TERMS_OVER_DETERMINED,
                        "the stored terms over-determine the equation",
                        Map.of("fields", List.of("apr", "payment", "payoffMonth")));
            }
            if (mentions(violation, "ux_debts_bill_id")) {
                throw new ConflictException(
                        ErrorCode.CONFLICT, "that bill already pays another debt's minimum");
            }
            if (mentions(violation, "ux_debts_replaces_debt")) {
                // Two follows of one hand-kept debt at once: the second is told it already has one.
                throw new ConflictException(
                        ErrorCode.DEBT_FOLLOWS_CARD,
                        "a card-backed debt in the plan already took this debt over");
            }
            if (mentions(violation, "ux_debts_account_balance_from_account")) {
                // Two members pressing Add to debt plan at once both passed the look-up.
                throw new ConflictException(
                        ErrorCode.CARD_IN_DEBT_PLAN, "this card is already in the debt plan");
            }
            throw violation;
        }
    }

    /** See {@code BillService.mentions} — matched on our own constraint name, not on text. */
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
     * The terms, filled in, with the provenance of each figure and the ledger they imply.
     *
     * @param months the projection's rows, empty where there is no projection. Not exposed: the
     *     chart's bounded series is built from it and the 600 rows themselves never leave the
     *     service
     */
    private record Terms(
            Money payment,
            TermSource paymentSource,
            Integer monthsLeft,
            YearMonth payoffMonth,
            TermSource horizonSource,
            Money totalInterest,
            String reason,
            List<ProjectionMonth> months) {}
}
