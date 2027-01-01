package com.budgetowl.checkin.service;

import com.budgetowl.bill.domain.OccurrenceStatus;
import com.budgetowl.bill.domain.StatusSource;
import com.budgetowl.bill.service.StatusRecord;
import com.budgetowl.checkin.domain.AnswerChoice;
import com.budgetowl.checkin.domain.AnswerShape;
import com.budgetowl.checkin.domain.CheckIn;
import com.budgetowl.checkin.domain.CheckInAnswer;
import com.budgetowl.checkin.domain.CheckInRefusal;
import com.budgetowl.checkin.domain.CheckInRefusal.Stale;
import com.budgetowl.checkin.domain.ItemKeys;
import com.budgetowl.checkin.domain.ItemKind;
import com.budgetowl.checkin.domain.StaleReason;
import com.budgetowl.checkin.persistence.CheckInAnswerRepository;
import com.budgetowl.checkin.persistence.CheckInLedgerRepository;
import com.budgetowl.checkin.persistence.CheckInRepository;
import com.budgetowl.checkin.persistence.LedgerRow;
import com.budgetowl.checkin.service.CheckInViews.ChargeReason;
import com.budgetowl.checkin.service.Picture.Item;
import com.budgetowl.checkin.service.Picture.Target;
import com.budgetowl.common.ConflictException;
import com.budgetowl.common.DomainException;
import com.budgetowl.common.ErrorCode;
import com.budgetowl.common.HouseholdDay;
import com.budgetowl.common.Money;
import com.budgetowl.common.NotFoundException;
import com.budgetowl.debt.service.NewDebtPayment;
import com.budgetowl.household.domain.Household;
import com.budgetowl.period.persistence.CategoryRow;
import com.budgetowl.planlink.service.PlanLinkService;
import com.budgetowl.transaction.service.TransactionService;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.SortedSet;
import java.util.TreeSet;
import java.util.UUID;
import java.util.function.Consumer;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Completes a check-in: <b>everything, in one database transaction, or nothing</b>
 * (docs/features/weekly-check-in.md, "Completing a check-in").
 *
 * <ol>
 *   <li>The caller has already checked the role and locked the check-in row ({@code
 *       CheckInService.complete}).
 *   <li>The transactions the completion will act on are locked, in id order, so nothing can
 *       re-file, attach, pair or edit them between the check and the write.
 *   <li>Everything is re-derived under those locks and the digest compared with the basis the
 *       person saw.
 *   <li>Every answer is re-checked, collecting every failure rather than the first.
 *   <li>Answers are applied <b>through the owning services</b> — never by writing their tables — in
 *       the order the feature doc fixes: step 1's occurrence statuses, step 2's categories then
 *       payee rules, step 3's attaches then charge rules then the debt-plan prompts, step 4's
 *       payment or contribution.
 *   <li>The snapshot is written and the row closed.
 * </ol>
 *
 * <p>Any refusal from an owning service — a goal or a debt at its cap, an occurrence recorded a
 * moment ago — and a deadlock PostgreSQL detects and aborts are reported as {@code 409
 * check-in-stale} for that item, and the whole transaction rolls back.
 *
 * <p><b>It never moves money and never creates, deletes, pairs or splits a transaction.</b> The
 * only transaction write is {@link TransactionService#recategorise}, which {@code
 * CheckInArchitectureTest} holds.
 */
@Service
public class CheckInCompletion {

    private final CheckInPictures pictures;
    private final CheckInLedgerRepository ledger;
    private final CheckInRepository checkIns;
    private final CheckInAnswerRepository answers;
    private final CheckInWriters writers;
    private final Clock clock;

    public CheckInCompletion(
            CheckInPictures pictures,
            CheckInLedgerRepository ledger,
            CheckInRepository checkIns,
            CheckInAnswerRepository answers,
            CheckInWriters writers,
            Clock clock) {
        this.pictures = pictures;
        this.ledger = ledger;
        this.checkIns = checkIns;
        this.answers = answers;
        this.writers = writers;
        this.clock = clock;
    }

    /**
     * @param checkIn the draft, already locked {@code FOR UPDATE} by the caller
     * @param sentBasis what the person last saw
     * @param sentToday the client's own date, or null ({@link HouseholdDay})
     * @throws CheckInRefusal {@code check-in-stale} with every affected item, or {@code
     *     check-in-incomplete}
     */
    @Transactional
    public void complete(
            UUID actorId,
            Household household,
            CheckIn checkIn,
            String sentBasis,
            LocalDate sentToday) {
        HouseholdDay day = HouseholdDay.of(sentToday, Instant.now(clock), LocalDate.now(clock));
        try {
            completeLocked(actorId, household, checkIn, sentBasis, day);
        } catch (PessimisticLockingFailureException deadlock) {
            // PostgreSQL detected a deadlock against a concurrent ledger edit and aborted us. A
            // re-read and a retry succeed; nothing was written.
            throw CheckInRefusal.stale(List.of(new Stale(null, StaleReason.BASIS_CHANGED)));
        }
    }

