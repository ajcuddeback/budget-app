package com.budgetowl.api;

import static org.assertj.core.api.Assertions.assertThat;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.budgetowl.common.AuditLog;
import com.budgetowl.household.service.HouseholdService;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * An owner sees where every member of the household is signed in and can sign any one of those
 * devices out; nobody else can, and nothing the owner is shown is a credential.
 */
class HouseholdDevicesIT extends ApiTestBase {

    private static final String DEVICES = "/api/households/current/devices";
    private static final String THEIR_HOUSEHOLD = "Dijkstra devices";
    private static final String OUTSIDER_SECRET = "edsger-example-passphrase";
    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Autowired private PlatformTransactionManager transactionManager;

    private final ListAppender<ILoggingEvent> audit = new ListAppender<>();
    private final Logger auditLogger = (Logger) LoggerFactory.getLogger(HouseholdService.class);
    private final ListAppender<ILoggingEvent> deviceLog = new ListAppender<>();

    /** A device revocation is the audit trail's (ADR-0090), not DeviceService's own logger. */
    private final Logger deviceLogger = (Logger) LoggerFactory.getLogger(AuditLog.NAME);

    @AfterEach
    void restoreTheSingletonIndex() {
        auditLogger.detachAppender(audit);
        deviceLogger.detachAppender(deviceLog);
        jdbc.update("DELETE FROM households WHERE name = ?", THEIR_HOUSEHOLD);
        jdbc.execute("DROP INDEX IF EXISTS uq_households_singleton");
        jdbc.execute("CREATE UNIQUE INDEX uq_households_singleton ON households ((true))");
    }

    // ------------------------------------------------------------------------- who may ask

    @Test
    void showsTheOwnerEveryMemberByNameWithTheirDevices() {
        Household household = seedHousehold();
        mobile(MEMBER_EMAIL, MEMBER_SECRET, "Grace's phone");

        ApiResponse response = household.owner().get(DEVICES);

        assertThat(response.status()).isEqualTo(200);
        JsonNode members = JSON.readTree(response.body()).get("content");
        assertThat(names(members)).containsExactlyInAnyOrder("Ada", "Grace", "Alan");
        JsonNode grace = memberNamed(members, "Grace");
        assertThat(grace.get("memberId").asString())
                .isEqualTo(membershipIdOf(MEMBER_EMAIL).toString());
        assertThat(grace.get("role").asString()).isEqualTo("MEMBER");
        assertThat(labels(grace)).contains("Grace's phone");
        assertThat(kinds(grace)).containsExactlyInAnyOrder("SESSION", "BEARER");
        assertThat(labels(memberNamed(members, "Alan"))).doesNotContain("Grace's phone");
        for (JsonNode device : grace.get("devices")) {
            assertThat(device.get("lastUsedAt")).isNotNull();
            assertThat(device.get("current").asBoolean()).isFalse();
        }
    }

    @Test
    void refusesAMemberAndAViewerTheListAndTheSignOut() {
        Household household = seedHousehold();
        mobile(OWNER_EMAIL, OWNER_SECRET, "Ada's phone");
        String adasPhone = handleLabelled(household.owner(), "Ada", "Ada's phone");

        for (ApiClient lesser : List.of(household.member(), household.viewer())) {
            ApiResponse list = lesser.get(DEVICES);
            ApiResponse revoke = lesser.delete(DEVICES + "/" + adasPhone);

            assertThat(list.status()).isEqualTo(403);
            assertThat(list.stringField("code")).isEqualTo("owner-only");
            assertThat(revoke.status()).isEqualTo(403);
            assertThat(revoke.stringField("code")).isEqualTo("owner-only");
        }
        assertThat(liveTokens()).isEqualTo(1L);
    }

    @Test
    void refusesAUserWithNoMembership() {
        seedHousehold();
        ApiClient outsider = outsiderWithoutAMembership();

        assertThat(outsider.get(DEVICES).status()).isEqualTo(403);
        assertThat(outsider.get(DEVICES).stringField("code")).isEqualTo("not-a-member");
    }

