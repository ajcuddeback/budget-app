package com.budgetowl.api;

import static org.assertj.core.api.Assertions.assertThat;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.spi.IThrowableProxy;
import ch.qos.logback.core.read.ListAppender;
import com.budgetowl.calendar.service.CalendarFeedRateLimiter;
import com.budgetowl.calendar.service.CalendarFeedService;
import com.budgetowl.common.OpaqueToken;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.Statement;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * The calendar feed (#153, docs/features/calendar-feed.md, ADR-0075): the public route, its one
 * refusal, what the feed contains and leaves out, and the member's own management endpoints.
 *
 * <p>Real HTTP through the real filter chain: the controls that matter most — the route being
 * permitted without a session, its headers, and nothing creating a session — live there.
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class CalendarFeedIT extends ApiTestBase {

    @Autowired private CalendarFeedRateLimiter limiter;

    private static final DateTimeFormatter ICS_DATE = DateTimeFormatter.BASIC_ISO_DATE;

    /** An amount in any currency format a title could carry: "£1,450.00", "1450", "50.00". */
    private static final Pattern ANY_FIGURE = Pattern.compile("SUMMARY:[^\\r\\n]*\\d");

    // ------------------------------------------------------------------------------ the feed

    @Test
    void a_valid_link_answers_bills_debt_payments_and_paydays_as_all_day_events() {
        Household household = seedHousehold();
        switchOn();
        UUID rent = bill(household.owner(), "Rent", "1450.00", monthly(1), null);
        UUID carBill = bill(household.owner(), "Car loan", "342.00", monthly(5), null);
        createDebt(household.owner(), "Car loan", "18400.00", "6.4", "342.00", carBill);
        UUID salary = income(household.owner(), "Acme salary", "2500.00", monthly(25));

        String path = createFeed(household.owner(), false).stringField("path");
        ApiResponse feed = anonymous().get(path);

        assertThat(feed.status()).isEqualTo(200);
        assertThat(feed.header("Content-Type").orElseThrow()).startsWith("text/calendar");
        assertThat(feed.body())
                .startsWith("BEGIN:VCALENDAR\r\n")
                .contains("X-WR-CALNAME:Nightjar Budget\r\n")
                .contains("SUMMARY:Rent due\r\n")
                .contains("SUMMARY:Car loan payment due\r\n")
                .contains("SUMMARY:Payday: Acme salary\r\n");
        LocalDate firstOfThisMonth = YearMonth.now(ZoneOffset.UTC).atDay(1);
        assertThat(feed.body())
                .contains(
                        "UID:bill-"
                                + rent
                                + "-"
                                + ICS_DATE.format(firstOfThisMonth)
                                + "@budget-owl")
                .contains("DTSTART;VALUE=DATE:" + ICS_DATE.format(firstOfThisMonth) + "\r\n")
                .contains("DTEND;VALUE=DATE:" + ICS_DATE.format(firstOfThisMonth.plusDays(1)))
                .contains("UID:debt-" + carBill + "-")
                .contains("UID:pay-" + salary + "-");
        assertThat(count(feed.body(), "SUMMARY:Rent due"))
                .as("last month, this month and the next twelve")
                .isEqualTo(14);
        assertThat(feed.body())
                .as("the debt's bill is its payment, not also a plain bill")
                .doesNotContain("SUMMARY:Car loan due");
    }

    @Test
    void the_same_occurrence_keeps_its_uid_from_fetch_to_fetch() {
        Household household = seedHousehold();
        switchOn();
        bill(household.owner(), "Rent", "1450.00", monthly(1), null);
        String path = createFeed(household.owner(), false).stringField("path");

        String first = uids(anonymous().get(path).body());
        String second = uids(anonymous().get(path).body());

        assertThat(second).isEqualTo(first).isNotEmpty();
    }

    @Test
    void a_paid_occurrence_says_paid() {
        Household household = seedHousehold();
        switchOn();
        UUID rent = bill(household.owner(), "Rent", "1450.00", monthly(1), null);
        LocalDate due = YearMonth.now(ZoneOffset.UTC).atDay(1);
        assertThat(
                        household
                                .owner()
                                .put(
                                        "/api/bills/" + rent + "/occurrences/" + due,
                                        "{\"status\":\"PAID\"}")
                                .status())
                .isEqualTo(200);

        String body =
                anonymous().get(createFeed(household.owner(), false).stringField("path")).body();

        assertThat(body).contains("SUMMARY:Rent paid\r\n");
        assertThat(count(body, "SUMMARY:Rent due")).isEqualTo(13);
    }

    @Test
    void titles_carry_no_amounts_unless_the_member_asked_for_them() {
        Household household = seedHousehold();
        switchOn();
        bill(household.owner(), "Rent", "1450.00", monthly(1), null);
        income(household.owner(), "Acme salary", "2500.00", monthly(25));

        String plain =
                anonymous().get(createFeed(household.owner(), false).stringField("path")).body();
        assertThat(ANY_FIGURE.matcher(plain).find()).as("no figure in any title").isFalse();
        assertThat(plain).doesNotContain("1450").doesNotContain("1,450").doesNotContain("£");

        String withAmounts =
                anonymous().get(createFeed(household.owner(), true).stringField("path")).body();
        assertThat(withAmounts)
                .contains("SUMMARY:Rent due · £1\\,450.00\r\n")
                .contains("SUMMARY:Payday: Acme salary · £2\\,500.00\r\n");
    }

    @Test
    void never_names_an_account_its_number_or_its_balance() {
        Household household = seedHousehold();
        switchOn();
        UUID account = createAccount(household.owner(), "Riverbank Checking", "4321");
        ApiResponse bill =
                household
                        .owner()
                        .post(
                                "/api/bills",
                                """
                                {"name":"Phone","expectedAmount":"30.00",
                                 "schedule":{"kind":"MONTHLY","dayOfMonth":9},
                                 "paidFromAccountId":"%s"}
                                """
                                        .formatted(account));
        assertThat(bill.status()).isEqualTo(201);

        String body =
                anonymous().get(createFeed(household.owner(), true).stringField("path")).body();

        assertThat(body).contains("SUMMARY:Phone due");
        assertThat(body)
                .doesNotContain("Riverbank")
                .doesNotContain("4321")
                .doesNotContain("100.00");
    }

    @Test
    void a_bill_that_ends_this_month_has_no_events_after_it() {
        Household household = seedHousehold();
        switchOn();
        LocalDate endOfThisMonth = YearMonth.now(ZoneOffset.UTC).atEndOfMonth();
        bill(
                household.owner(),
                "Gym",
                "45.00",
                monthly(1),
                "\"endDate\":\"" + endOfThisMonth + "\"");

        String body =
                anonymous().get(createFeed(household.owner(), false).stringField("path")).body();

        assertThat(count(body, "SUMMARY:Gym due")).as("last month and this month").isEqualTo(2);
        assertThat(body)
                .doesNotContain(
                        "DTSTART;VALUE=DATE:" + ICS_DATE.format(endOfThisMonth.plusDays(1)));
    }

    @Test
    void the_response_is_private_and_sends_no_referrer_and_starts_no_session() {
        Household household = seedHousehold();
        switchOn();
        String path = createFeed(household.owner(), false).stringField("path");

        ApiResponse feed = anonymous().get(path);

        assertThat(feed.header("Cache-Control")).contains("no-store, private");
        assertThat(feed.header("Referrer-Policy")).contains("no-referrer");
        assertThat(feed.header("X-Content-Type-Options")).contains("nosniff");
        assertThat(feed.headerValues("Set-Cookie"))
                .noneMatch(cookie -> cookie.startsWith("BUDGETOWL_SESSION"));
    }

    @Test
    void lines_are_crlf_and_never_longer_than_75_octets() {
        Household household = seedHousehold();
        switchOn();
        bill(
                household.owner(),
                "A bill, with commas; and " + "é".repeat(35),
                "1.00",
                monthly(2),
                null);

        String body =
                anonymous().get(createFeed(household.owner(), false).stringField("path")).body();

        assertThat(body.replace("\r\n", "")).doesNotContain("\n");
        for (String line : body.split("\r\n")) {
            assertThat(line.getBytes(StandardCharsets.UTF_8).length).isLessThanOrEqualTo(75);
        }
        assertThat(body.replace("\r\n ", "")).contains("SUMMARY:A bill\\, with commas\\; and");
    }

    // ------------------------------------------------------------------- one refusal for all

    @Test
    void unknown_malformed_deleted_replaced_and_switched_off_links_all_get_one_404() {
        Household household = seedHousehold();
        switchOn();
        String deleted = createFeed(household.owner(), false).stringField("path");
        UUID deletedId = feedId(household.owner());
        assertThat(household.owner().delete("/api/calendar-feeds/" + deletedId).status())
                .isEqualTo(204);
        String replaced = createFeed(household.owner(), false).stringField("path");
        String current = createFeed(household.owner(), false).stringField("path");

        String unknown = "/cal/" + OpaqueToken.generate().value() + ".ics";
        ApiResponse reference = anonymous().get(unknown);
        assertThat(reference.status()).isEqualTo(404);

        for (String path :
                new String[] {
                    deleted, replaced, "/cal/short.ics", "/cal/" + "a".repeat(43) + ".txt"
                }) {
            ApiResponse refused = anonymous().get(path);
            assertThat(refused.status()).as(path).isEqualTo(404);
            assertThat(refused.bodyWithoutCorrelationId())
                    .as("indistinguishable from an unknown token")
                    .isEqualTo(reference.bodyWithoutCorrelationId());
        }
        assertThat(anonymous().get(current).status()).isEqualTo(200);

        jdbc.update("UPDATE instance_settings SET calendar_feeds_enabled = false");
        ApiResponse off = anonymous().get(current);
        assertThat(off.status()).isEqualTo(404);
        assertThat(off.bodyWithoutCorrelationId()).isEqualTo(reference.bodyWithoutCorrelationId());
        assertThat(reference.body()).doesNotContain(unknown.substring(5, 48));
    }

    @Test
    void a_removed_members_link_is_dead_and_gone() {
        Household household = seedHousehold();
        switchOn();
        bill(household.owner(), "Rent", "1450.00", monthly(1), null);
        String path = createFeed(household.member(), false).stringField("path");
        assertThat(anonymous().get(path).status()).isEqualTo(200);

        assertThat(
                        household
                                .owner()
                                .delete(
                                        "/api/households/current/members/"
                                                + membershipIdOf(MEMBER_EMAIL))
                                .status())
                .isEqualTo(204);

        assertRefusedLikeAnUnknownLink(anonymous().get(path));
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM calendar_feeds WHERE user_id = ?",
                                Long.class,
                                userIdOf(MEMBER_EMAIL)))
                .as("the membership's cascade deleted the link itself")
                .isZero();
    }

    @Test
    void a_disabled_users_link_answers_404() {
        Household household = seedHousehold();
        switchOn();
        String path = createFeed(household.member(), false).stringField("path");

        jdbc.update("UPDATE users SET status = 'DISABLED' WHERE id = ?", userIdOf(MEMBER_EMAIL));

        assertRefusedLikeAnUnknownLink(anonymous().get(path));
    }

    @Test
    void a_password_change_ends_the_members_link() {
        Household household = seedHousehold();
        switchOn();
        String path = createFeed(household.member(), false).stringField("path");
        assertThat(anonymous().get(path).status()).isEqualTo(200);

        ApiResponse changed =
                household
                        .member()
                        .post(
                                "/api/auth/password",
                                """
                                {"currentPassword":"%s","newPassword":"a-brand-new-passphrase"}
                                """
                                        .formatted(MEMBER_SECRET));

        assertThat(changed.status()).isEqualTo(204);
        assertRefusedLikeAnUnknownLink(anonymous().get(path));
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM calendar_feeds WHERE user_id = ?",
                                Long.class,
                                userIdOf(MEMBER_EMAIL)))
                .isZero();
    }

    @Test
    void a_patch_that_says_off_deletes_links_even_when_the_switch_was_already_off() {
        Household household = seedHousehold();
        switchOn();
        createFeed(household.viewer(), false);
        // A link that outlived the switch, as one made in a race with it would.
        jdbc.update("UPDATE instance_settings SET calendar_feeds_enabled = false");

        ApiResponse off =
                household
                        .owner()
                        .patch(
                                "/api/admin/settings",
                                "{\"version\":"
                                        + settingsVersion()
                                        + ",\"calendarFeedsEnabled\":false}");

        assertThat(off.status()).isEqualTo(200);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM calendar_feeds", Long.class)).isZero();
    }

    @Test
    void a_link_made_while_the_switch_goes_off_waits_for_it_and_is_refused() throws Exception {
        Household household = seedHousehold();
        switchOn();

        ExecutorService pool = Executors.newSingleThreadExecutor();
        ApiResponse made;
        try (Connection administrator = jdbc.getDataSource().getConnection()) {
            administrator.setAutoCommit(false);
            try (Statement statement = administrator.createStatement()) {
                // What the administrator's PATCH holds: the settings row, FOR UPDATE.
                statement.execute("SELECT 1 FROM instance_settings WHERE id = 1 FOR UPDATE");
                Future<ApiResponse> making =
                        pool.submit(() -> createFeed(household.viewer(), false));
                awaitABackendBlockedBy(administrator);
                statement.execute("UPDATE instance_settings SET calendar_feeds_enabled = false");
                administrator.commit();
                made = making.get(60, TimeUnit.SECONDS);
            }
        } finally {
            pool.shutdownNow();
        }

        assertThat(made.status()).as(made.body()).isEqualTo(409);
        assertThat(made.stringField("code")).isEqualTo("calendar-feeds-off");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM calendar_feeds", Long.class)).isZero();
    }

    @Test
    void switching_calendar_links_off_ends_every_link_for_good() {
        Household household = seedHousehold();
        switchOn();
        String owners = createFeed(household.owner(), false).stringField("path");
        String viewers = createFeed(household.viewer(), false).stringField("path");

        ApiResponse off =
                household
                        .owner()
                        .patch(
                                "/api/admin/settings",
                                "{\"version\":"
                                        + settingsVersion()
                                        + ",\"calendarFeedsEnabled\":false}");
        assertThat(off.status()).isEqualTo(200);
        assertThat(off.body()).contains("\"calendarFeedsEnabled\":false");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM calendar_feeds", Long.class)).isZero();

        ApiResponse on =
                household
                        .owner()
                        .patch(
                                "/api/admin/settings",
                                "{\"version\":"
                                        + settingsVersion()
                                        + ",\"calendarFeedsEnabled\":true}");
        assertThat(on.body()).contains("\"calendarFeedsEnabled\":true");
        assertThat(anonymous().get(owners).status()).isEqualTo(404);
        assertThat(anonymous().get(viewers).status()).isEqualTo(404);
    }

    @Test
    void a_write_to_the_feed_route_is_not_permitted() {
        Household household = seedHousehold();
        switchOn();
        String path = createFeed(household.owner(), false).stringField("path");

        assertThat(browser().post(path, "{}").status()).isIn(401, 403);
        assertThat(anonymous().send("DELETE", path, null).status()).isIn(401, 403);
    }

    @Test
    void making_or_ending_a_link_from_a_browser_needs_the_csrf_token() {
        Household household = seedHousehold();
        switchOn();
        createFeed(household.member(), false);
        UUID feed = feedId(household.member());
        ApiClient forged = signIn(MEMBER_EMAIL, MEMBER_SECRET).withoutCsrfToken();

        ApiResponse made = forged.post("/api/calendar-feeds", "{\"includeAmounts\":true}");
        ApiResponse ended = forged.delete("/api/calendar-feeds/" + feed);

        assertThat(made.status()).isEqualTo(403);
        assertThat(made.stringField("code")).isEqualTo("csrf-token-required");
        assertThat(ended.status()).isEqualTo(403);
        assertThat(ended.stringField("code")).isEqualTo("csrf-token-required");
        assertThat(feedId(household.member())).as("the link is untouched").isEqualTo(feed);
    }

    @Test
    void a_phone_makes_lists_and_ends_its_link_with_a_bearer_token() {
        seedHousehold();
        switchOn();
        ApiClient phone = mobile(VIEWER_EMAIL, VIEWER_SECRET, "Phone · Android");

        ApiResponse made = createFeed(phone, false);
        assertThat(made.status()).isEqualTo(201);
        assertThat(anonymous().get(made.stringField("path")).status()).isEqualTo(200);
        UUID feed = feedId(phone);

        assertThat(phone.delete("/api/calendar-feeds/" + feed).status()).isEqualTo(204);
        assertThat(phone.get("/api/calendar-feeds").body()).contains("\"feeds\":[]");
    }

    @Test
    void a_link_deleted_while_its_fetch_is_answered_is_gone_not_a_500() throws Exception {
        Household household = seedHousehold();
        switchOn();
        String path = createFeed(household.member(), false).stringField("path");
        UUID feed = feedId(household.member());

        ExecutorService pool = Executors.newSingleThreadExecutor();
        ApiResponse fetched;
        try (Connection member = jdbc.getDataSource().getConnection()) {
            member.setAutoCommit(false);
            try (PreparedStatement hold =
                            member.prepareStatement(
                                    "SELECT 1 FROM calendar_feeds WHERE id = ? FOR UPDATE");
                    PreparedStatement turnOff =
                            member.prepareStatement("DELETE FROM calendar_feeds WHERE id = ?")) {
                // The member turns the link off at the moment a calendar reads it: the fetch has
                // found the row and waits to record its use, then finds it gone.
                hold.setObject(1, feed);
                hold.execute();
                Future<ApiResponse> fetching = pool.submit(() -> anonymous().get(path));
                awaitABackendBlockedBy(member);
                turnOff.setObject(1, feed);
                turnOff.execute();
                member.commit();
                fetched = fetching.get(60, TimeUnit.SECONDS);
            }
        } finally {
            pool.shutdownNow();
        }

        assertRefusedLikeAnUnknownLink(fetched);
    }

    @Test
    void the_switch_off_audit_line_is_written_only_when_the_change_commits() {
        Household household = seedHousehold();
        switchOn();
        createFeed(household.viewer(), false);
        ListAppender<ILoggingEvent> audit = new ListAppender<>();
        Logger service = (Logger) LoggerFactory.getLogger(CalendarFeedService.class);
        audit.list = new java.util.concurrent.CopyOnWriteArrayList<>();
        audit.start();
        service.addAppender(audit);
        try {
            // Off, with a time zone the server refuses: the links are deleted inside the change,
            // then the whole change rolls back.
            ApiResponse refused =
                    household
                            .owner()
                            .patch(
                                    "/api/admin/settings",
                                    "{\"version\":"
                                            + settingsVersion()
                                            + ",\"calendarFeedsEnabled\":false,"
                                            + "\"timeZone\":\"Mars/Olympus_Mons\"}");
            assertThat(refused.status()).isEqualTo(400);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM calendar_feeds", Long.class))
                    .isEqualTo(1L);
            assertThat(audit.list)
                    .noneMatch(event -> event.getFormattedMessage().contains("switched off"));

            ApiResponse off =
                    household
                            .owner()
                            .patch(
                                    "/api/admin/settings",
                                    "{\"version\":"
                                            + settingsVersion()
                                            + ",\"calendarFeedsEnabled\":false}");
            assertThat(off.status()).isEqualTo(200);
        } finally {
            service.detachAppender(audit);
        }

        assertThat(audit.list)
                .anyMatch(
                        event ->
                                event.getFormattedMessage()
                                        .equals("calendar feeds switched off count=1"));
    }

    // ------------------------------------------------------------------------- rate limits

    @Test
    void one_link_is_limited_per_hour_wherever_it_is_fetched_from() {
        Household household = seedHousehold();
        switchOn();
        String path = createFeed(household.owner(), false).stringField("path");
        // The link's hour, used up without building 120 calendars: the route must consult it.
        String hash = OpaqueToken.sha256Hex(path.substring(5, 48));
        for (int fetch = 0; fetch < CalendarFeedRateLimiter.PER_TOKEN; fetch++) {
            limiter.requireTokenAllowed(hash);
        }

        ApiResponse limited = anonymous().get(path);

        assertThat(limited.status()).isEqualTo(429);
        assertThat(limited.header("Retry-After")).isPresent();
    }

    @Test
    void one_address_is_limited_per_hour_whatever_tokens_it_tries() {
        seedHousehold();
        switchOn();

        for (int attempt = 0; attempt < CalendarFeedRateLimiter.PER_ADDRESS; attempt++) {
            assertThat(anonymous().get("/cal/" + OpaqueToken.generate().value() + ".ics").status())
                    .isEqualTo(404);
        }

        assertThat(anonymous().get("/cal/" + OpaqueToken.generate().value() + ".ics").status())
                .isEqualTo(429);
    }

    @Test
    void a_strangers_misses_from_the_shared_address_never_stop_a_working_link() {
        // Every caller behind the stack's nginx has the same address, so this is a stranger and a
        // household's calendar app arriving from the same place.
        Household household = seedHousehold();
        switchOn();
        String path = createFeed(household.owner(), false).stringField("path");
        for (int attempt = 0; attempt < CalendarFeedRateLimiter.PER_ADDRESS; attempt++) {
            anonymous().get("/cal/" + OpaqueToken.generate().value() + ".ics");
        }
        assertThat(anonymous().get("/cal/" + OpaqueToken.generate().value() + ".ics").status())
                .isEqualTo(429);

        assertThat(anonymous().get(path).status()).isEqualTo(200);
    }

    // ----------------------------------------------------------------------------- logging

    @Test
    void the_token_never_reaches_the_log_even_at_debug() {
        Household household = seedHousehold();
        switchOn();
        bill(household.owner(), "Rent", "1450.00", monthly(1), null);
        ListAppender<ILoggingEvent> captured = new ListAppender<>();
        Logger root = (Logger) LoggerFactory.getLogger(Logger.ROOT_LOGGER_NAME);
        Level before = root.getLevel();
        captured.list = new java.util.concurrent.CopyOnWriteArrayList<>();
        captured.start();
        root.addAppender(captured);
        root.setLevel(Level.DEBUG);
        String path;
        try {
            path = createFeed(household.owner(), true).stringField("path");
            anonymous().get(path);
            anonymous().get(path.replace(".ics", ".txt"));
        } finally {
            root.setLevel(before);
            root.detachAppender(captured);
        }
        String token = path.substring("/cal/".length(), path.length() - ".ics".length());
        String hash = OpaqueToken.sha256Hex(token);

        assertThat(captured.list).isNotEmpty();
        assertThat(captured.list)
                .noneMatch(event -> everythingWritten(event).contains(token))
                .noneMatch(event -> everythingWritten(event).contains(hash));
    }

    /** The message and every message of the exception attached to it, causes included. */
    private static String everythingWritten(ILoggingEvent event) {
        StringBuilder written = new StringBuilder(event.getFormattedMessage());
        for (IThrowableProxy thrown = event.getThrowableProxy();
                thrown != null;
                thrown = thrown.getCause()) {
            written.append('\n').append(thrown.getMessage());
        }
        return written.toString();
    }

    // -------------------------------------------------------------------- the member's own

    @Test
    void a_viewer_may_make_list_and_end_their_own_link() {
        Household household = seedHousehold();
        switchOn();

        ApiResponse created = createFeed(household.viewer(), false);
        assertThat(created.status()).isEqualTo(201);
        assertThat(created.stringField("path")).matches("^/cal/[A-Za-z0-9_-]{43}\\.ics$");

        ApiResponse listed = household.viewer().get("/api/calendar-feeds");
        assertThat(listed.status()).isEqualTo(200);
        assertThat(listed.body())
                .contains("\"available\":true")
                .contains("\"includeAmounts\":false");
        assertThat(listed.body())
                .as("the list never carries the token")
                .doesNotContain(created.stringField("path").substring(5, 48));

        assertThat(
                        household
                                .viewer()
                                .delete("/api/calendar-feeds/" + feedId(household.viewer()))
                                .status())
                .isEqualTo(204);
        assertThat(household.viewer().get("/api/calendar-feeds").body()).contains("\"feeds\":[]");
    }

    @Test
    void one_active_link_per_member_and_a_new_one_replaces_the_old() {
        Household household = seedHousehold();
        switchOn();
        String first = createFeed(household.member(), false).stringField("path");
        String second = createFeed(household.member(), true).stringField("path");

        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM calendar_feeds WHERE user_id = ?",
                                Long.class,
                                userIdOf(MEMBER_EMAIL)))
                .isEqualTo(1L);
        assertThat(anonymous().get(first).status()).isEqualTo(404);
        assertThat(anonymous().get(second).status()).isEqualTo(200);
        assertThat(household.member().get("/api/calendar-feeds").body())
                .contains("\"includeAmounts\":true");
    }

    @Test
    void another_members_link_is_not_in_the_list_and_cannot_be_ended() {
        Household household = seedHousehold();
        switchOn();
        createFeed(household.member(), false);
        UUID members = feedId(household.member());

        assertThat(household.owner().get("/api/calendar-feeds").body()).contains("\"feeds\":[]");
        ApiResponse refused = household.owner().delete("/api/calendar-feeds/" + members);
        assertThat(refused.status()).isEqualTo(404);
        assertThat(
                        household
                                .owner()
                                .delete("/api/calendar-feeds/" + UUID.randomUUID())
                                .bodyWithoutCorrelationId())
                .isEqualTo(refused.bodyWithoutCorrelationId());
        assertThat(feedId(household.member())).isEqualTo(members);
    }

    @Test
    void no_link_can_be_made_while_calendar_links_are_off() {
        Household household = seedHousehold();

        ApiResponse refused = createFeed(household.member(), false);

        assertThat(refused.status()).isEqualTo(409);
        assertThat(refused.stringField("code")).isEqualTo("calendar-feeds-off");
        assertThat(household.member().get("/api/calendar-feeds").body())
                .contains("\"available\":false");
    }

    @Test
    void the_hash_is_stored_and_the_token_is_not() {
        Household household = seedHousehold();
        switchOn();
        String path = createFeed(household.owner(), false).stringField("path");
        String token = path.substring(5, 48);

        String stored = jdbc.queryForObject("SELECT token_hash FROM calendar_feeds", String.class);

        assertThat(stored).isEqualTo(OpaqueToken.sha256Hex(token)).doesNotContain(token);
    }

    // ----------------------------------------------------------------------------- helpers

    /**
     * The refusal an unknown token gets, compared whole: status, body and every header but the ones
     * that differ per request (the date, the fresh CSRF cookie an anonymous caller gets, and the
     * request's own correlation id, which the body's blanked one already equals).
     */
    private void assertRefusedLikeAnUnknownLink(ApiResponse refused) {
        ApiResponse reference = anonymous().get("/cal/" + OpaqueToken.generate().value() + ".ics");
        assertThat(refused.status()).isEqualTo(404);
        assertThat(refused.bodyWithoutCorrelationId())
                .isEqualTo(reference.bodyWithoutCorrelationId());
        assertThat(comparableHeaders(refused)).isEqualTo(comparableHeaders(reference));
    }

    private static Map<String, List<String>> comparableHeaders(ApiResponse response) {
        Map<String, List<String>> headers = new TreeMap<>();
        response.headers()
                .forEach(
                        (name, values) -> {
                            String lower = name.toLowerCase(Locale.ROOT);
                            if (!lower.equals("date")
                                    && !lower.equals("set-cookie")
                                    && !lower.equals("x-correlation-id")) {
                                headers.put(lower, values);
                            }
                        });
        return headers;
    }

    private void switchOn() {
        jdbc.update("UPDATE instance_settings SET calendar_feeds_enabled = true");
    }

    private long settingsVersion() {
        return jdbc.queryForObject("SELECT version FROM instance_settings", Long.class);
    }

    private static ApiResponse createFeed(ApiClient client, boolean includeAmounts) {
        return client.post("/api/calendar-feeds", "{\"includeAmounts\":" + includeAmounts + "}");
    }

    private UUID feedId(ApiClient client) {
        ApiResponse listed = client.get("/api/calendar-feeds");
        var matcher = Pattern.compile("\"id\":\"([0-9a-f-]{36})\"").matcher(listed.body());
        assertThat(matcher.find()).as(listed.body()).isTrue();
        return UUID.fromString(matcher.group(1));
    }

    private static String monthly(int day) {
        return "{\"kind\":\"MONTHLY\",\"dayOfMonth\":" + day + "}";
    }

    private static UUID bill(
            ApiClient client, String name, String amount, String schedule, String extra) {
        ApiResponse response =
                client.post(
                        "/api/bills",
                        "{\"name\":\"%s\",\"expectedAmount\":\"%s\",\"schedule\":%s%s}"
                                .formatted(
                                        name, amount, schedule, extra == null ? "" : "," + extra));
        if (response.status() != 201) {
            throw new AssertionError("could not create a bill: " + response.body());
        }
        return UUID.fromString(response.stringField("id"));
    }

    private static UUID income(ApiClient client, String name, String amount, String schedule) {
        ApiResponse response =
                client.post(
                        "/api/income",
                        "{\"name\":\"%s\",\"amount\":\"%s\",\"schedule\":%s}"
                                .formatted(name, amount, schedule));
        if (response.status() != 201) {
            throw new AssertionError("could not create income: " + response.body());
        }
        return UUID.fromString(response.stringField("id"));
    }

    private static int count(String body, String needle) {
        int found = 0;
        for (int at = body.indexOf(needle); at >= 0; at = body.indexOf(needle, at + 1)) {
            found++;
        }
        return found;
    }

    private static String uids(String body) {
        StringBuilder uids = new StringBuilder();
        for (String line : body.split("\r\n")) {
            if (line.startsWith("UID:")) {
                uids.append(line).append('\n');
            }
        }
        return uids.toString();
    }
}