    private void completeLocked(
            UUID actorId,
            Household household,
            CheckIn checkIn,
            String sentBasis,
            HouseholdDay day) {
        UUID householdId = household.id();
        LocalDate today = LocalDate.now(clock);
        List<CheckInAnswer> stored = answers.findForCheckIn(householdId, checkIn.id());

        // Lock first, then look: every row an answer or a rule's pre-answer will act on.
        Picture first =
                pictures.derive(
                        actorId,
                        household,
                        checkIn.week(),
                        checkIn,
                        checkIn.windowStart(),
                        stored,
                        today);
        Set<UUID> toLock = new TreeSet<>();
        for (CheckInAnswer answer : stored) {
            answer.transactionId().ifPresent(toLock::add);
            // The charge a MARK_PAID will link (#115), held with the other rows, in id order.
            answer.linkedTransactionId().ifPresent(toLock::add);
        }
        for (Item item : first.items().values()) {
            if (item.row() != null && !item.question()) {
                toLock.add(item.row().id());
            }
        }
        // Accounts first, then the rows, each in UUID order: the order a transfer, a pairing and a
        // bank match take them in, so a completion and any of those queue rather than deadlock.
        AccountsToWrite accounts = accountsToWrite(actorId, household, stored);
        lockAccountsThenRows(
                account -> lockAccountFirst(actorId, account),
                ledger,
                householdId,
                accounts.ids(),
                toLock);
        Picture picture =
                pictures.derive(
                        actorId,
                        household,
                        checkIn.week(),
                        checkIn,
                        checkIn.windowStart(),
                        stored,
                        today);

        List<Stale> stale = new ArrayList<>();
        Map<String, CheckInAnswer> byKey = new HashMap<>();
        for (CheckInAnswer answer : stored) {
            byKey.put(answer.itemKey(), answer);
            StaleReason reason = recheck(householdId, answer, picture);
            if (reason != null) {
                stale.add(new Stale(answer.itemKey(), reason));
            }
        }
        // The goal's kept-in account was read before anything was locked. Read under the locks,
        // a different one is a changed surplus: it is never locked now, after the rows.
        if (accounts.goalId() != null
                && stale.stream().noneMatch(each -> ItemKeys.ALLOCATION.equals(each.itemKey()))
                && !keptInIfAny(actorId, accounts.goalId()).equals(accounts.goalKeptIn())) {
            stale.add(new Stale(ItemKeys.ALLOCATION, StaleReason.SUBJECT_CHANGED));
        }
        // One charge, one answer (#115): two answers naming the same charge can only both be
        // applied once, so every answer that names it is refused together.
        Map<UUID, List<String>> namedBy = new HashMap<>();
        for (CheckInAnswer answer : stored) {
            UUID named = null;
            if (answer.linkedTransactionId().isPresent()) {
                named = answer.linkedTransactionId().get();
            } else if (answer.itemKind() != ItemKind.OVERDUE_BILL
                    && (answer.choice() == AnswerChoice.ATTACH
                            || answer.choice() == AnswerChoice.PREPAID)) {
                named = answer.transactionId().orElse(null);
            }
            if (named != null) {
                namedBy.computeIfAbsent(named, key -> new ArrayList<>()).add(answer.itemKey());
            }
        }
        for (List<String> keys : namedBy.values()) {
            if (keys.size() > 1) {
                for (String key : keys) {
                    boolean seen = false;
                    for (Stale each : stale) {
                        seen |= key.equals(each.itemKey());
                    }
                    if (!seen) {
                        stale.add(new Stale(key, StaleReason.TRANSACTION_ATTACHED_ELSEWHERE));
                    }
                }
            }
        }
        if (!picture.basis().equals(sentBasis)) {
            stale.add(new Stale(null, StaleReason.BASIS_CHANGED));
        }
        if (!stale.isEmpty()) {
            throw CheckInRefusal.stale(stale);
        }
        if (picture.offersAllocation() && !byKey.containsKey(ItemKeys.ALLOCATION)) {
            throw CheckInRefusal.incomplete();
        }

        new Application(actorId, household, checkIn, picture, byKey, day).run();
    }

    /** Why an answer can no longer be applied as given, or null when it still can. */
    private StaleReason recheck(UUID householdId, CheckInAnswer answer, Picture picture) {
        Item item = picture.items().get(answer.itemKey());
        return switch (answer.itemKind()) {
            case OVERDUE_BILL -> recheckOverdue(householdId, answer, item, picture);
            case UNUSUAL_CHARGE, CATEGORIZE ->
                    recheckTransaction(householdId, answer, item, picture);
            case BILL_CHARGE -> recheckCharge(householdId, answer, item, picture);
            case ALLOCATION -> recheckAllocation(answer, item, picture);
            // Never stale: completion recomputes the remainder under the bill's and the fund's
            // locks, and records nothing when none is left or the month changed (D14).
            case SAVE_UP -> null;
        };
    }

