package com.budgetowl.api;

import com.budgetowl.api.DemoFixtureIT.Caller;
import com.budgetowl.api.DemoFixtureIT.MobileRecorder;
import java.io.IOException;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.LinkedHashMap;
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
 * The Flutter app's fixtures for the <b>Planner</b>, from the real stack (#54).
 *
 * <p>The same contract as {@code MobileAccountsFixtureIT}, whose recorder, caller and canonicaliser
 * this reuses: every exchange the phone's Planner will make is sent to the real application and
 * written down exactly as it answered, ids and credentials canonicalised, so that when the phone's
 * screens are built a golden can only show a figure the application computed. The story is told in
 * order, because every write moves the server: a household with a plan, an empty Planner, a
 * scenario, three changes, the comparison for a month, a viewer reading and refused, a month out of
 * range, and one change applied.
 *
 * <p><b>The clock.</b> Phone tokens are issued at real time; then the clock moves to the demo
 * instant (20 August 2026), because the months a comparison may name are counted from today.
 *
 * <p>Regenerate: {@code mvn -f backend -B verify -Dtest=none
 * -Dsurefire.failIfNoSpecifiedTests=false -Dit.test='MobilePlannerFixtureIT*'
 * -Dfixtures.write=true}. Never edit a generated file by hand.
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
@Import(DemoFixtureIT.DemoClock.class)
class MobilePlannerFixtureIT extends ApiTestBase {

    private static final String MONTHLY_1 = "{\"kind\":\"MONTHLY\",\"dayOfMonth\":1}";

    @Autowired private DemoFixtureIT.SettableClock clock;

    @Autowired private com.budgetowl.planner.service.ComparisonRateLimiter rateLimiter;

