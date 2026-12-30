package com.budgetowl.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * A bill matched by how it shows on the statement (#163, ADR-0083), over real HTTP: typed rows (the
 * bank's own path is {@code BankBillMatchIT}), the questions and their answers, Undo, the charge
 * rules carried over, and who may do what.
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
@CoversMoneyWrites(
        value = {
            "BillMatchInbox#markPaid(UUID, UUID, UUID, LocalDate)",
            "BillMatchInbox#markPaid(UUID, UUID, UUID, LocalDate, Boolean)",
            "BillMatchInbox#undo",
            "PlanLinkService#attachToBillPayingWhenCertain",
            "StatementNameService#add"
        },
        writers = {
            com.budgetowl.billmatch.service.BillMatchInbox.class,
            com.budgetowl.billmatch.service.StatementNameService.class,
            com.budgetowl.planlink.service.PlanLinkService.class
        })
class BillStatementNameIT extends ApiTestBase {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private static LocalDate today() {
        return LocalDate.now(ZoneOffset.UTC);
    }

    /** A date at most three days ago whose day of the month every month has. */
    static LocalDate due() {
        return today().getDayOfMonth() <= 28 ? today() : today().withDayOfMonth(28);
    }

    static List<Endpoint> everyRoute() {
        UUID any = UUID.fromString("00000000-0000-4000-8000-00000000f00d");
        return List.of(
                new Endpoint("GET", "/api/bills/" + any + "/statement-names", null),
                new Endpoint(
                        "PUT",
                        "/api/bills/" + any + "/statement-names",
                        "{\"names\":[{\"matchText\":\"VOLTA\"}]}"),
                new Endpoint(
                        "POST",
                        "/api/bills/" + any + "/statement-names",
                        "{\"matchText\":\"VOLTA\"}"),
                // One name changed or removed alone, from the Rules page (#196, RuleOverviewIT).
                new Endpoint(
                        "PATCH",
                        "/api/bills/" + any + "/statement-names/" + any,
                        "{\"matchText\":\"VOLTA\"}"),
                new Endpoint("DELETE", "/api/bills/" + any + "/statement-names/" + any, null),
                new Endpoint("POST", "/api/statement-names/preview", "{\"matchText\":\"VOLTA\"}"),
                new Endpoint("GET", "/api/bill-matches", null),
                new Endpoint("POST", "/api/bill-matches/" + any + "/undo", null),
                new Endpoint(
                        "POST",
                        "/api/bill-matches/" + any + "/mark-paid",
                        "{\"billId\":\"" + any + "\",\"dueDate\":\"2026-11-01\"}"),
                new Endpoint("POST", "/api/bill-matches/" + any + "/not-this-bill", null),
                new Endpoint("POST", "/api/bill-matches/reviewed", "{\"ids\":[\"" + any + "\"]}"));
    }

    static List<Endpoint> writes() {
        return everyRoute().stream()
                .filter(route -> !route.method().equals("GET"))
                .filter(route -> !route.path().endsWith("/preview"))
                .toList();
    }

    // ------------------------------------------------------------------------------- helpers

    private UUID bill(ApiClient client, String name, String amount, String extra) {
        ApiResponse made =
                client.post(
                        "/api/bills",
                        """
                        {"name":"%s","expectedAmount":"%s",
                         "schedule":{"kind":"MONTHLY","dayOfMonth":%d}%s}
                        """
                                .formatted(name, amount, due().getDayOfMonth(), extra));
        assertThat(made.status()).as(made.body()).isEqualTo(201);
        return UUID.fromString(made.stringField("id"));
    }

    private UUID names(ApiClient client, UUID bill, String... texts) {
        StringBuilder body = new StringBuilder("{\"names\":[");
        for (int i = 0; i < texts.length; i++) {
            body.append(i == 0 ? "" : ",")
                    .append("{\"matchText\":\"")
                    .append(texts[i])
                    .append("\"}");
        }
        ApiResponse put = client.put("/api/bills/" + bill + "/statement-names", body + "]}");
        assertThat(put.status()).as(put.body()).isEqualTo(200);
        return bill;
    }

    private UUID charge(
            ApiClient client, UUID account, LocalDate date, String amount, String payee) {
        ApiResponse created =
                client.post(
                        "/api/transactions",
                        """
                        {"accountId":"%s","date":"%s","amount":"%s","payeeName":"%s"}
                        """
                                .formatted(account, date, amount, payee));
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        return UUID.fromString(created.stringField("id"));
    }

    private JsonNode inbox(ApiClient client) {
        ApiResponse listed = client.get("/api/bill-matches");
        assertThat(listed.status()).as(listed.body()).isEqualTo(200);
        return JSON.readTree(listed.body());
    }

    private Map<String, Object> occurrence(UUID bill) {
        List<Map<String, Object>> rows =
                jdbc.queryForList(
                        "SELECT status, transaction_id, actual_amount, status_source,"
                                + " recorded_transaction FROM bill_occurrences"
                                + " WHERE bill_id = ? AND due_date = ?",
                        bill,
                        due());
        return rows.isEmpty() ? Map.of("status", "DUE") : rows.getFirst();
    }

    private BigDecimal balance(ApiClient client, UUID account) {
        return new BigDecimal(client.get("/api/accounts/" + account).stringField("balance"));
    }

    private long rows(UUID account) {
        return jdbc.queryForObject(
                "SELECT count(*) FROM transactions WHERE account_id = ?", Long.class, account);
    }

    // --------------------------------------------------------------------------------- marks

    @Test
    void a_row_named_like_the_bill_in_range_is_linked_once_and_listed() {
        Household home = seedHousehold();
        UUID checking = createAccount(home.owner(), "Checking", null);
        UUID volta = names(home.owner(), bill(home.owner(), "VOLTA", "65.00", ""), "volta");

        UUID row = charge(home.owner(), checking, due(), "-65.00", "VOLTA PIONEER GAS");

        Map<String, Object> paid = occurrence(volta);
        assertThat(paid.get("status")).isEqualTo("PAID");
        assertThat(paid.get("transaction_id")).isEqualTo(row);
        assertThat(paid.get("status_source")).isEqualTo("AUTO_MATCHED");
        assertThat(paid.get("recorded_transaction")).isEqualTo(false);
        assertThat(rows(checking)).as("linked, never a second row").isEqualTo(1);
        assertThat(balance(home.owner(), checking)).isEqualByComparingTo("35.00");
        JsonNode marked = inbox(home.viewer()).get("marked");
        assertThat(marked).hasSize(1);
        assertThat(marked.get(0).get("billName").asString()).isEqualTo("VOLTA");
        assertThat(marked.get(0).get("amount").asString()).isEqualTo("65.0000");
        assertThat(marked.get(0).get("accountName").asString()).isEqualTo("Checking");
    }

    @Test
    void a_split_row_and_a_row_moved_to_an_investment_are_never_marked() {
        // #96 and #161 with #163: a split row is several categories' spending and a filed row is
        // money moved, so neither is one bill's payment. A person can still decide by hand.
        Household home = seedHousehold();
        UUID checking = createAccount(home.owner(), "Checking", null);
        UUID volta = names(home.owner(), bill(home.owner(), "VOLTA", "65.00", ""), "volta");

        ApiResponse recorded =
                home.owner()
                        .post(
                                "/api/transactions",
                                """
                                {"accountId":"%s","date":"%s","amount":"-65.00","payeeName":"VOLTA",
                                 "splits":[{"amount":"-40.00","categoryId":null},
                                           {"amount":"-25.00","categoryId":null}]}
                                """
                                        .formatted(checking, due()));
        assertThat(recorded.status()).as(recorded.body()).isEqualTo(201);
        UUID split = UUID.fromString(recorded.stringField("id"));
        assertThat(occurrence(volta).get("status"))
                .as("a split row is not marked")
                .isEqualTo("DUE");

        ApiResponse investment =
                home.owner()
                        .post(
                                "/api/assets",
                                "{\"name\":\"Robo\",\"kind\":\"INVESTMENT\",\"valuation\":\"MANUAL\","
                                        + "\"currency\":\"GBP\",\"value\":\"1000.00\",\"valueAsOf\":\""
                                        + due().minusDays(30)
                                        + "\"}");
        assertThat(investment.status()).as(investment.body()).isEqualTo(201);
        UUID other = names(home.owner(), bill(home.owner(), "ROBO", "50.00", ""), "robo");
        UUID moved = charge(home.owner(), checking, due(), "-50.00", "Payee");
        ApiResponse filed =
                home.owner()
                        .put(
                                "/api/transactions/" + moved + "/investment-move",
                                "{\"assetId\":\"" + investment.stringField("id") + "\"}");
        assertThat(filed.status()).as(filed.body()).isEqualTo(200);
        // Deciding that very row from its bill, as "Match to a bill" does, still leaves it alone.
        ApiResponse decided =
                home.owner()
                        .post(
                                "/api/bills/" + other + "/statement-names",
                                "{\"matchText\":\"Payee\",\"matchKind\":\"EXACT\",\"transactionId\":\""
                                        + moved
                                        + "\"}");

        assertThat(decided.status()).as(decided.body()).isEqualTo(201);
        assertThat(decided.stringField("decided")).isNotEqualTo("MARKED");
        assertThat(occurrence(other).get("status"))
                .as("a filed row is not marked")
                .isEqualTo("DUE");
        assertThat(count("bill_match_outcomes")).isZero();
        assertThat(inbox(home.viewer()).get("marked")).isEmpty();
        assertThat(split).isNotNull();
    }

    @Test
    void a_row_paired_into_a_transfer_is_never_marked() {
        // #162 with #163: a pair (by hand or by the bank matcher) is money moved between two of
        // the household's accounts, never one bill's payment.
        Household home = seedHousehold();
        UUID checking = createAccount(home.owner(), "Checking", null);
        UUID savings = createAccount(home.owner(), "Savings", null);
        UUID volta = bill(home.owner(), "VOLTA", "65.00", "");
        UUID out = charge(home.owner(), checking, due(), "-65.00", "VOLTA");
        UUID in = charge(home.owner(), savings, due(), "65.00", "VOLTA");
        ApiResponse paired =
                home.owner()
                        .post(
                                "/api/transactions/" + out + "/pair",
                                "{\"withTransactionId\":\"%s\",\"version\":%d,\"withVersion\":%d}"
                                        .formatted(
                                                in,
                                                home.owner()
                                                        .get("/api/transactions/" + out)
                                                        .numberField("version"),
                                                home.owner()
                                                        .get("/api/transactions/" + in)
                                                        .numberField("version")));
        assertThat(paired.status()).as(paired.body()).isEqualTo(200);

        ApiResponse decided =
                home.owner()
                        .post(
                                "/api/bills/" + volta + "/statement-names",
                                "{\"matchText\":\"VOLTA\",\"matchKind\":\"EXACT\",\"transactionId\":\""
                                        + out
                                        + "\"}");

        assertThat(decided.status()).as(decided.body()).isEqualTo(201);
        assertThat(decided.stringField("decided")).isNotEqualTo("MARKED");
        assertThat(occurrence(volta).get("status")).isEqualTo("DUE");
        assertThat(count("bill_match_outcomes")).isZero();
    }

    @Test
    void an_amount_that_varies_is_marked_within_its_give_or_take_and_asked_beyond_it() {
        Household home = seedHousehold();
        UUID checking = createAccount(home.owner(), "Checking", null);
        UUID power =
                names(
                        home.owner(),
                        bill(
                                home.owner(),
                                "Metro Power",
                                "70.00",
                                ",\"amountVaries\":true,\"tolerance\":\"10.00\""),
                        "metro power");

        charge(home.owner(), checking, due().minusDays(2), "-142.10", "METRO POWER");

        assertThat(occurrence(power).get("status")).isEqualTo("DUE");
        JsonNode asks = inbox(home.owner()).get("asks");
        assertThat(asks).hasSize(1);
        JsonNode ask = asks.get(0);
        assertThat(ask.get("reason").asString()).isEqualTo("OUT_OF_RANGE");
        assertThat(ask.get("choices").get(0).get("low").asString()).isEqualTo("60.0000");
        assertThat(ask.get("choices").get(0).get("high").asString()).isEqualTo("80.0000");
        assertThat(ask.get("choices").get(0).get("dueDate").asString()).isEqualTo(due().toString());

        UUID second = createAccount(home.owner(), "Joint", null);
        charge(home.owner(), second, due(), "-80.00", "METRO POWER");
        assertThat(occurrence(power).get("status"))
                .as("the top of the range is in")
                .isEqualTo("PAID");
    }

    @Test
    void mark_paid_from_a_question_links_that_same_row_and_writes_nothing_else() {
        Household home = seedHousehold();
        UUID checking = createAccount(home.owner(), "Checking", null);
        UUID volta = names(home.owner(), bill(home.owner(), "VOLTA", "65.00", ""), "volta");
        UUID row = charge(home.owner(), checking, due(), "-142.10", "VOLTA");
        JsonNode ask = inbox(home.owner()).get("asks").get(0);
        String id = ask.get("id").asString();

        ApiResponse viewer =
                home.viewer()
                        .post(
                                "/api/bill-matches/" + id + "/mark-paid",
                                "{\"billId\":\"" + volta + "\",\"dueDate\":\"" + due() + "\"}");
        assertThat(viewer.status()).isEqualTo(403);
        ApiResponse wrongDate =
                home.owner()
                        .post(
                                "/api/bill-matches/" + id + "/mark-paid",
                                "{\"billId\":\""
                                        + volta
                                        + "\",\"dueDate\":\""
                                        + due().plusMonths(1)
                                        + "\"}");
        assertThat(wrongDate.status()).as("only the date offered").isEqualTo(409);

        ApiResponse paid =
                home.owner()
                        .post(
                                "/api/bill-matches/" + id + "/mark-paid",
                                "{\"billId\":\"" + volta + "\",\"dueDate\":\"" + due() + "\"}");

        assertThat(paid.status()).as(paid.body()).isEqualTo(204);
        assertThat(occurrence(volta).get("transaction_id")).isEqualTo(row);
        assertThat(occurrence(volta).get("status_source")).isEqualTo("MANUAL");
        assertThat(rows(checking)).isEqualTo(1);
        assertThat(balance(home.owner(), checking)).isEqualByComparingTo("-42.10");
        assertThat(inbox(home.owner()).get("asks")).isEmpty();
        assertThat(
                        home.owner()
                                .post(
                                        "/api/bill-matches/" + id + "/mark-paid",
                                        "{\"billId\":\""
                                                + volta
                                                + "\",\"dueDate\":\""
                                                + due()
                                                + "\"}")
                                .status())
                .as("answered once")
                .isEqualTo(409);
    }

    @Test
    void undo_unlinks_only_and_the_row_is_never_marked_again() {
        Household home = seedHousehold();
        UUID checking = createAccount(home.owner(), "Checking", null);
        UUID volta = names(home.owner(), bill(home.owner(), "VOLTA", "65.00", ""), "volta");
        UUID row = charge(home.owner(), checking, due(), "-65.00", "VOLTA");
        String id = inbox(home.owner()).get("marked").get(0).get("id").asString();

        assertThat(home.viewer().post("/api/bill-matches/" + id + "/undo", null).status())
                .isEqualTo(403);
        ApiResponse undone = home.member().post("/api/bill-matches/" + id + "/undo", null);

        assertThat(undone.status()).as(undone.body()).isEqualTo(204);
        assertThat(occurrence(volta).get("status")).isEqualTo("DUE");
        assertThat(occurrence(volta).get("transaction_id")).isNull();
        assertThat(rows(checking)).as("the row stays").isEqualTo(1);
        assertThat(balance(home.owner(), checking)).isEqualByComparingTo("35.00");
        assertThat(inbox(home.owner()).get("marked")).isEmpty();
        assertThat(home.owner().post("/api/bill-matches/" + id + "/undo", null).status())
                .isEqualTo(409);

        ApiResponse again =
                home.owner()
                        .post(
                                "/api/bills/" + volta + "/statement-names",
                                "{\"matchText\":\"VOLTA\",\"matchKind\":\"EXACT\",\"transactionId\":\""
                                        + row
                                        + "\"}");
        assertThat(again.status()).as(again.body()).isEqualTo(201);
        assertThat(again.stringField("decided")).isEqualTo("NONE");
        assertThat(occurrence(volta).get("status")).as("never re-marked").isEqualTo("DUE");
    }

    @Test
    void a_paid_bill_with_no_row_is_filled_and_undo_puts_it_back_as_it_was() {
        Household home = seedHousehold();
        UUID checking = createAccount(home.owner(), "Checking", null);
        UUID volta = names(home.owner(), bill(home.owner(), "VOLTA", "65.00", ""), "volta");
        ApiResponse tick =
                home.owner()
                        .put(
                                "/api/bills/" + volta + "/occurrences/" + due(),
                                "{\"status\":\"PAID\",\"actualAmount\":\"64.00\",\"paidDate\":\""
                                        + due()
                                        + "\"}");
        assertThat(tick.status()).as(tick.body()).isEqualTo(200);

        UUID row = charge(home.owner(), checking, due(), "-64.00", "VOLTA");

        assertThat(occurrence(volta).get("transaction_id")).isEqualTo(row);
        assertThat(occurrence(volta).get("status_source"))
                .as("a person's paid stays theirs")
                .isEqualTo("MANUAL");
        String id = inbox(home.owner()).get("marked").get(0).get("id").asString();
        assertThat(home.owner().post("/api/bill-matches/" + id + "/undo", null).status())
                .isEqualTo(204);
        Map<String, Object> back = occurrence(volta);
        assertThat(back.get("status")).isEqualTo("PAID");
        assertThat(back.get("transaction_id")).isNull();
        assertThat((BigDecimal) back.get("actual_amount")).isEqualByComparingTo("64.00");
    }

    @Test
    void undo_of_a_fill_the_person_moved_to_another_date_is_refused_and_touches_neither() {
        // The audit's repro: the fill of this month's "Paid, no transaction" at 60 is undone after
        // the person moved the row by hand to next month's date.
        Household home = seedHousehold();
        UUID checking = createAccount(home.owner(), "Checking", null);
        UUID volta = names(home.owner(), bill(home.owner(), "VOLTA", "65.00", ""), "volta");
        assertThat(
                        home.owner()
                                .put(
                                        "/api/bills/" + volta + "/occurrences/" + due(),
                                        "{\"status\":\"PAID\",\"actualAmount\":\"60.00\","
                                                + "\"paidDate\":\""
                                                + due()
                                                + "\"}")
                                .status())
                .isEqualTo(200);
        UUID row = charge(home.owner(), checking, due(), "-60.00", "VOLTA");
        assertThat(occurrence(volta).get("transaction_id")).as("filled").isEqualTo(row);
        String id = inbox(home.owner()).get("marked").get(0).get("id").asString();

        assertThat(home.owner().delete("/api/transactions/" + row + "/plan-link").status())
                .isEqualTo(204);
        LocalDate next = due().plusMonths(1);
        ApiResponse moved =
                home.owner()
                        .post(
                                "/api/transactions/" + row + "/plan-link",
                                "{\"billId\":\"" + volta + "\",\"dueDate\":\"" + next + "\"}");
        assertThat(moved.status()).as(moved.body()).isLessThan(300);

        ApiResponse undone = home.owner().post("/api/bill-matches/" + id + "/undo", null);

        assertThat(undone.status()).as("the mark no longer describes the link").isEqualTo(409);
        assertThat(occurrence(volta).get("status")).as("this month untouched").isEqualTo("DUE");
        assertThat(
                        jdbc.queryForObject(
                                "SELECT transaction_id FROM bill_occurrences WHERE bill_id = ?"
                                        + " AND due_date = ?",
                                UUID.class,
                                volta,
                                next))
                .as("the person's own link stands")
                .isEqualTo(row);
        assertThat(inbox(home.owner()).get("marked")).as("and it leaves Home").isEmpty();
    }

    @Test
    void undo_never_detaches_a_link_the_person_made_again_by_hand() {
        Household home = seedHousehold();
        UUID checking = createAccount(home.owner(), "Checking", null);
        UUID volta = names(home.owner(), bill(home.owner(), "VOLTA", "65.00", ""), "volta");
        UUID row = charge(home.owner(), checking, due(), "-65.00", "VOLTA");
        String id = inbox(home.owner()).get("marked").get(0).get("id").asString();
        home.owner().delete("/api/transactions/" + row + "/plan-link");
        home.owner()
                .post(
                        "/api/transactions/" + row + "/plan-link",
                        "{\"billId\":\"" + volta + "\",\"dueDate\":\"" + due() + "\"}");

        assertThat(home.owner().post("/api/bill-matches/" + id + "/undo", null).status())
                .isEqualTo(409);
        assertThat(occurrence(volta).get("transaction_id")).isEqualTo(row);
        assertThat(occurrence(volta).get("status_source")).isEqualTo("MANUAL");
    }

    @Test
    void a_question_count_leaves_out_rows_attached_since() {
        Household home = seedHousehold();
        UUID checking = createAccount(home.owner(), "Checking", null);
        UUID volta = names(home.owner(), bill(home.owner(), "VOLTA", "65.00", ""), "volta");
        UUID linked = charge(home.owner(), checking, due(), "-99.00", "VOLTA");
        charge(home.owner(), checking, due().minusDays(1), "-98.00", "VOLTA");
        home.owner()
                .post(
                        "/api/transactions/" + linked + "/plan-link",
                        "{\"billId\":\"" + volta + "\",\"dueDate\":\"" + due() + "\"}");

        JsonNode inbox = inbox(home.owner());

        assertThat(inbox.get("asksTotal").asInt()).isEqualTo(1);
        assertThat(inbox.get("asks")).hasSize(1);
    }

    @Test
    void a_typed_decision_is_recorded_as_the_member_who_typed_it() {
        Household home = seedHousehold();
        UUID checking = createAccount(home.owner(), "Checking", null);
        names(home.owner(), bill(home.owner(), "VOLTA", "65.00", ""), "volta");
        charge(home.member(), checking, due(), "-65.00", "VOLTA");

        assertThat(jdbc.queryForObject("SELECT decided_by FROM bill_match_outcomes", UUID.class))
                .isEqualTo(userIdOf(MEMBER_EMAIL));
    }

    @Test
    void reviewed_marks_leave_the_line_and_stay_paid() {
        Household home = seedHousehold();
        UUID checking = createAccount(home.owner(), "Checking", null);
        UUID volta = names(home.owner(), bill(home.owner(), "VOLTA", "65.00", ""), "volta");
        charge(home.owner(), checking, due(), "-65.00", "VOLTA");
        String id = inbox(home.owner()).get("marked").get(0).get("id").asString();

        assertThat(
                        home.viewer()
                                .post("/api/bill-matches/reviewed", "{\"ids\":[\"" + id + "\"]}")
                                .status())
                .isEqualTo(403);
        assertThat(
                        home.owner()
                                .post("/api/bill-matches/reviewed", "{\"ids\":[\"" + id + "\"]}")
                                .status())
                .isEqualTo(204);

        assertThat(inbox(home.owner()).get("marked")).isEmpty();
        assertThat(occurrence(volta).get("status")).isEqualTo("PAID");
    }

    // ------------------------------------------------------------------------------- asking

    @Test
    void a_name_two_bills_share_is_asked_never_guessed() {
        Household home = seedHousehold();
        UUID checking = createAccount(home.owner(), "Checking", null);
        UUID electric = names(home.owner(), bill(home.owner(), "VOLTA", "65.00", ""), "volta");
        UUID gas = names(home.owner(), bill(home.owner(), "VOLTA Gas", "65.00", ""), "volta");

        charge(home.owner(), checking, due(), "-65.00", "VOLTA PIONEER");

        assertThat(occurrence(electric).get("status")).isEqualTo("DUE");
        assertThat(occurrence(gas).get("status")).isEqualTo("DUE");
        JsonNode ask = inbox(home.owner()).get("asks").get(0);
        assertThat(ask.get("reason").asString()).isEqualTo("SEVERAL_BILLS");
        assertThat(ask.get("choices")).hasSize(2);
        assertThat(ask.get("payeeName").asString()).isEqualTo("VOLTA PIONEER");
    }

    @Test
    void a_bill_with_no_unpaid_date_near_the_row_is_asked() {
        Household home = seedHousehold();
        UUID checking = createAccount(home.owner(), "Checking", null);
        names(home.owner(), bill(home.owner(), "VOLTA", "65.00", ""), "volta");

        charge(home.owner(), checking, due().minusDays(12), "-65.00", "VOLTA");

        JsonNode ask = inbox(home.owner()).get("asks").get(0);
        assertThat(ask.get("reason").asString()).isIn("NO_DATE", "TWO_DATES");
    }

    @Test
    void money_in_another_account_than_the_bills_own_and_unnamed_rows_are_left_alone() {
        Household home = seedHousehold();
        UUID checking = createAccount(home.owner(), "Checking", null);
        UUID savings = createAccount(home.owner(), "Savings", null);
        UUID volta =
                names(
                        home.owner(),
                        bill(
                                home.owner(),
                                "VOLTA",
                                "65.00",
                                ",\"paidFromAccountId\":\"" + checking + "\""),
                        "volta");

        charge(home.owner(), savings, due(), "-65.00", "VOLTA");
        charge(home.owner(), checking, due(), "65.00", "VOLTA REFUND");
        charge(home.owner(), checking, due(), "-65.00", "ENT");

        assertThat(occurrence(volta).get("status")).isEqualTo("DUE");
        JsonNode inbox = inbox(home.owner());
        assertThat(inbox.get("asks")).isEmpty();
        assertThat(inbox.get("marked")).isEmpty();
        assertThat(count("bill_match_outcomes")).isZero();
    }

    @Test
    void not_this_bill_stops_asking_about_that_row() {
        Household home = seedHousehold();
        UUID checking = createAccount(home.owner(), "Checking", null);
        UUID volta = names(home.owner(), bill(home.owner(), "VOLTA", "65.00", ""), "volta");
        charge(home.owner(), checking, due(), "-99.00", "VOLTA");
        String id = inbox(home.owner()).get("asks").get(0).get("id").asString();

        assertThat(home.viewer().post("/api/bill-matches/" + id + "/not-this-bill", null).status())
                .isEqualTo(403);
        assertThat(home.owner().post("/api/bill-matches/" + id + "/not-this-bill", null).status())
                .isEqualTo(204);

        assertThat(inbox(home.owner()).get("asks")).isEmpty();
        assertThat(occurrence(volta).get("status")).isEqualTo("DUE");
        assertThat(home.owner().post("/api/bill-matches/" + id + "/not-this-bill", null).status())
                .isEqualTo(409);
    }

    @Test
    void a_question_goes_away_once_the_row_is_linked_some_other_way() {
        Household home = seedHousehold();
        UUID checking = createAccount(home.owner(), "Checking", null);
        UUID volta = names(home.owner(), bill(home.owner(), "VOLTA", "65.00", ""), "volta");
        UUID row = charge(home.owner(), checking, due(), "-99.00", "VOLTA");
        assertThat(inbox(home.owner()).get("asks")).hasSize(1);

        ApiResponse linked =
                home.owner()
                        .post(
                                "/api/transactions/" + row + "/plan-link",
                                "{\"billId\":\"" + volta + "\",\"dueDate\":\"" + due() + "\"}");
        assertThat(linked.status()).as(linked.body()).isLessThan(300);

        assertThat(inbox(home.owner()).get("asks")).isEmpty();
    }

    // -------------------------------------------------------------------------- statement names

    @Test
    void names_are_replaced_listed_previewed_and_checked() {
        Household home = seedHousehold();
        UUID checking = createAccount(home.owner(), "Checking", null);
        UUID volta = bill(home.owner(), "VOLTA", "65.00", "");
        charge(home.owner(), checking, due().minusMonths(1), "-64.00", "VOLTA PIONEER GAS");
        charge(home.owner(), checking, due().minusMonths(1), "-12.00", "Corner shop");

        ApiResponse put =
                home.owner()
                        .put(
                                "/api/bills/" + volta + "/statement-names",
                                "{\"names\":[{\"matchText\":\"  volta \"},{\"matchText\":\"VOLTA\"},"
                                        + "{\"matchText\":\"MAPLETON ELECTRIC\",\"matchKind\":\"STARTS_WITH\","
                                        + "\"accountId\":\""
                                        + checking
                                        + "\"}]}");
        assertThat(put.status()).as(put.body()).isEqualTo(200);
        JsonNode listed =
                JSON.readTree(home.viewer().get("/api/bills/" + volta + "/statement-names").body());
        assertThat(listed.get("names")).as("the same name once, trimmed").hasSize(2);
        assertThat(listed.get("names").get(0).get("matchKind").asString()).isEqualTo("CONTAINS");
        assertThat(listed.get("names").get(1).get("accountName").asString()).isEqualTo("Checking");

        ApiResponse previewed =
                home.viewer().post("/api/statement-names/preview", "{\"matchText\":\"volta\"}");
        assertThat(previewed.status()).as("a viewer may preview: it writes nothing").isEqualTo(200);
        JsonNode preview = JSON.readTree(previewed.body());
        assertThat(preview.get("matched").asInt()).isEqualTo(1);
        assertThat(preview.get("rows").get(0).get("payeeName").asString())
                .isEqualTo("VOLTA PIONEER GAS");

        assertThat(
                        home.owner()
                                .put(
                                        "/api/bills/" + volta + "/statement-names",
                                        "{\"names\":[{\"matchText\":\"" + "x".repeat(81) + "\"}]}")
                                .status())
                .isEqualTo(400);
        assertThat(
                        home.owner()
                                .put(
                                        "/api/bills/" + volta + "/statement-names",
                                        "{\"names\":[{\"matchText\":\"   \"}]}")
                                .status())
                .isEqualTo(400);
        assertThat(
                        home.owner()
                                .put(
                                        "/api/bills/" + UUID.randomUUID() + "/statement-names",
                                        "{\"names\":[]}")
                                .status())
                .isEqualTo(404);
        assertThat(
                        home.owner()
                                .put(
                                        "/api/bills/" + volta + "/statement-names",
                                        "{\"names\":[{\"matchText\":\"x\",\"accountId\":\""
                                                + UUID.randomUUID()
                                                + "\"}]}")
                                .status())
                .isEqualTo(404);
        StringBuilder eleven = new StringBuilder("{\"names\":[");
        for (int i = 0; i < 11; i++) {
            eleven.append(i == 0 ? "" : ",").append("{\"matchText\":\"n").append(i).append("\"}");
        }
        assertThat(
                        home.owner()
                                .put("/api/bills/" + volta + "/statement-names", eleven + "]}")
                                .status())
                .isEqualTo(400);

        assertThat(
                        home.owner()
                                .put("/api/bills/" + volta + "/statement-names", "{\"names\":[]}")
                                .status())
                .isEqualTo(200);
        assertThat(count("bill_statement_names")).isZero();
    }

    @Test
    void match_to_a_bill_from_a_row_saves_the_name_and_decides_that_row() {
        Household home = seedHousehold();
        UUID checking = createAccount(home.owner(), "Checking", null);
        UUID volta = bill(home.owner(), "VOLTA", "65.00", "");
        UUID row = charge(home.owner(), checking, due(), "-65.00", "VOLTA");
        assertThat(occurrence(volta).get("status")).isEqualTo("DUE");

        ApiResponse added =
                home.owner()
                        .post(
                                "/api/bills/" + volta + "/statement-names",
                                "{\"matchText\":\"VOLTA\",\"matchKind\":\"EXACT\",\"transactionId\":\""
                                        + row
                                        + "\"}");

        assertThat(added.status()).as(added.body()).isEqualTo(201);
        assertThat(added.stringField("decided")).isEqualTo("MARKED");
        assertThat(occurrence(volta).get("transaction_id")).isEqualTo(row);
        assertThat(
                        home.owner()
                                .post(
                                        "/api/bills/" + volta + "/statement-names",
                                        "{\"matchText\":\"VOLTA\",\"transactionId\":\""
                                                + UUID.randomUUID()
                                                + "\"}")
                                .status())
                .isEqualTo(404);
    }

    @Test
    void every_charge_rule_keeps_a_statement_name_and_takes_it_when_it_goes() {
        Household home = seedHousehold();
        UUID checking = createAccount(home.owner(), "Checking", null);
        UUID volta = bill(home.owner(), "VOLTA", "65.00", "");
        UUID row = charge(home.owner(), checking, due().minusMonths(1), "-65.00", "VOLTA PIONEER");
        UUID payee =
                jdbc.queryForObject(
                        "SELECT payee_id FROM transactions WHERE id = ?", UUID.class, row);

        ApiResponse linked =
                home.owner()
                        .post(
                                "/api/bill-suggestions/links",
                                "{\"payeeId\":\"%s\",\"accountId\":\"%s\",\"billId\":\"%s\"}"
                                        .formatted(payee, checking, volta));
        assertThat(linked.status()).as(linked.body()).isEqualTo(204);

        JsonNode listed =
                JSON.readTree(home.owner().get("/api/bills/" + volta + "/statement-names").body());
        assertThat(listed.get("names")).hasSize(1);
        assertThat(listed.get("names").get(0).get("matchKind").asString()).isEqualTo("EXACT");
        assertThat(listed.get("names").get(0).get("matchText").asString())
                .isEqualTo("VOLTA PIONEER");
        assertThat(listed.get("names").get(0).get("accountId").asString())
                .isEqualTo(checking.toString());

        UUID rule = jdbc.queryForObject("SELECT id FROM charge_rules", UUID.class);
        assertThat(home.owner().delete("/api/charge-rules/" + rule).status()).isEqualTo(204);
        assertThat(count("bill_statement_names")).as("unmapped, both go").isZero();

        home.owner()
                .post(
                        "/api/bill-suggestions/links",
                        "{\"payeeId\":\"%s\",\"accountId\":\"%s\",\"billId\":\"%s\"}"
                                .formatted(payee, checking, volta));
        assertThat(
                        home.owner()
                                .put("/api/bills/" + volta + "/statement-names", "{\"names\":[]}")
                                .status())
                .isEqualTo(200);
        assertThat(count("charge_rules")).as("removing the name removes its rule").isZero();
    }

    // --------------------------------------------------------------------------------- access

    @ParameterizedTest(name = "{0}")
    @MethodSource("writes")
    void a_viewer_is_refused_every_write(Endpoint endpoint) {
        Household home = seedHousehold();

        assertThat(endpoint.callWith(home.viewer()).status()).isEqualTo(403);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("writes")
    void a_session_write_needs_its_csrf_token(Endpoint endpoint) {
        Household home = seedHousehold();

        ApiResponse response = endpoint.callWith(home.owner().withoutCsrfToken());

        assertThat(response.status()).isEqualTo(403);
        assertThat(response.stringField("code")).isEqualTo("csrf-token-required");
    }

    @Test
    void the_phone_reads_and_writes_with_its_bearer_token_and_no_csrf_token() {
        Household home = seedHousehold();
        UUID volta = bill(home.owner(), "VOLTA", "65.00", "");
        ApiClient phone = mobile(OWNER_EMAIL, OWNER_SECRET, "Ada's phone").withoutCsrfToken();

        assertThat(
                        phone.put(
                                        "/api/bills/" + volta + "/statement-names",
                                        "{\"names\":[{\"matchText\":\"VOLTA\"}]}")
                                .status())
                .isEqualTo(200);
        assertThat(phone.get("/api/bill-matches").status()).isEqualTo(200);
    }

    private long count(String table) {
        return jdbc.queryForObject("SELECT count(*) FROM " + table, Long.class);
    }
}