    @Test
    void refusesAUserWithNoMembershipTheSignOut() {
        Household household = seedHousehold();
        ApiClient gracesPhone = mobile(MEMBER_EMAIL, MEMBER_SECRET, "Grace's phone");
        String handle = handleLabelled(household.owner(), "Grace", "Grace's phone");
        ApiClient outsider = outsiderWithoutAMembership();

        ApiResponse response = outsider.delete(DEVICES + "/" + handle);

        assertThat(response.status()).isEqualTo(403);
        assertThat(response.stringField("code")).isEqualTo("not-a-member");
        assertThat(gracesPhone.get("/api/auth/me").status()).isEqualTo(200);
    }

    @Test
    void refusesAMemberAndAViewerOnTheirPhonesAsOnTheirBrowsers() {
        Household household = seedHousehold();
        String gracesBrowser = onlySessionOf(household.owner(), "Grace");

        for (ApiClient phone :
                List.of(
                        mobile(MEMBER_EMAIL, MEMBER_SECRET, "Grace's phone"),
                        mobile(VIEWER_EMAIL, VIEWER_SECRET, "Alan's phone"))) {
            ApiResponse list = phone.get(DEVICES);
            ApiResponse revoke = phone.delete(DEVICES + "/" + gracesBrowser);

            assertThat(list.status()).isEqualTo(403);
            assertThat(list.stringField("code")).isEqualTo("owner-only");
            assertThat(revoke.status()).isEqualTo(403);
            assertThat(revoke.stringField("code")).isEqualTo("owner-only");
        }
        assertThat(household.member().get("/api/auth/me").status()).isEqualTo(200);
    }

    @Test
    void refusesABrowserSignOutWithoutTheCsrfToken() {
        Household household = seedHousehold();
        ApiClient gracesPhone = mobile(MEMBER_EMAIL, MEMBER_SECRET, "Grace's phone");
        String handle = handleLabelled(household.owner(), "Grace", "Grace's phone");

        ApiResponse response =
                signIn(OWNER_EMAIL, OWNER_SECRET).withoutCsrfToken().delete(DEVICES + "/" + handle);

        assertThat(response.status()).isEqualTo(403);
        assertThat(response.stringField("code")).isEqualTo("csrf-token-required");
        assertThat(gracesPhone.get("/api/auth/me").status()).isEqualTo(200);
        assertThat(labels(memberNamed(list(household.owner()), "Grace"))).contains("Grace's phone");
    }

    // ------------------------------------------------------------------------- the phone

    @Test
    void showsTheOwnersPhoneTheSameDevicesAsTheirBrowser() {
        Household household = seedHousehold();
        mobile(MEMBER_EMAIL, MEMBER_SECRET, "Grace's phone");
        ApiClient adasPhone = mobile(OWNER_EMAIL, OWNER_SECRET, "Ada's phone");

        ApiResponse fromThePhone = adasPhone.get(DEVICES);

        assertThat(fromThePhone.status()).isEqualTo(200);
        JsonNode members = JSON.readTree(fromThePhone.body()).get("content");
        assertThat(names(members)).containsExactlyInAnyOrder("Ada", "Grace", "Alan");
        assertThat(handles(members)).isEqualTo(handles(list(household.owner())));
    }

    @Test
    void signsOutAMembersDeviceFromTheOwnersPhone() {
        Household household = seedHousehold();
        ApiClient gracesPhone = mobile(MEMBER_EMAIL, MEMBER_SECRET, "Grace's phone");
        ApiClient adasPhone = mobile(OWNER_EMAIL, OWNER_SECRET, "Ada's phone");
        String handle = handleLabelled(household.owner(), "Grace", "Grace's phone");

        ApiResponse response = adasPhone.delete(DEVICES + "/" + handle);

        assertThat(response.status()).isEqualTo(204);
        assertThat(gracesPhone.get("/api/auth/me").status()).isEqualTo(401);
        assertThat(household.member().get("/api/auth/me").status()).isEqualTo(200);
    }

