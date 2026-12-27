package com.budgetowl.api;

import com.budgetowl.api.DemoFixtureIT.Caller;
import com.budgetowl.api.DemoFixtureIT.MobileRecorder;
import java.io.IOException;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;

/**
 * The Flutter app's fixtures for <b>accounts, categories (with payee rules) and envelopes</b>, from
 * the real stack — slice 15, phase 2 (docs/features/mobile-app.md).
 *
 * <p>The same contract as {@code DemoFixtureIT}'s mobile methods, whose recorder, caller and
 * canonicaliser this reuses: every exchange the phone's screens make is sent to the real
 * application and written down exactly as it answered, ids and credentials canonicalised. The
 * phone's fake server ({@code mobile/test/support/fixture_server.dart}) answers <b>only</b> these,
 * so a golden can only show a figure the application computed. Each test writes its own file, so
 * three areas can regenerate without touching anybody else's.
 *
 * <p>Each file is one story told in order, because every write moves the server: the reads a screen
 * makes are recorded in the state each write leaves the server in, and a widget test that starts in
 * any state sees exactly what the API would have shown it.
 *
 * <p><b>Regenerating.</b> {@code -Dfixtures.write=true}, then read the diff and the goldens drawn
 * from it ({@code tools/mobile-check.sh}).
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
@Import(DemoFixtureIT.DemoClock.class)
class MobileAccountsFixtureIT extends ApiTestBase {

    @Autowired private DemoFixtureIT.SettableClock clock;

    private static final String PAYEE_RULES = "/api/payee-rules?page=0&size=200";

    private static final String PERIODS = "/api/envelopes/periods";

    /** One month's envelopes as the phone asks for them: archived included, one page of 200. */
    private static String envelopes(String period) {
        return "/api/envelopes?period=" + period + "&includeArchived=true&page=0&size=200";
    }

    private static String entries(UUID envelope) {
        return "/api/envelopes/" + envelope + "/entries?page=0&size=50";
    }

    // ================================================================================= accounts

    /**
     * Accounts in two currencies, two of them archived — one with history, one empty — and the
     * whole of the screen's writes: a refused add, an add, an edit that clears the digits, archive,
     * bring back, delete, and a {@code 409} because somebody else saved first.
     */
    @Test
    void the_committed_mobile_accounts_fixtures_are_what_the_application_returns()
            throws IOException {
        // The clock bean is shared: this story runs at real time, but for Home's reads.
        clock.followRealTime();
        Phones phones = seedPhones();
        ApiClient owner = phones.household().owner();
        Map<UUID, String> stable = new LinkedHashMap<>();

        UUID everyday = account(owner, "Everyday Checking", "4417", "CHECKING", "USD", "1641.75");
        UUID emergency = account(owner, "Emergency Fund", null, "SAVINGS", "USD", "5620.00");
        UUID travel = account(owner, "Travel Card", "8820", "CREDIT_CARD", "USD", "-215.24");
        account(owner, "Berlin Savings", null, "SAVINGS", "EUR", "1200.00");
        UUID joint = account(owner, "Old Joint Account", null, "CHECKING", "USD", "310.00");
        UUID gift = account(owner, "Gift Card", null, "CASH", "USD", "25.00");
        spend(owner, everyday, "2026-08-01", "3200.00", "Northwind Systems", "Salary");
        spend(owner, everyday, "2026-08-03", "-86.40", "Greenfield Market", "Groceries");
        spend(owner, travel, "2026-08-09", "-41.20", "Corner Kitchen", "Eating Out");
        // Its history nets to nothing: a zero balance, and still not empty — a server fact.
        spend(owner, joint, "2026-07-15", "-310.00", "Fairview Lettings", "Rent or mortgage");
        ok(owner.post("/api/accounts/" + joint + "/archive", null), 200);
        ok(owner.post("/api/accounts/" + gift + "/archive", null), 200);
        name(stable);

        MobileRecorder record = phones.record();
        Caller you = phones.owner();
        Caller viewer = phones.viewer();
        String cashTin =
                """
                {"name":"Cash Tin","type":"CASH","currency":"USD","openingBalance":"40.00"}
                """;

        record.in("accounts");
        readAll(record, you);
        // No card here has a limit: usage lists nothing, and the screen shows nothing new.
        record.send(you, "GET", CARD_USAGE, null);
        // A code the form's shape allows and the server does not know: refused, field named.
        record.send(you, "POST", "/api/accounts", cashTin.replace("USD", "ZZZ"));

        record.in("accounts-viewer");
        readAll(record, viewer);
        record.send(viewer, "POST", "/api/accounts", cashTin);

        record.in("accounts");
        record.sendThen("account-added", you, "POST", "/api/accounts", cashTin);
        name(stable);
        record.in("account-added");
        readAll(record, you);

        record.sendThen(
                "account-edited",
                you,
                "PATCH",
                "/api/accounts/" + travel,
                """
                {"version":%d,"name":"Travel Rewards","lastFour":null}
                """
                        .formatted(version(owner, "/api/accounts/" + travel)));
        record.in("account-edited");
        readAll(record, you);

        record.sendThen(
                "account-archived", you, "POST", "/api/accounts/" + emergency + "/archive", null);
        record.in("account-archived");
        readAll(record, you);

        record.sendThen(
                "account-unarchived", you, "POST", "/api/accounts/" + joint + "/unarchive", null);
        record.in("account-unarchived");
        readAll(record, you);

        record.sendThen("account-deleted", you, "DELETE", "/api/accounts/" + gift, null);
        record.in("account-deleted");
        readAll(record, you);

        // Grace renames the current account while this phone still holds version 0 of it.
        long opened = version(owner, "/api/accounts/" + everyday);
        ok(
                phones.household()
                        .member()
                        .patch(
                                "/api/accounts/" + everyday,
                                "{\"version\":%d,\"name\":\"Everyday Joint\"}".formatted(opened)),
                200);
        record.sendThen(
                "account-conflict",
                you,
                "PATCH",
                "/api/accounts/" + everyday,
                """
                {"version":%d,"openingBalance":"1700.00"}
                """
                        .formatted(opened));
        record.in("account-conflict");
        readAll(record, you);
        record.send(you, "GET", "/api/accounts/" + everyday, null);
        // "Keep mine and save": the whole form again, against the version just shown — so the
        // name goes back as well, which is what the person chose.
        record.sendThen(
                "account-overwritten",
                you,
                "PATCH",
                "/api/accounts/" + everyday,
                """
                {"version":%d,"name":"Everyday Checking","openingBalance":"1700.00"}
                """
                        .formatted(version(owner, "/api/accounts/" + everyday)));
        record.in("account-overwritten");
        readAll(record, you);

        write(record, "accounts", stable);
    }

    // ==================================================================================== cards

    /**
     * The Travel Card's page and its writes, in order: a viewer refused, Pay from with $80 that
     * pays City Transit and part of Corner Kitchen, interest logged, Add to debt plan, and the
     * payment undone (docs/features/money-flow.md, "Card items").
     */
    @Test
    void the_committed_mobile_cards_fixtures_are_what_the_application_returns() throws IOException {
        // The clock bean is shared. Phone tokens are issued at real time (a token "issued" in
        // August 2026 would expire before the database says it was created); then the whole story
        // is the demo day. "Add to debt plan" takes the debt's balance date from today, and its
        // payoff months and pace from that, so a story at real time recorded a different file
        // every day it ran.
        clock.followRealTime();
        Phones phones = seedPhones();
        clock.moveTo(DemoFixtureIT.DEMO_TODAY);
        ApiClient owner = phones.household().owner();
        Map<UUID, String> stable = new LinkedHashMap<>();

        UUID everyday = account(owner, "Everyday Checking", "4417", "CHECKING", "USD", "1641.75");
        UUID travel =
                id(
                        ok(
                                owner.post(
                                        "/api/accounts",
                                        """
                                        {"name":"Travel Card","lastFour":"8820",
                                         "type":"CREDIT_CARD","currency":"USD",
                                         "openingBalance":"-215.24","creditLimit":"5000.00",
                                         "statementDay":3,"dueDay":28,"apr":"22.900"}
                                        """),
                                201));
        UUID transit = spend(owner, travel, "2026-08-05", "-62.00", "City Transit", "Transport");
        spend(owner, travel, "2026-08-09", "-41.20", "Corner Kitchen", "Eating Out");
        // A bill paid with the card, so its page lists it.
        ok(
                owner.post(
                        "/api/bills",
                        """
                        {"name":"Streaming","expectedAmount":"15.99",
                         "schedule":{"kind":"MONTHLY","dayOfMonth":3},"paidFromAccountId":"%s"}
                        """
                                .formatted(travel)),
                201);
        nameCards(stable);

        MobileRecorder record = phones.record();
        Caller you = phones.owner();
        Caller viewer = phones.viewer();
        String card = "/api/accounts/" + travel + "/card";
        String payment =
                """
                {"fromAccountId":"%s","amount":"80.00","date":"2026-08-20","itemIds":["%s"]}"""
                        .formatted(everyday, transit);

        record.in("card");
        readCard(record, you, card);
        DemoFixtureIT.readTheRedesignedLedger(record, you);

        record.in("card-viewer");
        readCard(record, viewer, card);
        DemoFixtureIT.readTheRedesignedLedger(record, viewer);
        // Preferences, where the Card reminders switch is (#23): its calendar link reads this.
        record.send(viewer, "GET", CALENDAR_FEEDS, null);
        record.send(viewer, "POST", "/api/accounts/" + travel + "/card-payments", payment);
        // A viewer reads the thresholds and may not move them (#31).
        record.send(viewer, "PUT", "/api/card-usage/thresholds", STRICT_THRESHOLDS);

        // Moved by the household: the same card is now past the highest of them.
        record.in("card");
        record.sendThen(
                "card-thresholds", you, "PUT", "/api/card-usage/thresholds", STRICT_THRESHOLDS);
        record.send(
                you,
                "PUT",
                "/api/card-usage/thresholds",
                """
                {"warningsOn":true,"notePercent":50,"warningPercent":40,"highPercent":90}""");
        record.in("card-thresholds");
        readCard(record, you, card);
        record.sendThen("card", you, "PUT", "/api/card-usage/thresholds", DEFAULT_THRESHOLDS);

        record.in("card");
        record.sendThen(
                "card-paid", you, "POST", "/api/accounts/" + travel + "/card-payments", payment);
        nameCards(stable);
        record.in("card-paid");
        readCard(record, you, card);

        record.sendThen(
                "card-interest",
                you,
                "POST",
                "/api/accounts/" + travel + "/card-charges",
                """
                {"kind":"INTEREST","amount":"4.85","date":"2026-08-20"}""");
        nameCards(stable);
        record.in("card-interest");
        readCard(record, you, card);
        record.send(you, "GET", CALENDAR_FEEDS, null);

        record.sendThen(
                "card-in-plan",
                you,
                "POST",
                "/api/accounts/" + travel + "/debt",
                """
                {"minimumPayment":"35.00","apr":"22.9"}""");
        nameCards(stable);
        record.in("card-in-plan");
        readCard(record, you, card);

        String transfer =
                jdbc.queryForObject(
                                "SELECT transfer_group_id FROM transactions"
                                        + " WHERE transfer_group_id IS NOT NULL LIMIT 1",
                                UUID.class)
                        .toString();
        record.sendThen("card-undone", you, "DELETE", "/api/transfers/" + transfer, null);
        record.in("card-undone");
        readCard(record, you, card);

        write(record, "cards", stable);
    }

    private static final String CARD_USAGE = "/api/card-usage";

    /** Preferences' calendar link (ADR-0075): off on this instance, so nobody has one. */
    private static final String CALENDAR_FEEDS = "/api/calendar-feeds";

    /** Low enough that the Travel Card's 6% is past every one of them. */
    private static final String STRICT_THRESHOLDS =
            """
            {"warningsOn":true,"notePercent":1,"warningPercent":2,"highPercent":5}""";

    private static final String DEFAULT_THRESHOLDS =
            """
            {"warningsOn":true,"notePercent":30,"warningPercent":50,"highPercent":90}""";

    private void readCard(MobileRecorder record, Caller who, String card) {
        readAll(record, who);
        record.send(who, "GET", CARD_USAGE, null);
        record.send(who, "GET", card, null);
        record.send(who, "GET", "/api/bills?period=2026-08&includeInactive=false", null);
        // What the phone books card reminders from (#23).
        record.send(who, "GET", "/api/card-reminders", null);
    }

    /** As {@link #name}, and the two things only a card story has: its transfer and its debt. */
    private void nameCards(Map<UUID, String> stable) {
        name(stable);
        Set<String> used = new HashSet<>(stable.values());
        nameAll(
                stable,
                used,
                """
                SELECT DISTINCT transfer_group_id AS id, 'tg-' || date AS label
                  FROM transactions WHERE transfer_group_id IS NOT NULL ORDER BY label
                """);
        nameAll(stable, used, "SELECT id, 'deb-' || name AS label FROM debts ORDER BY name");
        nameAll(stable, used, "SELECT id, 'bill-' || name AS label FROM bills ORDER BY name");
    }

    // ================================================================================ cash back

    /**
     * The Travel Card's cash back and its writes, in order (#148, money-flow.md "Cash back"): a
     * viewer refused, a statement credit, a deposit into checking, the reward rate changed, and the
     * statement credit undone; and Insights' cash back report. Written to its own file, so the
     * cards story stays as it was.
     */
    @Test
    void the_committed_mobile_cash_back_fixtures_are_what_the_application_returns()
            throws IOException {
        clock.followRealTime();
        Phones phones = seedPhones();
        clock.moveTo(DemoFixtureIT.DEMO_TODAY);
        ApiClient owner = phones.household().owner();
        Map<UUID, String> stable = new LinkedHashMap<>();

        UUID everyday = account(owner, "Everyday Checking", "4417", "CHECKING", "USD", "1641.75");
        UUID travel =
                id(
                        ok(
                                owner.post(
                                        "/api/accounts",
                                        """
                                        {"name":"Travel Card","lastFour":"8820",
                                         "type":"CREDIT_CARD","currency":"USD",
                                         "openingBalance":"-215.24","creditLimit":"5000.00",
                                         "statementDay":3,"dueDay":28,"apr":"22.900"}
                                        """),
                                201));
        spend(owner, travel, "2026-08-05", "-62.00", "City Transit", "Transport");
        spend(owner, travel, "2026-08-09", "-41.20", "Corner Kitchen", "Eating Out");
        String cashBack = "/api/accounts/" + travel + "/cash-back";
        String rate = "/api/accounts/" + travel + "/cash-back-rate";
        // What the card earned before the story: last December's and this month's.
        ok(owner.post(cashBack, "{\"amount\":\"131.20\",\"date\":\"2025-12-03\"}"), 201);
        ok(owner.post(cashBack, "{\"amount\":\"24.68\",\"date\":\"2026-08-03\"}"), 201);
        ok(owner.put(rate, "{\"rate\":\"1.5\"}"), 200);
        nameCashBacks(stable);

        MobileRecorder record = phones.record();
        Caller you = phones.owner();
        Caller viewer = phones.viewer();
        String credit = "{\"amount\":\"12.40\",\"date\":\"2026-08-20\"}";

        record.in("cash-back");
        readCashBackCard(record, you, travel);
        record.send(you, "GET", "/api/reports/cash-back", null);

        record.in("cash-back-viewer");
        readCashBackCard(record, viewer, travel);
        record.send(viewer, "POST", cashBack, credit);

        record.in("cash-back");
        record.sendThen("cash-back-credited", you, "POST", cashBack, credit);
        nameCashBacks(stable);
        record.in("cash-back-credited");
        readCashBackCard(record, you, travel);

        record.sendThen(
                "cash-back-deposited",
                you,
                "POST",
                cashBack,
                "{\"amount\":\"50.00\",\"date\":\"2026-08-20\",\"depositAccountId\":\"%s\"}"
                        .formatted(everyday));
        nameCashBacks(stable);
        record.in("cash-back-deposited");
        readCashBackCard(record, you, travel);

        record.sendThen("cash-back-rated", you, "PUT", rate, "{\"rate\":\"2\"}");
        record.in("cash-back-rated");
        readCashBackCard(record, you, travel);

        UUID credited =
                jdbc.queryForObject(
                        "SELECT c.id FROM card_cash_backs c JOIN transactions t"
                                + " ON t.id = c.transaction_id WHERE t.amount = 12.40",
                        UUID.class);
        record.sendThen("cash-back-undone", you, "DELETE", cashBack + "/" + credited, null);
        record.in("cash-back-undone");
        readCashBackCard(record, you, travel);

        write(record, "cash-back", stable);
    }

    private void readCashBackCard(MobileRecorder record, Caller who, UUID card) {
        readAll(record, who);
        record.send(who, "GET", "/api/accounts/" + card + "/card", null);
        record.send(who, "GET", "/api/accounts/" + card + "/cash-back", null);
        record.send(who, "GET", "/api/bills?period=2026-08&includeInactive=false", null);
    }

    /** As {@link #name}, and the cash back itself, by its date and amount. */
    private void nameCashBacks(Map<UUID, String> stable) {
        name(stable);
        Set<String> used = new HashSet<>(stable.values());
        nameAll(
                stable,
                used,
                """
                SELECT c.id, 'cb-' || t.date || '-' || t.amount AS label
                  FROM card_cash_backs c JOIN transactions t ON t.id = c.transaction_id
                 ORDER BY label
                """);
    }

    // =============================================================================== categories

    /**
     * The seeded defaults, an archived category, three payee rules (one on the archived category),
     * and every write the screen makes: a refused duplicate, a category, a sub-category, a rename,
     * archive, restore, delete with children, and removing a rule.
     */
    @Test
    void the_committed_mobile_categories_fixtures_are_what_the_application_returns()
            throws IOException {
        // The clock bean is shared: this story runs at real time, but for Home's reads.
        clock.followRealTime();
        Phones phones = seedPhones();
        ApiClient owner = phones.household().owner();
        Map<UUID, String> stable = new LinkedHashMap<>();

        UUID everyday = account(owner, "Everyday Checking", "4417", "CHECKING", "USD", "1641.75");
        UUID wedding = createCategory(owner, "Wedding", "EXPENSE", null);
        // The payees the rules name, as a check-in would meet them: uncategorised bank rows.
        spend(owner, everyday, "2026-08-19", "-18.50", "SQ *BLUE BOTTLE", null);
        spend(owner, everyday, "2026-08-20", "-56.00", "SHELL OIL 5746", null);
        spend(owner, everyday, "2026-06-14", "-640.00", "BLOOM AND VINE", null);
        // A payee rule exists only because a completed check-in wrote one (weekly-check-in.md,
        // decision 3). These are seeded as stored state, as CanvasWeek seeds the gym's charge
        // rule: not a figure, and every response below is still the application's own.
        rule("SQ *BLUE BOTTLE", seededCategoryId("Eating Out"));
        rule("SHELL OIL 5746", seededCategoryId("Fuel"));
        rule("BLOOM AND VINE", wedding);
        // The wedding is over: its rule now suggests nothing until the category is restored.
        ok(owner.post("/api/categories/" + wedding + "/archive", null), 200);
        name(stable);

        MobileRecorder record = phones.record();
        Caller you = phones.owner();
        Caller viewer = phones.viewer();

        record.in("categories");
        readCategories(record, you);
        DemoFixtureIT.readTheRedesignedLedger(record, you);
        // The rule sheet offers the household's investments to file money moved to (#161).
        record.send(you, "GET", "/api/assets?page=0&size=200", null);
        // Names are unique per level, whatever the case.
        record.send(
                you, "POST", "/api/categories", "{\"name\":\"groceries\",\"kind\":\"EXPENSE\"}");

        record.in("categories-viewer");
        readCategories(record, viewer);
        DemoFixtureIT.readTheRedesignedLedger(record, viewer);
        record.send(viewer, "POST", "/api/categories", "{\"name\":\"Pets\",\"kind\":\"EXPENSE\"}");
        record.send(viewer, "DELETE", "/api/payee-rules/" + ruleOf("SQ *BLUE BOTTLE"), null);

        record.in("categories");
        ApiResponse pets =
                record.sendThen(
                        "category-added",
                        you,
                        "POST",
                        "/api/categories",
                        "{\"name\":\"Pets\",\"kind\":\"EXPENSE\"}");
        name(stable);
        record.in("category-added");
        readCategories(record, you);

        record.sendThen(
                "subcategory-added",
                you,
                "POST",
                "/api/categories",
                "{\"name\":\"Vet\",\"parentId\":\"%s\"}".formatted(pets.stringField("id")));
        name(stable);
        record.in("subcategory-added");
        readCategories(record, you);

        UUID eatingOut = seededCategoryId("Eating Out");
        record.sendThen(
                "category-edited",
                you,
                "PATCH",
                "/api/categories/" + eatingOut,
                "{\"version\":%d,\"name\":\"Dining\"}"
                        .formatted(version(owner, "/api/categories/" + eatingOut)));
        record.in("category-edited");
        readCategories(record, you);

        record.sendThen(
                "category-archived",
                you,
                "POST",
                "/api/categories/" + seededCategoryId("Shopping") + "/archive",
                null);
        record.in("category-archived");
        readCategories(record, you);

        record.sendThen(
                "category-unarchived",
                you,
                "POST",
                "/api/categories/" + wedding + "/unarchive",
                null);
        record.in("category-unarchived");
        readCategories(record, you);

        // Transport takes Fuel, Transit and Car with it, and the Shell rule on Fuel goes too.
        record.sendThen(
                "category-deleted",
                you,
                "DELETE",
                "/api/categories/" + seededCategoryId("Transport"),
                null);
        record.in("category-deleted");
        readCategories(record, you);

        record.sendThen(
                "rule-removed",
                you,
                "DELETE",
                "/api/payee-rules/" + ruleOf("SQ *BLUE BOTTLE"),
                null);
        record.in("rule-removed");
        readCategories(record, you);

        write(record, "categories", stable);
    }

    // ================================================================================ envelopes

    /**
     * August with an overspent envelope, an empty one, one with no category and an archived one;
     * July behind it and an empty September ahead; and every write: log, correct and remove an
     * entry, add, re-amount, archive, restore and delete an envelope.
     */
    @Test
    void the_committed_mobile_envelopes_fixtures_are_what_the_application_returns()
            throws IOException {
        // The clock bean is shared: this story runs at real time, but for Home's reads.
        clock.followRealTime();
        Phones phones = seedPhones();
        ApiClient owner = phones.household().owner();
        Map<UUID, String> stable = new LinkedHashMap<>();

        UUID everyday = account(owner, "Everyday Checking", "4417", "CHECKING", "USD", "1641.75");
        UUID groceries = envelope(owner, "Groceries", "2026-08", "600.00", "Groceries");
        UUID eating = envelope(owner, "Eating Out", "2026-08", "150.00", "Eating Out");
        UUID fuel = envelope(owner, "Fuel", "2026-08", "120.00", "Fuel");
        UUID adhoc = envelope(owner, "Adhoc", "2026-08", "200.00", null);
        UUID holiday = envelope(owner, "Holiday", "2026-08", "300.00", null);
        UUID july = envelope(owner, "Groceries", "2026-07", "550.00", "Groceries");
        entry(owner, groceries, "86.40", "2026-08-03", "Greenfield Market", null);
        entry(owner, groceries, "142.10", "2026-08-12", "Greenfield Market", "big shop");
        // Attached, not typed: the figure is the transaction's, and the log says so.
        UUID grocer = spend(owner, everyday, "2026-08-15", "-54.20", "Corner Grocer", "Groceries");
        ok(
                owner.post(
                        "/api/envelopes/" + groceries + "/entries",
                        "{\"transactionId\":\"%s\"}".formatted(grocer)),
                201);
        entry(owner, eating, "41.20", "2026-08-09", "Corner Kitchen", null);
        entry(owner, eating, "120.00", "2026-08-14", "Harbour Grill", "anniversary");
        entry(owner, adhoc, "34.99", "2026-08-05", "Hardware Barn", null);
        entry(owner, holiday, "80.00", "2026-08-02", null, null);
        entry(owner, july, "498.30", "2026-07-28", "Greenfield Market", null);
        ok(owner.post("/api/envelopes/" + holiday + "/archive", null), 200);
        name(stable);

        MobileRecorder record = phones.record();
        Caller you = phones.owner();
        Caller viewer = phones.viewer();
        List<UUID> logs = List.of(groceries, eating, adhoc, holiday);
        String coffee = "{\"amount\":\"12.50\",\"date\":\"2026-08-20\"}";

        record.in("envelopes");
        readEnvelopes(record, you, logs);
        record.send(you, "GET", envelopes("2026-07"), null);
        record.send(you, "GET", entries(july), null);
        record.send(you, "GET", envelopes("2026-09"), null);
        // A phone on 5 October: Home reads that month, which has nothing in it.
        DemoFixtureIT.readOnTheDemoDay(
                record,
                you,
                clock,
                List.of(
                        "/api/periods/2026-10/summary",
                        "/api/bills?period=2026-10&includeInactive=true",
                        envelopes("2026-10")));

        record.in("envelopes-viewer");
        readEnvelopes(record, viewer, logs);
        record.send(viewer, "POST", "/api/envelopes/" + groceries + "/entries", coffee);

        record.in("envelopes");
        ApiResponse logged =
                record.sendThen(
                        "entry-logged",
                        you,
                        "POST",
                        "/api/envelopes/" + groceries + "/entries",
                        coffee);
        name(stable);
        String entry = "/api/envelopes/" + groceries + "/entries/" + logged.stringField("id");
        record.in("entry-logged");
        readEnvelopes(record, you, logs);

        record.sendThen(
                "entry-edited",
                you,
                "PATCH",
                entry,
                "{\"version\":%d,\"note\":\"coffee beans\"}"
                        .formatted(logged.numberField("version")));
        record.in("entry-edited");
        readEnvelopes(record, you, logs);

        record.sendThen("entry-deleted", you, "DELETE", entry, null);
        record.in("entry-deleted");
        readEnvelopes(record, you, logs);

        record.sendThen(
                "envelope-added",
                you,
                "POST",
                "/api/envelopes",
                "{\"name\":\"Coffee\",\"period\":\"2026-08\",\"amount\":\"40.00\"}");
        name(stable);
        record.in("envelope-added");
        readEnvelopes(record, you, logs);

        record.sendThen(
                "envelope-edited",
                you,
                "PATCH",
                "/api/envelopes/" + groceries,
                "{\"version\":%d,\"amount\":\"650.00\"}"
                        .formatted(version(owner, "/api/envelopes/" + groceries)));
        record.in("envelope-edited");
        readEnvelopes(record, you, logs);

        record.sendThen(
                "envelope-archived", you, "POST", "/api/envelopes/" + fuel + "/archive", null);
        record.in("envelope-archived");
        readEnvelopes(record, you, logs);

        record.sendThen(
                "envelope-unarchived",
                you,
                "POST",
                "/api/envelopes/" + holiday + "/unarchive",
                null);
        record.in("envelope-unarchived");
        readEnvelopes(record, you, logs);

        record.sendThen("envelope-deleted", you, "DELETE", "/api/envelopes/" + adhoc, null);
        record.in("envelope-deleted");
        readEnvelopes(record, you, logs.subList(0, 2));
        record.send(you, "GET", entries(holiday), null);

        // Money flow (money-flow.md), from both sides: spending logged "Paid with" an account,
        // opened from its entry in the ledger, a purchase already recorded put in an envelope, and
        // a new transaction recorded straight into one. The purchase is recorded off the record.
        UUID kitchen = spend(owner, everyday, "2026-08-18", "-23.80", "Corner Kitchen", null);
        name(stable);
        List<UUID> open = logs.subList(0, 2);
        record.in("money-flow");
        readEnvelopes(record, you, open);
        DemoFixtureIT.readTheRedesignedLedger(record, you);

        ApiResponse paidWith =
                record.sendThen(
                        "paid-with",
                        you,
                        "POST",
                        "/api/envelopes/" + groceries + "/entries",
                        "{\"amount\":\"12.50\",\"date\":\"2026-08-20\",\"paidFromAccountId\":\"%s\"}"
                                .formatted(everyday));
        name(stable);
        record.in("paid-with");
        readEnvelopes(record, you, open);
        DemoFixtureIT.readTheRedesignedLedger(record, you);
        record.send(you, "GET", "/api/transactions/" + paidWith.stringField("transactionId"), null);
        record.send(
                you,
                "GET",
                DemoFixtureIT.LEDGER + "&accountId=" + everyday + "&from=2026-08-20&to=2026-08-20",
                null);

        record.sendThen(
                "put-in",
                you,
                "POST",
                "/api/envelopes/" + eating + "/entries",
                "{\"transactionId\":\"%s\"}".formatted(kitchen));
        record.in("put-in");
        readEnvelopes(record, you, open);
        DemoFixtureIT.readTheRedesignedLedger(record, you);
        // A month with no Eating Out envelope: the date change is refused and nothing moves.
        record.send(
                you,
                "PATCH",
                "/api/transactions/" + kitchen,
                "{\"date\":\"2026-06-18\",\"version\":%d}"
                        .formatted(version(owner, "/api/transactions/" + kitchen)));

        record.sendThen(
                "recorded-in-envelope",
                you,
                "POST",
                "/api/transactions",
                ("{\"accountId\":\"%s\",\"date\":\"2026-08-20\",\"amount\":\"-9.75\","
                                + "\"status\":\"CLEARED\",\"envelopeId\":\"%s\"}")
                        .formatted(everyday, eating));
        name(stable);
        record.in("recorded-in-envelope");
        readEnvelopes(record, you, open);
        DemoFixtureIT.readTheRedesignedLedger(record, you);

        // Repeats every month (ADR-0051): "Add envelope to this month" saved with the switch on,
        // September with its copy, and stopping it from September. On the demo day, because which
        // months a repeat reaches is counted from the server's month.
        clock.moveTo(DemoFixtureIT.DEMO_TODAY);
        record.in("repeating");
        readEnvelopes(record, you, open);
        ApiResponse repeating =
                record.sendThen(
                        "repeat-added",
                        you,
                        "POST",
                        "/api/envelopes",
                        "{\"name\":\"Pet food\",\"period\":\"2026-08\",\"amount\":\"80.00\","
                                + "\"repeats\":true}");
        record.in("repeat-added");
        readEnvelopes(record, you, open);
        record.send(you, "GET", envelopes("2026-09"), null);
        name(stable);
        record.sendThen(
                "repeat-stopped",
                you,
                "POST",
                "/api/envelopes/" + repeating.stringField("id") + "/stop-repeating",
                "{\"from\":\"2026-09\"}");
        record.in("repeat-stopped");
        readEnvelopes(record, you, open);
        record.send(you, "GET", envelopes("2026-09"), null);

        write(record, "envelopes", stable);
    }

    // ================================================================================= helpers

    /**
     * A USD household, phones for the owner and the viewer, and the recorder they speak through.
     */
    private record Phones(
            Household household, MobileRecorder record, Caller owner, Caller viewer) {}

    /**
     * {@code DemoFixtureIT.seedDemoHousehold}'s household (USD, Ada, Grace and Alan), with a phone
     * token each for the owner and the viewer, issued off the record and named in the file.
     */
    private Phones seedPhones() {
        ok(
                browser()
                        .post(
                                "/api/setup/first-user",
                                """
                                {"email":"%s","displayName":"Ada","password":"%s",
                                 "householdName":"Rivera Household","baseCurrency":"USD"}
                                """
                                        .formatted(OWNER_EMAIL, OWNER_SECRET)),
                201);
        ApiClient owner = signIn(OWNER_EMAIL, OWNER_SECRET);
        acceptInvitation(invite(owner, MEMBER_EMAIL, "MEMBER"), "Grace", MEMBER_SECRET);
        acceptInvitation(invite(owner, VIEWER_EMAIL, "VIEWER"), "Alan", VIEWER_SECRET);
        Household household =
                new Household(
                        owner,
                        signIn(MEMBER_EMAIL, MEMBER_SECRET),
                        signIn(VIEWER_EMAIL, VIEWER_SECRET));

        MobileRecorder record = new MobileRecorder();
        String ownerToken = issueToken(OWNER_EMAIL, OWNER_SECRET, DemoFixtureIT.PHONE_LABEL);
        String viewerToken = issueToken(VIEWER_EMAIL, VIEWER_SECRET, DemoFixtureIT.PHONE_LABEL);
        record.secret(ownerToken, "fixture-token-owner");
        record.secret(viewerToken, "fixture-token-viewer");

        // Any state: a phone asks who the server is whenever it starts.
        record.in("*");
        record.send(Caller.stranger(anonymous()), "GET", "/api/meta", null);
        return new Phones(
                household,
                record,
                new Caller("owner", anonymous().withBearerToken(ownerToken), Map.of()),
                new Caller("viewer", anonymous().withBearerToken(viewerToken), Map.of()));
    }

    /**
     * What a signed-in phone reads on arrival — Home is the first screen and stays alive under the
     * others, so every state needs it, as does the ledger once visited — and what a write's refresh
     * asks again.
     */
    private void readAll(MobileRecorder record, Caller who) {
        record.send(who, "GET", "/api/auth/me", null);
        record.send(who, "GET", DemoFixtureIT.ACCOUNTS, null);
        record.send(who, "GET", DemoFixtureIT.CATEGORIES, null);
        record.send(who, "GET", DemoFixtureIT.LEDGER, null);
        DemoFixtureIT.readHomeOnTheDemoDay(record, who, clock);
    }

    private void readCategories(MobileRecorder record, Caller who) {
        readAll(record, who);
        record.send(who, "GET", PAYEE_RULES, null);
    }

    private void readEnvelopes(MobileRecorder record, Caller who, List<UUID> logs) {
        readAll(record, who);
        record.send(who, "GET", PERIODS, null);
        record.send(who, "GET", envelopes("2026-08"), null);
        for (UUID envelope : logs) {
            record.send(who, "GET", entries(envelope), null);
        }
    }

    private void write(MobileRecorder record, String area, Map<UUID, String> stable)
            throws IOException {
        name(stable);
        // The recorder's header names DemoFixtureIT; this file is regenerated by this class.
        String rendered =
                record.render(area)
                        .replace("backend DemoFixtureIT", "backend MobileAccountsFixtureIT")
                        .replace("-Dtest=DemoFixtureIT", "-Dit.test=MobileAccountsFixtureIT");
        DemoFixtureIT.compareOrWrite(
                DemoFixtureIT.canonicaliseMobile(rendered, stable),
                DemoFixtureIT.MOBILE_FIXTURES.resolve(area + ".generated.json"),
                Path.of("target", "mobile-" + area + ".generated.json"));
    }

    private static UUID account(
            ApiClient owner,
            String name,
            String lastFour,
            String type,
            String currency,
            String openingBalance) {
        return id(
                ok(
                        owner.post(
                                "/api/accounts",
                                """
                                {"name":"%s","lastFour":%s,"type":"%s","currency":"%s",
                                 "openingBalance":"%s"}
                                """
                                        .formatted(
                                                name,
                                                lastFour == null ? "null" : "\"" + lastFour + "\"",
                                                type,
                                                currency,
                                                openingBalance)),
                        201));
    }

    /** A transaction with a payee, filed under a category by name, or under none. */
    private UUID spend(
            ApiClient owner,
            UUID account,
            String date,
            String amount,
            String payee,
            String categoryName) {
        return id(
                ok(
                        owner.post(
                                "/api/transactions",
                                """
                                {"accountId":"%s","date":"%s","amount":"%s","payeeName":"%s",
                                 "categoryId":%s}
                                """
                                        .formatted(
                                                account,
                                                date,
                                                amount,
                                                payee,
                                                categoryName == null
                                                        ? "null"
                                                        : "\""
                                                                + seededCategoryId(categoryName)
                                                                + "\"")),
                        201));
    }

    private UUID envelope(
            ApiClient owner, String name, String period, String amount, String categoryName) {
        return id(
                ok(
                        owner.post(
                                "/api/envelopes",
                                """
                                {"name":"%s","period":"%s","amount":"%s"%s}
                                """
                                        .formatted(
                                                name,
                                                period,
                                                amount,
                                                categoryName == null
                                                        ? ""
                                                        : ",\"categoryId\":\""
                                                                + seededCategoryId(categoryName)
                                                                + "\"")),
                        201));
    }

    private static void entry(
            ApiClient owner, UUID envelope, String amount, String date, String payee, String note) {
        StringBuilder body =
                new StringBuilder("{\"amount\":\"%s\",\"date\":\"%s\"".formatted(amount, date));
        if (payee != null) {
            body.append(",\"payeeName\":\"").append(payee).append('"');
        }
        if (note != null) {
            body.append(",\"note\":\"").append(note).append('"');
        }
        ok(owner.post("/api/envelopes/" + envelope + "/entries", body.append('}').toString()), 201);
    }

    /** A payee rule as a completed check-in leaves one: this payee, filed under that category. */
    private void rule(String payee, UUID category) {
        int inserted =
                jdbc.update(
                        """
                        INSERT INTO payee_rules (id, household_id, payee_id, category_id, created_by)
                        SELECT gen_random_uuid(), p.household_id, p.id, ?, ?
                          FROM payees p WHERE p.name = ?
                        """,
                        category,
                        userIdOf(OWNER_EMAIL),
                        payee);
        if (inserted != 1) {
            throw new AssertionError("could not seed the payee rule for " + payee);
        }
    }

    private UUID ruleOf(String payee) {
        return jdbc.queryForObject(
                "SELECT r.id FROM payee_rules r JOIN payees p ON p.id = r.payee_id WHERE p.name = ?",
                UUID.class,
                payee);
    }

    /** The version a row has now, read the way the phone reads it. */
    private static long version(ApiClient client, String path) {
        return ok(client.get(path), 200).numberField("version");
    }

    /**
     * Names every row these screens can show by what it is, so a regeneration that meets the same
     * rows in another order — same-date ledger rows and log entries sort by random id — writes the
     * same names. Called after every write that makes rows, while they exist.
     */
    private void name(Map<UUID, String> stable) {
        Set<String> used = new HashSet<>(stable.values());
        nameAll(
                stable,
                used,
                "SELECT id, 'acc-' || name AS label FROM accounts ORDER BY name, created_at");
        nameAll(
                stable,
                used,
                """
                SELECT c.id, 'cat-' || coalesce(p.name || '-', '') || c.name AS label
                  FROM categories c LEFT JOIN categories p ON p.id = c.parent_id
                 ORDER BY label
                """);
        nameAll(
                stable,
                used,
                """
                SELECT t.id, 'txn-' || t.date || '-' || a.name || '-' || t.amount AS label
                  FROM transactions t JOIN accounts a ON a.id = t.account_id
                 ORDER BY t.date, a.name, t.amount
                """);
        nameAll(stable, used, "SELECT id, 'payee-' || name AS label FROM payees ORDER BY name");
        nameAll(
                stable,
                used,
                "SELECT id, 'env-' || period || '-' || name AS label FROM envelopes ORDER BY label");
        nameAll(
                stable,
                used,
                """
                SELECT n.id, 'ent-' || n.date || '-' || n.amount AS label
                  FROM envelope_entries n ORDER BY n.date, n.amount, n.created_at
                """);
        nameAll(
                stable,
                used,
                """
                SELECT r.id, 'rule-' || p.name AS label
                  FROM payee_rules r JOIN payees p ON p.id = r.payee_id ORDER BY p.name
                """);
    }

    private void nameAll(Map<UUID, String> stable, Set<String> used, String sql) {
        for (Map<String, Object> row : jdbc.queryForList(sql)) {
            UUID id = (UUID) row.get("id");
            if (stable.containsKey(id)) {
                continue;
            }
            String base =
                    ((String) row.get("label"))
                            .toLowerCase(Locale.ROOT)
                            .replaceAll("[^a-z0-9]+", "-")
                            .replaceAll("-+$", "");
            String name = base;
            for (int n = 2; used.contains(name); n++) {
                name = base + "-" + n;
            }
            used.add(name);
            stable.put(id, name);
        }
    }

    private static ApiResponse ok(ApiResponse response, int status) {
        if (response.status() != status) {
            throw new AssertionError(
                    "expected " + status + ", got " + response.status() + ": " + response.body());
        }
        return response;
    }

    private static UUID id(ApiResponse response) {
        return UUID.fromString(response.stringField("id"));
    }
}
