package com.budgetowl.calendar.service;

import com.budgetowl.auth.persistence.UserAccountRepository;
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
import com.budgetowl.household.domain.Household;
import com.budgetowl.household.domain.HouseholdMember;
import com.budgetowl.household.persistence.HouseholdRepository;
import com.budgetowl.household.service.MembershipService;
import com.budgetowl.income.service.IncomeService;
import com.budgetowl.income.service.IncomeView;
import com.budgetowl.income.service.PaycheckView;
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
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Private calendar links: making, listing and ending a member's own, and answering the public route
 * that calendar apps fetch (ADR-0075, docs/features/calendar-feed.md).
 *
 * <p><b>The feed is its member.</b> It is built by {@link BillService} and {@link IncomeService} as
 * the user who owns the link, so membership is checked by the same code that checks it for every
 * other read, and a feed can never show more than its member could. Every refusal on the public
 * route — a malformed or unknown token, one deleted or replaced, a removed member's, a disabled
 * user's, any while the switch is off — is one answer, {@link Optional#empty()}, which the
 * controller turns into the same {@code 404} a missing route gets.
 *
 * <p><b>The token is never logged</b>, and neither is its hash: log lines carry the feed's id.
 */
@Service
public class CalendarFeedService {

    private static final Logger log = LoggerFactory.getLogger(CalendarFeedService.class);

    /**
     * What a calendar app lists the subscription as. Not the household's name: that is personal.
     */
    static final String CALENDAR_NAME = "Budget Owl";

    /** 32 bytes, base64url without padding, then {@code .ics}. Anything else is not a link. */
    private static final Pattern FEED_FILE = Pattern.compile("^([A-Za-z0-9_-]{43})\\.ics$");

    private static final String UID_DOMAIN = "@budget-owl";

    private final CalendarFeedRepository feeds;
    private final InstanceSettingsRepository settings;
    private final HouseholdRepository households;
    private final MembershipService memberships;
    private final UserAccountRepository users;
    private final BillService bills;
    private final IncomeService income;
    private final CalendarFeedRateLimiter limiter;
    private final Clock clock;

    public CalendarFeedService(
            CalendarFeedRepository feeds,
            InstanceSettingsRepository settings,
            HouseholdRepository households,
            MembershipService memberships,
            UserAccountRepository users,
            BillService bills,
            IncomeService income,
            CalendarFeedRateLimiter limiter,
            Clock clock) {
        this.feeds = feeds;
        this.settings = settings;
        this.households = households;
        this.memberships = memberships;
        this.users = users;
        this.bills = bills;
        this.income = income;
        this.limiter = limiter;
        this.clock = clock;
    }

    // ------------------------------------------------------------------------ the member's own

    /**
     * Whether links are on for this instance, and the caller's own link if they have one. Any
     * member may ask, a {@code VIEWER} included.
     */
    @Transactional(readOnly = true)
    public CalendarFeedsView overview(UUID actorId) {
        HouseholdMember membership = memberships.requireMembership(actorId);
        List<CalendarFeedView> own =
                feeds.findByHouseholdIdAndUserId(membership.household().id(), actorId).stream()
                        .map(CalendarFeedView::of)
                        .toList();
        return new CalendarFeedsView(enabled(), own);
    }

