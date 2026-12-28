package com.budgetowl.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.UUID;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * {@code GET /api/needs-you/summary} over real HTTP (0.9.0, the redesign's API gap 2).
 *
 * <p>The kinds a bank or a statement name raises are built through their real flows in the tests
 * that own them ({@code BankPairIT}, {@code BankSyncIT}, {@code BankBillMatchIT}, {@code
 * CardExtraBankIT}, {@code CardPaymentQuestionIT}, {@code PaidDownOnceIT}), which each hold the
 * summary to the reads with {@link NeedsYouCounts}; {@code DemoFixtureIT} does it on the demo
 * household. This class covers what is the summary's own: who may read it, the badge's arithmetic,
 * the kinds that need no bank, and that another household is never counted.
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class NeedsYouSummaryIT extends ApiTestBase {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private static LocalDate today() {
        return LocalDate.now(ZoneOffset.UTC);
    }

    private static final String SUMMARY = "/api/needs-you/summary";

    @Autowired private PlatformTransactionManager transactionManager;

    @Test
    void an_unauthenticated_request_is_refused() {
        seedHousehold();

        assertThat(anonymous().get(SUMMARY).status()).isEqualTo(401);
    }

    @Test
    void a_household_with_nothing_to_ask_counts_zero_of_everything() {
        Household household = seedHousehold();

        JsonNode summary = NeedsYouCounts.assertSummaryMatchesReads(household.owner());

        for (String field :
                new String[] {
                    "billAsks",
                    "cardExtraAsks",
                    "cardPaymentAsks",
                    "claimAsks",
                    "heldAsks",
                    "sameOne",
                    "pairQuestions",
                    "paidFromOutside",
                    "billSuggestions",
                    "uncategorised",
                    "total"
                }) {
            assertThat(summary.get(field).asLong()).as(field).isZero();
        }
    }

    @Test
    void rows_that_need_a_category_are_counted_and_add_one_card_to_the_total() {
        Household household = seedHousehold();
        UUID account = createAccount(household.owner(), "Current", null);
        createTransaction(household.owner(), account, "2026-11-01", "-1.0000", null);
        createTransaction(household.owner(), account, "2026-11-02", "-2.0000", null);
        createTransaction(household.owner(), account, "2026-11-03", "-3.0000", null);
        createTransaction(
                household.owner(), account, "2026-11-04", "-4.0000", seededCategoryId("Groceries"));

        JsonNode summary = NeedsYouCounts.assertSummaryMatchesReads(household.owner());

        assertThat(summary.get("uncategorised").asLong()).isEqualTo(3);
        assertThat(summary.get("total").asLong())
                .as("Sort them is one card however many rows wait")
                .isEqualTo(1);
    }

    @Test
    void a_charge_that_looks_like_a_bill_is_one_question_each() {
        Household household = seedHousehold();
        UUID account = createAccount(household.owner(), "Current", "2211");
        for (String payee : new String[] {"NETFLIX.COM", "GYM CLUB"}) {
            for (int back = 2; back >= 0; back--) {
                charge(household.owner(), account, today().minusMonths(back), payee);
            }
        }

        JsonNode summary =
                NeedsYouCounts.assertSummaryMatchesReads(household.owner(), today().toString());

        assertThat(summary.get("billSuggestions").asLong()).isEqualTo(2);
        assertThat(summary.get("uncategorised").asLong()).isEqualTo(6);
        assertThat(summary.get("total").asLong()).isEqualTo(3);
    }

    @Test
    void a_viewer_reads_the_same_counts_on_either_transport() {
        Household household = seedHousehold();
        UUID account = createAccount(household.owner(), "Current", null);
        createTransaction(household.owner(), account, "2026-11-01", "-1.0000", null);
        String owners = household.owner().get(SUMMARY).body();

        ApiResponse cookie = household.viewer().get(SUMMARY);
        ApiResponse bearer = mobile(VIEWER_EMAIL, VIEWER_SECRET, "Alan's phone").get(SUMMARY);

        assertThat(cookie.status()).isEqualTo(200);
        assertThat(cookie.body()).isEqualTo(owners);
        assertThat(bearer.status()).isEqualTo(200);
        assertThat(bearer.body()).isEqualTo(owners);
    }

    @Test
    void a_malformed_date_is_a_400_naming_the_parameter() {
        Household household = seedHousehold();

        ApiResponse refused = household.owner().get(SUMMARY + "?today=next-tuesday");

        assertThat(refused.status()).isEqualTo(400);
        assertThat(refused.body()).contains("\"field\":\"today\"");
    }

    @Test
    void the_summary_carries_counts_only_never_an_amount_or_a_name() throws Exception {
        Household household = seedHousehold();
        UUID account = createAccount(household.owner(), "Current", null);
        for (int back = 2; back >= 0; back--) {
            charge(household.owner(), account, today().minusMonths(back), "NETFLIX.COM");
        }

        JsonNode summary = JSON.readTree(household.owner().get(SUMMARY).body());

        for (JsonNode value : summary) {
            assertThat(value.isIntegralNumber()).as(value.toString()).isTrue();
        }
    }

    @Test
    void another_households_rows_and_charges_are_never_counted() {
        Household household = seedHousehold();
        createAccount(household.owner(), "Current", null);
        seedASecondHouseholdWithAMonthlyCharge();

        JsonNode summary =
                NeedsYouCounts.assertSummaryMatchesReads(household.owner(), today().toString());

        assertThat(summary.get("uncategorised").asLong()).isZero();
        assertThat(summary.get("billSuggestions").asLong()).isZero();
        assertThat(summary.get("total").asLong()).isZero();
    }

    private void charge(ApiClient client, UUID account, LocalDate date, String payee) {
        ApiResponse created =
                client.post(
                        "/api/transactions",
                        """
                        {"accountId":"%s","date":"%s","amount":"-15.49","payeeName":"%s"}
                        """
                                .formatted(account, date, payee));
        assertThat(created.status()).as(created.body()).isEqualTo(201);
    }

    /**
     * Three months of one uncategorised charge in a second household: a suggestion and a work queue
     * there, and neither here. The singleton index is dropped for it, as {@code
     * ImportCrossHouseholdIT} does.
     */
    private void seedASecondHouseholdWithAMonthlyCharge() {
        jdbc.execute("DROP INDEX IF EXISTS uq_households_singleton");
        UUID household = UUID.randomUUID();
        UUID owner = UUID.randomUUID();
        UUID account = UUID.randomUUID();
        UUID payee = UUID.randomUUID();
        new TransactionTemplate(transactionManager)
                .executeWithoutResult(
                        status -> {
                            jdbc.update(
                                    "INSERT INTO users (id, email, display_name) VALUES (?,"
                                            + " 'grace-needs@example.com', 'Grace')",
                                    owner);
                            jdbc.update(
                                    "INSERT INTO households (id, name, base_currency) VALUES (?,"
                                            + " 'Theirs', 'GBP')",
                                    household);
                            jdbc.update(
                                    "INSERT INTO household_members (id, household_id, user_id,"
                                            + " role) VALUES (?, ?, ?, 'OWNER')",
                                    UUID.randomUUID(),
                                    household,
                                    owner);
                            jdbc.update(
                                    "INSERT INTO accounts (id, household_id, name, type,"
                                            + " currency, opening_balance) VALUES (?, ?,"
                                            + " 'Their current', 'CHECKING', 'GBP', 0)",
                                    account,
                                    household);
                            jdbc.update(
                                    "INSERT INTO payees (id, household_id, name) VALUES (?, ?,"
                                            + " 'NETFLIX.COM')",
                                    payee,
                                    household);
                            for (int back = 2; back >= 0; back--) {
                                jdbc.update(
                                        "INSERT INTO transactions (id, household_id, account_id,"
                                                + " date, amount, payee_id) VALUES (?, ?, ?, ?,"
                                                + " -15.4900, ?)",
                                        UUID.randomUUID(),
                                        household,
                                        account,
                                        java.sql.Date.valueOf(today().minusMonths(back)),
                                        payee);
                            }
                        });
    }
}