    private StaleReason recheckOverdue(
            UUID householdId, CheckInAnswer answer, Item item, Picture picture) {
        UUID billId = answer.billId().orElseThrow();
        Target target = new Target(billId, answer.dueDate().orElseThrow());
        if (!picture.activeBills().contains(billId)) {
            return StaleReason.BILL_INACTIVE;
        }
        if (item == null) {
            OccurrenceStatus status = picture.occurrenceStatuses().get(target);
            return status != null && status != OccurrenceStatus.DUE
                    ? StaleReason.ALREADY_RECORDED
                    : StaleReason.SUBJECT_GONE;
        }
        if (!java.util.Objects.equals(
                answer.subjectVersion().orElse(null), item.subjectVersion())) {
            return StaleReason.ALREADY_RECORDED;
        }
        if (answer.recordDebtPayment() && !picture.debtByBill().containsKey(billId)) {
            return StaleReason.DEBT_PAID_OFF;
        }
        if (answer.linkedTransactionId().isPresent()) {
            // Locked above, so what this reads is what the link will find (#115).
            List<LedgerRow> linked =
                    ledger.rows(householdId, List.of(answer.linkedTransactionId().get()));
            if (linked.isEmpty()) {
                return StaleReason.SUBJECT_GONE;
            }
            if (linked.getFirst().attached()) {
                return StaleReason.TRANSACTION_ATTACHED_ELSEWHERE;
            }
        }
        return null;
    }

    private StaleReason recheckTransaction(
            UUID householdId, CheckInAnswer answer, Item item, Picture picture) {
        if (item == null) {
            return whyTheRowWentAway(householdId, answer);
        }
        if (!java.util.Objects.equals(
                answer.subjectVersion().orElse(null), item.subjectVersion())) {
            return StaleReason.SUBJECT_CHANGED;
        }
        if (answer.choice() == AnswerChoice.CATEGORY) {
            CategoryRow category = picture.categories().get(answer.categoryId().orElseThrow());
            if (category == null || category.archived()) {
                return StaleReason.TARGET_ARCHIVED;
            }
        }
        if (answer.choice() == AnswerChoice.PREPAID
                && (item.target() == null
                        || !item.target().billId().equals(answer.billId().orElse(null))
                        || !item.target().dueDate().equals(answer.dueDate().orElse(null)))) {
            return picture.activeBills().contains(answer.billId().orElseThrow())
                    ? StaleReason.ALREADY_RECORDED
                    : StaleReason.BILL_INACTIVE;
        }
        return null;
    }

    private StaleReason recheckCharge(
            UUID householdId, CheckInAnswer answer, Item item, Picture picture) {
        if (item == null) {
            return whyTheRowWentAway(householdId, answer);
        }
        if (answer.choice() != AnswerChoice.ATTACH) {
            return null;
        }
        Target target = new Target(answer.billId().orElseThrow(), answer.dueDate().orElseThrow());
        if (!picture.activeBills().contains(target.billId())) {
            return StaleReason.BILL_INACTIVE;
        }
        Set<Target> allowed = picture.attachTargets().getOrDefault(answer.itemKey(), Set.of());
        if (!allowed.contains(target)) {
            OccurrenceStatus status = picture.occurrenceStatuses().get(target);
            return status != null && status != OccurrenceStatus.DUE
                    ? StaleReason.ALREADY_RECORDED
                    : StaleReason.SUBJECT_GONE;
        }
        if (!java.util.Objects.equals(
                answer.subjectVersion().orElse(null), picture.versionOf(target))) {
            return StaleReason.ALREADY_RECORDED;
        }
        if (answer.recordDebtPayment() && !picture.debtByBill().containsKey(target.billId())) {
            return StaleReason.DEBT_PAID_OFF;
        }
        return null;
    }

    private static StaleReason recheckAllocation(CheckInAnswer answer, Item item, Picture picture) {
        if (item == null
                || picture.surplus() == null
                || answer.amount().orElseThrow().compareTo(picture.surplus().amount()) != 0) {
            return StaleReason.SURPLUS_CHANGED;
        }
        return switch (answer.choice()) {
            case DEBT ->
                    picture.offeredDebts().contains(answer.debtId().orElseThrow())
                            ? null
                            : StaleReason.DEBT_PAID_OFF;
            case GOAL ->
                    picture.offeredGoals().contains(answer.goalId().orElseThrow())
                            ? null
                            : StaleReason.GOAL_ARCHIVED;
            default -> null;
        };
    }

