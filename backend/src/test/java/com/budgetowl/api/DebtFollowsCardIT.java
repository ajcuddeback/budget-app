package com.budgetowl.api;

import static org.assertj.core.api.Assertions.assertThat;

import com.budgetowl.common.Money;
import com.budgetowl.networth.service.DebtPlanSweep;
import com.budgetowl.networth.service.NetWorthHistoryEngine;
import com.budgetowl.networth.service.NetWorthSweep;
import java.math.BigDecimal;
import java.sql.Connection;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Currency;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * <b>Follow the linked card</b> (ADR-0092, docs/features/debt-plan.md): a credit-card debt kept by
 * hand becomes a debt that reads its balance from the household's card account, and the card is
 * counted once — in the plan, on Accounts and in net worth.
 *
 * <p>An example: a bank-linked card owing 4,812.40 and a debt typed in by hand at 4,790.00 with its
 * own APR and minimum. Before, both were counted; after, the plan uses the bank's figure, the
 * hand-kept debt is archived with its history, and nothing is counted twice.
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
@CoversMoneyWrites(
        value = {"DebtService#followCard", "DebtService#unarchive"},
        writers = {com.budgetowl.debt.service.DebtService.class})
class DebtFollowsCardIT extends ApiTestBase {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private static final Currency GBP = Currency.getInstance("GBP");

    @Autowired private PlatformTransactionManager transactionManager;
    @Autowired private NetWorthHistoryEngine engine;

    private static String today() {
        return LocalDate.now(ZoneOffset.UTC).toString();
    }

    @Test
    void a_hand_kept_debt_not_held_at_the_card_follows_it_and_net_worth_counts_the_card_once() {
        ApiClient owner = seedHousehold().owner();
        UUID card = card(owner, "STORE CARD", "-4812.40");
        UUID handKept = handKept(owner, "Store Card", "4790.00", null);
        owner.post(
                "/api/debts/" + handKept + "/payments",
                "{\"paidDate\":\"%s\",\"amount\":\"100.00\"}".formatted(today()));
        String handKeptBalance = owner.get("/api/debts/" + handKept).stringField("balance");
        JsonNode before = JSON.readTree(owner.get("/api/net-worth").body());

        assertThat(new BigDecimal(before.get("debts").asString()))
                .as("before: nothing told net worth the two are one card, so both count")
                .isEqualByComparingTo(handKeptBalance);
        assertThat(new BigDecimal(before.get("accounts").asString()))
                .isEqualByComparingTo("-4812.40");

        ApiResponse followed = follow(owner, handKept, card);

        assertThat(followed.status()).as(followed.body()).isEqualTo(201);
        UUID now = UUID.fromString(followed.stringField("id"));
        assertThat(followed.header("Location"))
                .hasValueSatisfying(at -> assertThat(at).endsWith("/api/debts/" + now));
        assertThat(followed.body()).contains("\"balanceFromAccount\":true");
        assertThat(followed.stringField("name")).isEqualTo("Store Card");
        assertThat(followed.stringField("balance")).isEqualTo("4812.4000");
        assertThat(followed.stringField("apr")).startsWith("24.99");
        assertThat(followed.stringField("minimumPayment")).isEqualTo("96.0000");
        assertThat(followed.stringField("accountId")).isEqualTo(card.toString());
        assertThat(followed.stringField("replacesDebtId")).isEqualTo(handKept.toString());

        ApiResponse old = owner.get("/api/debts/" + handKept);
        assertThat(old.body()).contains("\"archived\":true");
        assertThat(old.stringField("balance"))
                .as("the hand-kept debt keeps the figure it had")
                .isEqualTo(handKeptBalance);
        assertThat(owner.get("/api/debts/" + handKept + "/payments").numberField("totalElements"))
                .as("its history stays readable")
                .isEqualTo(1L);

        JsonNode after = JSON.readTree(owner.get("/api/net-worth").body());
        assertThat(new BigDecimal(after.get("debts").asString()))
                .as("the card carries what is owed on it; the archived debt counts for nothing")
                .isEqualByComparingTo("0");
        assertThat(new BigDecimal(after.get("accounts").asString()))
                .isEqualByComparingTo("-4812.40");
        assertThat(accountBalance(owner, card))
                .as("no money moved: the card's balance is what it was")
                .isEqualByComparingTo("-4812.40");

        ApiResponse plan = owner.get("/api/debts");
        assertThat(plan.stringField("owed")).isEqualTo("4812.4000");
        assertThat(JSON.readTree(plan.body()).get("debts").size()).isEqualTo(1);
    }

