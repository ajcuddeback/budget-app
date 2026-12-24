package com.budgetowl.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * "Looks like a bill" over real HTTP (#98, docs/features/bills-and-income.md): worked out from the
 * household's own rows, never creating anything, and every answer remembered.
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class BillSuggestionIT extends ApiTestBase {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private static final LocalDate TODAY = LocalDate.now(ZoneOffset.UTC);

    static List<AuthorizationIT.Endpoint> everyRoute() {
        UUID any = UUID.fromString("00000000-0000-4000-8000-00000000f00d");
        return List.of(
                new AuthorizationIT.Endpoint("GET", "/api/bill-suggestions", null),
                new AuthorizationIT.Endpoint(
                        "POST",
                        "/api/bill-suggestions/dismissals",
                        "{\"payeeId\":\"" + any + "\"}"),
                new AuthorizationIT.Endpoint(
                        "DELETE", "/api/bill-suggestions/dismissals/" + any, null),
                new AuthorizationIT.Endpoint(
                        "POST",
                        "/api/bill-suggestions/links",
                        "{\"payeeId\":\""
                                + any
                                + "\",\"accountId\":\""
                                + any
                                + "\",\"billId\":\""
                                + any
                                + "\"}"));
    }

    static List<AuthorizationIT.Endpoint> writes() {
        return everyRoute().stream().filter(route -> !route.method().equals("GET")).toList();
    }

    private void charge(
            ApiClient client, UUID account, LocalDate date, String amount, String payee) {
        ApiResponse created =
                client.post(
                        "/api/transactions",
                        "{\"accountId\":\""
                                + account
                                + "\",\"date\":\""
                                + date
                                + "\",\"amount\":\""
                                + amount
                                + "\",\"payeeName\":\""
                                + payee
                                + "\"}");
        assertThat(created.status()).as(created.body()).isEqualTo(201);
    }

    private JsonNode suggestions(ApiClient client) {
        ApiResponse listed = client.get("/api/bill-suggestions?today=" + TODAY);
        assertThat(listed.status()).as(listed.body()).isEqualTo(200);
        return JSON.readTree(listed.body()).get("content");
    }

    private UUID threeMonthsOf(Household household, String payee) {
        UUID account = createAccount(household.owner(), "Current", "2211");
        for (int back = 2; back >= 0; back--) {
            charge(household.owner(), account, TODAY.minusMonths(back), "-15.49", payee);
        }
        return account;
    }

    @Test
    void three_monthly_charges_are_offered_as_a_bill_with_everything_filled_in() {
        Household household = seedHousehold();
        UUID account = threeMonthsOf(household, "NETFLIX.COM");
        long bills = jdbc.queryForObject("SELECT count(*) FROM bills", Long.class);

        JsonNode found = suggestions(household.viewer());

        assertThat(found).hasSize(1);
        JsonNode suggestion = found.get(0);
        assertThat(suggestion.get("payeeName").asString()).isEqualTo("NETFLIX.COM");
        assertThat(suggestion.get("accountId").asString()).isEqualTo(account.toString());
        assertThat(suggestion.get("amount").asString()).isEqualTo("15.4900");
        assertThat(suggestion.get("cadence").asString()).isEqualTo("MONTHLY");
        assertThat(suggestion.get("occurrences").asInt()).isEqualTo(3);
        assertThat(suggestion.get("nextDate").asString()).isEqualTo(TODAY.plusMonths(1).toString());
        assertThat(suggestion.get("schedule").get("kind").asString()).isEqualTo("MONTHLY");
        assertThat(suggestion.get("schedule").get("dayOfMonth").asInt())
                .isEqualTo(TODAY.getDayOfMonth());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM bills", Long.class))
                .as("never auto-created")
                .isEqualTo(bills);
    }

    @Test
    void not_a_bill_is_remembered_for_the_payee_and_can_be_taken_back() {
        Household household = seedHousehold();
        threeMonthsOf(household, "GYM CLUB");
        String payee = suggestions(household.owner()).get(0).get("payeeId").asString();

        ApiResponse dismissed =
                household
                        .member()
                        .post(
                                "/api/bill-suggestions/dismissals",
                                "{\"payeeId\":\"" + payee + "\"}");

        assertThat(dismissed.status()).isEqualTo(204);
        assertThat(suggestions(household.owner())).isEmpty();
        assertThat(
                        household
                                .member()
                                .post(
                                        "/api/bill-suggestions/dismissals",
                                        "{\"payeeId\":\"" + payee + "\"}")
                                .status())
                .as("answering twice changes nothing")
                .isEqualTo(204);

        assertThat(household.owner().delete("/api/bill-suggestions/dismissals/" + payee).status())
                .isEqualTo(204);
        assertThat(suggestions(household.owner())).hasSize(1);
    }

    @Test
    void already_have_it_links_the_payee_to_the_bill_and_it_is_no_longer_offered() {
        Household household = seedHousehold();
        UUID account = threeMonthsOf(household, "COMCAST");
        ApiResponse bill =
                household
                        .owner()
                        .post(
                                "/api/bills",
                                "{\"name\":\"Internet\",\"expectedAmount\":\"15.49\","
                                        + "\"schedule\":{\"kind\":\"MONTHLY\",\"dayOfMonth\":3}}");
        assertThat(bill.status()).as(bill.body()).isEqualTo(201);
        String payee = suggestions(household.owner()).get(0).get("payeeId").asString();

        ApiResponse linked =
                household
                        .owner()
                        .post(
                                "/api/bill-suggestions/links",
                                "{\"payeeId\":\""
                                        + payee
                                        + "\",\"accountId\":\""
                                        + account
                                        + "\",\"billId\":\""
                                        + bill.stringField("id")
                                        + "\"}");

        assertThat(linked.status()).as(linked.body()).isEqualTo(204);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM charge_rules", Long.class))
                .isEqualTo(1);
        assertThat(suggestions(household.owner())).isEmpty();
    }

    @Test
    void a_bill_named_like_the_payee_already_covers_it() {
        Household household = seedHousehold();
        threeMonthsOf(household, "Spotify");
        household
                .owner()
                .post(
                        "/api/bills",
                        "{\"name\":\"spotify\",\"expectedAmount\":\"15.49\","
                                + "\"schedule\":{\"kind\":\"MONTHLY\",\"dayOfMonth\":3}}");

        assertThat(suggestions(household.owner())).isEmpty();
    }

    @Test
    void irregular_charges_and_money_in_are_not_offered() {
        Household household = seedHousehold();
        UUID account = createAccount(household.owner(), "Current", "2211");
        charge(household.owner(), account, TODAY.minusDays(45), "-40.00", "CORNER SHOP");
        charge(household.owner(), account, TODAY.minusDays(20), "-40.00", "CORNER SHOP");
        charge(household.owner(), account, TODAY.minusDays(2), "-40.00", "CORNER SHOP");
        for (int back = 2; back >= 0; back--) {
            charge(household.owner(), account, TODAY.minusMonths(back), "2400.00", "ACME PAYROLL");
        }

        assertThat(suggestions(household.owner())).isEmpty();
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("writes")
    void a_viewer_may_answer_nothing(AuthorizationIT.Endpoint endpoint) {
        Household household = seedHousehold();

        ApiResponse response = endpoint.callWith(household.viewer());

        assertThat(response.status()).isEqualTo(403);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("writes")
    void a_write_without_a_csrf_token_is_refused_on_the_cookie_transport(
            AuthorizationIT.Endpoint endpoint) {
        seedHousehold();

        ApiResponse refused =
                endpoint.callWith(signIn(OWNER_EMAIL, OWNER_SECRET).withoutCsrfToken());

        assertThat(refused.status()).isEqualTo(403);
        assertThat(refused.stringField("code")).isEqualTo("csrf-token-required");
    }

    @Test
    void the_bearer_transport_authorizes_identically() {
        Household household = seedHousehold();
        threeMonthsOf(household, "NETFLIX.COM");
        ApiClient phone = mobile(OWNER_EMAIL, OWNER_SECRET, "Ada's phone");
        ApiClient viewersPhone = mobile(VIEWER_EMAIL, VIEWER_SECRET, "Alan's phone");
        String payee = suggestions(viewersPhone).get(0).get("payeeId").asString();
        String body = "{\"payeeId\":\"" + payee + "\"}";

        assertThat(viewersPhone.post("/api/bill-suggestions/dismissals", body).status())
                .as("neither transport may skip a check the other applies (ADR-0018)")
                .isEqualTo(403);
        assertThat(phone.post("/api/bill-suggestions/dismissals", body).status())
                .as("CSRF does not apply to a bearer request")
                .isEqualTo(204);
        assertThat(suggestions(phone)).isEmpty();
    }

    @Test
    void another_households_payee_account_or_bill_is_not_found() {
        Household household = seedHousehold();
        UUID unknown = UUID.randomUUID();

        assertThat(
                        household
                                .owner()
                                .post(
                                        "/api/bill-suggestions/dismissals",
                                        "{\"payeeId\":\"" + unknown + "\"}")
                                .status())
                .isEqualTo(404);
        assertThat(
                        household
                                .owner()
                                .post(
                                        "/api/bill-suggestions/links",
                                        "{\"payeeId\":\""
                                                + unknown
                                                + "\",\"accountId\":\""
                                                + unknown
                                                + "\",\"billId\":\""
                                                + unknown
                                                + "\"}")
                                .status())
                .isEqualTo(404);
    }
}