    /** The row behind an answer is no longer an item: attached, edited, re-filed or gone. */
    private StaleReason whyTheRowWentAway(UUID householdId, CheckInAnswer answer) {
        List<LedgerRow> rows =
                ledger.rows(householdId, List.of(answer.transactionId().orElseThrow()));
        if (rows.isEmpty()) {
            return StaleReason.SUBJECT_GONE;
        }
        return rows.getFirst().attached()
                ? StaleReason.TRANSACTION_ATTACHED_ELSEWHERE
                : StaleReason.SUBJECT_CHANGED;
    }

    /** One application of a checked draft. */
    private final class Application {

        private final UUID actorId;
        private final Household household;
        private final CheckIn checkIn;
        private final Picture picture;
        private final Map<String, CheckInAnswer> byKey;
        private final HouseholdDay day;
        private final List<DebtPrompt> prompts = new ArrayList<>();
        // The charges an overdue bill's MARK_PAID links (#115): owned by that answer, so no rule
        // may attach them first.
        private final Set<UUID> linked = new HashSet<>();

        Application(
                UUID actorId,
                Household household,
                CheckIn checkIn,
                Picture picture,
                Map<String, CheckInAnswer> byKey,
                HouseholdDay day) {
            this.actorId = actorId;
            this.household = household;
            this.checkIn = checkIn;
            this.picture = picture;
            this.byKey = byKey;
            this.day = day;
            for (CheckInAnswer each : byKey.values()) {
                each.linkedTransactionId().ifPresent(linked::add);
            }
        }

