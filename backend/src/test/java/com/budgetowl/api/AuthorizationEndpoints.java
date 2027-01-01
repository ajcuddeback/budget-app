package com.budgetowl.api;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;

/**
 * Who may call what: the one list of every endpoint, read by every {@code Authorization*IT}.
 *
 * <p>Since ADR-0026 there is one household per instance, so there is no second household to leak to
 * and the cross-household test that used to be the highest-value one in the codebase has nothing
 * left to prove. <b>The risk did not go away with it</b> — it moved onto authentication and role
 * enforcement, which is why the lists below are enumerated rather than sampled. Every endpoint
 * appears in them; adding an endpoint without adding it here is the failure mode these tests exist
 * to catch.
 *
 * <p>The tests that read these lists were one class until #171 split them, so that CI's shards run
 * them side by side: {@code AuthorizationIT} proves the lists are complete and that every mapped
 * route answers {@code 401}, {@code AuthorizationBrowserSweepIT} and {@code
 * AuthorizationBearerSweepIT} sweep the protected list on each credential transport ({@code
 * AuthorizationBrowserSweepIT} also sweeps {@link #protectedWrites()} for the CSRF refusal), and
 * {@code AuthorizationRoleSweepIT} sweeps the role refusals. The lists stay here, once, so a route
 * missing from them is missing from every sweep, and {@code AuthorizationIT} fails naming it.
 */
final class AuthorizationEndpoints {

    private AuthorizationEndpoints() {}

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
                                BillStatementNameIT.everyRoute(),
                                // Admin -> Logs (ADR-0090): the administrator's only. Its
                                // download is a POST (it writes the audit trail and takes the
                                // one pass), so the CSRF sweep covers it.
                                LogsIT.everyRoute())
                        .flatMap(List::stream)
                        .map(endpoint -> endpoint.withEveryPlaceholderAs(any));
        // One entry per route: a feature's list and the fixed list below may both name one.
        Map<String, Endpoint> byRoute = new LinkedHashMap<>();
        Stream.concat(fixedEndpoints(any).stream(), features)
                .forEach(endpoint -> byRoute.putIfAbsent(endpoint.toString(), endpoint));
        return List.copyOf(byRoute.values());
    }

    /**
     * Every protected endpoint that is not a {@code GET}: what a session without a CSRF token is
     * refused. It says nothing about the {@code GET}s: that none of them changes anything, an audit
     * row or a lock included (api-style.md, security-model.md), is held by review, not by this
     * list.
     */
    static List<Endpoint> protectedWrites() {
        return protectedEndpoints().stream().filter(Endpoint::writes).toList();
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
                new Endpoint("GET", "/api/transactions/payee-choices?typed=te", null),
                // "Needs you"'s counts (0.9.0).
                new Endpoint("GET", "/api/needs-you/summary", null),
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
                // Saving up for a bill (#212, ADR-0093).
                new Endpoint(
                        "POST",
                        "/api/bills/" + any + "/set-asides",
                        "{\"date\":\"2099-03-01\",\"amount\":\"10\",\"fromAccountId\":\""
                                + any
                                + "\"}"),
                new Endpoint("GET", "/api/bills/" + any + "/set-asides", null),
                new Endpoint("DELETE", "/api/bills/" + any + "/set-asides/" + any, null),
                new Endpoint(
                        "POST",
                        "/api/bills/" + any + "/occurrences/2099-03-15/move-from-savings",
                        "{}"),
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
                new Endpoint(
                        "POST",
                        "/api/debts/" + any + "/follow-card",
                        "{\"accountId\":\"" + any + "\",\"version\":0}"),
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
                // Pending at the bank, and a member's own New mark (#184, ADR-0087).
                new Endpoint("GET", "/api/bank-pending", null),
                new Endpoint(
                        "PUT", "/api/bank-rows/seen", "{\"through\":\"2026-01-01T00:00:00Z\"}"),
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

    /**
     * Every endpoint that changes household state and is an <b>owner's alone</b>.
     *
     * <p>Account writes are deliberately not here: a {@code MEMBER} may create, edit, archive and
     * delete an account (docs/features/accounts.md), so they would fail the member test in {@code
     * AuthorizationRoleSweepIT}. The {@code VIEWER} half of the matrix for accounts, and the {@code
     * MEMBER}-is-allowed half, are in {@code AccountIT}, parameterized over the same list of
     * routes.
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

    /**
     * The writes a {@code VIEWER} may make: their own session, credential, devices and display
     * preferences (ADR-0022, ADR-0023), their own calendar links (ADR-0075) and their own
     * notification settings (ADR-0074) — never a record the household shares. Listed, so another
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
                    "POST /api/notification-settings/test",
                    // Which bank rows show as New to this member (#184); BankPendingIT proves it.
                    "PUT /api/bank-rows/seen");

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
}