    // ------------------------------------------------------------------------- the owner's own

    /**
     * The API lists every member, the owner included; the web and phone screens leave the owner's
     * entry out because their own devices are already the first list.
     */
    @Test
    void listsTheOwnersOwnDevicesUnderTheirOwnEntryMarkingTheOneInUse() {
        Household household = seedHousehold();

        JsonNode members = list(household.owner());

        JsonNode ada = memberNamed(members, "Ada");
        assertThat(ada.get("memberId").asString())
                .isEqualTo(membershipIdOf(OWNER_EMAIL).toString());
        List<String> current = new ArrayList<>();
        for (JsonNode member : members) {
            for (JsonNode device : member.get("devices")) {
                if (device.get("current").asBoolean()) {
                    current.add(member.get("displayName").asString());
                }
            }
        }
        assertThat(current).containsExactly("Ada");
    }

    @Test
    void signsOutTheOwnersOwnPhoneAsItWouldAnyMembers() {
        Household household = seedHousehold();
        ApiClient adasPhone = mobile(OWNER_EMAIL, OWNER_SECRET, "Ada's phone");
        String handle = handleLabelled(household.owner(), "Ada", "Ada's phone");

        ApiResponse response = household.owner().delete(DEVICES + "/" + handle);

        assertThat(response.status()).isEqualTo(204);
        assertThat(adasPhone.get("/api/auth/me").status()).isEqualTo(401);
        assertThat(household.owner().get("/api/auth/me").status()).isEqualTo(200);
    }

    @Test
    void listsAndSignsOutACoOwnersDevice() {
        Household household = seedHousehold();
        ApiResponse promoted =
                household
                        .owner()
                        .patch(
                                "/api/households/current/members/" + membershipIdOf(MEMBER_EMAIL),
                                "{\"role\":\"OWNER\"}");
        assertThat(promoted.status()).isEqualTo(200);
        ApiClient gracesPhone = mobile(MEMBER_EMAIL, MEMBER_SECRET, "Grace's phone");

        JsonNode grace = memberNamed(list(household.owner()), "Grace");
        String handle = handleLabelled(household.owner(), "Grace", "Grace's phone");
        ApiResponse response = household.owner().delete(DEVICES + "/" + handle);

        assertThat(grace.get("role").asString()).isEqualTo("OWNER");
        assertThat(response.status()).isEqualTo(204);
        assertThat(gracesPhone.get("/api/auth/me").status()).isEqualTo(401);
    }

    // ------------------------------------------------------------------------- signing out

    @Test
    void signsOutAMembersPhoneAndOnlyThatPhone() {
        Household household = seedHousehold();
        ApiClient gracesPhone = mobile(MEMBER_EMAIL, MEMBER_SECRET, "Grace's phone");
        String handle = handleLabelled(household.owner(), "Grace", "Grace's phone");

        ApiResponse response = household.owner().delete(DEVICES + "/" + handle);

        assertThat(response.status()).isEqualTo(204);
        assertThat(gracesPhone.get("/api/auth/me").status()).isEqualTo(401);
        assertThat(gracesPhone.get("/api/accounts").status()).isEqualTo(401);
        assertThat(household.member().get("/api/auth/me").status())
                .as("her browser is a different device")
                .isEqualTo(200);
        assertThat(labels(memberNamed(list(household.owner()), "Grace")))
                .doesNotContain("Grace's phone");
    }

    @Test
    void signsOutAMembersBrowserSession() {
        Household household = seedHousehold();
        String gracesBrowser = onlySessionOf(household.owner(), "Grace");

        ApiResponse response = household.owner().delete(DEVICES + "/" + gracesBrowser);

        assertThat(response.status()).isEqualTo(204);
        assertThat(household.member().get("/api/auth/me").status()).isEqualTo(401);
        assertThat(household.viewer().get("/api/auth/me").status()).isEqualTo(200);
        assertThat(household.owner().get("/api/auth/me").status()).isEqualTo(200);
    }