    @Test
    void the_committed_mobile_planner_fixtures_are_what_the_application_returns()
            throws IOException {
        clock.followRealTime();
        MobileRecorder record = new MobileRecorder();
        Household household = seedUsdHousehold();
        String ownerToken = issueToken(OWNER_EMAIL, OWNER_SECRET, DemoFixtureIT.PHONE_LABEL);
        String viewerToken = issueToken(VIEWER_EMAIL, VIEWER_SECRET, DemoFixtureIT.PHONE_LABEL);
        record.secret(ownerToken, "fixture-token-owner");
        record.secret(viewerToken, "fixture-token-viewer");
        Caller owner = new Caller("owner", anonymous().withBearerToken(ownerToken), Map.of());
        Caller viewer = new Caller("viewer", anonymous().withBearerToken(viewerToken), Map.of());
        clock.moveTo(DemoFixtureIT.DEMO_TODAY);
        ApiClient admin = household.owner();
        Map<UUID, String> stable = new LinkedHashMap<>();

        record.in("*");
        record.send(Caller.stranger(anonymous()), "GET", "/api/meta", null);

        UUID salary =
                id(
                        ok(
                                admin.post(
                                        "/api/income",
                                        "{\"name\":\"Salary\",\"amount\":\"3200.00\",\"schedule\":"
                                                + MONTHLY_1
                                                + "}"),
                                201));
        UUID rent =
                id(
                        ok(
                                admin.post(
                                        "/api/bills",
                                        "{\"name\":\"Rent\",\"expectedAmount\":\"1450.00\","
                                                + "\"schedule\":"
                                                + MONTHLY_1
                                                + "}"),
                                201));
        UUID groceries =
                id(
                        ok(
                                admin.post(
                                        "/api/envelopes",
                                        "{\"name\":\"Groceries\",\"period\":\"2026-09\",\"amount\":\"600.00\"}"),
                                201));
        name(stable);

        record.in("empty");
        readPlanner(record, owner);
        readPlanner(record, viewer);
        record.send(viewer, "POST", "/api/scenarios", "{\"name\":\"Mine\"}");

        ApiResponse created =
                record.sendThen(
                        "scenario-made",
                        owner,
                        "POST",
                        "/api/scenarios",
                        "{\"name\":\"Raise in October\"}");
        name(stable);
        UUID scenario = UUID.fromString(created.stringField("id"));
        record.in("scenario-made");
        readScenario(record, owner, scenario);
        // A month before this one and one past the horizon: refused, field named.
        record.send(owner, "GET", "/api/scenarios/" + scenario + "/comparison?month=2026-07", null);
        record.send(owner, "GET", "/api/scenarios/" + scenario + "/comparison?month=2028-10", null);

        record.sendThen(
                "raise-added",
                owner,
                "POST",
                "/api/scenarios/" + scenario + "/changes",
                ("{\"kind\":\"EDIT\",\"targetType\":\"INCOME\",\"targetId\":\"%s\","
                                + "\"payload\":{\"amount\":\"3600.00\",\"effectiveFrom\":\"2026-10-01\"}}")
                        .formatted(salary));
        name(stable);
        record.in("raise-added");
        readScenario(record, owner, scenario);
        readScenario(record, viewer, scenario);
        record.send(owner, "GET", "/api/scenarios/" + scenario + "/comparison?month=2026-10", null);
        record.send(
                viewer, "GET", "/api/scenarios/" + scenario + "/comparison?month=2026-10", null);
        // A viewer's write, if one is ever sent: the API's 403, translated on the phone.
        record.send(
                viewer,
                "POST",
                "/api/scenarios/" + scenario + "/changes",
                "{\"kind\":\"REMOVE\",\"targetType\":\"BILL\",\"targetId\":\"%s\",\"payload\":{}}"
                        .formatted(rent));
        // A second change to the same item, and one the live rules refuse.
        record.send(
                owner,
                "POST",
                "/api/scenarios/" + scenario + "/changes",
                ("{\"kind\":\"EDIT\",\"targetType\":\"INCOME\",\"targetId\":\"%s\","
                                + "\"payload\":{\"amount\":\"3700.00\"}}")
                        .formatted(salary));
        record.send(
                owner,
                "POST",
                "/api/scenarios/" + scenario + "/changes",
                "{\"kind\":\"EDIT\",\"targetType\":\"BILL\",\"targetId\":\"%s\",\"payload\":{\"expectedAmount\":\"-1\"}}"
                        .formatted(rent));

        record.sendThen(
                "bill-and-extra-added",
                owner,
                "POST",
                "/api/scenarios/" + scenario + "/changes",
                "{\"kind\":\"ADD\",\"targetType\":\"BILL\",\"payload\":{\"name\":\"Gym\","
                        + "\"expectedAmount\":\"45.00\",\"schedule\":{\"kind\":\"MONTHLY\","
                        + "\"dayOfMonth\":10}}}");
        name(stable);
        record.in("bill-and-extra-added");
        readScenario(record, owner, scenario);
        record.send(owner, "GET", "/api/scenarios/" + scenario + "/comparison?month=2026-10", null);

        // The real items a change is about, as an edit's sheet and the apply confirmation read
        // them.
        record.send(owner, "GET", "/api/income/" + salary + "?period=2026-09", null);
        record.send(owner, "GET", "/api/bills/" + rent + "?period=2026-09", null);
        record.send(owner, "GET", "/api/envelopes/" + groceries, null);
        record.send(owner, "GET", "/api/debt-plan", null);
        UUID raise = firstChange(admin, scenario);
        long version =
                ok(admin.get("/api/income/" + salary + "?period=2026-09"), 200)
                        .numberField("version");
        // A stale version: nothing is written.
        record.send(
                owner,
                "POST",
                "/api/scenarios/" + scenario + "/changes/" + raise + "/apply",
                "{\"targetVersion\":%d,\"today\":\"2026-08-20\"}".formatted(version + 7));
        record.sendThen(
                "raise-applied",
                owner,
                "POST",
                "/api/scenarios/" + scenario + "/changes/" + raise + "/apply",
                "{\"targetVersion\":%d,\"today\":\"2026-08-20\"}".formatted(version));
        record.in("raise-applied");
        readScenario(record, owner, scenario);
        record.send(owner, "GET", "/api/scenarios/" + scenario + "/comparison?month=2026-10", null);
        // The replay: the change is consumed, so it is not there to apply again.
        record.send(
                owner,
                "POST",
                "/api/scenarios/" + scenario + "/changes/" + raise + "/apply",
                "{\"targetVersion\":%d,\"today\":\"2026-08-20\"}".formatted(version + 1));

        // What the phone's list and scenario screens write, last: nothing is read after them.
        // A name taken, and a rename carrying the version the phone read (nothing has changed
        // since).
        record.send(owner, "POST", "/api/scenarios", "{\"name\":\"Raise in October\"}");
        long scenarioVersion =
                ok(admin.get("/api/scenarios/" + scenario), 200).numberField("version");
        record.send(
                owner,
                "PATCH",
                "/api/scenarios/" + scenario,
                "{\"name\":\"Raise in November\",\"version\":%d}".formatted(scenarioVersion));
        UUID gym = firstChange(admin, scenario);
        record.send(
                owner,
                "PATCH",
                "/api/scenarios/" + scenario + "/changes/" + gym,
                "{\"payload\":{\"name\":\"Gym\",\"expectedAmount\":\"50.00\","
                        + "\"schedule\":{\"kind\":\"MONTHLY\",\"dayOfMonth\":10}}}");
        record.send(owner, "DELETE", "/api/scenarios/" + scenario + "/changes/" + gym, null);
        // A duplicate, and both deleted.
        ApiResponse copy =
                record.send(
                        owner,
                        "POST",
                        "/api/scenarios",
                        "{\"name\":\"Raise in October copy\",\"copyOf\":\"%s\"}"
                                .formatted(scenario));
        name(stable);
        record.send(
                owner, "DELETE", "/api/scenarios/" + UUID.fromString(copy.stringField("id")), null);
        record.send(owner, "DELETE", "/api/scenarios/" + scenario, null);

        // Goals (#136), told last so no figure recorded above moves: two goals, a scenario that
        // lowers Japan from October and pauses Roof from November, and one of them applied.
        // The clock stands still on the demo day, so the 30-reads-a-minute window the story above
        // used never closes: a new one starts here.
        rateLimiter.clearAll();
        UUID japan =
                id(
                        ok(
                                admin.post(
                                        "/api/goals",
                                        "{\"name\":\"Japan\",\"targetAmount\":\"3500\","
                                                + "\"monthlyContribution\":\"110\"}"),
                                201));
        UUID roof =
                id(
                        ok(
                                admin.post(
                                        "/api/goals",
                                        "{\"name\":\"Roof\",\"targetAmount\":\"9000\","
                                                + "\"monthlyContribution\":\"75\"}"),
                                201));
        name(stable);
        ApiResponse slower =
                record.sendThen(
                        "goal-scenario",
                        owner,
                        "POST",
                        "/api/scenarios",
                        "{\"name\":\"Save a little less\"}");
        name(stable);
        UUID goalScenario = UUID.fromString(slower.stringField("id"));
        record.send(
                owner,
                "POST",
                "/api/scenarios/" + goalScenario + "/changes",
                ("{\"kind\":\"EDIT\",\"targetType\":\"GOAL\",\"targetId\":\"%s\","
                                + "\"payload\":{\"fromPeriod\":\"2026-10\",\"monthlyAmount\":\"60.00\"}}")
                        .formatted(japan));
        record.sendThen(
                "goal-changes-added",
                owner,
                "POST",
                "/api/scenarios/" + goalScenario + "/changes",
                ("{\"kind\":\"EDIT\",\"targetType\":\"GOAL\",\"targetId\":\"%s\","
                                + "\"payload\":{\"fromPeriod\":\"2026-11\",\"monthlyAmount\":\"0\"}}")
                        .formatted(roof));
        name(stable);
        record.in("goal-changes-added");
        readScenario(record, owner, goalScenario);
        readScenario(record, viewer, goalScenario);
        record.send(
                owner, "GET", "/api/scenarios/" + goalScenario + "/comparison?month=2026-10", null);
        record.send(
                owner, "GET", "/api/scenarios/" + goalScenario + "/comparison?month=2026-11", null);
        // A goal the planner cannot add or remove, and one that is not there.
        record.send(
                owner,
                "POST",
                "/api/scenarios/" + goalScenario + "/changes",
                "{\"kind\":\"REMOVE\",\"targetType\":\"GOAL\",\"targetId\":\"%s\",\"payload\":{}}"
                        .formatted(japan));
        // The real goal a change is about: its plan steps are what the confirmation reads.
        record.send(owner, "GET", "/api/goals/" + japan, null);
        record.send(
                owner, "GET", "/api/goals/" + japan + "/contribution-plan?page=0&size=100", null);
        record.send(owner, "GET", "/api/goals/" + roof, null);
        record.send(
                owner, "GET", "/api/goals/" + roof + "/contribution-plan?page=0&size=100", null);
        UUID lower =
                jdbc.queryForObject(
                        "SELECT id FROM scenario_changes WHERE scenario_id = ? ORDER BY seq LIMIT 1",
                        UUID.class,
                        goalScenario);
        long goalVersion =
                jdbc.queryForObject("SELECT version FROM goals WHERE id = ?", Long.class, japan);
        record.send(
                owner,
                "POST",
                "/api/scenarios/" + goalScenario + "/changes/" + lower + "/apply",
                "{\"targetVersion\":%d,\"today\":\"2026-08-20\"}".formatted(goalVersion + 7));
        record.sendThen(
                "goal-applied",
                owner,
                "POST",
                "/api/scenarios/" + goalScenario + "/changes/" + lower + "/apply",
                "{\"targetVersion\":%d,\"today\":\"2026-08-20\"}".formatted(goalVersion));
        record.in("goal-applied");
        readScenario(record, owner, goalScenario);
        record.send(
                owner, "GET", "/api/scenarios/" + goalScenario + "/comparison?month=2026-10", null);

        write(record, "planner", stable);
    }