    @Test
    void a_debt_held_at_the_card_follows_it_and_a_card_payment_is_counted_once_afterwards() {
        ApiClient owner = seedHousehold().owner();
        UUID card = card(owner, "Store Card", "-1000.00");
        UUID checking = account(owner, "Checking", "CHECKING", "2000.00");
        UUID handKept = handKept(owner, "Store Card", "950.00", card);
        assertThat(
                        owner.post(
                                        "/api/accounts/" + card + "/debt",
                                        "{\"minimumPayment\":\"35.00\",\"apr\":\"22.9\"}")
                                .stringField("code"))
                .as("today's dead end: Add to debt plan refuses the card")
                .isEqualTo("card-has-debt");

        ApiResponse followed = follow(owner, handKept, card);
        assertThat(followed.status()).as(followed.body()).isEqualTo(201);
        UUID now = UUID.fromString(followed.stringField("id"));
        long handKeptPayments =
                owner.get("/api/debts/" + handKept + "/payments").numberField("totalElements");

        ApiResponse paid =
                owner.post(
                        "/api/accounts/" + card + "/card-payments",
                        "{\"fromAccountId\":\"%s\",\"amount\":\"300.00\",\"date\":\"%s\",\"itemIds\":[]}"
                                .formatted(checking, today()));

        assertThat(paid.status()).as(paid.body()).isEqualTo(201);
        assertThat(accountBalance(owner, card)).isEqualByComparingTo("-700.00");
        assertThat(accountBalance(owner, checking)).isEqualByComparingTo("1700.00");
        assertThat(owner.get("/api/debts/" + now).stringField("balance"))
                .as("the card-backed debt moves with the card's ledger")
                .isEqualTo("700.0000");
        assertThat(owner.get("/api/debts/" + handKept + "/payments").numberField("totalElements"))
                .as("no debt payment on the archived debt: the card's ledger already counts it")
                .isEqualTo(handKeptPayments);
        assertThat(owner.get("/api/debts").stringField("owed")).isEqualTo("700.0000");
        assertThat(
                        new BigDecimal(
                                JSON.readTree(owner.get("/api/net-worth").body())
                                        .get("debts")
                                        .asString()))
                .isEqualByComparingTo("0");
    }

    @Test
    void the_bill_link_moves_to_the_card_backed_debt_and_leaves_the_old_one() {
        ApiClient owner = seedHousehold().owner();
        UUID card = card(owner, "Store Card", "-1000.00");
        ApiResponse bill =
                owner.post(
                        "/api/bills",
                        """
                        {"name":"Store Card payment","expectedAmount":"96.00",
                         "schedule":{"kind":"MONTHLY","dayOfMonth":5}}
                        """);
        UUID billId = UUID.fromString(bill.stringField("id"));
        UUID handKept = createDebt(owner, "Store Card", "950.00", "24.99", "96.00", billId);

        ApiResponse followed = follow(owner, handKept, card);

        assertThat(followed.status()).as(followed.body()).isEqualTo(201);
        assertThat(followed.stringField("billId")).isEqualTo(billId.toString());
        assertThat(owner.get("/api/debts/" + handKept).body()).contains("\"billId\":null");
    }