    @Test
    void writesTheOwnersSignOutToTheAuditTrailByIdAlone() {
        Household household = seedHousehold();
        String phoneToken = issueToken(MEMBER_EMAIL, MEMBER_SECRET, "Grace's phone");
        String handle = handleLabelled(household.owner(), "Grace", "Grace's phone");
        audit.list = new java.util.concurrent.CopyOnWriteArrayList<>();
        audit.start();
        auditLogger.addAppender(audit);

        household.owner().delete(DEVICES + "/" + handle);

        List<String> lines = audit.list.stream().map(ILoggingEvent::getFormattedMessage).toList();
        assertThat(lines)
                .singleElement()
                .asString()
                .startsWith("member device revoked")
                .contains("memberId=" + membershipIdOf(MEMBER_EMAIL))
                .contains("byUserId=" + userIdOf(OWNER_EMAIL))
                .contains("kind=BEARER")
                .doesNotContain(phoneToken)
                .doesNotContain("Grace's phone")
                .doesNotContain(MEMBER_EMAIL);
    }

    @Test
    void answers404ForAHandleNobodyInTheHouseholdHolds() {
        Household household = seedHousehold();

        ApiResponse token = household.owner().delete(DEVICES + "/t-" + UUID.randomUUID());
        ApiResponse session = household.owner().delete(DEVICES + "/s-" + "ab".repeat(32));

        assertThat(token.status()).isEqualTo(404);
        assertThat(session.status()).isEqualTo(404);
    }

    @Test
    void answers404ForARealHandleUnderTheOtherKindsPrefix() {
        Household household = seedHousehold();
        ApiClient gracesPhone = mobile(MEMBER_EMAIL, MEMBER_SECRET, "Grace's phone");
        String phone = handleLabelled(household.owner(), "Grace", "Grace's phone");
        String browser = onlySessionOf(household.owner(), "Grace");

        ApiResponse phoneAsSession = household.owner().delete(DEVICES + "/s-" + phone.substring(2));
        ApiResponse browserAsToken =
                household.owner().delete(DEVICES + "/t-" + browser.substring(2));

        assertThat(phoneAsSession.status()).isEqualTo(404);
        assertThat(browserAsToken.status()).isEqualTo(404);
        assertThat(gracesPhone.get("/api/auth/me").status()).isEqualTo(200);
        assertThat(household.member().get("/api/auth/me").status()).isEqualTo(200);
    }

    @Test
    void answers404AndWritesNoAuditLineForAPhoneAlreadySignedOut() {
        Household household = seedHousehold();
        ApiClient gracesPhone = mobile(MEMBER_EMAIL, MEMBER_SECRET, "Grace's phone");
        String handle = handleLabelled(household.owner(), "Grace", "Grace's phone");
        assertThat(gracesPhone.post("/api/auth/logout", null).status()).isEqualTo(204);
        audit.list = new java.util.concurrent.CopyOnWriteArrayList<>();
        audit.start();
        auditLogger.addAppender(audit);

        ApiResponse replayed = household.owner().delete(DEVICES + "/" + handle);

        assertThat(replayed.status()).isEqualTo(404);
        assertThat(replayed.stringField("code")).isEqualTo("not-found");
        assertThat(audit.list).isEmpty();
    }

    @Test
    void answers404AndWritesNoAuditLineForAnExpiredPhone() {
        Household household = seedHousehold();
        mobile(MEMBER_EMAIL, MEMBER_SECRET, "Grace's phone");
        String handle = handleLabelled(household.owner(), "Grace", "Grace's phone");
        jdbc.update(
                """
                UPDATE auth_tokens
                   SET created_at = now() - interval '2 hours',
                       expires_at = now() - interval '1 minute'
                 WHERE id = ?
                """,
                UUID.fromString(handle.substring(2)));
        audit.list = new java.util.concurrent.CopyOnWriteArrayList<>();
        audit.start();
        auditLogger.addAppender(audit);

        ApiResponse response = household.owner().delete(DEVICES + "/" + handle);

        assertThat(response.status()).isEqualTo(404);
        assertThat(audit.list).isEmpty();
        assertThat(liveTokens()).as("an expired token is not revoked after the fact").isEqualTo(1L);
    }

