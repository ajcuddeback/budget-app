package com.budgetowl.calendar.service;

import com.budgetowl.auth.domain.UserStatus;
import com.budgetowl.bill.domain.OccurrenceStatus;
import com.budgetowl.bill.service.BillService;
import com.budgetowl.bill.service.BillView;
import com.budgetowl.bill.service.OccurrenceView;
import com.budgetowl.calendar.domain.CalendarFeed;
import com.budgetowl.calendar.persistence.CalendarFeedRepository;
import com.budgetowl.common.ConflictException;
import com.budgetowl.common.ErrorCode;
import com.budgetowl.common.Money;
import com.budgetowl.common.NotFoundException;
import com.budgetowl.common.OpaqueToken;
import com.budgetowl.common.RateLimitedException;
import com.budgetowl.household.domain.Household;
import com.budgetowl.household.domain.HouseholdMember;
import com.budgetowl.household.persistence.HouseholdRepository;
import com.budgetowl.household.service.MembershipService;
import com.budgetowl.income.service.IncomeService;
import com.budgetowl.income.service.IncomeView;
import com.budgetowl.income.service.PaycheckView;
import com.budgetowl.instance.domain.InstanceSettings;
import com.budgetowl.instance.persistence.InstanceSettingsRepository;
import java.text.NumberFormat;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Private calendar links: a member's own, and the public route calendar apps fetch (ADR-0075).
 *
 * <p>The feed is built by {@link BillService} and {@link IncomeService} as the link's member, so it
 * can never show more than that member could read. Log lines carry the feed's id, never the token
 * or its hash.
 */
@Service
public class CalendarFeedService {

    private static final Logger log = LoggerFactory.getLogger(CalendarFeedService.class);

    /**
     * Not the household's name: that is personal, and a calendar list is often on a shared screen.
     */
    static final String CALENDAR_NAME = "Nightjar Budget";

    private static final Pattern FEED_FILE = Pattern.compile("^([A-Za-z0-9_-]{43})\\.ics$");

    /**
     * Hashed and looked up in place of anything that is not token-shaped, so a malformed request
     * costs the same two queries as a well-formed one (ADR-0075, control 4).
     */
    private static final String NOT_A_TOKEN = "not-a-calendar-token";

    /** Looked up when no household exists yet, for the same reason. Matches nothing. */
    private static final UUID NO_HOUSEHOLD = new UUID(0, 0);

    private static final String UID_DOMAIN = "@budget-owl";

    private final CalendarFeedRepository feeds;
    private final InstanceSettingsRepository settings;
    private final HouseholdRepository households;
    private final MembershipService memberships;
    private final BillService bills;
    private final IncomeService income;
    private final CalendarFeedRateLimiter limiter;
    private final Clock clock;

    public CalendarFeedService(
            CalendarFeedRepository feeds,
            InstanceSettingsRepository settings,
            HouseholdRepository households,
            MembershipService memberships,
            BillService bills,
            IncomeService income,
            CalendarFeedRateLimiter limiter,
            Clock clock) {
        this.feeds = feeds;
        this.settings = settings;
        this.households = households;
        this.memberships = memberships;
        this.bills = bills;
        this.income = income;
        this.limiter = limiter;
        this.clock = clock;
    }

    // ------------------------------------------------------------------------ the member's own

    /** Any member may ask, a {@code VIEWER} included. */
    @Transactional(readOnly = true)
    public CalendarFeedsView overview(UUID actorId) {
        HouseholdMember membership = memberships.requireMembership(actorId);
        List<CalendarFeedView> own =
                feeds.findByHouseholdIdAndUserId(membership.household().id(), actorId).stream()
                        .map(CalendarFeedView::of)
                        .toList();
        return new CalendarFeedsView(settings.findCalendarFeedsEnabled().orElse(false), own);
    }