    private void readPlanner(MobileRecorder record, Caller who) {
        // What a signed-in phone reads on arrival: who is signed in and in which role, and Home,
        // the first tab, which stays alive under the others.
        record.send(who, "GET", "/api/auth/me", null);
        record.send(who, "GET", DemoFixtureIT.ACCOUNTS, null);
        DemoFixtureIT.readHomeOnTheDemoDay(record, who, clock);
        record.send(who, "GET", "/api/scenarios?page=0&size=50", null);
    }

    private void readScenario(MobileRecorder record, Caller who, UUID scenario) {
        readPlanner(record, who);
        record.send(who, "GET", "/api/scenarios/" + scenario, null);
        record.send(who, "GET", "/api/scenarios/" + scenario + "/comparison", null);
        record.send(who, "GET", "/api/scenarios/" + scenario + "/months", null);
        record.send(who, "GET", "/api/scenarios/" + scenario + "/comparison?month=2026-09", null);
    }

    private static UUID firstChange(ApiClient client, UUID scenario) {
        return UUID.fromString(
                PlannerTestBase.ok(client.get("/api/scenarios/" + scenario))
                        .get("changes")
                        .get(0)
                        .get("id")
                        .asString());
    }

    /** A USD household with the owner, a member and a viewer, as the other phone fixtures have. */
    private Household seedUsdHousehold() {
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
        return new Household(
                owner, signIn(MEMBER_EMAIL, MEMBER_SECRET), signIn(VIEWER_EMAIL, VIEWER_SECRET));
    }