        void run() {
            List<Item> items = new ArrayList<>(picture.items().values());
            items.sort(java.util.Comparator.comparing(Item::key));

            // Every debt this completion writes to is locked first, in one global order, before
            // the first bill is settled or payment written (accounts, then debts, then bills). The
            // writes below would otherwise lock them in item order, and two transactions taking
            // the same two debts in opposite orders deadlock.
            CheckInAnswer allocating = byKey.get(ItemKeys.ALLOCATION);
            List<UUID> debtsToWrite = new ArrayList<>();
            for (Item item : items) {
                CheckInAnswer answer = byKey.get(item.key());
                if (answer != null && answer.recordDebtPayment()) {
                    UUID bill = answer.billId().orElse(item.billId());
                    UUID debt = bill == null ? null : picture.debtByBill().get(bill);
                    if (debt != null) {
                        debtsToWrite.add(debt);
                    }
                }
            }
            if (allocating != null && allocating.choice() == AnswerChoice.DEBT) {
                allocating.debtId().ifPresent(debtsToWrite::add);
            }
            // Every account this completion writes to was locked before its rows, in one id order
            // (accountsToWrite), so before any debt too: accounts, then debts, then bills.
            if (allocating != null
                    && allocating.accountId().isPresent()
                    && allocating.choice() == AnswerChoice.GOAL) {
                // Already held; this is the goal's own check that the pair is its to move.
                CheckInAnswer from = allocating;
                guarded(
                        ItemKeys.ALLOCATION,
                        () ->
                                writers.goals.lockAccountsFirst(
                                        actorId,
                                        from.goalId().orElseThrow(),
                                        from.accountId().orElseThrow()));
            }
            writers.debtPayments.lockInOrder(actorId, debtsToWrite);

            // Step 1: occurrence statuses.
            for (Item item : items) {
                CheckInAnswer answer = byKey.get(item.key());
                if (item.kind() == ItemKind.OVERDUE_BILL && answer != null) {
                    applyOverdue(item, answer);
                } else if (item.kind() == ItemKind.UNUSUAL_CHARGE
                        && answer != null
                        && answer.choice() == AnswerChoice.PREPAID) {
                    applyPrepaid(item);
                }
            }
            // Step 2: categories, then payee rules.
            List<CheckInAnswer> preAnswers = new ArrayList<>();
            for (Item item : items) {
                if (item.kind() != ItemKind.CATEGORIZE) {
                    continue;
                }
                CheckInAnswer answer = byKey.get(item.key());
                if (answer != null && answer.choice() == AnswerChoice.CATEGORY) {
                    recategorise(
                            item,
                            answer.categoryId().orElseThrow(),
                            answer.subjectVersion().orElseThrow());
                } else if (answer == null && item.rulePreAnswers()) {
                    recategorise(item, item.ruleCategoryId(), item.row().version());
                    CheckInAnswer recorded =
                            CheckInAnswer.aboutTransaction(
                                    checkIn, ItemKind.CATEGORIZE, item.row().id());
                    recorded.record(
                            AnswerChoice.CATEGORY,
                            AnswerShape.category(item.ruleCategoryId(), false),
                            item.row().version(),
                            actorId);
                    recorded.suppliedByRule();
                    preAnswers.add(recorded);
                }
            }
            for (Item item : items) {
                CheckInAnswer answer = byKey.get(item.key());
                if (item.kind() == ItemKind.CATEGORIZE
                        && answer != null
                        && answer.choice() == AnswerChoice.CATEGORY
                        && answer.remember()) {
                    guarded(
                            item.key(),
                            () ->
                                    writers.payeeRules.remember(
                                            actorId,
                                            item.row().payeeId(),
                                            answer.categoryId().orElseThrow()));
                }
            }
            // Step 3: attaches, then charge rules, then the debt-plan prompts.
            for (Item item : items) {
                if (item.kind() != ItemKind.BILL_CHARGE) {
                    continue;
                }
                CheckInAnswer answer = byKey.get(item.key());
                if (answer != null && answer.choice() == AnswerChoice.ATTACH) {
                    Target target =
                            new Target(
                                    answer.billId().orElseThrow(), answer.dueDate().orElseThrow());
                    UUID occurrence = attach(item, target, StatusSource.MANUAL);
                    if (answer.recordDebtPayment()) {
                        prompts.add(
                                new DebtPrompt(
                                        item.key(),
                                        picture.debtByBill().get(target.billId()),
                                        occurrence,
                                        Money.of(
                                                item.row().amount().negate(),
                                                picture.weekSpending().currency()),
                                        item.row().date(),
                                        item.row().id(),
                                        target.billId(),
                                        target.dueDate()));
                    }
                } else if (answer == null
                        && item.reason() == ChargeReason.RULE_MATCH
                        && !linked.contains(item.row().id())) {
                    attach(item, item.target(), StatusSource.AUTO_MATCHED);
                    CheckInAnswer recorded =
                            CheckInAnswer.aboutTransaction(
                                    checkIn, ItemKind.BILL_CHARGE, item.row().id());
                    recorded.record(
                            AnswerChoice.ATTACH,
                            AnswerShape.target(
                                    item.target().billId(), item.target().dueDate(), false, false),
                            item.targetVersion(),
                            actorId);
                    recorded.suppliedByRule();
                    preAnswers.add(recorded);
                }
            }
            for (Item item : items) {
                CheckInAnswer answer = byKey.get(item.key());
                if (item.kind() == ItemKind.BILL_CHARGE
                        && answer != null
                        && answer.choice() == AnswerChoice.ATTACH
                        && answer.remember()) {
                    guarded(
                            item.key(),
                            () ->
                                    writers.chargeRules.remember(
                                            actorId,
                                            item.row().payeeId(),
                                            item.row().accountId(),
                                            answer.billId().orElseThrow()));
                }
            }
            for (DebtPrompt prompt : prompts) {
                // The charge's own date, which the household gave it, never moved earlier: a
                // payment dated the 1st by a household east of UTC stays in the new month.
                LocalDate paid = day.noLaterThanToday(prompt.date());
                NewDebtPayment payment =
                        new NewDebtPayment(
                                paid,
                                prompt.amount().amount().toPlainString(),
                                null,
                                prompt.occurrenceId(),
                                null,
                                null);
                guarded(
                        prompt.itemKey(),
                        () -> {
                            if (writers.debtPayments.hasPaymentForOccurrence(
                                    actorId, prompt.occurrenceId())) {
                                // Left behind by an un-pay before #113: it already counts.
                                return;
                            }
                            PlanLinkService.LinkedPayment rule =
                                    prompt.billId() == null
                                            ? PlanLinkService.LinkedPayment.PAY
                                            : writers.planLinks.linkedPayment(
                                                    actorId,
                                                    prompt.debtId(),
                                                    prompt.billId(),
                                                    prompt.dueDate(),
                                                    prompt.date(),
                                                    prompt.chargeId(),
                                                    prompt.amount().amount());
                            if (rule == PlanLinkService.LinkedPayment.ALREADY_ON_THE_LOAN) {
                                // One real payment pays the loan down once (ADR-0086, decision
                                // 10): the charge is already on the loan, so the attach links it
                                // and logs nothing more.
                                return;
                            }
                            if (rule == PlanLinkService.LinkedPayment.ASK) {
                                // It may already be on the loan: never decided silently. The
                                // pay-down is held back and Needs you asks.
                                writers.bills.holdDebtPayment(actorId, prompt.occurrenceId());
                                return;
                            }
                            if (prompt.chargeId() == null) {
                                writers.debtPayments.log(
                                        actorId,
                                        prompt.debtId(),
                                        payment,
                                        prompt.amount().currency());
                            } else {
                                // Names the charge it was logged for, so that unlinking exactly
                                // that charge takes it back (#112).
                                writers.debtPayments.logForPlanLink(
                                        actorId,
                                        prompt.debtId(),
                                        payment,
                                        prompt.amount().currency(),
                                        prompt.chargeId());
                            }
                        });
            }
            // Step 3, saving up (#212, D14): after the debts, as every bill writer; the bill and
            // its fund are locked inside. Each answer's remainder is recomputed now and recorded
            // only if still above zero, and only for the month it was offered for.
            List<CheckInAnswer> saving = new ArrayList<>();
            for (CheckInAnswer answer : byKey.values()) {
                if (answer.itemKind() == ItemKind.SAVE_UP
                        && answer.choice() == AnswerChoice.SET_ASIDE) {
                    saving.add(answer);
                }
            }
            saving.sort(java.util.Comparator.comparing(CheckInAnswer::itemKey));
            for (CheckInAnswer answer : saving) {
                if (!picture.items().containsKey(answer.itemKey())) {
                    // Not offered now: set aside meanwhile, switched off, or another month.
                    continue;
                }
                guarded(
                        answer.itemKey(),
                        () ->
                                writers.saveUps
                                        .setAsideFromCheckIn(
                                                actorId,
                                                household,
                                                answer.billId().orElseThrow(),
                                                java.time.YearMonth.from(
                                                        answer.dueDate().orElseThrow()),
                                                answer.accountId().orElseThrow(),
                                                day.markedPaidOn())
                                        .ifPresent(
                                                recorded -> {
                                                    answer.setAsideRecorded(recorded.amount());
                                                    answers.saveAndFlush(answer);
                                                }));
            }
            // Step 4: the payment or the contribution.
            CheckInAnswer allocation = byKey.get(ItemKeys.ALLOCATION);
            Money surplus = picture.surplus();
            if (allocation != null) {
                switch (allocation.choice()) {
                    case DEBT ->
                            guarded(
                                    ItemKeys.ALLOCATION,
                                    () ->
                                            writers.debtPayments.logFromCheckIn(
                                                    actorId,
                                                    allocation.debtId().orElseThrow(),
                                                    surplus,
                                                    allocation.accountId().orElse(null)));
                    case GOAL ->
                            guarded(
                                    ItemKeys.ALLOCATION,
                                    () ->
                                            writers.goals.contributeFromCheckIn(
                                                    actorId,
                                                    allocation.goalId().orElseThrow(),
                                                    surplus,
                                                    allocation.accountId().orElse(null)));
                    default -> {
                        // Roll over: nothing outside the check-in.
                    }
                }
            }
            for (CheckInAnswer recorded : preAnswers) {
                answers.saveAndFlush(recorded);
            }

            WeeklyFigure.Result figure = picture.figure();
            boolean rolled = allocation != null && allocation.choice() == AnswerChoice.ROLL_OVER;
            Money nextWeek = rolled ? figure.rolledOver() : figure.base();
            checkIn.complete(
                    actorId,
                    Instant.now(clock),
                    picture.weekTarget(),
                    picture.weekSpending(),
                    rolled ? surplus : null,
                    nextWeek,
                    // Read after the payment above, so the snapshot holds the month the week
                    // produced.
                    pictures.debtFreeMonthNow(actorId));
            checkIns.saveAndFlush(checkIn);
        }

