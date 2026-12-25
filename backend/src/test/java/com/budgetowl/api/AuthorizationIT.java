package com.budgetowl.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Who may call what.
 *
 * <p>Since ADR-0026 there is one household per instance, so there is no second household to leak to
 * and the cross-household test that used to be the highest-value one in the codebase has nothing
 * left to prove. <b>The risk did not go away with it</b> — it moved onto authentication and role
 * enforcement, which is why the two lists below are enumerated rather than sampled. Every endpoint
 * appears in them; adding an endpoint without adding it here is the failure mode these tests exist
 * to catch.
 */
class AuthorizationIT extends ApiTestBase {

    /**
     * Every non-public endpoint, by method and path. Not a sample: a list, which a new endpoint has
     * to be added to.
     */
    static List<Endpoint> protectedEndpoints() {
        UUID any = UUID.fromString("00000000-0000-4000-8000-00000000f00d");
        // Goals' routes come from GoalIT's own list, so a route added there joins this sweep too
        // (slice-11 security audit).
        List<Endpoint> goals =
                GoalIT.everyRoute().stream()
                        .map(
                                route ->
                                        new Endpoint(
                                                route.method(),
                                                route.path().replace("{id}", any.toString()),
                                                route.body()))
                        .toList();
        // Import and pairing routes likewise, from ImportAuthorizationIT's list (slice-12 audit).
        // Its placeholders — {account}, {batch}, {transaction}, {other}, {transfer}, {file} — all
        // become the same unknown id: a 401 must come before any of them is looked at.
        List<Endpoint> imports =
                ImportAuthorizationIT.everyRoute().stream()
                        .map(
                                route ->
                                        new Endpoint(
                                                route.method(),
                                                route.path()
                                                        .replaceAll("\\{[a-z]+\\}", any.toString()),
                                                route.bodyTemplate() == null
                                                        ? null
                                                        : route.bodyTemplate()
                                                                .replaceAll(
                                                                        "\\{[a-z]+\\}",
                                                                        any.toString())))
                        .toList();
        // The check-in's eleven routes likewise, from CheckInIT's own list (slice 14). Any week
        // will do: a 401 comes before the week is parsed, let alone looked up.
        List<Endpoint> checkIns =
                CheckInIT.everyRoute().stream()
                        .map(
                                route ->
                                        new Endpoint(
                                                route.method(),
                                                route.path().replace("{week}", "2026-W34"),
                                                route.body()))
                        .toList();
        // Matched bank rows (ADR-0082), from the list BankPairIT and BankAccessIT read too.
        List<Endpoint> bankPairs =
                BankPairRoutes.everyRoute(any, any).stream()
                        .map(route -> new Endpoint(route.method(), route.path(), route.body()))
                        .toList();
        // Rules (#97), "Looks like a bill" (#98), the planner's scenarios, months included, and
        // statement names (#163), from their own ITs' lists.
        return Stream.of(
                        fixedEndpoints(any),
                        bankEndpoints(any),
                        goals,
                        imports,
                        checkIns,
                        bankPairs,
                        RuleIT.everyRoute(),
                        BillSuggestionIT.everyRoute(),
                        PlannerAuthorizationIT.everyRoute(),
                        // Money moved to and from an investment (#161).
                        InvestmentMoveIT.everyRoute(),
                        // Statement names and the bill-match inbox (#163).
                        BillStatementNameIT.everyRoute())
                .flatMap(List::stream)
                .toList();
    }