    @Test
    void refusesAMalformedHandleAsABadRequest() {
        Household household = seedHousehold();

        ApiResponse refused = household.owner().delete(DEVICES + "/not-a-handle");

        assertThat(refused.status()).isEqualTo(400);
        assertThat(refused.stringField("code")).isEqualTo("validation-failed");
    }

    @Test
    void logsTheRevocationOfAPhoneByKindAndNeverByHandle() {
        Household household = seedHousehold();
        mobile(MEMBER_EMAIL, MEMBER_SECRET, "Grace's phone");
        String handle = handleLabelled(household.owner(), "Grace", "Grace's phone");
        deviceLog.list = new java.util.concurrent.CopyOnWriteArrayList<>();
        deviceLog.start();
        deviceLogger.addAppender(deviceLog);

        household.owner().delete(DEVICES + "/" + handle);

        assertThat(deviceLog.list.stream().map(ILoggingEvent::getFormattedMessage).toList())
                .singleElement()
                .asString()
                .startsWith("device revoked")
                .contains("kind=BEARER")
                .doesNotContain(handle.substring(2));
    }

    @Test
    void answers404ForAnotherHouseholdsMembersDevicesAndNeverListsThem() {
        Household household = seedHousehold();
        ApiClient outsider = outsiderWithoutAMembership();
        ApiClient outsidersPhone = mobile(OUTSIDER_EMAIL, OUTSIDER_SECRET, "Edsger's phone");
        List<String> theirHandles = new ArrayList<>();
        for (JsonNode device :
                JSON.readTree(outsider.get("/api/auth/devices").body()).get("content")) {
            theirHandles.add(device.get("id").asString());
        }
        assertThat(theirHandles).hasSize(2);
        makeTheOutsiderOwnASecondHousehold();

        for (String handle : theirHandles) {
            ApiResponse response = household.owner().delete(DEVICES + "/" + handle);
            assertThat(response.status()).as(handle).isEqualTo(404);
            assertThat(response.stringField("code")).isEqualTo("not-found");
        }

        assertThat(outsider.get("/api/auth/me").status()).isEqualTo(200);
        assertThat(outsidersPhone.get("/api/auth/me").status()).isEqualTo(200);
        String body = household.owner().get(DEVICES).body();
        assertThat(body).doesNotContain("Edsger");
        theirHandles.forEach(handle -> assertThat(body).doesNotContain(handle));
    }

    // ------------------------------------------------------------------------- no secrets

    @Test
    void showsTheOwnerHandlesAndNeverACredential() {
        Household household = seedHousehold();
        String phoneToken = issueToken(MEMBER_EMAIL, MEMBER_SECRET, "Grace's phone");
        String cookie = household.member().cookies().get("BUDGETOWL_SESSION");
        String sessionId =
                new String(
                        Base64.getDecoder().decode(cookie.getBytes(StandardCharsets.UTF_8)),
                        StandardCharsets.UTF_8);
        List<String> tokenHashes =
                jdbc.queryForList("SELECT token_hash FROM auth_tokens", String.class);
        List<String> passwordHashes =
                jdbc.queryForList(
                        "SELECT password_hash FROM users WHERE password_hash IS NOT NULL",
                        String.class);

        String body = household.owner().get(DEVICES).body();

        assertThat(body)
                .doesNotContain(phoneToken)
                .doesNotContain(sessionId)
                .doesNotContain(cookie)
                .doesNotContain(MEMBER_EMAIL)
                .doesNotContain("password")
                .doesNotContain("token\"");
        tokenHashes.forEach(hash -> assertThat(body).doesNotContain(hash));
        passwordHashes.forEach(hash -> assertThat(body).doesNotContain(hash));
        assertThat(onlySessionOf(household.owner(), "Grace")).matches("s-[0-9a-f]{64}");
    }