        private void applyOverdue(Item item, CheckInAnswer answer) {
            switch (answer.choice()) {
                case MARK_PAID -> {
                    UUID occurrence = markPaid(item, answer);
                    if (answer.recordDebtPayment()) {
                        LedgerRow charge = linkedCharge(answer);
                        // "Paid from" wrote a transaction: the payment names it, as the
                        // occurrence PUT's does, so what undoes one undoes the other (#113).
                        UUID recorded =
                                answer.paidFromAccountId().isPresent()
                                        ? recordedBy(item.target())
                                        : null;
                        prompts.add(
                                charge == null
                                        ? new DebtPrompt(
                                                item.key(),
                                                picture.debtByBill().get(item.billId()),
                                                occurrence,
                                                item.expected(),
                                                day.markedPaidOn(),
                                                // Null for a bare tick: no money to name.
                                                recorded,
                                                // A tick, not a link: the person's own account.
                                                null,
                                                null)
                                        // Linked to a charge: the payment is the charge's, as an
                                        // ATTACH's is, so detaching the charge takes it back.
                                        : new DebtPrompt(
                                                item.key(),
                                                picture.debtByBill().get(item.billId()),
                                                occurrence,
                                                Money.of(
                                                        charge.amount().negate(),
                                                        picture.weekSpending().currency()),
                                                charge.date(),
                                                charge.id(),
                                                item.billId(),
                                                item.target().dueDate()));
                    }
                }
                case SKIP ->
                        settle(
                                item.key(),
                                item.target(),
                                OccurrenceStatus.SKIPPED,
                                null,
                                null,
                                null,
                                StatusSource.MANUAL);
                default -> {
                    // Leave it: it stays DUE.
                }
            }
        }

        /** The transaction a "Paid from" mark has just written. */
        private UUID recordedBy(Target target) {
            return writers.bills
                    .recordedOccurrence(actorId, target.billId(), target.dueDate())
                    .transactionId();
        }

