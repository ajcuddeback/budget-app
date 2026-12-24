package com.budgetowl.bill.service;

import com.budgetowl.account.persistence.AccountRepository;
import com.budgetowl.bill.domain.Bill;
import com.budgetowl.bill.domain.RecurringDetection;
import com.budgetowl.bill.domain.RecurringDetection.Cadence;
import com.budgetowl.bill.domain.RecurringDetection.Charge;
import com.budgetowl.bill.domain.RecurringDetection.Pattern;
import com.budgetowl.bill.persistence.BillRepository;
import com.budgetowl.bill.persistence.RecurringLedger;
import com.budgetowl.bill.persistence.RecurringLedger.Outflow;
import com.budgetowl.bill.persistence.RecurringLedger.PayeeAccount;
import com.budgetowl.checkin.service.ChargeRuleService;
import com.budgetowl.common.ConflictException;
import com.budgetowl.common.ErrorCode;
import com.budgetowl.common.HouseholdDay;
import com.budgetowl.common.NotFoundException;
import com.budgetowl.common.schedule.ScheduleKind;
import com.budgetowl.household.domain.Household;
import com.budgetowl.household.domain.HouseholdMember;
import com.budgetowl.household.service.MembershipService;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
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
 * "Looks like a bill" (#98, docs/features/bills-and-income.md): steady charges with no bill, worked
 * out from the household's own ledger on read, and the three answers to one.
 *
 * <p><b>Never creates a bill.</b> <em>Add it</em> is the ordinary bill form, prefilled by the
 * client; this service only remembers <em>Not a bill</em> and writes the charge rule that links a
 * payee to a bill the person chose. Nothing is sent anywhere and nothing is stored but the answers.
 */
@Service
public class BillSuggestionService {

    /** At most this many offered at once, soonest next date first. */
    static final int LIMIT = 20;

    /** Long enough for three yearly charges. */
    static final int LOOKBACK_DAYS = 800;

    /** Outflows read at most, newest first: a cost control on a very large ledger. */
    static final int SCAN_LIMIT = 20_000;

    private static final Logger log = LoggerFactory.getLogger(BillSuggestionService.class);

    private final MembershipService memberships;
    private final RecurringLedger ledger;
    private final AccountRepository accounts;
    private final BillRepository bills;
    private final ChargeRuleService chargeRules;
    private final Clock clock;

    public BillSuggestionService(
            MembershipService memberships,
            RecurringLedger ledger,
            AccountRepository accounts,
            BillRepository bills,
            ChargeRuleService chargeRules,
            Clock clock) {
        this.memberships = memberships;
        this.ledger = ledger;
        this.accounts = accounts;
        this.bills = bills;
        this.chargeRules = chargeRules;
        this.clock = clock;
    }

    /**
     * A bill's schedule, as the bill form takes it.
     *
     * @param dayOfMonth for monthly and yearly
     * @param month for yearly
     * @param dayOfWeek for weekly and fortnightly
     * @param anchorDate for fortnightly: the latest charge, to count from
     */
    public record ScheduleView(
            ScheduleKind kind,
            Integer dayOfMonth,
            Integer month,
            DayOfWeek dayOfWeek,
            LocalDate anchorDate) {}

    /**
     * One steady charge with no bill. Amounts are strings.
     *
     * @param tolerance null when every charge was the same amount
     * @param categoryId the latest charge's category, if it has one
     */
    public record Suggestion(
            UUID payeeId,
            String payeeName,
            UUID accountId,
            String accountName,
            String amount,
            boolean amountVaries,
            String tolerance,
            Cadence cadence,
            int occurrences,
            LocalDate lastDate,
            LocalDate nextDate,
            UUID categoryId,
            ScheduleView schedule) {

        @Override
        public String toString() {
            return "Suggestion[payeeId=" + payeeId + ", " + cadence + "]";
        }
    }

    /**
     * Soonest first, at most {@link #LIMIT}. A {@code VIEWER} may read.
     *
     * @param sentToday the device's own date, or null for the server's (ADR-0043)
     */
    @Transactional(readOnly = true)
    public List<Suggestion> list(UUID actorId, LocalDate sentToday) {
        Household household = memberships.requireMembership(actorId).household();
        LocalDate today =
                HouseholdDay.of(
                                sentToday,
                                clock.instant(),
                                LocalDate.now(clock.withZone(ZoneOffset.UTC)))
                        .markedPaidOn();
        UUID householdId = household.id();
        LocalDate since = today.minusDays(LOOKBACK_DAYS);
        Map<PayeeAccount, List<Outflow>> byPair = new LinkedHashMap<>();
        for (Outflow outflow :
                ledger.outflows(
                        householdId,
                        household.baseCurrency().getCurrencyCode(),
                        since,
                        today,
                        SCAN_LIMIT)) {
            byPair.computeIfAbsent(
                            new PayeeAccount(outflow.payeeId(), outflow.accountId()),
                            pair -> new ArrayList<>())
                    .add(outflow);
        }
        byPair.values().removeIf(rows -> rows.size() < RecurringDetection.MINIMUM_OCCURRENCES);
        if (byPair.isEmpty()) {
            return List.of();
        }
        Set<PayeeAccount> covered = ledger.covered(householdId, since);
        Set<UUID> dismissed = ledger.dismissed(householdId);
        Set<String> billNames = ledger.billNames(householdId);
        Set<UUID> payeeIds = new HashSet<>();
        byPair.keySet().forEach(pair -> payeeIds.add(pair.payeeId()));
        Map<UUID, String> payeeNames = ledger.payeeNames(householdId, payeeIds);
        Map<UUID, String> accountNames = ledger.accountNames(householdId);

        List<Suggestion> found = new ArrayList<>();
        for (Map.Entry<PayeeAccount, List<Outflow>> entry : byPair.entrySet()) {
            PayeeAccount pair = entry.getKey();
            String payeeName = payeeNames.get(pair.payeeId());
            if (payeeName == null
                    || covered.contains(pair)
                    || dismissed.contains(pair.payeeId())
                    || billNames.contains(payeeName.toLowerCase(Locale.ROOT))) {
                continue;
            }
            List<Charge> charges = new ArrayList<>();
            for (Outflow outflow : entry.getValue()) {
                charges.add(new Charge(outflow.date(), outflow.size()));
            }
            Optional<Pattern> pattern = RecurringDetection.detect(charges, today);
            if (pattern.isEmpty()) {
                continue;
            }
            // Newest first, so the first is the latest charge.
            UUID categoryId = entry.getValue().getFirst().categoryId();
            found.add(
                    suggestion(
                            pair,
                            payeeName,
                            accountNames.get(pair.accountId()),
                            categoryId,
                            pattern.get()));
        }
        found.sort(
                Comparator.comparing(Suggestion::nextDate)
                        .thenComparing(s -> s.payeeName().toLowerCase(Locale.ROOT))
                        .thenComparing(s -> s.accountId()));
        return found.size() > LIMIT ? List.copyOf(found.subList(0, LIMIT)) : found;
    }

    /** "Not a bill": that payee is never offered again. */
    @Transactional
    public void dismiss(UUID actorId, UUID payeeId) {
        HouseholdMember membership = memberships.requireWriteAccess(actorId);
        UUID householdId = membership.household().id();
        requirePayee(householdId, payeeId);
        ledger.dismiss(householdId, payeeId, actorId);
        log.info(
                "bill suggestion dismissed householdId={} payeeId={} byUserId={}",
                householdId,
                payeeId,
                actorId);
    }

    /** Takes "Not a bill" back, as its Undo does. */
    @Transactional
    public void undismiss(UUID actorId, UUID payeeId) {
        HouseholdMember membership = memberships.requireWriteAccess(actorId);
        UUID householdId = membership.household().id();
        requirePayee(householdId, payeeId);
        ledger.undismiss(householdId, payeeId);
    }

    /**
     * "Already have it", and the step after "Add it": this payee's charges on this account pay that
     * bill, as a charge rule (the check-in's mapping). Later charges then attach themselves as #112
     * describes.
     */
    @Transactional
    public void link(UUID actorId, UUID payeeId, UUID accountId, UUID billId) {
        HouseholdMember membership = memberships.requireWriteAccess(actorId);
        UUID householdId = membership.household().id();
        requirePayee(householdId, payeeId);
        accounts.findByIdAndHouseholdId(accountId, householdId)
                .orElseThrow(() -> new NotFoundException("no such account"));
        Bill bill =
                bills.findByIdAndHouseholdId(billId, householdId)
                        .orElseThrow(() -> new NotFoundException("no such bill"));
        if (!bill.isActive()) {
            throw new ConflictException(ErrorCode.CONFLICT, "the bill is not active");
        }
        chargeRules.remember(actorId, payeeId, accountId, billId);
    }

    private void requirePayee(UUID householdId, UUID payeeId) {
        if (!ledger.payeeExists(householdId, payeeId)) {
            throw new NotFoundException("no such payee");
        }
    }

    private static Suggestion suggestion(
            PayeeAccount pair,
            String payeeName,
            String accountName,
            UUID categoryId,
            Pattern pattern) {
        LocalDate last = pattern.lastDate();
        ScheduleView schedule =
                switch (pattern.cadence()) {
                    case WEEKLY ->
                            new ScheduleView(
                                    ScheduleKind.WEEKLY, null, null, last.getDayOfWeek(), null);
                    case FORTNIGHTLY ->
                            new ScheduleView(
                                    ScheduleKind.FORTNIGHTLY,
                                    null,
                                    null,
                                    last.getDayOfWeek(),
                                    last);
                    case MONTHLY ->
                            new ScheduleView(
                                    ScheduleKind.MONTHLY, last.getDayOfMonth(), null, null, null);
                    case YEARLY ->
                            new ScheduleView(
                                    ScheduleKind.YEARLY,
                                    last.getDayOfMonth(),
                                    last.getMonthValue(),
                                    null,
                                    null);
                };
        return new Suggestion(
                pair.payeeId(),
                payeeName,
                pair.accountId(),
                accountName,
                plain(pattern.amount()),
                pattern.tolerance() != null,
                pattern.tolerance() == null ? null : plain(pattern.tolerance()),
                pattern.cadence(),
                pattern.occurrences(),
                last,
                pattern.nextDate(),
                categoryId,
                schedule);
    }

    private static String plain(BigDecimal amount) {
        return amount.setScale(4, RoundingMode.UNNECESSARY).toPlainString();
    }
}