    // ------------------------------------------------------------------------- helpers

    private JsonNode list(ApiClient owner) {
        ApiResponse response = owner.get(DEVICES);
        assertThat(response.status()).isEqualTo(200);
        return JSON.readTree(response.body()).get("content");
    }

    private String handleLabelled(ApiClient owner, String member, String label) {
        for (JsonNode device : memberNamed(list(owner), member).get("devices")) {
            if (label.equals(device.get("label").asString())) {
                return device.get("id").asString();
            }
        }
        throw new AssertionError("no device labelled " + label + " for " + member);
    }

    private String onlySessionOf(ApiClient owner, String member) {
        List<String> sessions = new ArrayList<>();
        for (JsonNode device : memberNamed(list(owner), member).get("devices")) {
            if ("SESSION".equals(device.get("kind").asString())) {
                sessions.add(device.get("id").asString());
            }
        }
        assertThat(sessions).hasSize(1);
        return sessions.getFirst();
    }

    private static JsonNode memberNamed(JsonNode members, String name) {
        for (JsonNode member : members) {
            if (name.equals(member.get("displayName").asString())) {
                return member;
            }
        }
        throw new AssertionError("no member named " + name + " in " + members);
    }

    private static List<String> names(JsonNode members) {
        List<String> names = new ArrayList<>();
        members.forEach(member -> names.add(member.get("displayName").asString()));
        return names;
    }

    private static List<String> labels(JsonNode member) {
        List<String> labels = new ArrayList<>();
        member.get("devices").forEach(device -> labels.add(device.get("label").asString()));
        return labels;
    }

    private static Set<String> handles(JsonNode members) {
        Set<String> handles = new HashSet<>();
        for (JsonNode member : members) {
            member.get("devices").forEach(device -> handles.add(device.get("id").asString()));
        }
        return handles;
    }

    private static List<String> kinds(JsonNode member) {
        List<String> kinds = new ArrayList<>();
        member.get("devices").forEach(device -> kinds.add(device.get("kind").asString()));
        return kinds;
    }

    private long liveTokens() {
        return jdbc.queryForObject(
                "SELECT count(*) FROM auth_tokens WHERE revoked_at IS NULL", Long.class);
    }

    /** Invited, joined, removed: a real user, signed in, with no membership. */
    private ApiClient outsiderWithoutAMembership() {
        ApiClient owner = signIn(OWNER_EMAIL, OWNER_SECRET);
        acceptInvitation(invite(owner, OUTSIDER_EMAIL, "MEMBER"), "Edsger", OUTSIDER_SECRET);
        owner.delete("/api/households/current/members/" + membershipIdOf(OUTSIDER_EMAIL));
        return signIn(OUTSIDER_EMAIL, OUTSIDER_SECRET);
    }

    /**
     * A real second household, seeded with plain SQL around the singleton index, whose only owner
     * is the outsider — so their devices belong to a verified member of a household, just not ours.
     */
    private void makeTheOutsiderOwnASecondHousehold() {
        jdbc.execute("DROP INDEX IF EXISTS uq_households_singleton");
        UUID household = UUID.randomUUID();
        new TransactionTemplate(transactionManager)
                .executeWithoutResult(
                        status -> {
                            jdbc.update(
                                    "INSERT INTO households (id, name, base_currency)"
                                            + " VALUES (?, ?, 'GBP')",
                                    household,
                                    THEIR_HOUSEHOLD);
                            jdbc.update(
                                    """
                                    INSERT INTO household_members (id, household_id, user_id, role)
                                    VALUES (?, ?, ?, 'OWNER')
                                    """,
                                    UUID.randomUUID(),
                                    household,
                                    userIdOf(OUTSIDER_EMAIL));
                        });
    }
}