        /** The charge a MARK_PAID links, as the ledger holds it under the lock, or null. */
        private LedgerRow linkedCharge(CheckInAnswer answer) {
            if (answer.linkedTransactionId().isEmpty()) {
                return null;
            }
            List<LedgerRow> rows =
                    ledger.rows(checkIn.householdId(), List.of(answer.linkedTransactionId().get()));
            return rows.isEmpty() ? null : rows.getFirst();
        }

        /**
         * Marks the occurrence paid the way the answer said (#115): recorded from an account (the
         * bill's own "Paid from"), linked to an existing transaction (the hand attach), or, for an
         * answer that says neither (a 0.6.3 client), the bare tick. Returns the occurrence's row
         * id.
         */
        private UUID markPaid(Item item, CheckInAnswer answer) {
            Target target = item.target();
            if (answer.paidFromAccountId().isPresent()) {
                guarded(
                        item.key(),
                        () ->
                                writers.bills.record(
                                        actorId,
                                        target.billId(),
                                        target.dueDate(),
                                        new StatusRecord(
                                                OccurrenceStatus.PAID,
                                                null,
                                                day.markedPaidOn(),
                                                null,
                                                answer.paidFromAccountId().get())));
                return writers.bills.recordedOccurrenceId(
                        actorId, target.billId(), target.dueDate());
            }
            if (answer.linkedTransactionId().isPresent()) {
                guarded(
                        item.key(),
                        () ->
                                writers.planLinks.markBillPaidWithTransaction(
                                        actorId,
                                        target.billId(),
                                        target.dueDate(),
                                        answer.linkedTransactionId().get()));
                return writers.bills.recordedOccurrenceId(
                        actorId, target.billId(), target.dueDate());
            }
            return settle(
                    item.key(),
                    target,
                    OccurrenceStatus.PAID,
                    null,
                    day.markedPaidOn(),
                    null,
                    StatusSource.MANUAL);
        }

        /** Prepaid: this occurrence paid by the charge, and the next k − 1 skipped. */
        private void applyPrepaid(Item item) {
            settle(
                    item.key(),
                    item.target(),
                    OccurrenceStatus.PAID,
                    Money.of(item.row().amount().negate(), picture.weekSpending().currency()),
                    item.row().date(),
                    item.row().id(),
                    StatusSource.MANUAL);
            for (LocalDate skipped : item.skips()) {
                settle(
                        item.key(),
                        new Target(item.target().billId(), skipped),
                        OccurrenceStatus.SKIPPED,
                        null,
                        null,
                        null,
                        StatusSource.MANUAL);
            }
        }

        private UUID attach(Item item, Target target, StatusSource source) {
            return settle(
                    item.key(),
                    target,
                    OccurrenceStatus.PAID,
                    Money.of(item.row().amount().negate(), picture.weekSpending().currency()),
                    item.row().date(),
                    item.row().id(),
                    source);
        }

        private void recategorise(Item item, UUID categoryId, long version) {
            guarded(
                    item.key(),
                    () ->
                            writers.transactions.recategorise(
                                    actorId, item.row().id(), categoryId, version));
        }

        private UUID settle(
                String key,
                Target target,
                OccurrenceStatus status,
                Money actual,
                LocalDate paidDate,
                UUID transactionId,
                StatusSource source) {
            UUID[] id = new UUID[1];
            guarded(
                    key,
                    () ->
                            id[0] =
                                    writers.bills.recordFromCheckIn(
                                            actorId,
                                            target.billId(),
                                            target.dueDate(),
                                            status,
                                            actual,
                                            paidDate,
                                            transactionId,
                                            source));
            return id[0];
        }

        /**
         * Runs one owning-service write, turning its refusal into {@code check-in-stale} for the
         * item. The transaction is already marked for rollback by then; throwing is what rolls
         * every earlier write back with it.
         */
        private void guarded(String key, Runnable write) {
            try {
                write.run();
            } catch (DomainException refused) {
                throw CheckInRefusal.stale(List.of(new Stale(key, reasonFor(refused))));
            }
        }
    }

    private static StaleReason reasonFor(DomainException refused) {
        ErrorCode code = refused.errorCode();
        return switch (code) {
            case GOAL_LIMIT_REACHED, PAYEE_RULE_LIMIT_REACHED, CHARGE_RULE_LIMIT_REACHED ->
                    StaleReason.LIMIT_REACHED;
            case GOAL_ARCHIVED -> StaleReason.GOAL_ARCHIVED;
            case DEBT_PAID_OFF -> StaleReason.DEBT_PAID_OFF;
            case BILL_INACTIVE -> StaleReason.BILL_INACTIVE;
            case VALIDATION_FAILED ->
                    "pay-the-card".equals(refused.params().get("reason"))
                            ? StaleReason.PAY_THE_CARD
                            : StaleReason.SUBJECT_CHANGED;
            case TRANSACTION_ALREADY_PLANNED -> StaleReason.TRANSACTION_ATTACHED_ELSEWHERE;
            case STALE_VERSION -> StaleReason.SUBJECT_CHANGED;
            case NOT_FOUND -> StaleReason.SUBJECT_GONE;
            // The debt-payment and occurrence caps answer with the generic code (their codes
            // shipped before this slice and are part of the contract), so the fixed developer
            // detail is what tells a cap from a duplicate. Both texts are this codebase's own.
            case CONFLICT ->
                    refused instanceof ConflictException
                                    && refused.getMessage() != null
                                    && refused.getMessage().contains("the most")
                            ? StaleReason.LIMIT_REACHED
                            : StaleReason.ALREADY_RECORDED;
            default -> StaleReason.SUBJECT_CHANGED;
        };
    }