    /**
     * Makes the caller a link, replacing any they had. A {@code VIEWER} may: the link is read-only.
     *
     * <p>The switch is read {@code FOR SHARE}, and the administrator's change takes the row {@code
     * FOR UPDATE}: a link made while the switch is being turned off either commits first, and is
     * deleted with the rest, or waits and is refused. Without the lock it could slip in between the
     * delete and the commit and outlive the switch.
     *
     * @throws ConflictException {@code calendar-feeds-off}
     */
    @Transactional
    public IssuedCalendarFeed create(UUID actorId, boolean includeAmounts) {
        HouseholdMember membership = memberships.requireMembership(actorId);
        boolean enabled =
                settings.findCurrentForShare()
                        .map(InstanceSettings::isCalendarFeedsEnabled)
                        .orElse(false);
        if (!enabled) {
            throw new ConflictException(
                    ErrorCode.CALENDAR_FEEDS_OFF, "calendar links are not turned on");
        }
        UUID householdId = membership.household().id();
        int replaced = feeds.deleteByMember(householdId, actorId);
        OpaqueToken token = OpaqueToken.generate();
        CalendarFeed feed =
                feeds.save(
                        CalendarFeed.issue(
                                householdId,
                                actorId,
                                token.sha256Hex(),
                                includeAmounts,
                                clock.instant()));
        log.info(
                "calendar feed created userId={} feedId={} replaced={} includeAmounts={}",
                actorId,
                feed.id(),
                replaced > 0,
                includeAmounts);
        return new IssuedCalendarFeed(
                feed.id(), "/cal/" + token.value() + ".ics", feed.createdAt(), includeAmounts);
    }

    /**
     * @throws NotFoundException for an unknown id or someone else's: one answer for both
     */
    @Transactional
    public void delete(UUID actorId, UUID feedId) {
        HouseholdMember membership = memberships.requireMembership(actorId);
        CalendarFeed feed =
                feeds.findByIdAndHouseholdIdAndUserId(feedId, membership.household().id(), actorId)
                        .orElseThrow(() -> new NotFoundException("no such calendar link"));
        feeds.delete(feed);
        log.info("calendar feed deleted userId={} feedId={}", actorId, feedId);
    }

    /**
     * Deletes the household's links, which on an instance with one household (ADR-0026) is all of
     * them: what turning the switch off does, inside the administrator's transaction. The audit
     * line is written once that commits, so it never claims a deletion that rolled back.
     */
    @Transactional
    public void deleteTheHouseholdsLinks() {
        int deleted =
                households
                        .findCurrent()
                        .map(household -> feeds.deleteAllInHousehold(household.id()))
                        .orElse(0);
        TransactionSynchronizationManager.registerSynchronization(
                new TransactionSynchronization() {
                    @Override
                    public void afterCommit() {
                        log.info("calendar feeds switched off count={}", deleted);
                    }
                });
    }

    // --------------------------------------------------------------------- the public route

    /**
     * The calendar for a presented {@code {token}.ics}, or empty — one answer for every reason
     * there is none.
     *
     * <p>Every request runs the same two queries, whatever it presented: the household, then one
     * lookup that checks the switch, the token, the membership and the user together. A refusal
     * then costs the same whichever check failed.
     *
     * <p>A hit is limited per token and nothing else, so a stranger missing from a shared address
     * (every caller behind the stack's nginx has one) cannot stop anyone's calendar. Only a miss is
     * counted against its address.
     *
     * @throws RateLimitedException past either limit
     */
    @Transactional
    public Optional<String> render(String file, String clientAddress) {
        Matcher shape = FEED_FILE.matcher(file == null ? "" : file);
        String hash = OpaqueToken.sha256Hex(shape.matches() ? shape.group(1) : NOT_A_TOKEN);
        UUID householdId = households.findCurrent().map(Household::id).orElse(NO_HOUSEHOLD);
        Optional<CalendarFeed> live = feeds.findLive(hash, householdId, UserStatus.ACTIVE);
        if (live.isEmpty() || !shape.matches()) {
            limiter.recordMiss(clientAddress);
            return Optional.empty();
        }
        limiter.requireTokenAllowed(hash);
        CalendarFeed feed = live.get();
        Locale locale =
                memberships.find(feed.userId()).flatMap(HouseholdMember::locale).orElse(Locale.US);
        Instant now = clock.instant();
        if (feed.dueForLastUsedAt(now)) {
            if (feeds.recordUse(feed.id(), feed.householdId(), now) == 0) {
                // Deleted since the lookup: answered as gone, like any other dead link.
                return Optional.empty();
            }
            log.info("calendar feed fetched feedId={}", feed.id());
        }
        return Optional.of(
                IcsWriter.write(
                        CALENDAR_NAME, now, events(feed.userId(), feed.includesAmounts(), locale)));
    }

