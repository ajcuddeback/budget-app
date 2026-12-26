package com.budgetowl.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerExecutionChain;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;
import org.springframework.web.util.ServletRequestPathUtils;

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
        // Each feature's own list joins this sweep, so a route added there is swept here too
        // (slice-11 and slice-12 security audits). Every placeholder — {id}, {account}, {batch},
        // {entry}, ... — becomes the same unknown id: a 401 must come before any of them is looked
        // at. The check-in's {week} is a week rather than an id; any week will do.
        Stream<Endpoint> features =
                Stream.of(
                                AccountIT.everyRoute(),
                                AdminIT.everyRoute(),
                                AssetIT.everyRoute(),
                                AssetValueEntryIT.everyRoute(),
                                BillIT.everyRoute(),
                                CategoryIT.everyRoute(),
                                DebtIT.everyRoute(),
                                EnvelopeIT.everyRoute(),
                                GoalIT.everyRoute(),
                                IncomeIT.everyRoute(),
                                InvestmentIT.everyRoute(),
                                MetalEntryIT.everyRoute(),
                                TransactionIT.everyRoute(),
                                TransferIT.everyRoute(),
                                ImportAuthorizationIT.everyRoute().stream()
                                        .map(
                                                r ->
                                                        new Endpoint(
                                                                r.method(),
                                                                r.path(),
                                                                r.bodyTemplate()))
                                        .toList(),
                                CheckInIT.everyRoute().stream()
                                        .map(
                                                r ->
                                                        new Endpoint(
                                                                r.method(),
                                                                r.path()
                                                                        .replace(
                                                                                "{week}",
                                                                                "2026-W34"),
                                                                r.body()))
                                        .toList(),
                                // Rules (#97) and "Looks like a bill" (#98).
                                RuleIT.everyRoute(),
                                BillSuggestionIT.everyRoute(),
                                // Bank connections, and why a balance differs (#158, #159, #166).
                                bankEndpoints(any),
                                // Matched bank rows (ADR-0082), the list BankPairIT and
                                // BankAccessIT read too.
                                BankPairRoutes.everyRoute(any, any).stream()
                                        .map(
                                                route ->
                                                        new Endpoint(
                                                                route.method(),
                                                                route.path(),
                                                                route.body()))
                                        .toList(),
                                // The planner's scenarios, months included (#84, #86, #91).
                                PlannerAuthorizationIT.everyRoute(),
                                // Money moved to and from an investment (#161).
                                InvestmentMoveIT.everyRoute(),
                                // Statement names and the bill-match inbox (#163).
                                BillStatementNameIT.everyRoute())
                        .flatMap(List::stream)
                        .map(endpoint -> endpoint.withEveryPlaceholderAs(any));
        // One entry per route: a feature's list and the fixed list below may both name one.
        Map<String, Endpoint> byRoute = new LinkedHashMap<>();
        Stream.concat(fixedEndpoints(any).stream(), features)
                .forEach(endpoint -> byRoute.putIfAbsent(endpoint.toString(), endpoint));
        return List.copyOf(byRoute.values());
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
                        "GET", "/api/reports/spending-by-category?from=2026-08&to=2026-08", null),
                // Found missing by listsEveryControllerEndpoint, 2026-12-24: sixty-two endpoints
                // added since slice 15 had their own feature tests but were never in this sweep.
                // Cards: payments, charges, usage and cash back (#64, #66, #148).
                new Endpoint("GET", "/api/accounts/" + any + "/card", null),
                new Endpoint(
                        "POST",
                        "/api/accounts/" + any + "/card-payments",
                        """
                        {"fromAccountId":"%s","amount":"10.00","date":"2026-08-12","itemIds":[]}
                        """
                                .formatted(any)),
                new Endpoint(
                        "POST",
                        "/api/card-payments",
                        """
                        {"fromAccountId":"%s","date":"2026-08-12",
                         "cards":[{"accountId":"%s","amount":"10.00"}]}
                        """
                                .formatted(any, any)),
                // A card payment toward the month's planned extra (#172): Needs you's answer, and
                // Stop counting this.
                new Endpoint(
                        "POST",
                        "/api/card-payments/" + any + "/count-extra",
                        "{\"count\":true,\"plannedExtraId\":\"%s\",\"amount\":\"10.00\"}"
                                .formatted(any)),
                new Endpoint("DELETE", "/api/card-payments/" + any + "/count-extra", null),
                // "Was your payment on the 3rd the 19th's?" (#176): Yes, No, and Yes's undo.
                new Endpoint(
                        "POST",
                        "/api/bill-matches/claims/" + any + "/yes",
                        "{\"paymentId\":\"%s\"}".formatted(any)),
                new Endpoint("POST", "/api/bill-matches/claims/" + any + "/no", "{}"),
                new Endpoint("DELETE", "/api/debts/" + any + "/payments/" + any + "/claim", null),
                // "Your bank paid ... Record it on {debt}?" (the review of 993b8a2f): Yes and No.
                new Endpoint("POST", "/api/bill-matches/held/" + any + "/record", "{}"),
                new Endpoint("POST", "/api/bill-matches/held/" + any + "/leave", "{}"),
                // "Was this a payment to {card}?" (#176, G11): Yes through Pay a card, and No.
                new Endpoint(
                        "POST",
                        "/api/card-payments/from-row/" + any,
                        "{\"cardId\":\"%s\"}".formatted(any)),
                new Endpoint(
                        "POST", "/api/card-payments/from-row/" + any + "/not-a-card-payment", "{}"),
                new Endpoint(
                        "POST",
                        "/api/accounts/" + any + "/card-charges",
                        "{\"kind\":\"INTEREST\",\"amount\":\"4.20\",\"date\":\"2026-08-12\"}"),
                new Endpoint("GET", "/api/card-usage", null),
                new Endpoint(
                        "PUT",
                        "/api/card-usage/thresholds",
                        """
                        {"warningsOn":true,"notePercent":30,"warningPercent":50,"highPercent":90}
                        """),
                new Endpoint("GET", "/api/accounts/" + any + "/cash-back", null),
                new Endpoint(
                        "POST",
                        "/api/accounts/" + any + "/cash-back",
                        "{\"amount\":\"12.50\",\"date\":\"2026-08-12\"}"),
                new Endpoint("DELETE", "/api/accounts/" + any + "/cash-back/" + any, null),
                new Endpoint(
                        "PUT", "/api/accounts/" + any + "/cash-back-rate", "{\"rate\":\"1.5\"}"),
                new Endpoint("GET", "/api/reports/cash-back?from=2026-08&to=2026-08", null),
                // Balance corrections (ADR-0065).
                new Endpoint(
                        "POST",
                        "/api/accounts/" + any + "/balance-corrections/preview",
                        "{\"statedBalance\":\"150.00\"}"),
                new Endpoint(
                        "POST",
                        "/api/accounts/" + any + "/balance-corrections",
                        "{\"statedBalance\":\"150.00\"}"),
                new Endpoint("GET", "/api/transactions/duplicates", null),
                new Endpoint("GET", "/api/plan-candidates", null),
                // The debt plan: a card added to it, old statements, planned extras, its history.
                new Endpoint(
                        "POST",
                        "/api/accounts/" + any + "/debt",
                        "{\"minimumPayment\":\"25.00\",\"apr\":\"19.9\"}"),
                new Endpoint("GET", "/api/debts/" + any + "/balances", null),
                new Endpoint(
                        "POST",
                        "/api/debts/" + any + "/past-balances",
                        "{\"balance\":\"900.00\",\"date\":\"2026-01-31\"}"),
                new Endpoint("DELETE", "/api/debts/" + any + "/past-balances/" + any, null),
                new Endpoint("GET", "/api/debt-plan/planned-extras", null),
                new Endpoint("GET", "/api/debt-plan/planned-extras/limits?month=2099-03", null),
                new Endpoint(
                        "POST",
                        "/api/debt-plan/planned-extras",
                        "{\"month\":\"2099-03\",\"amount\":\"50.00\"}"),
                new Endpoint(
                        "PATCH",
                        "/api/debt-plan/planned-extras/" + any,
                        "{\"amount\":\"60.00\",\"version\":0}"),
                new Endpoint("DELETE", "/api/debt-plan/planned-extras/" + any, null),
                new Endpoint("GET", "/api/debt-plan/history", null),
                new Endpoint("GET", "/api/net-worth/history", null),
                // Assets: a sale and its undo, and pricing a metal's opening entry (#103).
                new Endpoint(
                        "POST",
                        "/api/assets/" + any + "/sale",
                        "{\"date\":\"2026-08-12\",\"amount\":\"100.00\"}"),
                new Endpoint("DELETE", "/api/assets/" + any + "/sale", null),
                new Endpoint(
                        "PATCH",
                        "/api/assets/" + any + "/metal-entries/" + any,
                        "{\"amount\":\"100.00\"}"),
                new Endpoint("GET", "/api/security-prices", null),
                // The planner (#21).
                new Endpoint("GET", "/api/scenarios", null),
                new Endpoint("POST", "/api/scenarios", "{\"name\":\"Move house\"}"),
                new Endpoint("GET", "/api/scenarios/" + any, null),
                new Endpoint(
                        "PATCH", "/api/scenarios/" + any, "{\"name\":\"Renamed\",\"version\":0}"),
                new Endpoint("DELETE", "/api/scenarios/" + any, null),
                new Endpoint(
                        "POST",
                        "/api/scenarios/" + any + "/changes",
                        "{\"kind\":\"REMOVE\",\"targetType\":\"BILL\",\"targetId\":\""
                                + any
                                + "\",\"payload\":{}}"),
                new Endpoint(
                        "PATCH", "/api/scenarios/" + any + "/changes/" + any, "{\"payload\":{}}"),
                new Endpoint("DELETE", "/api/scenarios/" + any + "/changes/" + any, null),
                new Endpoint("POST", "/api/scenarios/" + any + "/changes/" + any + "/apply", "{}"),
                new Endpoint("GET", "/api/scenarios/" + any + "/comparison", null),
                // Bank connections (ADR-0066): an owner's to set up, a writer's to sync and answer.
                new Endpoint("GET", "/api/bank-connections", null),
                new Endpoint("GET", "/api/bank-connections/status", null),
                new Endpoint(
                        "POST", "/api/bank-connections/acknowledgement", "{\"textVersion\":1}"),
                new Endpoint(
                        "POST",
                        "/api/bank-connections",
                        "{\"setupToken\":\"aHR0cHM6Ly9iYW5rLmV4YW1wbGUuY29tL2NsYWlt\"}"),
                new Endpoint(
                        "PUT",
                        "/api/bank-connections/" + any + "/credential",
                        "{\"setupToken\":\"aHR0cHM6Ly9iYW5rLmV4YW1wbGUuY29tL2NsYWlt\"}"),
                new Endpoint("POST", "/api/bank-connections/" + any + "/provider-accounts", "{}"),
                new Endpoint("PUT", "/api/bank-connections/" + any + "/links", "{\"links\":[]}"),
                new Endpoint("POST", "/api/bank-connections/" + any + "/sync", "{}"),
                new Endpoint("POST", "/api/bank-connections/" + any + "/resume", "{}"),
                new Endpoint("DELETE", "/api/bank-connections/" + any, null),
                new Endpoint(
                        "PATCH", "/api/bank-account-links/" + any, "{\"syncFrom\":\"2026-01-01\"}"),
                new Endpoint("DELETE", "/api/bank-account-links/" + any, null),
                new Endpoint("DELETE", "/api/bank-account-links/" + any + "/unreadable-rows", null),
                new Endpoint("DELETE", "/api/bank-investment-links/" + any, null),
                new Endpoint("GET", "/api/bank-matches", null),
                new Endpoint(
                        "POST",
                        "/api/bank-matches/" + any + "/answer",
                        "{\"answer\":\"SKIP\",\"matchToken\":\"x\"}"),
                new Endpoint(
                        "POST",
                        "/api/bank-candidates",
                        "{\"legs\":[{\"accountId\":\""
                                + any
                                + "\",\"amount\":\"-10.00\",\"date\":\"2026-08-12\"}]}"),
                new Endpoint("GET", "/api/admin/bank-connections/events", null),
                // What's new.
                new Endpoint("GET", "/api/release-notes", null),
                // Found missing by listsEveryControllerEndpoint after merging 0.7.0.
                // Notifications (ADR-0074): the caller's own settings, any role, VIEWER included.
                new Endpoint("GET", "/api/notification-settings", null),
                new Endpoint(
                        "PATCH", "/api/notification-settings", "{\"billsDue\":true,\"version\":0}"),
                new Endpoint(
                        "PUT",
                        "/api/notification-settings/destination",
                        "{\"kind\":\"WEBHOOK\",\"webhookUrl\":\"https://hooks.example.com/x\"}"),
                new Endpoint("DELETE", "/api/notification-settings/destination", null),
                new Endpoint("POST", "/api/notification-settings/test", null),
                // Home and vehicle value (#150, #151): the index any member reads, a vehicle's
                // details, and the VIN lookup a writer may make while the administrator has it on.
                new Endpoint("GET", "/api/house-price-index", null),
                new Endpoint(
                        "PUT",
                        "/api/assets/" + any + "/vehicle",
                        "{\"make\":\"Honda\",\"version\":0}"),
                new Endpoint("GET", "/api/vin-lookup", null),
                new Endpoint("POST", "/api/vin-lookup", "{\"vin\":\"19XFC1F35ME000000\"}"));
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

    @Autowired
    @Qualifier("requestMappingHandlerMapping")
    private RequestMappingHandlerMapping routes;

    /**
     * Every route the running application maps, not the list above: the legacy app's {@code GET
     * /api/user} handed every user in the database to anybody (docs/domain/legacy-app.md, defect
     * 2), and it was an endpoint nobody had added to any list. A route added without being added to
     * {@link #protectedEndpoints()} is exactly that endpoint; this finds it anyway.
     */
    @Test
    void answers401ToAnUnauthenticatedCallerOnEveryRouteTheApplicationMaps() {
        seedHousehold();
        UUID any = UUID.fromString("00000000-0000-4000-8000-00000000f00d");
        List<String> answered = new ArrayList<>();

        for (RequestMappingInfo info : routes.getHandlerMethods().keySet()) {
            Set<RequestMethod> methods = info.getMethodsCondition().getMethods();
            for (String pattern : info.getPathPatternsCondition().getPatternValues()) {
                for (RequestMethod method :
                        methods.isEmpty() ? Set.of(RequestMethod.GET) : methods) {
                    String path = pattern.replaceAll("\\{[^}]+\\}", any.toString());
                    if (!path.startsWith("/api/") || isPublic(method.name(), pattern)) {
                        continue;
                    }
                    String body =
                            method == RequestMethod.GET || method == RequestMethod.DELETE
                                    ? null
                                    : "{}";
                    int status = browser().send(method.name(), path, body).status();
                    if (status != 401) {
                        answered.add(method + " " + pattern + " -> " + status);
                    }
                }
            }
        }

        assertThat(routes.getHandlerMethods()).hasSizeGreaterThan(100);
        assertThat(answered).as("routes that did not answer 401 without credentials").isEmpty();
    }

    /** Whether a mapped route is one of {@link #publicEndpoints()}, the reviewed exceptions. */
    private static boolean isPublic(String method, String pattern) {
        String regex = pattern.replaceAll("\\{[^}]+\\}", "[^/]+");
        return publicEndpoints().stream()
                .anyMatch(e -> e.method().equals(method) && e.path().matches(regex));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("publicEndpoints")
    void doesNotDemandAuthenticationOnThePublicRoutes(Endpoint endpoint) {
        ApiResponse response = endpoint.callWith(browser());

        assertThat(response.status())
                .as("a public route may refuse the request, but never for want of credentials")
                .isNotIn(401, 403);
    }

    // ----------------------------------------------------------------------- completeness

    /**
     * Fails naming any controller endpoint that no list above reaches, so a new endpoint cannot
     * ship without the 401 sweep, whichever feature's IT forgot to list it. The lists say what is
     * tested; the application's own handler mapping says what exists.
     */
    @Test
    void listsEveryControllerEndpoint() {
        Set<Method> reached =
                Stream.concat(protectedEndpoints().stream(), publicEndpoints().stream())
                        .flatMap(this::handlersOf)
                        .collect(Collectors.toSet());

        List<String> unlisted =
                ourHandlers().entrySet().stream()
                        .filter(handler -> !reached.contains(handler.getValue().getMethod()))
                        .map(handler -> handler.getKey().toString())
                        .sorted()
                        .toList();

        assertThat(unlisted)
                .as("endpoints missing from AuthorizationIT's lists (or a feature's everyRoute())")
                .isEmpty();
    }

    /**
     * The other half: a listed endpoint that no controller serves is a typo, and a typo still
     * answers {@code 401} — every {@code /api} path does — so without this the sweep would pass
     * while testing nothing.
     */
    @Test
    void everyListedEndpointReachesAController() {
        List<String> unreachable =
                Stream.concat(protectedEndpoints().stream(), publicEndpoints().stream())
                        .filter(endpoint -> handlersOf(endpoint).findAny().isEmpty())
                        .map(Endpoint::toString)
                        .toList();

        assertThat(unreachable).as("listed endpoints no controller serves").isEmpty();
    }

    private Map<RequestMappingInfo, HandlerMethod> ourHandlers() {
        return routes.getHandlerMethods().entrySet().stream()
                .filter(
                        handler ->
                                handler.getValue()
                                        .getBeanType()
                                        .getPackageName()
                                        .startsWith("com.budgetowl"))
                .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
    }

    /**
     * The controller methods Spring MVC would dispatch this endpoint to. A report's JSON and CSV
     * forms are two handlers on one path, told apart by {@code Accept} alone; authentication is
     * decided in the filter chain by path, before either is chosen, so one listed path covers both.
     */
    private Stream<Method> handlersOf(Endpoint endpoint) {
        return Stream.of(MediaType.APPLICATION_JSON_VALUE, "text/csv")
                .flatMap(accept -> handlerOf(endpoint, accept).stream())
                .distinct();
    }

    private Optional<Method> handlerOf(Endpoint endpoint, String accept) {
        String[] pathAndQuery = endpoint.path().split("\\?", 2);
        MockHttpServletRequest request =
                new MockHttpServletRequest(endpoint.method(), pathAndQuery[0]);
        request.addHeader(HttpHeaders.ACCEPT, accept);
        if (pathAndQuery.length == 2) {
            request.setQueryString(pathAndQuery[1]);
            for (String pair : pathAndQuery[1].split("&")) {
                String[] keyAndValue = pair.split("=", 2);
                request.addParameter(keyAndValue[0], keyAndValue.length == 2 ? keyAndValue[1] : "");
            }
        }
        if (endpoint.body() != null) {
            request.setContentType(MediaType.APPLICATION_JSON_VALUE);
        }
        ServletRequestPathUtils.parseAndCache(request);
        try {
            HandlerExecutionChain chain = routes.getHandler(request);
            return chain != null && chain.getHandler() instanceof HandlerMethod handler
                    ? Optional.of(handler.getMethod())
                    : Optional.empty();
        } catch (Exception noHandlerForThisAccept) {
            return Optional.empty();
        }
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

    /**
     * The writes a {@code VIEWER} may make: their own session, credential, devices and display
     * preferences (ADR-0022, ADR-0023), their own calendar links (ADR-0075) and their own
     * notification settings (ADR-0074) — never a record the household shares. Listed, so a twelfth
     * cannot join unnoticed. CalendarFeedIT and NotificationIT prove a {@code VIEWER} may make
     * these, and that each touches only the caller's own row.
     */
    private static final Set<String> SELF_SCOPED_WRITES =
            Set.of(
                    "POST /api/auth/logout",
                    "POST /api/auth/password",
                    "DELETE /api/auth/devices/t-00000000-0000-4000-8000-00000000f00d",
                    "PATCH /api/households/current/members/me",
                    "POST /api/calendar-feeds",
                    "DELETE /api/calendar-feeds/00000000-0000-4000-8000-00000000f00d",
                    "PATCH /api/notification-settings",
                    "PUT /api/notification-settings/destination",
                    "DELETE /api/notification-settings/destination",
                    "POST /api/notification-settings/test");

    /**
     * Questions sent as a {@code POST} because the question is a body, which record nothing: a
     * {@code VIEWER} may ask them. Listed for the same reason.
     */
    private static final Set<String> READS_SENT_AS_POST =
            Set.of(
                    "POST /api/debt-terms/solve",
                    "POST /api/bank-candidates",
                    "POST /api/accounts/00000000-0000-4000-8000-00000000f00d"
                            + "/balance-corrections/preview",
                    // Which bank rows a statement name would match (ADR-0083): a viewer may ask.
                    "POST /api/statement-names/preview");

    /**
     * Every protected write but the self-scoped ones and the reads: what a {@code VIEWER} is
     * refused. A membership id becomes a real one, as in {@link #householdWrites()}, so the refusal
     * is about the role and not about an id that was never there.
     */
    static List<Endpoint> everyHouseholdWrite() {
        String anyMember = "/api/households/current/members/00000000-0000-4000-8000-00000000f00d";
        return protectedEndpoints().stream()
                .filter(Endpoint::writes)
                .filter(endpoint -> !SELF_SCOPED_WRITES.contains(endpoint.toString()))
                .filter(endpoint -> !READS_SENT_AS_POST.contains(endpoint.toString()))
                .map(
                        endpoint ->
                                endpoint.path().equals(anyMember)
                                        ? new Endpoint(
                                                endpoint.method(),
                                                "/api/households/current/members/{member}",
                                                endpoint.body())
                                        : endpoint)
                .toList();
    }

    /**
     * The role half of the matrix over every write, not only the household's own (testing-style
     * rule 7): each feature's IT checks its own routes, and this sweep makes sure none of them was
     * left out. The ids are unknown, so the refusal has to come before any lookup — a {@code 404}
     * here would mean the role is checked after the row is found, or not at all.
     */
    @ParameterizedTest(name = "{0}")
    @MethodSource("everyHouseholdWrite")
    void answers403ToAViewerOnEveryHouseholdWrite(Endpoint endpoint) {
        Household household = seedHousehold();

        ApiResponse response = call(household.viewer(), endpoint);

        assertThat(response.status()).as(response.body()).isEqualTo(403);
        assertThat(response.stringField("code"))
                .isIn("read-only-role", "owner-only", "not-instance-admin");
    }

    @Test
    void refusesAViewerTheSameOnTheBearerTransport() {
        // Rule 5: the transports behave identically. One write is enough to prove the bearer path
        // reaches the same role check; the sweep above covers which writes have one.
        seedHousehold();
        UUID any = UUID.fromString("00000000-0000-4000-8000-00000000f00d");

        ApiResponse response =
                mobile(VIEWER_EMAIL, VIEWER_SECRET, "Alan's phone")
                        .post(
                                "/api/transfers",
                                """
                                {"fromAccountId":"%s","toAccountId":"%s","date":"2026-08-12",
                                 "amount":"1.00"}
                                """
                                        .formatted(any, any));

        assertThat(response.status()).isEqualTo(403);
        assertThat(response.stringField("code")).isEqualTo("read-only-role");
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
}