    /**
     * A debt-plan prompt the person accepted, applied after every attach.
     *
     * @param billId with {@code dueDate}, set for a charge linked to the date (an attach, or Mark
     *     paid with a charge), which the one rule decides (ADR-0086, decision 10); null for a tick
     */
    private record DebtPrompt(
            String itemKey,
            UUID debtId,
            UUID occurrenceId,
            Money amount,
            LocalDate date,
            UUID chargeId,
            UUID billId,
            LocalDate dueDate) {

        @Override
        public String toString() {
            return "DebtPrompt[itemKey=" + itemKey + "]";
        }
    }

    /**
     * The accounts a completion will write to, and the surplus goal's kept-in account as it was
     * read before any lock, to compare once the rows are held.
     *
     * @param goalId the surplus's goal when it moves money from an account, else null
     */
    private record AccountsToWrite(SortedSet<UUID> ids, UUID goalId, Optional<UUID> goalKeptIn) {}

    /**
     * Every account this completion will write to: the accounts a MARK_PAID records from (#115),
     * and the surplus's own, with the account its goal is kept in. A goal that is gone adds none;
     * the per-item checks say what happened to it.
     */
    private AccountsToWrite accountsToWrite(
            UUID actorId, Household household, List<CheckInAnswer> stored) {
        SortedSet<UUID> accounts = new TreeSet<>();
        UUID goalId = null;
        Optional<UUID> keptIn = Optional.empty();
        for (CheckInAnswer answer : stored) {
            if (answer.itemKind() == ItemKind.SAVE_UP
                    && answer.choice() == AnswerChoice.SET_ASIDE) {
                // The account the set-aside leaves and the bill's savings account (#212).
                answer.accountId().ifPresent(accounts::add);
                writers.saveUps
                        .savingsAccountFor(
                                household.id(),
                                answer.billId().orElseThrow(),
                                answer.dueDate().orElseThrow(),
                                household.baseCurrency())
                        .ifPresent(accounts::add);
            }
            answer.paidFromAccountId().ifPresent(accounts::add);
            if (ItemKeys.ALLOCATION.equals(answer.itemKey()) && answer.accountId().isPresent()) {
                accounts.add(answer.accountId().orElseThrow());
                if (answer.choice() == AnswerChoice.GOAL) {
                    goalId = answer.goalId().orElseThrow();
                    keptIn = keptInIfAny(actorId, goalId);
                    keptIn.ifPresent(accounts::add);
                }
            }
        }
        return new AccountsToWrite(accounts, goalId, keptIn);
    }

    /** The goal's kept-in account, or none for a goal kept in none or no longer there. */
    private Optional<UUID> keptInIfAny(UUID actorId, UUID goalId) {
        try {
            return writers.goals.keptInAccount(actorId, goalId);
        } catch (NotFoundException gone) {
            return Optional.empty();
        }
    }

    /**
     * Locks an account the completion will write to. One that is not there is skipped, not refused:
     * the per-item checks that run under the locks report every item it affects, as they did before
     * accounts were locked first.
     */
    private void lockAccountFirst(UUID actorId, UUID account) {
        try {
            writers.debtPayments.lockAccountFirst(actorId, account);
        } catch (NotFoundException ignored) {
            // Skipped; see above.
        } catch (DomainException refused) {
            throw CheckInRefusal.stale(List.of(new Stale(null, reasonFor(refused))));
        }
    }

    /**
     * The accounts, then the rows, each one at a time in {@link UUID}'s own order: the order a
     * transfer's writes, a pairing and a bank match take accounts and rows in.
     */
    public static void lockAccountsThenRows(
            Consumer<UUID> lockAccount,
            CheckInLedgerRepository ledger,
            UUID householdId,
            Collection<UUID> accounts,
            Collection<UUID> rows) {
        accounts.stream().distinct().sorted().forEach(lockAccount);
        lockRows(ledger, householdId, rows);
    }

    /** The rows, one at a time in {@link UUID}'s own order, which every other writer locks in. */
    public static void lockRows(
            CheckInLedgerRepository ledger, UUID householdId, Collection<UUID> ids) {
        ids.stream().distinct().sorted().forEach(id -> ledger.lock(householdId, id));
    }
}