    private static List<Endpoint> fixedEndpoints(UUID any) {
        return List.of(
                new Endpoint("POST", "/api/auth/logout", null),
                new Endpoint("GET", "/api/auth/me", null),
                new Endpoint("GET", "/api/auth/devices", null),
                new Endpoint("DELETE", "/api/auth/devices/t-" + any, null),
                new Endpoint(
                        "POST",
                        "/api/auth/password",
                        "{\"currentPassword\":\"a-example-one\",\"newPassword\":\"another-example-one\"}"),
                new Endpoint("GET", "/api/households/current", null),
                new Endpoint(
                        "PUT",
                        "/api/households/current",
                        "{\"name\":\"Home\",\"baseCurrency\":\"GBP\"}"),
                new Endpoint("GET", "/api/households/current/members", null),
                new Endpoint("GET", "/api/households/current/devices", null),
                new Endpoint("DELETE", "/api/households/current/devices/t-" + any, null),
                new Endpoint(
                        "PATCH", "/api/households/current/members/" + any, "{\"role\":\"OWNER\"}"),
                new Endpoint(
                        "PATCH",
                        "/api/households/current/members/me",
                        "{\"displayCurrency\":\"EUR\"}"),
                new Endpoint("DELETE", "/api/households/current/members/" + any, null),
                new Endpoint(
                        "POST",
                        "/api/households/current/invitations",
                        "{\"email\":\"x@example.com\",\"role\":\"MEMBER\"}"),
                new Endpoint("DELETE", "/api/households/current/invitations/" + any, null),
                new Endpoint("GET", "/api/accounts", null),
                new Endpoint(
                        "POST",
                        "/api/accounts",
                        "{\"name\":\"Current\",\"type\":\"CHECKING\",\"currency\":\"GBP\","
                                + "\"openingBalance\":\"0\"}"),
                new Endpoint("GET", "/api/accounts/" + any, null),
                new Endpoint(
                        "PATCH", "/api/accounts/" + any, "{\"version\":0,\"name\":\"Renamed\"}"),
                new Endpoint("POST", "/api/accounts/" + any + "/archive", null),
                new Endpoint("POST", "/api/accounts/" + any + "/unarchive", null),
                new Endpoint("DELETE", "/api/accounts/" + any, null),
                new Endpoint("GET", "/api/categories", null),
                new Endpoint(
                        "POST", "/api/categories", "{\"name\":\"Bills\",\"kind\":\"EXPENSE\"}"),
                new Endpoint("GET", "/api/categories/" + any, null),
                new Endpoint(
                        "PATCH", "/api/categories/" + any, "{\"version\":0,\"name\":\"Renamed\"}"),
                new Endpoint("POST", "/api/categories/" + any + "/archive", null),
                new Endpoint("POST", "/api/categories/" + any + "/unarchive", null),
                new Endpoint("DELETE", "/api/categories/" + any, null),
                new Endpoint("GET", "/api/tags", null),
                new Endpoint("PATCH", "/api/tags/" + any, "{\"name\":\"Renamed\"}"),
                new Endpoint(
                        "POST", "/api/tags/" + any + "/merge", "{\"intoTagId\":\"" + any + "\"}"),
                new Endpoint("DELETE", "/api/tags/" + any, null),
                new Endpoint("GET", "/api/transactions", null),
                new Endpoint(
                        "POST",
                        "/api/transactions",
                        "{\"accountId\":\""
                                + any
                                + "\",\"date\":\"2026-11-20\","
                                + "\"amount\":\"-1.00\"}"),
                new Endpoint("GET", "/api/transactions/" + any, null),
                new Endpoint(
                        "PATCH",
                        "/api/transactions/" + any,
                        "{\"version\":0,\"amount\":\"-2.00\"}"),
                new Endpoint("DELETE", "/api/transactions/" + any, null),
                new Endpoint("GET", "/api/transactions/" + any + "/plan-candidates", null),
                new Endpoint(
                        "POST",
                        "/api/transactions/" + any + "/plan-link",
                        "{\"billId\":\"" + any + "\",\"dueDate\":\"2099-03-15\"}"),
                new Endpoint("DELETE", "/api/transactions/" + any + "/plan-link", null),
                new Endpoint(
                        "GET",
                        "/api/bills/" + any + "/occurrences/2099-03-15/transaction-candidates",
                        null),
                new Endpoint(
                        "GET",
                        "/api/income/" + any + "/paychecks/2099-03-15/deposit-candidates",
                        null),
                new Endpoint("GET", "/api/transactions/payee-suggestions?typed=te", null),
                new Endpoint("GET", "/api/envelopes?period=2026-08", null),
                new Endpoint("GET", "/api/envelopes/periods", null),
                new Endpoint(
                        "POST",
                        "/api/envelopes",
                        "{\"name\":\"Groceries\",\"period\":\"2026-08\",\"amount\":\"400\"}"),
                new Endpoint("GET", "/api/envelopes/" + any, null),
                new Endpoint(
                        "PATCH", "/api/envelopes/" + any, "{\"version\":0,\"name\":\"Renamed\"}"),
                new Endpoint("POST", "/api/envelopes/" + any + "/archive", null),
                new Endpoint("POST", "/api/envelopes/" + any + "/unarchive", null),
                new Endpoint("DELETE", "/api/envelopes/" + any, null),
                new Endpoint("GET", "/api/envelopes/" + any + "/entries", null),
                new Endpoint(
                        "POST", "/api/envelopes/" + any + "/entries", "{\"amount\":\"12.00\"}"),
                new Endpoint(
                        "PATCH",
                        "/api/envelopes/" + any + "/entries/" + any,
                        "{\"version\":0,\"amount\":\"13.00\"}"),
                new Endpoint("DELETE", "/api/envelopes/" + any + "/entries/" + any, null),
                new Endpoint("GET", "/api/bills?period=2099-03", null),
                new Endpoint(
                        "POST",
                        "/api/bills",
                        """
                        {"name":"Rent","expectedAmount":"1200.00",
                         "schedule":{"kind":"MONTHLY","dayOfMonth":15}}
                        """),
                new Endpoint("GET", "/api/bills/" + any + "?period=2099-03", null),
                new Endpoint("PATCH", "/api/bills/" + any, "{\"version\":0,\"name\":\"Renamed\"}"),
                new Endpoint("DELETE", "/api/bills/" + any, null),
                new Endpoint(
                        "PUT",
                        "/api/bills/" + any + "/occurrences/2099-03-15",
                        "{\"status\":\"PAID\"}"),
                new Endpoint("DELETE", "/api/bills/" + any + "/occurrences/2099-03-15", null),
                // The history of a bill's amount (ADR-0056).
                new Endpoint("GET", "/api/bills/" + any + "/terms", null),
                new Endpoint("DELETE", "/api/bills/" + any + "/terms/" + any, null),
                new Endpoint("GET", "/api/income?period=2099-03", null),
                new Endpoint(
                        "POST",
                        "/api/income",
                        """
                        {"name":"Salary","amount":"2400.00",
                         "schedule":{"kind":"MONTHLY","dayOfMonth":28}}
                        """),
                new Endpoint("GET", "/api/income/" + any + "?period=2099-03", null),
                new Endpoint("PATCH", "/api/income/" + any, "{\"version\":0,\"name\":\"Renamed\"}"),
                new Endpoint("DELETE", "/api/income/" + any, null),
                new Endpoint("GET", "/api/periods/2099-03/summary", null),
                // Over by and tips (#30, #31).
                new Endpoint("GET", "/api/periods/2099-03/advice", null),
                new Endpoint("POST", "/api/tips/dismissals", "{\"key\":\"card-spending:2099-03\"}"),
                // Card reminders (#23).
                new Endpoint("GET", "/api/card-reminders", null),
                new Endpoint(
                        "POST",
                        "/api/transfers",
                        """
                        {"fromAccountId":"%s","toAccountId":"%s","date":"2026-08-12",
                         "amount":"1.00"}
                        """
                                .formatted(any, any)),
                new Endpoint("GET", "/api/transfers/" + any, null),
                new Endpoint(
                        "PATCH", "/api/transfers/" + any, "{\"amount\":\"1.00\",\"version\":0}"),
                new Endpoint("DELETE", "/api/transfers/" + any, null),
                // ADR-0075: a member's own calendar link. Any role may use these, VIEWER included;
                // CalendarFeedIT proves that, and this proves nobody unauthenticated can.
                new Endpoint("GET", "/api/calendar-feeds", null),
                new Endpoint("POST", "/api/calendar-feeds", "{\"includeAmounts\":false}"),
                new Endpoint("DELETE", "/api/calendar-feeds/" + any, null),
                new Endpoint("GET", "/api/admin/instance", null),
                new Endpoint("GET", "/api/admin/settings", null),
                new Endpoint("PATCH", "/api/admin/settings", "{\"version\":0}"),
                new Endpoint("GET", "/api/admin/users", null),
                new Endpoint("GET", "/api/admin/time-zones", null),
                new Endpoint("GET", "/api/admin/health", null),
                new Endpoint(
                        "GET", "/api/reports/income-and-spending?from=2026-08&to=2026-08", null),
                new Endpoint(
                        "GET", "/api/reports/spending-by-category?from=2026-08&to=2026-08", null));
    }