    /** Names every row the planner's screens can show, so a regeneration writes the same names. */
    private void name(Map<UUID, String> stable) {
        Set<String> used = new HashSet<>(stable.values());
        nameAll(stable, used, "SELECT id, 'scn-' || name AS label FROM scenarios ORDER BY name");
        nameAll(
                stable,
                used,
                "SELECT id, 'chg-' || seq || '-' || kind AS label FROM scenario_changes ORDER BY"
                        + " scenario_id, seq");
        nameAll(
                stable,
                used,
                "SELECT id, 'inc-' || name AS label FROM income_sources ORDER BY name");
        nameAll(stable, used, "SELECT id, 'bill-' || name AS label FROM bills ORDER BY name");
        nameAll(
                stable,
                used,
                "SELECT id, 'env-' || period || '-' || name AS label FROM envelopes ORDER BY label");
        nameAll(stable, used, "SELECT id, 'goal-' || name AS label FROM goals ORDER BY name");
        nameAll(
                stable,
                used,
                "SELECT id, 'user-' || display_name AS label FROM users ORDER BY email");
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

    private void write(MobileRecorder record, String area, Map<UUID, String> stable)
            throws IOException {
        name(stable);
        String rendered =
                record.render(area)
                        .replace("backend DemoFixtureIT", "backend MobilePlannerFixtureIT")
                        .replace("-Dtest=DemoFixtureIT", "-Dit.test=MobilePlannerFixtureIT");
        DemoFixtureIT.compareOrWrite(
                DemoFixtureIT.canonicaliseMobile(rendered, stable),
                DemoFixtureIT.MOBILE_FIXTURES.resolve(area + ".generated.json"),
                Path.of("target", "mobile-" + area + ".generated.json"));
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
