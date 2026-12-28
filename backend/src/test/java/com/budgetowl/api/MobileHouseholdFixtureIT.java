package com.budgetowl.api;

import com.budgetowl.api.DemoFixtureIT.Caller;
import com.budgetowl.api.DemoFixtureIT.MobileRecorder;
import com.budgetowl.config.HealthProperties;
import com.budgetowl.idempotency.service.IdempotencyPurge;
import com.budgetowl.instance.service.MetalPriceCompression;
import com.budgetowl.instance.service.MetalPriceService;
import com.budgetowl.networth.service.NetWorthHistoryJob;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.TestPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * The phone's Household, Preferences and Admin screens, recorded <b>from the real stack</b> into
 * {@code mobile/test/fixtures/household.generated.json} (slice 15, phase 2).
 *
 * <p>The same machinery as {@link DemoFixtureIT}'s mobile fixtures, in a class of its own so that
 * the areas of phase 2 can be generated in parallel: {@link MobileRecorder} records each exchange
 * with the state it belongs to and the state a write moves the server to, and the mobile fake
 * answers only what was recorded here.
 *
 * <p><b>Credentials are placeholders by construction.</b> Every bearer token and the one invitation
 * token this story creates are registered with {@link MobileRecorder#secret}, so the file holds
 * {@code fixture-token-owner} and {@code fixture-invitation-edsger} where the real values were — in
 * the invitation's {@code token} and in its {@code acceptPath}. The OIDC client secret the console
 * sends is a value this class makes up, and says so in its name.
 *
 * <p>Some states are recorded out of the order a phone meets them, deliberately: {@code
 * grace-demoted} is what Grace's phone read while she was an owner, followed by what the server
 * said to her write after she had been demoted on the web — the case "the client offered it, the
 * server refused it" exists only across two moments. Each response is still the application's own.
 *
 * <p>Regenerate: {@code mvn -f backend -B verify -Dtest=none
 * -Dsurefire.failIfNoSpecifiedTests=false -Dit.test='MobileHouseholdFixtureIT*'
 * -Dfixtures.write=true}.
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
@Import(DemoFixtureIT.DemoClock.class)
@TestPropertySource(
        properties = {
            DemoFixtureIT.DEMO_PRICE_SOURCE,
            // A server has a connections key: its own, since 0.8.0 (ADR-0077). A test value, not
            // a secret; the fixture says only where it came from, never the key.
            "budgetowl.connections.key=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA="
        })
class MobileHouseholdFixtureIT extends ApiTestBase {

    @Autowired private DemoFixtureIT.SettableClock clock;

    @Autowired private HealthProperties health;
    @Autowired private NetWorthHistoryJob netWorthHistory;
    @Autowired private MetalPriceService metalPrices;
    @Autowired private MetalPriceCompression compression;
    @Autowired private IdempotencyPurge idempotencyPurge;

    private static final String PHONE_LABEL = "Phone · Android";

    private static final String ME = "/api/auth/me";
    private static final String LEDGER = "/api/transactions?page=0&size=50";
    private static final String ACCOUNTS = "/api/accounts?includeArchived=true&page=0&size=200";
    private static final String CATEGORIES = "/api/categories?includeArchived=true&page=0&size=200";

    private static final String HOUSEHOLD = "/api/households/current";
    private static final String MEMBERS = "/api/households/current/members?page=0&size=200";
    private static final String MEMBER = "/api/households/current/members/";
    private static final String OWN = "/api/households/current/members/me";
    private static final String INVITATIONS = "/api/households/current/invitations";

    private static final String ADMIN_INSTANCE = "/api/admin/instance";
    private static final String ADMIN_SETTINGS = "/api/admin/settings";
    private static final String CALENDAR_FEEDS = "/api/calendar-feeds";
    private static final String ADMIN_USERS = "/api/admin/users";
    private static final String ADMIN_TIME_ZONES = "/api/admin/time-zones";
    private static final String ADMIN_HEALTH = "/api/admin/health";

    private static final ObjectMapper PINNING = JsonMapper.builder().build();

    private static final String ISSUER = "https://id.example.org";
    private static final String CLIENT_ID = "budget-owl-example";

    /** What the demo server says it runs: a build between releases. */
    private static final String DEMO_SERVER_VERSION = "0.2.0+1a2b3c4";

    /** Made up for this fixture, and named so nobody mistakes it for one that works anywhere. */
    private static final String CLIENT_SECRET_PLACEHOLDER = "placeholder-oidc-client-secret";

    @Test
    void the_committed_mobile_household_fixtures_are_what_the_application_returns()
            throws IOException {
        // The clock bean is shared: this story runs at real time, but for Home's reads.
        clock.followRealTime();
        seedTheHousehold();
        MobileRecorder record = new MobileRecorder();
        Caller stranger = Caller.stranger(anonymous());
        Caller owner = phone(record, "owner", OWNER_EMAIL, OWNER_SECRET);
        Caller member = phone(record, "member", MEMBER_EMAIL, MEMBER_SECRET);
        Caller viewer = phone(record, "viewer", VIEWER_EMAIL, VIEWER_SECRET);

        Map<UUID, String> stable = new LinkedHashMap<>();
        stable.put(householdId(), "hh-0001");
        String ada = name(stable, OWNER_EMAIL, "ada");
        String grace = name(stable, MEMBER_EMAIL, "grace");
        String alan = name(stable, VIEWER_EMAIL, "alan");

        // Any state: who the server is, on every launch, and whether password sign-in is on, which
        // the sign-in screen asks after a session ends.
        record.in("*");
        record.send(stranger, "GET", "/api/meta", null);
        record.send(stranger, "GET", "/api/setup/status", null);
        stranger.client()
                .cookie("XSRF-TOKEN")
                .ifPresent(csrf -> record.secret(csrf, "fixture-csrf"));

        // ---- household: what each role reads, and what each is refused.
        record.in("household");
        for (Caller who : new Caller[] {owner, member, viewer}) {
            readTheHousehold(record, who);
        }
        readTheConsole(record, owner);
        // System health (ADR-0070): a backup three hours old on roomy disks — nothing to point at —
        // and each background job run once, as the schedulers the suite turns off would have.
        // Metal prices are off, so that one runs and asks nobody for anything.
        netWorthHistory.runDueWork();
        metalPrices.refreshIfDue();
        compression.compress();
        idempotencyPurge.purgeExpired();
        writeBackupRecord(Duration.ofHours(3), 41_200_000_000L, 612_000_000_000L);
        record.send(owner, "GET", ADMIN_HEALTH, null);
        // The time zone, from "none chosen yet": the list the picker reads, then three writes the
        // phone makes from this one state — its device's zone, a zone picked by hand, and a name
        // the server refuses. The database is put back after each so the next starts as this did.
        record.send(owner, "GET", ADMIN_TIME_ZONES, null);
        record.sendThen(
                "zone-from-device", owner, "PATCH", ADMIN_SETTINGS, zone("America/New_York"));
        record.in("zone-from-device");
        afterASave(record, owner);
        readTheShell(record, owner);
        readTheConsole(record, owner);
        forgetTheZone();
        record.in("household");
        record.sendThen("zone-picked", owner, "PATCH", ADMIN_SETTINGS, zone("Asia/Tokyo"));
        record.in("zone-picked");
        afterASave(record, owner);
        readTheShell(record, owner);
        readTheConsole(record, owner);
        forgetTheZone();
        record.in("household");
        record.send(owner, "PATCH", ADMIN_SETTINGS, zone("Mars/Olympus_Mons"));
        // System health with something to point at: a backup three days old, the database's disk
        // nearly full. Then with no backup record at all, as on an install that never ran one.
        record.in("health-attention");
        readTheShell(record, owner);
        readTheConsole(record, owner);
        writeBackupRecord(Duration.ofDays(3), 5_150_000_000L, 612_000_000_000L);
        record.send(owner, "GET", ADMIN_HEALTH, null);
        record.in("health-none");
        readTheShell(record, owner);
        readTheConsole(record, owner);
        Files.deleteIfExists(health.backupStatusFile());
        record.send(owner, "GET", ADMIN_HEALTH, null);
        // Last night's backup failed while copying the database; the one before it was good.
        record.in("health-failed");
        readTheShell(record, owner);
        readTheConsole(record, owner);
        writeBackupRecord(Duration.ofHours(27), 41_200_000_000L, 612_000_000_000L);
        Path failureNote = health.backupStatusFile().resolveSibling("last-backup-failure");
        Files.writeString(
                failureNote,
                "format=1\nfailed_at=%s\nreason=dump\n"
                        .formatted(
                                Instant.now()
                                        .minus(Duration.ofHours(3))
                                        .truncatedTo(ChronoUnit.SECONDS)));
        record.send(owner, "GET", ADMIN_HEALTH, null);
        Files.deleteIfExists(failureNote);
        record.in("household");
        // Forced writes: a VIEWER and a MEMBER are offered none of these, and the API refuses
        // every one regardless. The phone must show the translated 403.
        record.send(viewer, "PATCH", MEMBER + grace, "{\"role\":\"VIEWER\"}");
        record.send(viewer, "DELETE", MEMBER + grace, null);
        record.send(viewer, "PUT", HOUSEHOLD, rename("Rivera Household", "USD"));
        record.send(viewer, "POST", INVITATIONS, invitation(OUTSIDER_EMAIL, "MEMBER"));
        record.send(member, "POST", INVITATIONS, invitation(OUTSIDER_EMAIL, "MEMBER"));
        record.send(member, "PATCH", ADMIN_SETTINGS, "{\"registrationOpen\":true,\"version\":0}");
        // An owner's own row: no control is offered, and the server says why if one is sent.
        record.send(owner, "PATCH", MEMBER + ada, "{\"role\":\"MEMBER\"}");
        record.send(owner, "DELETE", MEMBER + ada, null);

        // ---- an invitation: made, shown once, revoked. The token is a placeholder in the file.
        ApiResponse invited =
                record.send(owner, "POST", INVITATIONS, invitation(OUTSIDER_EMAIL, "VIEWER"));
        if (invited.status() != 201) {
            throw new AssertionError("could not create the invitation: " + invited.body());
        }
        record.secret(invited.stringField("token"), "fixture-invitation-edsger");
        record.send(owner, "DELETE", INVITATIONS + "/" + invited.stringField("id"), null);
        // An address that is already a member: refused without confirming that it is.
        record.send(owner, "POST", INVITATIONS, invitation(MEMBER_EMAIL, "MEMBER"));

        // ---- renamed, and in euros; then back, so every later state starts from the same place.
        record.sendThen("renamed", owner, "PUT", HOUSEHOLD, rename("Rivera Family", "EUR"));
        record.in("renamed");
        readTheHousehold(record, owner);
        record.sendThen("household", owner, "PUT", HOUSEHOLD, rename("Rivera Household", "USD"));

        // ---- preferences: a viewer may set their own (self-scoped, no role needed).
        // Each choice saves as it is made, so each step is one PATCH carrying both fields.
        record.in("household");
        record.sendThen(
                "prefs-currency",
                viewer,
                "PATCH",
                OWN,
                "{\"displayCurrency\":\"EUR\",\"locale\":null}");
        record.in("prefs-currency");
        readTheShell(record, viewer);
        record.send(viewer, "GET", CALENDAR_FEEDS, null);
        record.sendThen(
                "prefs-saved",
                viewer,
                "PATCH",
                OWN,
                "{\"displayCurrency\":\"EUR\",\"locale\":\"de-DE\"}");
        record.in("prefs-saved");
        readTheShell(record, viewer);
        record.send(viewer, "GET", CALENDAR_FEEDS, null);
        // "Follow the default" is null, which is a meaning rather than a gap.
        record.sendThen(
                "prefs-locale",
                viewer,
                "PATCH",
                OWN,
                "{\"displayCurrency\":null,\"locale\":\"de-DE\"}");
        record.in("prefs-locale");
        readTheShell(record, viewer);
        record.send(viewer, "GET", CALENDAR_FEEDS, null);
        record.sendThen(
                "household", viewer, "PATCH", OWN, "{\"displayCurrency\":null,\"locale\":null}");

        recordTheCalendarLink(record, owner, viewer, stable);

        // ---- Grace made an owner. She is not the administrator: the console refuses her.
        record.in("household");
        record.sendThen("grace-owner", owner, "PATCH", MEMBER + grace, "{\"role\":\"OWNER\"}");
        record.in("grace-owner");
        record.send(owner, "GET", MEMBERS, null);
        readTheHousehold(record, member);
        record.send(member, "GET", ADMIN_INSTANCE, null);
        record.send(member, "GET", ADMIN_SETTINGS, null);
        record.send(member, "GET", ADMIN_USERS, null);
        record.send(member, "PATCH", ADMIN_SETTINGS, "{\"registrationOpen\":true,\"version\":0}");
        // What her phone read while she was an owner...
        record.in("grace-demoted");
        readTheHousehold(record, member);
        record.in("grace-owner");
        record.sendThen("household", owner, "PATCH", MEMBER + grace, "{\"role\":\"MEMBER\"}");
        // ...and what the server says to the owner's controls it still offers, once she is not.
        record.in("grace-demoted");
        record.send(member, "PATCH", MEMBER + alan, "{\"role\":\"MEMBER\"}");
        record.send(member, "DELETE", MEMBER + alan, null);

        // ---- the console: open registration, then a provider, then turn the provider off.
        record.in("household");
        record.sendThen(
                "registration-open",
                owner,
                "PATCH",
                ADMIN_SETTINGS,
                "{\"registrationOpen\":true,\"version\":0}");
        record.in("registration-open");
        afterASave(record, owner);
        record.sendThen("oidc-on", owner, "PATCH", ADMIN_SETTINGS, provider(1));
        record.in("oidc-on");
        readTheShell(record, owner);
        readTheConsole(record, owner);
        record.sendThen(
                "oidc-off",
                owner,
                "PATCH",
                ADMIN_SETTINGS,
                "{\"oidcEnabled\":false,\"version\":2}");
        record.in("oidc-off");
        afterASave(record, owner);

        // ---- somebody else saves first: a 409, the server's copy re-read, then "save mine".
        record.in("admin-stale");
        readTheShell(record, owner);
        readTheConsole(record, owner);
        ok(owner.client().patch(ADMIN_SETTINGS, "{\"registrationOpen\":false,\"version\":3}"));
        // Switching the provider off kept its issuer and client id, so switching it back on sends
        // only the switch and the secret typed — the diff against what was read, as the web's.
        record.sendThen(
                "admin-conflict",
                owner,
                "PATCH",
                ADMIN_SETTINGS,
                """
                {"oidcEnabled":true,"oidcClientSecret":"%s","version":3}
                """
                        .formatted(CLIENT_SECRET_PLACEHOLDER));
        record.in("admin-conflict");
        record.send(owner, "GET", ADMIN_SETTINGS, null);
        // "Save my changes anyway" saves the form as it stands against the copy just re-read —
        // registration as the form still shows it included, exactly as the web console does.
        record.sendThen(
                "conflict-saved",
                owner,
                "PATCH",
                ADMIN_SETTINGS,
                """
                {"registrationOpen":true,"oidcEnabled":true,"oidcClientSecret":"%s","version":4}
                """
                        .formatted(CLIENT_SECRET_PLACEHOLDER));
        record.in("conflict-saved");
        afterASave(record, owner);

        // ---- an owner has proved the provider works, so password sign-in may be turned off.
        // Recorded twice at one moment: once to succeed, and once for the phone whose proof is
        // withdrawn before it saves, which the server refuses with its own code.
        proveTheProvider(true);
        for (String state : new String[] {"oidc-proven", "proof-withdrawn"}) {
            record.in(state);
            readTheShell(record, owner);
            readTheConsole(record, owner);
        }
        proveTheProvider(false);
        record.in("proof-withdrawn");
        record.sendThen(
                "locked-refused",
                owner,
                "PATCH",
                ADMIN_SETTINGS,
                "{\"passwordLoginEnabled\":false,\"version\":5}");
        record.in("locked-refused");
        record.send(owner, "GET", ADMIN_SETTINGS, null);
        proveTheProvider(true);
        record.in("oidc-proven");
        record.sendThen(
                "password-off",
                owner,
                "PATCH",
                ADMIN_SETTINGS,
                "{\"passwordLoginEnabled\":false,\"version\":5}");
        record.in("password-off");
        afterASave(record, owner);

        // ---- removal and leaving, last: both end a membership, and its id with it.
        record.in("household");
        record.sendThen("grace-removed", owner, "DELETE", MEMBER + grace, null);
        record.in("grace-removed");
        record.send(owner, "GET", MEMBERS, null);
        // Her tokens went with her membership: her phone's next request is a 401.
        record.send(member, "GET", ME, null);
        record.in("household");
        record.sendThen("alan-left", viewer, "DELETE", MEMBER + alan, null);
        record.in("alan-left");
        record.send(viewer, "GET", ME, null);

        String document =
                record.render("household, preferences and admin — MobileHouseholdFixtureIT")
                        .replaceAll(
                                "\"(setupCompletedAt|oidcOwnerLoginAt)\"(\\s*):(\\s*)\"[^\"]+\"",
                                "\"$1\"$2:$3\"" + DemoFixtureIT.DEMO_TODAY + "\"")
                        // The release this build reports changes with every bump of VERSION; the
                        // phone's tests need one that holds still, in the between-releases form.
                        // A release note's own version, which is followed by its date, stays.
                        .replaceAll(
                                "\"version\"(\\s*):(\\s*)\"[^\"]+\"(?!\\s*,\\s*\"date\")",
                                "\"version\"$1:$2\"" + DEMO_SERVER_VERSION + "\"");
        Files.deleteIfExists(health.backupStatusFile());
        DemoFixtureIT.compareOrWrite(
                DemoFixtureIT.canonicaliseMobile(pinHealth(document), stable),
                DemoFixtureIT.MOBILE_FIXTURES.resolve("household.generated.json"),
                Path.of("target", "mobile-household.generated.json"));
    }

    /** The demo household's name and currency, with an owner who is also the administrator. */
    private void seedTheHousehold() {
        ApiResponse setup =
                browser()
                        .post(
                                "/api/setup/first-user",
                                """
                                {"email":"%s","displayName":"Ada","password":"%s",
                                 "householdName":"Rivera Household","baseCurrency":"USD"}
                                """
                                        .formatted(OWNER_EMAIL, OWNER_SECRET));
        if (setup.status() != 201) {
            throw new AssertionError("could not set up the household: " + setup.body());
        }
        ApiClient owner = signIn(OWNER_EMAIL, OWNER_SECRET);
        acceptInvitation(invite(owner, MEMBER_EMAIL, "MEMBER"), "Grace", MEMBER_SECRET);
        acceptInvitation(invite(owner, VIEWER_EMAIL, "VIEWER"), "Alan", VIEWER_SECRET);
    }

    /** A phone's token, issued off the record and named in the file. */
    private Caller phone(MobileRecorder record, String who, String email, String secret) {
        String token = issueToken(email, secret, PHONE_LABEL);
        record.secret(token, "fixture-token-" + who);
        return new Caller(who, anonymous().withBearerToken(token), Map.of());
    }

    /** Stable names for a person's user and membership ids; returns the membership id. */
    private String name(Map<UUID, String> stable, String email, String person) {
        stable.put(userIdOf(email), "usr-" + person);
        UUID membership = membershipIdOf(email);
        stable.put(membership, "mem-" + person);
        return membership.toString();
    }

    private UUID householdId() {
        return jdbc.queryForObject("SELECT id FROM households", UUID.class);
    }

    /** What any signed-in phone reads on arrival: who it is, Home, and the Transactions tab. */
    private void readTheShell(MobileRecorder record, Caller who) {
        record.send(who, "GET", ME, null);
        record.send(who, "GET", ACCOUNTS, null);
        record.send(who, "GET", CATEGORIES, null);
        record.send(who, "GET", LEDGER, null);
        DemoFixtureIT.readTheRedesignedLedger(record, who);
        DemoFixtureIT.readHomeOnTheDemoDay(record, who, clock);
    }

    private void readTheHousehold(MobileRecorder record, Caller who) {
        readTheShell(record, who);
        record.send(who, "GET", HOUSEHOLD, null);
        record.send(who, "GET", MEMBERS, null);
        record.send(who, "GET", "/api/release-notes", null);
        // Preferences' calendar link (ADR-0075): off on this instance, so nobody has one.
        record.send(who, "GET", CALENDAR_FEEDS, null);
    }

    /**
     * Calendar links (#153, ADR-0075): the administrator turns them on; Alan, a viewer, makes a
     * link, which the file holds as a placeholder of a token's shape, reads it back in the list,
     * and turns it off; then the administrator turns links off and the instance is as it was.
     */
    private void recordTheCalendarLink(
            MobileRecorder record, Caller owner, Caller viewer, Map<UUID, String> stable) {
        record.in("household");
        record.sendThen(
                "calendar-on",
                owner,
                "PATCH",
                ADMIN_SETTINGS,
                "{\"calendarFeedsEnabled\":true,\"version\":0}");
        record.in("calendar-on");
        afterASave(record, owner);
        readTheShell(record, viewer);
        record.send(viewer, "GET", CALENDAR_FEEDS, null);
        ApiResponse made =
                record.sendThen(
                        "calendar-made",
                        viewer,
                        "POST",
                        CALENDAR_FEEDS,
                        "{\"includeAmounts\":false}");
        if (made.status() != 201) {
            throw new AssertionError("could not make the calendar link: " + made.body());
        }
        String path = made.stringField("path");
        String token = path.substring("/cal/".length(), path.length() - ".ics".length());
        // A placeholder the phone's own check accepts: 43 base64url characters.
        record.secret(token, ("fixtureCalendarLinkAlan" + "0".repeat(43)).substring(0, 43));
        String feedId = made.stringField("id");
        stable.put(UUID.fromString(feedId), "cal-alan");
        record.in("calendar-made");
        readTheShell(record, viewer);
        record.send(viewer, "GET", CALENDAR_FEEDS, null);
        record.sendThen("calendar-on", viewer, "DELETE", CALENDAR_FEEDS + "/" + feedId, null);
        jdbc.update(
                "UPDATE instance_settings SET calendar_feeds_enabled = false, version = 0"
                        + " WHERE id = 1");
        jdbc.update("DELETE FROM calendar_feeds");
    }

    private void readTheConsole(MobileRecorder record, Caller who) {
        record.send(who, "GET", ADMIN_INSTANCE, null);
        record.send(who, "GET", ADMIN_SETTINGS, null);
        record.send(who, "GET", ADMIN_USERS, null);
    }

    /** The console re-reads its settings and the instance block after a save, as the web does. */
    private void afterASave(MobileRecorder record, Caller who) {
        record.send(who, "GET", ADMIN_SETTINGS, null);
        record.send(who, "GET", ADMIN_INSTANCE, null);
    }

    private static String zone(String name) {
        return "{\"timeZone\":\"%s\",\"version\":0}".formatted(name);
    }

    /** The API cannot un-choose a zone, so the story puts the row back as it seeded it. */
    private void forgetTheZone() {
        jdbc.update("UPDATE instance_settings SET time_zone = NULL, version = 0 WHERE id = 1");
    }

    private void proveTheProvider(boolean proven) {
        jdbc.update(
                "UPDATE instance_settings SET oidc_owner_login_at = "
                        + (proven ? "now()" : "NULL")
                        + " WHERE id = 1");
    }

    private static String rename(String name, String currency) {
        return """
               {"name":"%s","baseCurrency":"%s"}
               """
                .formatted(name, currency);
    }

    private static String invitation(String email, String role) {
        return """
               {"email":"%s","role":"%s"}
               """
                .formatted(email, role);
    }

    /** Switching the provider on, as the console sends it against [version]. */
    private static String provider(int version) {
        return """
               {"oidcEnabled":true,"oidcIssuerUri":"%s","oidcClientId":"%s",
                "oidcClientSecret":"%s","version":%d}
               """
                .formatted(ISSUER, CLIENT_ID, CLIENT_SECRET_PLACEHOLDER, version);
    }

    private static void ok(ApiResponse response) {
        if (response.status() != 200) {
            throw new AssertionError("a setup step failed: " + response.body());
        }
    }

    /**
     * The backup record {@code deploy/backup.sh} would have left, {@code age} before now. The
     * figures are a home server's: a 103 GB database volume and a 2 TB backup disk.
     */
    private void writeBackupRecord(Duration age, long databaseFree, long backupFree)
            throws IOException {
        Path file = health.backupStatusFile();
        Files.createDirectories(file.getParent());
        Files.writeString(
                file,
                """
                format=1
                finished_at=%s
                size_bytes=48213504
                encrypted=yes
                label=
                database_disk_free_bytes=%d
                database_disk_total_bytes=103000000000
                backup_disk_free_bytes=%d
                backup_disk_total_bytes=2000000000000
                """
                        .formatted(
                                Instant.now().minus(age).truncatedTo(ChronoUnit.SECONDS),
                                databaseFree,
                                backupFree));
    }

    /**
     * System health's figures are this machine's, this minute's: the database's size, how long the
     * context has been up, which migration is last. Every one is pinned, so the file holds still
     * between runs and across releases; the shape, the states and the warnings stay the server's. A
     * cue that depends on how long the test JVM has been running ({@code JOB_OVERDUE}) is dropped.
     */
    static String pinHealth(String document) {
        JsonNode root = PINNING.readTree(document);
        Instant checked = DemoFixtureIT.DEMO_TODAY;
        for (JsonNode exchange : root.get("exchanges")) {
            if (!ADMIN_HEALTH.equals(exchange.get("path").asString())
                    || exchange.get("status").asInt() != 200) {
                continue;
            }
            ObjectNode body = (ObjectNode) exchange.get("body");
            body.put("checkedAt", checked.toString());
            body.put("startedAt", checked.minus(Duration.ofHours(52)).toString());
            body.put("uptimeSeconds", Duration.ofHours(52).toSeconds());
            ObjectNode schema = (ObjectNode) body.get("schema");
            schema.put("version", "69");
            schema.put("description", "bank connections");
            schema.put("appliedAt", checked.minus(Duration.ofDays(9)).toString());
            schema.put("appliedThisStart", 0);
            ObjectNode database = (ObjectNode) body.get("database");
            database.put("sizeBytes", 18_874_368L);
            database.put("postgresVersion", "16.6");
            ArrayNode tables = database.putArray("largestTables");
            long[] sizes = {4_194_304L, 1_572_864L, 1_048_576L, 819_200L, 557_056L};
            String[] names = {
                "transactions",
                "metal_price_readings",
                "net_worth_points",
                "spring_session",
                "debt_payments"
            };
            for (int i = 0; i < names.length; i++) {
                tables.addObject().put("name", names[i]).put("sizeBytes", sizes[i]);
            }
            long[] rows = {1_284L, 96L, 1_460L, 8_760L, 3L, 2L};
            int i = 0;
            for (JsonNode count : database.get("rowCounts")) {
                ((ObjectNode) count).put("rows", rows[i++]);
            }
            ObjectNode backup = (ObjectNode) body.get("backup");
            if ("RECORDED".equals(backup.get("state").asString())) {
                Instant finished = Instant.parse(backup.get("finishedAt").asString());
                // The age the story wrote, kept; only the clock it is measured from is pinned.
                Duration age = Duration.between(finished, Instant.now()).plusMinutes(30);
                backup.put("finishedAt", checked.minus(Duration.ofHours(age.toHours())).toString());
            }
            if (backup.hasNonNull("lastFailure")) {
                ObjectNode failed = (ObjectNode) backup.get("lastFailure");
                Instant at = Instant.parse(failed.get("failedAt").asString());
                Duration age = Duration.between(at, Instant.now()).plusMinutes(30);
                String pinned = checked.minus(Duration.ofHours(age.toHours())).toString();
                failed.put("failedAt", pinned);
                for (JsonNode warning : body.get("warnings")) {
                    if (warning.hasNonNull("at")) {
                        ((ObjectNode) warning).put("at", pinned);
                    }
                }
            }
            for (JsonNode job : body.get("jobs")) {
                ObjectNode pinned = (ObjectNode) job;
                for (String at :
                        new String[] {"lastStartedAt", "lastFinishedAt", "lastSucceededAt"}) {
                    if (pinned.hasNonNull(at)) {
                        pinned.put(at, checked.minus(Duration.ofMinutes(2)).toString());
                    }
                }
            }
            ArrayNode warnings = (ArrayNode) body.get("warnings");
            for (int w = warnings.size() - 1; w >= 0; w--) {
                if ("JOB_OVERDUE".equals(warnings.get(w).get("code").asString())) {
                    warnings.remove(w);
                }
            }
        }
        return PINNING.writerWithDefaultPrettyPrinter().writeValueAsString(root) + "\n";
    }
}