    /**
     * Every bank-connection route (ADR-0066). The bodies are well-formed, so a 401 here is the
     * authentication check answering, not validation; {@code BankAccessIT} covers the roles.
     */
    private static List<Endpoint> bankEndpoints(UUID any) {
        String base = "/api/bank-connections";
        String token = "{\"setupToken\":\"aGVsbG8\"}";
        return List.of(
                new Endpoint("GET", base + "/status", null),
                new Endpoint("POST", base + "/acknowledgement", "{\"textVersion\":1}"),
                new Endpoint("GET", base, null),
                new Endpoint("POST", base, token),
                new Endpoint("PUT", base + "/" + any + "/credential", token),
                new Endpoint("POST", base + "/" + any + "/provider-accounts", "{}"),
                new Endpoint("POST", base + "/" + any + "/provider-accounts?refresh=true", "{}"),
                new Endpoint("PUT", base + "/" + any + "/links", "{\"links\":[]}"),
                new Endpoint("POST", base + "/" + any + "/sync", "{}"),
                new Endpoint("POST", base + "/" + any + "/resume", "{}"),
                new Endpoint("DELETE", base + "/" + any, null),
                new Endpoint("GET", "/api/bank-matches", null),
                new Endpoint(
                        "POST",
                        "/api/bank-matches/" + any + "/answer",
                        "{\"answer\":\"SKIP\",\"matchToken\":\"x\"}"),
                new Endpoint(
                        "PATCH", "/api/bank-account-links/" + any, "{\"syncFrom\":\"2026-01-01\"}"),
                new Endpoint("DELETE", "/api/bank-account-links/" + any, null),
                new Endpoint("DELETE", "/api/bank-account-links/" + any + "/unreadable-rows", null),
                new Endpoint("DELETE", "/api/bank-investment-links/" + any, null),
                new Endpoint("DELETE", "/api/bank-loan-links/" + any, null),
                // Why a linked account's balance differs from the bank's (#166).
                new Endpoint("GET", "/api/accounts/" + any + "/bank-gap", null),
                new Endpoint("GET", "/api/admin/bank-connections/events", null));
    }