    @Test
    void putting_the_old_debt_back_takes_back_its_bill_and_the_month_counts_the_minimum_once() {
        ApiClient owner = seedHousehold().owner();
        UUID card = card(owner, "Store Card", "-1000.00");
        UUID checking = account(owner, "Checking", "CHECKING", "2000.00");
        ApiResponse madeBill =
                owner.post(
                        "/api/bills",
                        """
                        {"name":"Store Card payment","expectedAmount":"96.00",
                         "schedule":{"kind":"MONTHLY","dayOfMonth":1}}
                        """);
        UUID bill = UUID.fromString(madeBill.stringField("id"));
        UUID handKept = createDebt(owner, "Store Card", "950.00", "24.99", "96.00", bill);
        String period = YearMonth.now(ZoneOffset.UTC).toString();
        ApiResponse before = owner.get("/api/periods/" + period + "/summary");

        UUID now = UUID.fromString(follow(owner, handKept, card).stringField("id"));
        assertThat(owner.post("/api/debts/" + now + "/archive", "").status()).isEqualTo(200);
        ApiResponse back = owner.post("/api/debts/" + handKept + "/unarchive", "");

        assertThat(back.status()).as(back.body()).isEqualTo(200);
        assertThat(back.stringField("billId"))
                .as("the bill pays the old debt's minimum again")
                .isEqualTo(bill.toString());
        assertThat(owner.get("/api/debts/" + now).body()).contains("\"billId\":null");
        ApiResponse after = owner.get("/api/periods/" + period + "/summary");
        assertThat(after.stringField("debtMinimumsNotInBills"))
                .as("the minimum is the bill's, not counted beside it")
                .isEqualTo(before.stringField("debtMinimumsNotInBills"));
        assertThat(after.stringField("left")).isEqualTo(before.stringField("left"));

        ApiResponse logged =
                owner.post(
                        "/api/debts/" + handKept + "/payments",
                        """
                        {"paidDate":"%s","amount":"96.00","paidFromAccountId":"%s",
                         "recordTransaction":true}
                        """
                                .formatted(today(), checking));
        assertThat(logged.status()).as(logged.body()).isEqualTo(201);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM bill_occurrences WHERE bill_id = ?"
                                        + " AND status = 'PAID'",
                                Long.class,
                                bill))
                .as("a payment on the old debt marks its bill again")
                .isEqualTo(1L);
        assertThat(accountBalance(owner, checking)).isEqualByComparingTo("1904.00");
    }

    /**
     * The reverse of the test above (finding 2): the old debt put back and removed again, then the
     * card-backed debt put back. The archived old debt held the bill, so before the fix the bill
     * paid a debt nobody plans, the card's minimum was counted beside it, and a card payment marked
     * nothing.
     */
    @Test
    void putting_the_card_backed_debt_back_after_the_old_one_takes_the_bill_back_from_it() {
        ApiClient owner = seedHousehold().owner();
        UUID card = card(owner, "Store Card", "-1000.00");
        UUID checking = account(owner, "Checking", "CHECKING", "2000.00");
        ApiResponse madeBill =
                owner.post(
                        "/api/bills",
                        """
                        {"name":"Store Card payment","expectedAmount":"96.00",
                         "schedule":{"kind":"MONTHLY","dayOfMonth":1}}
                        """);
        UUID bill = UUID.fromString(madeBill.stringField("id"));
        UUID handKept = createDebt(owner, "Store Card", "950.00", "24.99", "96.00", bill);
        String period = YearMonth.now(ZoneOffset.UTC).toString();
        ApiResponse before = owner.get("/api/periods/" + period + "/summary");
        UUID now = UUID.fromString(follow(owner, handKept, card).stringField("id"));
        assertThat(owner.post("/api/debts/" + now + "/archive", "").status()).isEqualTo(200);
        assertThat(owner.post("/api/debts/" + handKept + "/unarchive", "").status()).isEqualTo(200);
        assertThat(owner.post("/api/debts/" + handKept + "/archive", "").status()).isEqualTo(200);

        ApiResponse back = owner.post("/api/debts/" + now + "/unarchive", "");

        assertThat(back.status()).as(back.body()).isEqualTo(200);
        assertThat(back.stringField("billId"))
                .as("the bill pays the card-backed debt's minimum again")
                .isEqualTo(bill.toString());
        assertThat(owner.get("/api/debts/" + handKept).body()).contains("\"billId\":null");
        ApiResponse after = owner.get("/api/periods/" + period + "/summary");
        assertThat(after.stringField("debtMinimumsNotInBills"))
                .as("the minimum is the bill's, not counted beside it")
                .isEqualTo(before.stringField("debtMinimumsNotInBills"));
        assertThat(after.stringField("left")).isEqualTo(before.stringField("left"));

        ApiResponse paid =
                owner.post(
                        "/api/accounts/" + card + "/card-payments",
                        "{\"fromAccountId\":\"%s\",\"amount\":\"96.00\",\"date\":\"%s\",\"itemIds\":[]}"
                                .formatted(checking, today()));
        assertThat(paid.status()).as(paid.body()).isEqualTo(201);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM bill_occurrences WHERE bill_id = ?"
                                        + " AND status = 'PAID'",
                                Long.class,
                                bill))
                .as("a payment into the card marks the bill that pays its debt")
                .isEqualTo(1L);
        assertThat(accountBalance(owner, checking)).isEqualByComparingTo("1904.00");
        assertThat(accountBalance(owner, card)).isEqualByComparingTo("-904.00");
        assertThat(owner.get("/api/debts/" + now).stringField("balance")).isEqualTo("904.0000");
    }

    /**
     * Finding 1: follow, remove the card-backed debt, put the old one back. Today's net worth and
     * the plan count the old debt, and so must the histories: before the fix the archived follower
     * still took the old debt over from the card's first known day, today included, so every day
     * the history rebuilt from then left it out. Read from the engine the rebuild runs, for today,
     * because the histories' own last point is the live figure and could not disagree.
     */
    @Test
    void after_the_card_backed_debt_leaves_and_the_old_one_comes_back_the_histories_count_it() {
        ApiClient owner = seedHousehold().owner();
        UUID card = card(owner, "Store Card", "-1000.00");
        UUID handKept = handKept(owner, "Store Card", "950.00", null);
        UUID now = UUID.fromString(follow(owner, handKept, card).stringField("id"));
        assertThat(owner.post("/api/debts/" + now + "/archive", "").status()).isEqualTo(200);
        assertThat(owner.post("/api/debts/" + handKept + "/unarchive", "").status()).isEqualTo(200);
        UUID household = householdOf(handKept);
        LocalDate today = LocalDate.now(ZoneOffset.UTC);

        BigDecimal[] history = new BigDecimal[2];
        new TransactionTemplate(transactionManager)
                .executeWithoutResult(
                        status -> {
                            NetWorthHistoryEngine.Loaded loaded = engine.loadBoth(household);
                            history[0] =
                                    NetWorthSweep.on(loaded.netWorth(), today)
                                            .counted()
                                            .debts()
                                            .amount();
                            history[1] =
                                    DebtPlanSweep.on(loaded.plan(), today)
                                            .getOrDefault(GBP, Money.zero(GBP))
                                            .amount();
                        });

        assertThat(debtsInNetWorth(owner))
                .as("the old debt is back; the card's debt is out")
                .isEqualByComparingTo("950.00");
        assertThat(history[0])
                .as("net worth's history on today, as the rebuild reads it")
                .isEqualByComparingTo(debtsInNetWorth(owner));
        assertThat(history[1])
                .as("the plan's history on today, as the rebuild reads it")
                .isEqualByComparingTo(owner.get("/api/debts").stringField("owed"));
    }

    @Test
    void a_debt_put_back_can_follow_another_card_but_never_the_one_whose_debt_was_removed() {
        ApiClient owner = seedHousehold().owner();
        UUID first = card(owner, "Store Card", "-1000.00");
        UUID second = card(owner, "Travel Card", "-500.00");
        UUID handKept = handKept(owner, "Store Card", "950.00", null);
        UUID now = UUID.fromString(follow(owner, handKept, first).stringField("id"));
        owner.post("/api/debts/" + now + "/archive", "");
        owner.post("/api/debts/" + handKept + "/unarchive", "");

        ApiResponse same = follow(owner, handKept, first);
        ApiResponse other = follow(owner, handKept, second);

        assertThat(same.status()).isEqualTo(409);
        assertThat(same.stringField("code"))
                .as("the card's own debt is archived: put that back instead")
                .isEqualTo("card-in-debt-plan");
        assertThat(other.status()).as(other.body()).isEqualTo(201);
        assertThat(other.stringField("replacesDebtId")).isEqualTo(handKept.toString());
    }

    @Test
    void unpaid_planned_extras_move_and_one_with_a_payment_stays_with_the_old_debt() {
        ApiClient owner = seedHousehold().owner();
        UUID card = card(owner, "Store Card", "-5000.00");
        UUID handKept = handKept(owner, "Store Card", "4800.00", null);
        YearMonth month = YearMonth.now(ZoneOffset.UTC);
        UUID paidRow = plannedExtra(owner, handKept, month, "400.00");
        UUID laterRow = plannedExtra(owner, handKept, month.plusMonths(1), "500.00");
        ApiResponse linked =
                owner.post(
                        "/api/debts/" + handKept + "/payments",
                        """
                        {"paidDate":"%s","amount":"250.00","plannedExtraId":"%s",
                         "plannedExtraPart":"250.00"}
                        """
                                .formatted(today(), paidRow));
        assertThat(linked.status()).as(linked.body()).isEqualTo(201);

        UUID now = UUID.fromString(follow(owner, handKept, card).stringField("id"));

        assertThat(row(owner, laterRow).get("debtId").asString())
                .as("next month's, with nothing paid, goes with the card")
                .isEqualTo(now.toString());
        JsonNode stayed = row(owner, paidRow);
        assertThat(stayed.get("debtId").asString())
                .as("a row with a payment linked is held to its debt")
                .isEqualTo(handKept.toString());
        assertThat(stayed.get("paid").asString()).isEqualTo("250.0000");
    }

    @Test
    void the_old_debt_cannot_be_put_back_while_the_card_backed_one_is_in_the_plan() {
        ApiClient owner = seedHousehold().owner();
        UUID card = card(owner, "Store Card", "-1000.00");
        UUID handKept = handKept(owner, "Store Card", "950.00", null);
        UUID now = UUID.fromString(follow(owner, handKept, card).stringField("id"));

        ApiResponse twice = owner.post("/api/debts/" + handKept + "/unarchive", "");
        assertThat(twice.status()).isEqualTo(409);
        assertThat(twice.stringField("code")).isEqualTo("debt-follows-card");

        assertThat(owner.post("/api/debts/" + now + "/archive", "").status()).isEqualTo(200);
        assertThat(owner.post("/api/debts/" + handKept + "/unarchive", "").status())
                .as("once the card's debt has left the plan, the old one may come back")
                .isEqualTo(200);
        ApiResponse back = owner.post("/api/debts/" + now + "/unarchive", "");
        assertThat(back.status()).isEqualTo(409);
        assertThat(back.stringField("code")).isEqualTo("debt-follows-card");
    }

    @Test
    void removing_a_debt_from_the_plan_takes_it_out_of_net_worth_and_putting_it_back_returns_it() {
        ApiClient owner = seedHousehold().owner();
        UUID loan =
                UUID.fromString(
                        owner.post(
                                        "/api/debts",
                                        """
                                        {"name":"Car","kind":"INSTALLMENT","type":"CAR_LOAN",
                                         "balance":"8000.00","balanceDate":"%s","apr":"6",
                                         "minimumPayment":"250.00"}
                                        """
                                                .formatted(today()))
                                .stringField("id"));

        assertThat(owner.post("/api/debts/" + loan + "/archive", "").status()).isEqualTo(200);
        assertThat(debtsInNetWorth(owner)).isEqualByComparingTo("0");
        assertThat(owner.get("/api/debts").stringField("owed")).isEqualTo("0.0000");
        assertThat(owner.get("/api/debts/" + loan).stringField("balance")).isEqualTo("8000.0000");

        assertThat(owner.post("/api/debts/" + loan + "/unarchive", "").status()).isEqualTo(200);
        assertThat(debtsInNetWorth(owner)).isEqualByComparingTo("8000");
    }

    @Test
    void a_hand_kept_debt_cannot_be_put_back_beside_a_card_backed_debt_at_the_same_card() {
        ApiClient owner = seedHousehold().owner();
        UUID card = card(owner, "Store Card", "-1000.00");
        UUID handKept = handKept(owner, "Store Card", "950.00", card);
        owner.post("/api/debts/" + handKept + "/archive", "");
        assertThat(
                        owner.post(
                                        "/api/accounts/" + card + "/debt",
                                        "{\"minimumPayment\":\"35.00\",\"apr\":\"22.9\"}")
                                .status())
                .isEqualTo(201);

        ApiResponse back = owner.post("/api/debts/" + handKept + "/unarchive", "");

        assertThat(back.status()).isEqualTo(409);
        assertThat(back.stringField("code")).isEqualTo("card-has-debt");
    }

    @Test
    void following_is_refused_when_it_would_count_the_card_twice_or_is_not_a_card_debt() {
        ApiClient owner = seedHousehold().owner();
        UUID inPlan = card(owner, "Travel", "-800.00");
        owner.post(
                "/api/accounts/" + inPlan + "/debt",
                "{\"minimumPayment\":\"25.00\",\"apr\":\"19.9\"}");
        UUID free = card(owner, "Store Card", "-1000.00");
        UUID checking = account(owner, "Checking", "CHECKING", "100.00");
        UUID handKept = handKept(owner, "Store Card", "950.00", null);
        UUID loan =
                UUID.fromString(
                        owner.post(
                                        "/api/debts",
                                        """
                                        {"name":"Car","kind":"INSTALLMENT","type":"CAR_LOAN",
                                         "balance":"8000.00","balanceDate":"%s","apr":"6",
                                         "minimumPayment":"250.00"}
                                        """
                                                .formatted(today()))
                                .stringField("id"));

        ApiResponse cardInPlan = follow(owner, handKept, inPlan);
        ApiResponse notACard = follow(owner, handKept, checking);
        ApiResponse installment = follow(owner, loan, free);
        long version = owner.get("/api/debts/" + handKept).numberField("version");
        ApiResponse stale =
                owner.post(
                        "/api/debts/" + handKept + "/follow-card",
                        "{\"accountId\":\"%s\",\"version\":%d}".formatted(free, version + 7));

        assertThat(cardInPlan.status()).isEqualTo(409);
        assertThat(cardInPlan.stringField("code")).isEqualTo("card-in-debt-plan");
        assertThat(notACard.status()).isEqualTo(404);
        assertThat(installment.status()).isEqualTo(400);
        assertThat(installment.body()).contains("not-a-card-debt");
        assertThat(stale.status()).isEqualTo(409);
        assertThat(stale.stringField("code")).isEqualTo("stale-version");
        assertThat(owner.get("/api/debts/" + handKept).body())
                .as("a refusal changes nothing")
                .contains("\"archived\":false");

        owner.post("/api/debts/" + handKept + "/archive", "");
        ApiResponse archived = follow(owner, handKept, free);
        assertThat(archived.status()).isEqualTo(409);
        assertThat(archived.stringField("code")).isEqualTo("debt-archived");
    }

    /**
     * Finding 4: two follows of one debt at once, to two cards, so the cards' locks do not queue
     * them. Both read the debt's version first; the gate holds the debt's row until both wait on
     * it. Whichever the database lets through first follows; the other then reads the debt as that
     * one left it, and its version is stale. Deterministic: the same answer in either order.
     */
    @Test
    void a_second_follow_of_one_debt_at_once_is_a_stale_version_and_one_card_debt_is_made()
            throws Exception {
        ApiClient owner = seedHousehold().owner();
        UUID first = card(owner, "Store Card", "-1000.00");
        UUID second = card(owner, "Travel Card", "-500.00");
        UUID handKept = handKept(owner, "Store Card", "950.00", null);
        long version = owner.get("/api/debts/" + handKept).numberField("version");

        List<ApiResponse> answers = new ArrayList<>();
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try (Connection gate = jdbc.getDataSource().getConnection()) {
            gate.setAutoCommit(false);
            holdRow(gate, "debts", handKept);
            Future<ApiResponse> one = pool.submit(() -> followAt(owner, handKept, first, version));
            Future<ApiResponse> two = pool.submit(() -> followAt(owner, handKept, second, version));
            awaitBackendsBlockedBy(gate, 2);
            gate.rollback();
            answers.add(one.get(60, TimeUnit.SECONDS));
            answers.add(two.get(60, TimeUnit.SECONDS));
        } finally {
            pool.shutdownNow();
        }

        assertThat(answers).extracting(ApiResponse::status).containsExactlyInAnyOrder(201, 409);
        ApiResponse refused = answers.stream().filter(a -> a.status() == 409).findFirst().get();
        assertThat(refused.stringField("code"))
                .as("the debt's row lock queues them, so the index is never what refuses")
                .isEqualTo("stale-version");
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM debts WHERE replaces_debt_id = ?",
                                Long.class,
                                handKept))
                .isEqualTo(1L);
    }

    /**
     * Finding 3: both halves of a follow put back at once, the old debt held at no card. Each put
     * back holds the card the other half is at before either debt, so the gate on the card queues
     * them both. Whichever goes first comes back; the second reads it in the plan and is refused,
     * so the card is never counted twice. Deterministic: the same answers in either order.
     */
    @Test
    void both_halves_of_a_follow_put_back_at_once_bring_back_one_and_refuse_the_other()
            throws Exception {
        ApiClient owner = seedHousehold().owner();
        UUID card = card(owner, "Store Card", "-1000.00");
        UUID handKept = handKept(owner, "Store Card", "950.00", null);
        UUID now = UUID.fromString(follow(owner, handKept, card).stringField("id"));
        assertThat(owner.post("/api/debts/" + now + "/archive", "").status()).isEqualTo(200);

        List<ApiResponse> answers = new ArrayList<>();
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try (Connection gate = jdbc.getDataSource().getConnection()) {
            gate.setAutoCommit(false);
            holdRow(gate, "accounts", card);
            Future<ApiResponse> old =
                    pool.submit(() -> owner.post("/api/debts/" + handKept + "/unarchive", ""));
            Future<ApiResponse> cardBacked =
                    pool.submit(() -> owner.post("/api/debts/" + now + "/unarchive", ""));
            awaitBackendsBlockedBy(gate, 2);
            gate.rollback();
            answers.add(old.get(60, TimeUnit.SECONDS));
            answers.add(cardBacked.get(60, TimeUnit.SECONDS));
        } finally {
            pool.shutdownNow();
        }

        assertThat(answers).extracting(ApiResponse::status).containsExactlyInAnyOrder(200, 409);
        ApiResponse refused = answers.stream().filter(a -> a.status() == 409).findFirst().get();
        assertThat(refused.stringField("code")).isEqualTo("debt-follows-card");
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM debts WHERE id IN (?, ?) AND NOT archived",
                                Long.class,
                                handKept,
                                now))
                .as("one record of the card in the plan, never two")
                .isEqualTo(1L);
    }

    /**
     * The index under the lock: a card-backed debt in the plan that already took this debt over,
     * written around the application, as a writer that skipped the lock would leave it. Following
     * again meets {@code ux_debts_replaces_debt}, which is answered {@code 409 debt-follows-card},
     * and nothing is changed.
     */
    @Test
    void a_follow_that_meets_the_unique_index_is_debt_follows_card_and_changes_nothing() {
        ApiClient owner = seedHousehold().owner();
        UUID taken = card(owner, "Store Card", "-1000.00");
        UUID other = card(owner, "Travel Card", "-500.00");
        UUID handKept = handKept(owner, "Store Card", "950.00", null);
        UUID household = householdOf(handKept);
        jdbc.update(
                """
                INSERT INTO debts (id, household_id, name, kind, type, currency, apr,
                                   minimum_payment, anchor_balance, anchor_date, balance_source,
                                   account_id, balance_from_account, replaces_debt_id)
                VALUES (?, ?, 'Store Card', 'CREDIT_CARD', 'CREDIT_CARD', 'GBP', 24.990,
                        96.0000, 1000.0000, ?, 'CONFIRMED', ?, true, ?)
                """,
                UUID.randomUUID(),
                household,
                LocalDate.now(ZoneOffset.UTC),
                taken,
                handKept);
        backfillTerms();

        ApiResponse again = follow(owner, handKept, other);

        assertThat(again.status()).as(again.body()).isEqualTo(409);
        assertThat(again.stringField("code")).isEqualTo("debt-follows-card");
        assertThat(
                        jdbc.queryForObject(
                                "SELECT archived FROM debts WHERE id = ?", Boolean.class, handKept))
                .as("rolled back: the old debt is still in the plan")
                .isFalse();
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM debts WHERE account_id = ?",
                                Long.class,
                                other))
                .isZero();
    }

    @Test
    void another_households_debt_or_card_is_not_found_and_a_viewer_is_refused() {
        Household home = seedHousehold();
        ApiClient owner = home.owner();
        UUID card = card(owner, "Store Card", "-1000.00");
        UUID handKept = handKept(owner, "Store Card", "950.00", null);
        UUID[] theirs = seedASecondHouseholdWithACardAndItsDebt();

        assertThat(follow(home.viewer(), handKept, card).status()).isEqualTo(403);
        assertThat(follow(home.member(), handKept, theirs[0]).status())
                .as("their card is not ours to follow")
                .isEqualTo(404);
        assertThat(
                        owner.post(
                                        "/api/debts/" + theirs[1] + "/follow-card",
                                        "{\"accountId\":\"%s\",\"version\":0}".formatted(card))
                                .status())
                .as("their debt reads as not there")
                .isEqualTo(404);
        assertThat(owner.get("/api/debts/" + handKept).body()).contains("\"archived\":false");
        assertThat(
                        jdbc.queryForObject(
                                "SELECT archived FROM debts WHERE id = ?",
                                Boolean.class,
                                theirs[1]))
                .isFalse();
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM debts WHERE replaces_debt_id IS NOT NULL",
                                Long.class))
                .isZero();
    }

    /**
     * Seeded as {@code BillDebtCrossHouseholdIT} seeds its second household, and for the same
     * reason: the instance admits one household through the API.
     *
     * @return their card and the hand-kept debt for it
     */
    private UUID[] seedASecondHouseholdWithACardAndItsDebt() {
        jdbc.execute("DROP INDEX IF EXISTS uq_households_singleton");
        UUID household = UUID.randomUUID();
        UUID owner = UUID.randomUUID();
        UUID card = UUID.randomUUID();
        UUID debt = UUID.randomUUID();
        new TransactionTemplate(transactionManager)
                .executeWithoutResult(
                        status -> {
                            jdbc.update(
                                    "INSERT INTO users (id, email, display_name)"
                                            + " VALUES (?, ?, 'Grace')",
                                    owner,
                                    "grace-follows@example.com");
                            jdbc.update(
                                    "INSERT INTO households (id, name, base_currency)"
                                            + " VALUES (?, 'Elsewhere', 'GBP')",
                                    household);
                            jdbc.update(
                                    """
                                    INSERT INTO household_members (id, household_id, user_id, role)
                                    VALUES (?, ?, ?, 'OWNER')
                                    """,
                                    UUID.randomUUID(),
                                    household,
                                    owner);
                            jdbc.update(
                                    """
                                    INSERT INTO accounts (id, household_id, name, type, currency,
                                                          opening_balance)
                                    VALUES (?, ?, 'Hers', 'CREDIT_CARD', 'GBP', -500)
                                    """,
                                    card,
                                    household);
                            jdbc.update(
                                    """
                                    INSERT INTO debts (id, household_id, name, kind, type,
                                                       currency, apr, minimum_payment,
                                                       anchor_balance, anchor_date, balance_source)
                                    VALUES (?, ?, 'Hers', 'CREDIT_CARD', 'CREDIT_CARD',
                                            'GBP', 24.990, 25.0000, 450.0000, ?, 'CONFIRMED')
                                    """,
                                    debt,
                                    household,
                                    LocalDate.now(ZoneOffset.UTC));
                        });
        return new UUID[] {card, debt};
    }

    // ------------------------------------------------------------------------------- helpers

    private ApiResponse follow(ApiClient client, UUID debt, UUID account) {
        ApiResponse current = client.get("/api/debts/" + debt);
        long version = current.status() == 200 ? current.numberField("version") : 0L;
        return client.post(
                "/api/debts/" + debt + "/follow-card",
                "{\"accountId\":\"%s\",\"version\":%d}".formatted(account, version));
    }

    private static ApiResponse followAt(ApiClient client, UUID debt, UUID account, long version) {
        return client.post(
                "/api/debts/" + debt + "/follow-card",
                "{\"accountId\":\"%s\",\"version\":%d}".formatted(account, version));
    }

    private UUID householdOf(UUID debt) {
        return jdbc.queryForObject("SELECT household_id FROM debts WHERE id = ?", UUID.class, debt);
    }

    private static UUID handKept(ApiClient client, String name, String balance, UUID account) {
        ApiResponse response =
                client.post(
                        "/api/debts",
                        """
                        {"name":"%s","kind":"CREDIT_CARD","type":"CREDIT_CARD","balance":"%s",
                         "balanceDate":"%s","apr":"24.99","minimumPayment":"96.00",
                         "accountId":%s}
                        """
                                .formatted(
                                        name,
                                        balance,
                                        today(),
                                        account == null ? "null" : "\"" + account + "\""));
        if (response.status() != 201) {
            throw new AssertionError("could not create a debt: " + response.body());
        }
        return UUID.fromString(response.stringField("id"));
    }

    private static UUID card(ApiClient client, String name, String opening) {
        return account(client, name, "CREDIT_CARD", opening);
    }

    private static UUID account(ApiClient client, String name, String type, String opening) {
        ApiResponse response =
                client.post(
                        "/api/accounts",
                        """
                        {"name":"%s","type":"%s","currency":"GBP","openingBalance":"%s"}
                        """
                                .formatted(name, type, opening));
        if (response.status() != 201) {
            throw new AssertionError("could not create an account: " + response.body());
        }
        return UUID.fromString(response.stringField("id"));
    }

    private static UUID plannedExtra(ApiClient client, UUID debt, YearMonth month, String amount) {
        ApiResponse response =
                client.post(
                        "/api/debt-plan/planned-extras",
                        "{\"debtId\":\"%s\",\"month\":\"%s\",\"amount\":\"%s\"}"
                                .formatted(debt, month, amount));
        if (response.status() != 201) {
            throw new AssertionError("could not plan an extra: " + response.body());
        }
        return UUID.fromString(response.stringField("id"));
    }

    private static JsonNode row(ApiClient client, UUID id) {
        for (JsonNode candidate :
                JSON.readTree(client.get("/api/debt-plan/planned-extras?size=100").body())
                        .get("content")) {
            if (candidate.get("id").asString().equals(id.toString())) {
                return candidate;
            }
        }
        throw new AssertionError("no planned extra " + id);
    }

    private static BigDecimal debtsInNetWorth(ApiClient client) {
        return new BigDecimal(
                JSON.readTree(client.get("/api/net-worth").body()).get("debts").asString());
    }
}
