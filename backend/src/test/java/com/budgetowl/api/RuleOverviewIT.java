package com.budgetowl.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.UUID;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The Rules page's reads over real HTTP against real PostgreSQL (#196, docs/features/rules.md):
 * every kind listed with what it matched recently, read by any member, and the summary the shell
 * lists the page by. Both routes are in {@link RuleIT#everyRoute()}, so the authorization sweeps
 * prove the {@code 401}s on both transports.
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class RuleOverviewIT extends ApiTestBase {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private static LocalDate today() {
        return LocalDate.now(ZoneOffset.UTC);
    }

    private static JsonNode read(ApiResponse response) {
        assertThat(response.status()).as(response.body()).isEqualTo(200);
        return JSON.readTree(response.body());
    }

    private UUID typed(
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

    private UUID bill(ApiClient client, String name, String amount, String extra) {
        LocalDate due = today().getDayOfMonth() <= 28 ? today() : today().withDayOfMonth(28);
        ApiResponse made =
                client.post(
                        "/api/bills",
                        """
                        {"name":"%s","expectedAmount":"%s",
                         "schedule":{"kind":"MONTHLY","dayOfMonth":%d}%s}
                        """
                                .formatted(name, amount, due.getDayOfMonth(), extra));
        assertThat(made.status()).as(made.body()).isEqualTo(201);
        return UUID.fromString(made.stringField("id"));
    }

    private void connectABank(UUID household) {
        jdbc.update(
                "INSERT INTO bank_connections (id, household_id, provider, secret, nonce, key_id,"
                        + " status, suspend_reason, confirmed_marker, created_by)"
                        + " VALUES (?, ?, 'SIMPLEFIN', '\\x00'::bytea,"
                        + " decode(repeat('00', 12), 'hex'), 'k1', 'SUSPENDED', 'RESTORED',"
                        + " gen_random_uuid(), ?)",
                UUID.randomUUID(),
                household,
                userIdOf(OWNER_EMAIL));
    }

    private UUID household() {
        return jdbc.queryForObject("SELECT id FROM households", UUID.class);
    }

    @Test
    void a_household_with_no_bank_and_no_rule_is_not_listed_and_its_page_is_empty() {
        Household home = seedHousehold();

        JsonNode summary = read(home.viewer().get("/api/rules/summary"));
        JsonNode overview = read(home.viewer().get("/api/rules/overview"));

        assertThat(summary.get("listed").asBoolean()).isFalse();
        assertThat(summary.get("count").asInt()).isZero();
        assertThat(overview.get("recentDays").asInt()).isEqualTo(90);
        assertThat(overview.get("categorise")).isEmpty();
        assertThat(overview.get("bills")).isEmpty();
        assertThat(overview.get("bankRows")).isEmpty();
        assertThat(overview.get("bankRowsMore").asInt()).isZero();
    }

    @Test
    void a_bank_connection_lists_the_page_before_any_rule_exists() {
        Household home = seedHousehold();
        connectABank(household());

        JsonNode summary = read(home.member().get("/api/rules/summary"));

        assertThat(summary.get("listed").asBoolean()).isTrue();
        assertThat(summary.get("count").asInt()).isZero();
    }

    @Test
    void one_rule_of_any_kind_lists_the_page_without_a_bank() {
        Household home = seedHousehold();
        ApiResponse created =
                home.owner()
                        .post(
                                "/api/rules",
                                "{\"matchKind\":\"EXACT\",\"matchText\":\"X\","
                                        + "\"renameTo\":\"Y\"}");
        assertThat(created.status()).as(created.body()).isEqualTo(201);

        JsonNode summary = read(home.viewer().get("/api/rules/summary"));

        assertThat(summary.get("listed").asBoolean()).isTrue();
        assertThat(summary.get("count").asInt()).isEqualTo(1);
    }

    @Test
    void every_kind_is_listed_with_what_it_matched_recently_and_a_viewer_may_read_it() {
        Household home = seedHousehold();
        UUID checking = createAccount(home.owner(), "Checking", "4412");
        UUID food = createCategory(home.owner(), "Food", "EXPENSE", null);
        ApiResponse rule =
                home.owner()
                        .post(
                                "/api/rules",
                                "{\"matchKind\":\"CONTAINS\",\"matchText\":\"kroger\","
                                        + "\"categoryId\":\""
                                        + food
                                        + "\"}");
        assertThat(rule.status()).as(rule.body()).isEqualTo(201);
        ApiResponse shadowed =
                home.owner()
                        .post(
                                "/api/rules",
                                "{\"matchKind\":\"EXACT\",\"matchText\":\"Shell\","
                                        + "\"renameTo\":\"Shell fuel\"}");
        assertThat(shadowed.status()).as(shadowed.body()).isEqualTo(201);
        UUID volta = bill(home.owner(), "VOLTA", "65.00", "");
        ApiResponse named =
                home.owner()
                        .put(
                                "/api/bills/" + volta + "/statement-names",
                                "{\"names\":[{\"matchText\":\"VOLTA\",\"accountId\":\""
                                        + checking
                                        + "\"}]}");
        assertThat(named.status()).as(named.body()).isEqualTo(200);
        typed(home.owner(), checking, today().minusDays(3), "-54.20", "KROGER #123");
        typed(home.owner(), checking, today().minusDays(200), "-9.99", "KROGER #123");
        typed(home.owner(), checking, today().minusDays(1), "-65.00", "VOLTA PIONEER");
        typed(home.owner(), checking, today().minusDays(2), "12.00", "VOLTA PIONEER");
        UUID answered = typed(home.owner(), checking, today().minusDays(4), "-500.00", "PAYMENT");
        jdbc.update(
                "INSERT INTO bank_row_answers (id, household_id, transaction_id, answer)"
                        + " VALUES (gen_random_uuid(), ?, ?, 'OUTSIDE')",
                household(),
                answered);

        JsonNode overview = read(home.viewer().get("/api/rules/overview"));
        JsonNode summary = read(home.viewer().get("/api/rules/summary"));

        assertThat(overview.get("categorise")).hasSize(2);
        JsonNode kroger = overview.get("categorise").get(1);
        assertThat(kroger.get("rule").get("matchText").asString()).isEqualTo("kroger");
        assertThat(kroger.get("rule").get("categoryName").asString()).isEqualTo("Food");
        assertThat(kroger.get("recent").get("count").asInt())
                .as("the row from 200 days ago is outside the window")
                .isEqualTo(1);
        assertThat(kroger.get("recent").get("latest").get("amount").asString())
                .isEqualTo("-54.2000");
        assertThat(kroger.get("recent").get("latest").get("payeeName").asString())
                .isEqualTo("KROGER #123");
        assertThat(overview.get("categorise").get(0).get("recent").get("count").asInt()).isZero();
        assertThat(overview.get("categorise").get(0).get("recent").get("latest").isNull()).isTrue();

        JsonNode name = overview.get("bills").get(0);
        assertThat(name.get("billId").asString()).isEqualTo(volta.toString());
        assertThat(name.get("billName").asString()).isEqualTo("VOLTA");
        assertThat(name.get("billActive").asBoolean()).isTrue();
        assertThat(name.get("matchKind").asString()).isEqualTo("CONTAINS");
        assertThat(name.get("accountName").asString()).isEqualTo("Checking");
        assertThat(name.get("amountFrom").asString()).isEqualTo("65.0000");
        assertThat(name.get("amountTo").asString()).isEqualTo("65.0000");
        assertThat(name.get("currency").asString())
                .as("a bill is budgeted in the household's base currency, not its account's")
                .isEqualTo("GBP");
        assertThat(name.get("remembered").asBoolean()).isFalse();
        assertThat(name.get("recent").get("count").asInt())
                .as("money out only: the refund is not a payment")
                .isEqualTo(1);

        JsonNode answer = overview.get("bankRows").get(0);
        assertThat(answer.get("transactionId").asString()).isEqualTo(answered.toString());
        assertThat(answer.get("answer").asString()).isEqualTo("OUTSIDE");
        assertThat(answer.get("amount").asString()).isEqualTo("-500.0000");
        assertThat(answer.get("payeeName").asString()).isEqualTo("PAYMENT");
        assertThat(answer.get("accountName").asString()).isEqualTo("Checking");

        assertThat(summary.get("count").asInt()).as("two rules, one name, one answer").isEqualTo(4);
        assertThat(summary.get("listed").asBoolean()).isTrue();
    }

    @Test
    void a_bill_that_pays_a_card_says_no_name_marks_it() {
        // AutomaticBillPayment.paysACard: a debt kept by hand held at a card. BillMatchDecider
        // never marks such a bill by name, so the page must not say a name does (rule 13).
        Household home = seedHousehold();
        ApiResponse made =
                home.owner()
                        .post(
                                "/api/accounts",
                                "{\"name\":\"Citi\",\"type\":\"CREDIT_CARD\","
                                        + "\"currency\":\"USD\",\"openingBalance\":\"0.00\"}");
        assertThat(made.status()).as(made.body()).isIn(200, 201);
        UUID card = UUID.fromString(made.stringField("id"));
        UUID citi = bill(home.owner(), "Citi", "300.00", "");
        ApiResponse debt =
                home.owner()
                        .post(
                                "/api/debts",
                                """
                                {"name":"Citi","kind":"CREDIT_CARD","balance":"300.00",
                                 "balanceDate":"%s","apr":"20","minimumPayment":"25.00",
                                 "accountId":"%s","billId":"%s"}
                                """
                                        .formatted(today().minusDays(20), card, citi));
        assertThat(debt.status()).as(debt.body()).isEqualTo(201);
        UUID volta = bill(home.owner(), "VOLTA", "65.00", "");
        for (UUID bill : java.util.List.of(citi, volta)) {
            ApiResponse named =
                    home.owner()
                            .put(
                                    "/api/bills/" + bill + "/statement-names",
                                    "{\"names\":[{\"matchText\":\"X" + bill + "\"}]}");
            assertThat(named.status()).as(named.body()).isEqualTo(200);
        }

        JsonNode bills = read(home.viewer().get("/api/rules/overview")).get("bills");

        assertThat(bills).hasSize(2);
        for (JsonNode name : bills) {
            boolean isAmex = name.get("billId").asString().equals(citi.toString());
            assertThat(name.get("paysACard").asBoolean()).as(name.toString()).isEqualTo(isAmex);
        }
    }

    @Test
    void a_name_changed_or_removed_alone_keeps_one_added_after_the_page_read() {
        Household home = seedHousehold();
        UUID volta = bill(home.owner(), "VOLTA", "65.00", "");
        ApiResponse named =
                home.owner()
                        .put(
                                "/api/bills/" + volta + "/statement-names",
                                "{\"names\":[{\"matchText\":\"VOLTA\"},"
                                        + "{\"matchText\":\"PIONEER GAS\"}]}");
        assertThat(named.status()).as(named.body()).isEqualTo(200);
        JsonNode read = read(home.owner().get("/api/rules/overview")).get("bills");
        String tecoId = null;
        String gasId = null;
        for (JsonNode name : read) {
            if (name.get("matchText").asString().equals("VOLTA")) {
                tecoId = name.get("id").asString();
            } else {
                gasId = name.get("id").asString();
            }
        }
        // Another member's "Match to a bill" lands after the page read the names.
        ApiResponse added =
                home.member()
                        .post(
                                "/api/bills/" + volta + "/statement-names",
                                "{\"matchText\":\"VOLTA ENERGY\",\"matchKind\":\"EXACT\"}");
        assertThat(added.status()).as(added.body()).isEqualTo(201);

        ApiResponse edited =
                home.owner()
                        .patch(
                                "/api/bills/" + volta + "/statement-names/" + tecoId,
                                "{\"matchText\":\"VOLTA PIONEER\",\"matchKind\":\"STARTS_WITH\"}");
        ApiResponse removed =
                home.owner().delete("/api/bills/" + volta + "/statement-names/" + gasId);
        ApiResponse again =
                home.owner().delete("/api/bills/" + volta + "/statement-names/" + gasId);
        ApiResponse viewer =
                home.viewer().delete("/api/bills/" + volta + "/statement-names/" + tecoId);

        assertThat(edited.status()).as(edited.body()).isEqualTo(200);
        assertThat(edited.stringField("matchKind")).isEqualTo("STARTS_WITH");
        assertThat(removed.status()).as(removed.body()).isEqualTo(204);
        assertThat(again.status()).isEqualTo(404);
        assertThat(viewer.status()).isEqualTo(403);
        assertThat(
                        jdbc.queryForList(
                                "SELECT match_kind || ' ' || match_text FROM bill_statement_names"
                                        + " WHERE bill_id = ? ORDER BY match_text",
                                String.class,
                                volta))
                .containsExactly("EXACT VOLTA ENERGY", "STARTS_WITH VOLTA PIONEER");
    }

    @Test
    void a_name_edit_refuses_a_bad_text_and_a_name_of_another_bill() {
        Household home = seedHousehold();
        UUID volta = bill(home.owner(), "VOLTA", "65.00", "");
        UUID gas = bill(home.owner(), "Gas", "40.00", "");
        home.owner()
                .put(
                        "/api/bills/" + volta + "/statement-names",
                        "{\"names\":[{\"matchText\":\"VOLTA\"}]}");
        String id =
                jdbc.queryForObject(
                        "SELECT id::text FROM bill_statement_names WHERE bill_id = ?",
                        String.class,
                        volta);

        ApiResponse blank =
                home.owner()
                        .patch(
                                "/api/bills/" + volta + "/statement-names/" + id,
                                "{\"matchText\":\"  \"}");
        ApiResponse missing =
                home.owner().patch("/api/bills/" + volta + "/statement-names/" + id, "{}");
        ApiResponse wrongBill =
                home.owner()
                        .patch(
                                "/api/bills/" + gas + "/statement-names/" + id,
                                "{\"matchText\":\"X\"}");
        ApiResponse wrongBillDelete =
                home.owner().delete("/api/bills/" + gas + "/statement-names/" + id);

        assertThat(blank.status()).isEqualTo(400);
        assertThat(missing.status()).isEqualTo(400);
        assertThat(wrongBill.status()).isEqualTo(404);
        assertThat(wrongBillDelete.status()).isEqualTo(404);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT match_text FROM bill_statement_names WHERE id = ?::uuid",
                                String.class,
                                id))
                .isEqualTo("VOLTA");
    }

    @Test
    void a_varying_bill_shows_its_range_and_the_debt_it_can_pay_down() {
        Household home = seedHousehold();
        UUID car =
                bill(
                        home.owner(),
                        "Car loan",
                        "300.00",
                        ",\"amountVaries\":true,\"tolerance\":\"25.00\"");
        createDebt(home.owner(), "Honda", "9000.00", "5.0", "300.00", car);
        ApiResponse named =
                home.owner()
                        .put(
                                "/api/bills/" + car + "/statement-names",
                                "{\"names\":[{\"matchText\":\"HONDA FIN\",\"matchKind\":\"STARTS_WITH\"}]}");
        assertThat(named.status()).as(named.body()).isEqualTo(200);

        JsonNode name = read(home.member().get("/api/rules/overview")).get("bills").get(0);

        assertThat(name.get("amountFrom").asString()).isEqualTo("275.0000");
        assertThat(name.get("amountTo").asString()).isEqualTo("325.0000");
        assertThat(name.get("debtName").asString()).isEqualTo("Honda");
        assertThat(name.get("paysACard").asBoolean())
                .as("an installment loan kept by hand: a name marks it")
                .isFalse();
        assertThat(name.get("matchKind").asString()).isEqualTo("STARTS_WITH");
        assertThat(name.get("accountId").isNull()).isTrue();
    }
}