    /** The seven exceptions, listed here so that an eighth cannot appear unnoticed. */
    static List<Endpoint> publicEndpoints() {
        return List.of(
                new Endpoint("GET", "/api/setup/status", null),
                // ADR-0042: the phone identifies the server before it sends a password.
                new Endpoint("GET", "/api/meta", null),
                new Endpoint("POST", "/api/setup/first-user", "{}"),
                new Endpoint("POST", "/api/auth/login", "{}"),
                new Endpoint("POST", "/api/auth/token", "{}"),
                new Endpoint("POST", "/api/invitations/nothing/accept", "{}"),
                // ADR-0075: a calendar app fetching a private link. Its refusal is a 404.
                new Endpoint("GET", "/cal/" + "A".repeat(43) + ".ics", null));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("protectedEndpoints")
    void answers401ToAnUnauthenticatedBrowser(Endpoint endpoint) {
        seedHousehold();

        // A browser that has a CSRF token but no session: the request reaches the authorization
        // check rather than being turned away earlier for a different reason.
        ApiResponse response = endpoint.callWith(browser());

        assertThat(response.status()).isEqualTo(401);
        assertThat(response.stringField("code")).isEqualTo("not-authenticated");
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("protectedEndpoints")
    void answers401ToAnUnknownBearerToken(Endpoint endpoint) {
        seedHousehold();

        ApiResponse response =
                endpoint.callWith(anonymous().withBearerToken("not-a-token-anybody-issued"));

        assertThat(response.status()).isEqualTo(401);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("publicEndpoints")
    void doesNotDemandAuthenticationOnThePublicRoutes(Endpoint endpoint) {
        ApiResponse response = endpoint.callWith(browser());

        assertThat(response.status())
                .as("a public route may refuse the request, but never for want of credentials")
                .isNotIn(401, 403);
    }

    // ------------------------------------------------------------------------------- roles

    /**
     * Every endpoint that changes household state and is an <b>owner's alone</b>.
     *
     * <p>Account writes are deliberately not here: a {@code MEMBER} may create, edit, archive and
     * delete an account (docs/features/accounts.md), so they would fail the member test below. The
     * {@code VIEWER} half of the matrix for accounts, and the {@code MEMBER}-is-allowed half, are
     * in {@code AccountIT}, parameterized over the same list of routes.
     */
    static List<Endpoint> householdWrites() {
        UUID any = UUID.fromString("00000000-0000-4000-8000-00000000f00d");
        return List.of(
                new Endpoint(
                        "PUT",
                        "/api/households/current",
                        "{\"name\":\"Renamed\",\"baseCurrency\":\"EUR\"}"),
                new Endpoint(
                        "PATCH",
                        "/api/households/current/members/{member}",
                        "{\"role\":\"OWNER\"}"),
                new Endpoint("DELETE", "/api/households/current/members/{member}", null),
                new Endpoint(
                        "POST",
                        "/api/households/current/invitations",
                        "{\"email\":\"x@example.com\",\"role\":\"MEMBER\"}"),
                new Endpoint("DELETE", "/api/households/current/invitations/" + any, null),
                new Endpoint("DELETE", "/api/households/current/devices/t-" + any, null));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("householdWrites")
    void answers403ToAViewerOnEveryWrite(Endpoint endpoint) {
        Household household = seedHousehold();

        ApiResponse response = call(household.viewer(), endpoint);

        assertThat(response.status()).isEqualTo(403);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("householdWrites")
    void answers403ToAMemberOnEveryOwnerOnlyEndpoint(Endpoint endpoint) {
        Household household = seedHousehold();

        ApiResponse response = call(household.member(), endpoint);

        assertThat(response.status()).as("every one of these is an owner's to do").isEqualTo(403);
        assertThat(response.stringField("code")).isIn("owner-only", "read-only-role");
    }

    @Test
    void letsAViewerReadTheHouseholdAndItsMembers() {
        Household household = seedHousehold();

        assertThat(household.viewer().get("/api/households/current").status()).isEqualTo(200);
        assertThat(household.viewer().get("/api/households/current/members").status())
                .isEqualTo(200);
    }

    @Test
    void letsAViewerChangeTheirOwnDisplayPreferences() {
        // Self-scoped and display-only (ADR-0022, ADR-0023): it changes what this member sees and
        // never what is recorded, so it is not one of the writes a VIEWER is refused.
        Household household = seedHousehold();

        ApiResponse response =
                household
                        .viewer()
                        .patch(
                                "/api/households/current/members/me",
                                "{\"displayCurrency\":\"EUR\",\"locale\":\"cy-GB\"}");

        assertThat(response.status()).isEqualTo(200);
        assertThat(response.stringField("displayCurrency")).isEqualTo("EUR");
    }

    @Test
    void refusesAnOwnerChangingTheirOwnRole() {
        Household household = seedHousehold();

        ApiResponse response =
                household
                        .owner()
                        .patch(
                                "/api/households/current/members/" + membershipIdOf(OWNER_EMAIL),
                                "{\"role\":\"MEMBER\"}");

        assertThat(response.status()).isEqualTo(403);
        assertThat(response.stringField("code")).isEqualTo("own-role-unchangeable");
        assertThat(roleOf(OWNER_EMAIL)).isEqualTo("OWNER");
    }

    @Test
    void refusesAMemberPromotingThemselves() {
        Household household = seedHousehold();

        ApiResponse response =
                household
                        .member()
                        .patch(
                                "/api/households/current/members/" + membershipIdOf(MEMBER_EMAIL),
                                "{\"role\":\"OWNER\"}");

        assertThat(response.status()).isEqualTo(403);
        assertThat(roleOf(MEMBER_EMAIL)).isEqualTo("MEMBER");
    }

    @Test
    void letsAnOwnerChangeSomebodyElsesRole() {
        Household household = seedHousehold();

        ApiResponse response =
                household
                        .owner()
                        .patch(
                                "/api/households/current/members/" + membershipIdOf(VIEWER_EMAIL),
                                "{\"role\":\"MEMBER\"}");

        assertThat(response.status()).isEqualTo(200);
        assertThat(roleOf(VIEWER_EMAIL)).isEqualTo("MEMBER");
    }

    @Test
    void answers404ForAMembershipThatDoesNotExist() {
        Household household = seedHousehold();

        ApiResponse response =
                household
                        .owner()
                        .patch(
                                "/api/households/current/members/"
                                        + UUID.fromString("00000000-0000-4000-8000-00000000dead"),
                                "{\"role\":\"MEMBER\"}");

        assertThat(response.status()).isEqualTo(404);
    }

    // ------------------------------------------------------- a signed-in user with no household

    @Test
    void answers403NotACrashForASignedInUserWithNoMembership() {
        ApiClient outsider = signInWithoutAMembership();

        ApiResponse response = outsider.get("/api/households/current");

        assertThat(response.status()).isEqualTo(403);
        assertThat(response.stringField("code")).isEqualTo("not-a-member");
    }

    @Test
    void signsInAUserWithNoMembershipToAnEmptyStateRatherThanAnError() {
        ApiClient outsider = signInWithoutAMembership();

        ApiResponse response = outsider.get("/api/auth/me");

        assertThat(response.status()).isEqualTo(200);
        assertThat(response.body()).contains("\"household\":null");
    }

    /** Invited, joined, removed — and still a user, which is the state ADR-0017 describes. */
    private ApiClient signInWithoutAMembership() {
        Household household = seedHousehold();
        acceptInvitation(
                invite(household.owner(), OUTSIDER_EMAIL, "MEMBER"),
                "Edsger",
                "edsger-example-passphrase");
        household
                .owner()
                .delete("/api/households/current/members/" + membershipIdOf(OUTSIDER_EMAIL));
        return signIn(OUTSIDER_EMAIL, "edsger-example-passphrase");
    }

    private String roleOf(String email) {
        return jdbc.queryForObject(
                """
                SELECT m.role FROM household_members m JOIN users u ON u.id = m.user_id
                 WHERE u.email = CAST(? AS citext)
                """,
                String.class,
                email);
    }

    /** One call, so the lists above read as a table rather than as five overloads. */
    /**
     * Resolves {@code {member}} to a membership that really exists, so a refusal is a refusal
     * rather than a 404 for an id that was never there — the two are different answers to different
     * questions, and only one of them is what these tests are about.
     */
    private ApiResponse call(ApiClient client, Endpoint endpoint) {
        String path = endpoint.path().replace("{member}", membershipIdOf(OWNER_EMAIL).toString());
        return client.send(endpoint.method(), path, endpoint.body());
    }

    record Endpoint(String method, String path, String body) {

        ApiResponse callWith(ApiClient client) {
            return client.send(method, path, body);
        }

        @Override
        public String toString() {
            return method + " " + path;
        }
    }
}