    /**
     * Makes the caller a link, replacing any they had. A {@code VIEWER} may: the link is read-only
     * and shows them nothing they cannot already read.
     *
     * @throws ConflictException {@code calendar-feeds-off} while the administrator has not turned
     *     calendar links on
     */
    @Transactional
    public IssuedCalendarFeed create(UUID actorId, boolean includeAmounts) {
        HouseholdMember membership = memberships.requireMembership(actorId);
        if (!enabled()) {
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
     * Ends one of the caller's links. Another member's is indistinguishable from none.
     *
     * @throws NotFoundException for an unknown id or someone else's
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
     * Deletes every link on the instance: what switching calendar links off does, inside the
     * administrator's transaction (ADR-0075). The caller has already checked who is asking.
     */
    @Transactional
    public int deleteEveryLink() {
        int deleted =
                households
                        .findCurrent()
                        .map(household -> feeds.deleteAllInHousehold(household.id()))
                        .orElse(0);
        log.info("calendar feeds switched off count={}", deleted);
        return deleted;
    }

    // --------------------------------------------------------------------- the public route

    /**
     * The calendar for a presented {@code {token}.ics}, or empty — one answer for every reason
     * there is none.
     *
     * @param file the last path segment, exactly as requested
     * @param clientAddress the caller's address, for the rate limit only; not logged
     * @throws com.budgetowl.common.RateLimitedException past the per-address or per-token limit
     */
    @Transactional
    public Optional<String> render(String file, String clientAddress) {
        var shape = FEED_FILE.matcher(file == null ? "" : file);
        String hash = shape.matches() ? OpaqueToken.sha256Hex(shape.group(1)) : null;
        limiter.requireAllowed(clientAddress, hash);
        Optional<String> calendar = hash == null ? Optional.empty() : calendarFor(hash);
        if (calendar.isEmpty()) {
            limiter.recordMiss(clientAddress);
        }
        return calendar;
    }

    private Optional<String> calendarFor(String hash) {
        if (!enabled()) {
            return Optional.empty();
        }
        Optional<Household> household = households.findCurrent();
        if (household.isEmpty()) {
            return Optional.empty();
        }
        Optional<CalendarFeed> found =
                feeds.findByTokenHashAndHouseholdId(hash, household.get().id())
                        .filter(feed -> feed.matches(hash));
        if (found.isEmpty()) {
            return Optional.empty();
        }
        CalendarFeed feed = found.get();
        boolean active = users.findById(feed.userId()).filter(user -> user.isActive()).isPresent();
        Optional<HouseholdMember> membership =
                memberships
                        .find(feed.userId())
                        .filter(member -> member.household().id().equals(feed.householdId()));
        if (!active || membership.isEmpty()) {
            return Optional.empty();
        }
        Instant now = clock.instant();
        String calendar =
                IcsWriter.write(
                        CALENDAR_NAME,
                        now,
                        events(feed.userId(), feed.includesAmounts(), locale(membership.get())));
        if (feed.markUsedAt(now)) {
            log.info("calendar feed fetched feedId={}", feed.id());
        }
        return Optional.of(calendar);
    }

    /**
     * Last month, this month and the next twelve: bills, debt payments and paydays, by date.
     *
     * <p>Read month by month through the same projection the Bills and Income pages use (ADR-0032),
     * as the link's member — so end dates (#85), retired bills, one-time dates and recorded
     * occurrences come out exactly as those pages show them.
     */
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

    /**
     * "Rent due", "Rent paid"; for a bill that pays a debt, "Car loan payment due" and "Car loan
     * payment made". With amounts, " · £1,450.00": what was paid, else the plan.
     */
    static IcsWriter.Event billEvent(
            BillView bill, OccurrenceView occurrence, boolean withAmounts, Locale locale) {
        boolean paid = occurrence.status() == OccurrenceStatus.PAID;
        boolean debt = bill.debt() != null;
        String title =
                bill.name()
                        + (debt
                                ? (paid ? " payment made" : " payment due")
                                : (paid ? " paid" : " due"));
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

    /**
     * "Payday: Acme salary"; with amounts, what arrived, else the plan (the low end, if hourly).
     */
    static IcsWriter.Event payEvent(
            IncomeView source, PaycheckView paycheck, boolean withAmounts, Locale locale) {
        String title = "Payday: " + source.name();
        if (withAmounts) {
            title = withAmount(title, paycheck.counted(), locale);
        }
        return new IcsWriter.Event(
                uid("pay", source.id(), paycheck.payDate()), paycheck.payDate(), title);
    }

    /** Stable per occurrence: the same bill on the same date is the same event, renamed or paid. */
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

    private static Locale locale(HouseholdMember member) {
        return member.locale().orElse(Locale.US);
    }

    private boolean enabled() {
        return settings.findCalendarFeedsEnabled().orElse(false);
    }
}