    /** Last month, this month and the next twelve, read as the Bills and Income pages read them. */
    private List<IcsWriter.Event> events(UUID userId, boolean withAmounts, Locale locale) {
        YearMonth thisMonth = YearMonth.now(clock);
        Map<String, IcsWriter.Event> byUid = new LinkedHashMap<>();
        for (YearMonth month = thisMonth.minusMonths(1);
                !month.isAfter(thisMonth.plusMonths(12));
                month = month.plusMonths(1)) {
            for (BillView bill : bills.list(userId, month, false).bills()) {
                for (OccurrenceView occurrence : bill.occurrences()) {
                    if (occurrence.status() == OccurrenceStatus.SKIPPED) {
                        continue;
                    }
                    IcsWriter.Event event = billEvent(bill, occurrence, withAmounts, locale);
                    byUid.putIfAbsent(event.uid(), event);
                }
            }
            for (IncomeView source : income.list(userId, month, false).sources()) {
                for (PaycheckView paycheck : source.paychecks()) {
                    IcsWriter.Event event = payEvent(source, paycheck, withAmounts, locale);
                    byUid.putIfAbsent(event.uid(), event);
                }
            }
        }
        List<IcsWriter.Event> events = new ArrayList<>(byUid.values());
        events.sort(
                Comparator.comparing(IcsWriter.Event::date).thenComparing(IcsWriter.Event::uid));
        return events;
    }

    /** "Rent due" / "Rent paid"; a debt's bill, "Car loan payment due" / "… payment made". */
    static IcsWriter.Event billEvent(
            BillView bill, OccurrenceView occurrence, boolean withAmounts, Locale locale) {
        boolean paid = occurrence.status() == OccurrenceStatus.PAID;
        boolean debt = bill.debt() != null;
        String suffix;
        if (debt) {
            suffix = paid ? " payment made" : " payment due";
        } else {
            suffix = paid ? " paid" : " due";
        }
        String title = bill.name() + suffix;
        if (withAmounts) {
            Money amount =
                    paid && occurrence.actualAmount() != null
                            ? occurrence.actualAmount()
                            : occurrence.expectedAmount();
            title = withAmount(title, amount, locale);
        }
        return new IcsWriter.Event(
                uid(debt ? "debt" : "bill", bill.id(), occurrence.dueDate()),
                occurrence.dueDate(),
                title);
    }

    static IcsWriter.Event payEvent(
            IncomeView source, PaycheckView paycheck, boolean withAmounts, Locale locale) {
        String title = "Payday: " + source.name();
        if (withAmounts) {
            title = withAmount(title, paycheck.counted(), locale);
        }
        return new IcsWriter.Event(
                uid("pay", source.id(), paycheck.payDate()), paycheck.payDate(), title);
    }

    /** The same bill on the same date is the same event, renamed or paid. */
    static String uid(String kind, UUID sourceId, LocalDate date) {
        return kind
                + "-"
                + sourceId
                + "-"
                + DateTimeFormatter.BASIC_ISO_DATE.format(date)
                + UID_DOMAIN;
    }

    private static String withAmount(String title, Money amount, Locale locale) {
        if (amount == null) {
            return title;
        }
        NumberFormat format = NumberFormat.getCurrencyInstance(locale);
        format.setCurrency(amount.currency());
        int digits = Math.max(0, amount.currency().getDefaultFractionDigits());
        format.setMinimumFractionDigits(digits);
        format.setMaximumFractionDigits(digits);
        return title + " · " + format.format(amount.amount());
    }
}
