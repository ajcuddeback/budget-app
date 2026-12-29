package com.budgetowl.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * "Same one?" and card payments in an import (docs/features/file-import.md rule 13, ADR-0059; #57,
 * #65), over real HTTP against real PostgreSQL.
 *
 * <p>The cases are the ones that would make an import quietly wrong: a recorded row that adopts the
 * wrong line or moves a date something holds, an answer applied to a row nobody asked about, a card
 * paid some other way than Pay a card pays it, a re-import that pays twice, an undo that leaves a
 * transfer, a debt payment or an adopted identity behind, and a race with Pay a card that pays an
 * item twice.
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
@CoversMoneyWrites(
        value = {"ImportWriter#write"},
        writers = {com.budgetowl.imports.service.ImportWriter.class})
class ImportSameOneAndCardIT extends ImportApiTestBase {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private static LocalDate today() {
        return LocalDate.now(ZoneOffset.UTC);
    }

    private static final DateTimeFormatter DAY_FIRST = DateTimeFormatter.ofPattern("dd/MM/uuuu");

    private static final String THEIR_HOUSEHOLD = "Hopper cards";

    @Autowired private PlatformTransactionManager transactionManager;

    @AfterEach
    void restoreTheSingletonIndex() {
        jdbc.update("DELETE FROM households WHERE name = ?", THEIR_HOUSEHOLD);
        jdbc.execute("DROP INDEX IF EXISTS uq_households_singleton");
        jdbc.execute("CREATE UNIQUE INDEX uq_households_singleton ON households ((true))");
    }

    // =========================================================================== #57, Same one

    @Test
    void a_likely_match_names_the_recorded_row_and_what_adopting_it_would_take() {
        Household household = seedHousehold();
        UUID current = createAccount(household.owner(), "Current", "2211");
        UUID typed = createTransaction(household.owner(), current, "2026-08-11", "-54.20", null);

        JsonNode previewed =
                previewOf(household.owner(), current, csv("12/08/2026,CAFE ROYAL,R1,-54.20"));

        JsonNode likely = previewed.get("attention").get(0).get("likelyMatch");
        assertThat(previewed.get("attention").get(0).get("kind").asString())
                .isEqualTo("SUSPECTED_DUPLICATE");
        assertThat(likely.get("transactionId").asString()).isEqualTo(typed.toString());
        assertThat(likely.get("date").asString()).isEqualTo("2026-08-11");
        assertThat(likely.get("amount").asString()).isEqualTo("-54.2000");
        assertThat(likely.get("payeeName").isNull()).isTrue();
        assertThat(likely.get("adoptable").get("date").asBoolean()).isTrue();
        assertThat(likely.get("adoptable").get("payee").asBoolean()).isTrue();
        assertThat(count("import_batches")).isZero();
    }

    @Test
    void same_one_adopts_the_recorded_row_writes_nothing_new_and_a_reimport_finds_it() {
        Household household = seedHousehold();
        UUID current = createAccount(household.owner(), "Current", "2211");
        UUID typed = createTransaction(household.owner(), current, "2026-08-11", "-54.20", null);
        household
                .owner()
                .patch(
                        "/api/transactions/" + typed,
                        "{\"note\":\"lunch\",\"version\":%d}".formatted(versionOf(typed)));
        jdbc.update("UPDATE transactions SET status = 'PENDING' WHERE id = ?", typed);
        byte[] file = csv("12/08/2026,CAFE ROYAL,R1,-54.20");
        JsonNode previewed = previewOf(household.owner(), current, file);

        ApiResponse committed =
                commit(
                        household.owner(),
                        current,
                        "CSV",
                        file,
                        CSV_OPTIONS,
                        previewed.get("previewDigest").asString(),
                        "\"answers\":[{\"row\":2,\"sameOne\":\"SAME\"}]");

        assertThat(committed.status()).as(committed.body()).isEqualTo(201);
        assertThat(committed.numberField("imported")).isZero();
        assertThat(committed.numberField("adopted")).isEqualTo(1);
        assertThat(count("transactions")).as("nothing new was written").isEqualTo(1);
        var row =
                jdbc.queryForMap(
                        """
                        SELECT t.date::text AS date, t.status, t.note, t.external_id,
                               t.import_batch_id, p.name AS payee
                          FROM transactions t LEFT JOIN payees p ON p.id = t.payee_id
                         WHERE t.id = ?
                        """,
                        typed);
        assertThat(row)
                .containsEntry("date", "2026-08-12")
                .containsEntry("status", "CLEARED")
                .containsEntry("note", "lunch")
                .containsEntry("payee", "CAFE ROYAL");
        assertThat((String) row.get("external_id")).as("the bank's identity").isNotBlank();
        assertThat(row.get("import_batch_id"))
                .as("not the batch's own row, so undo never deletes it")
                .isNull();
        assertThat(count("import_adoptions")).isEqualTo(1);

        JsonNode again = previewOf(household.owner(), current, file);
        assertThat(again.get("counts").get("duplicate").asInt())
                .as("the next import of the statement finds it at tier 1")
                .isEqualTo(1);
        assertThat(again.get("counts").get("suspected").asInt()).isZero();
        assertThat(again.get("counts").get("new").asInt()).isZero();
    }

    @Test
    void the_payee_is_taken_only_when_the_recorded_row_has_none() {
        Household household = seedHousehold();
        UUID current = createAccount(household.owner(), "Current", "2211");
        UUID typed = createTransaction(household.owner(), current, "2026-08-11", "-54.20", null);
        household
                .owner()
                .patch(
                        "/api/transactions/" + typed,
                        "{\"payeeName\":\"Royal Cafe\",\"version\":%d}"
                                .formatted(versionOf(typed)));
        byte[] file = csv("11/08/2026,CAFE ROYAL,R1,-54.20");
        JsonNode previewed = previewOf(household.owner(), current, file);
        assertThat(
                        previewed
                                .get("attention")
                                .get(0)
                                .get("likelyMatch")
                                .get("adoptable")
                                .get("payee")
                                .asBoolean())
                .isFalse();

        ApiResponse committed =
                commit(
                        household.owner(),
                        current,
                        "CSV",
                        file,
                        CSV_OPTIONS,
                        previewed.get("previewDigest").asString(),
                        "\"answers\":[{\"row\":2,\"sameOne\":\"SAME\"}]");

        assertThat(committed.status()).isEqualTo(201);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT p.name FROM transactions t JOIN payees p ON p.id = t.payee_id"
                                        + " WHERE t.id = ?",
                                String.class,
                                typed))
                .isEqualTo("Royal Cafe");
        assertThat(count("payees WHERE name = 'CAFE ROYAL'"))
                .as("no payee was made for a line that adopts none")
                .isZero();
    }

    @Test
    void a_transfer_leg_adopts_the_bank_line_but_keeps_its_own_date() {
        Household household = seedHousehold();
        UUID current = createAccount(household.owner(), "Current", "2211");
        UUID savings = createAccount(household.owner(), "Savings", null);
        ApiResponse moved =
                household
                        .owner()
                        .post(
                                "/api/transfers",
                                """
                                {"fromAccountId":"%s","toAccountId":"%s","date":"2026-08-11",
                                 "amount":"54.20"}
                                """
                                        .formatted(current, savings));
        assertThat(moved.status()).isEqualTo(201);
        UUID leg =
                jdbc.queryForObject(
                        "SELECT id FROM transactions WHERE account_id = ?", UUID.class, current);
        byte[] file = csv("12/08/2026,TRANSFER OUT,R1,-54.20");
        JsonNode previewed = previewOf(household.owner(), current, file);
        assertThat(
                        previewed
                                .get("attention")
                                .get(0)
                                .get("likelyMatch")
                                .get("adoptable")
                                .get("date")
                                .asBoolean())
                .as("the response says the date is kept")
                .isFalse();

        ApiResponse committed =
                commit(
                        household.owner(),
                        current,
                        "CSV",
                        file,
                        CSV_OPTIONS,
                        previewed.get("previewDigest").asString(),
                        "\"answers\":[{\"row\":2,\"sameOne\":\"SAME\"}]");

        assertThat(committed.status()).as(committed.body()).isEqualTo(201);
        var row =
                jdbc.queryForMap(
                        "SELECT date::text AS date, external_id, transfer_group_id FROM"
                                + " transactions WHERE id = ?",
                        leg);
        assertThat(row).containsEntry("date", "2026-08-11");
        assertThat(row.get("external_id")).isNotNull();
        assertThat(row.get("transfer_group_id")).as("still half of its transfer").isNotNull();
    }

    @Test
    void a_paid_card_item_keeps_its_date_when_it_adopts() {
        Household household = seedHousehold();
        UUID amex = card(household.owner(), "Amex", "2211", "0.00");
        UUID checking = account(household.owner(), "Checking", "CHECKING", "500.00");
        UUID item = createTransaction(household.owner(), amex, "2026-08-11", "-40.00", null);
        assertThat(
                        payCards(household.owner(), checking, today().toString(), amex, "40.00")
                                .status())
                .isEqualTo(201);
        byte[] file = csv("12/08/2026,SHOP,R1,-40.00");
        JsonNode previewed = previewOf(household.owner(), amex, file);

        ApiResponse committed =
                commit(
                        household.owner(),
                        amex,
                        "CSV",
                        file,
                        CSV_OPTIONS,
                        previewed.get("previewDigest").asString(),
                        "\"answers\":[{\"row\":2,\"sameOne\":\"SAME\"}]");

        assertThat(committed.status()).as(committed.body()).isEqualTo(201);
        assertThat(
                        previewed
                                .get("attention")
                                .get(0)
                                .get("likelyMatch")
                                .get("adoptable")
                                .get("date")
                                .asBoolean())
                .isFalse();
        assertThat(
                        jdbc.queryForObject(
                                "SELECT date::text FROM transactions WHERE id = ?",
                                String.class,
                                item))
                .isEqualTo("2026-08-11");
    }

    @Test
    void undo_gives_an_adopted_row_back_exactly_and_keeps_a_later_edit() {
        Household household = seedHousehold();
        UUID current = createAccount(household.owner(), "Current", "2211");
        UUID typed = createTransaction(household.owner(), current, "2026-08-11", "-54.20", null);
        jdbc.update("UPDATE transactions SET status = 'PENDING' WHERE id = ?", typed);
        byte[] file = csv("12/08/2026,CAFE ROYAL,R1,-54.20");
        JsonNode previewed = previewOf(household.owner(), current, file);
        ApiResponse committed =
                commit(
                        household.owner(),
                        current,
                        "CSV",
                        file,
                        CSV_OPTIONS,
                        previewed.get("previewDigest").asString(),
                        "\"answers\":[{\"row\":2,\"sameOne\":\"SAME\"}]");
        UUID batch = UUID.fromString(committed.stringField("id"));

        ApiResponse undone = household.owner().delete("/api/imports/" + batch);

        assertThat(undone.status()).isEqualTo(204);
        var row =
                jdbc.queryForMap(
                        "SELECT date::text AS date, status, external_id, payee_id FROM"
                                + " transactions WHERE id = ?",
                        typed);
        assertThat(row)
                .containsEntry("date", "2026-08-11")
                .containsEntry("status", "PENDING")
                .containsEntry("external_id", null)
                .containsEntry("payee_id", null);
        assertThat(count("import_adoptions")).isZero();
        assertThat(count("transactions")).as("the recorded row stays").isEqualTo(1);
        assertThat(
                        previewOf(household.owner(), current, file)
                                .get("counts")
                                .get("suspected")
                                .asInt())
                .as("the statement offers it again")
                .isEqualTo(1);
    }

    @Test
    void undo_does_not_overwrite_a_date_somebody_changed_after_the_adoption() {
        Household household = seedHousehold();
        UUID current = createAccount(household.owner(), "Current", "2211");
        UUID typed = createTransaction(household.owner(), current, "2026-08-11", "-54.20", null);
        byte[] file = csv("12/08/2026,CAFE ROYAL,R1,-54.20");
        JsonNode previewed = previewOf(household.owner(), current, file);
        UUID batch =
                UUID.fromString(
                        commit(
                                        household.owner(),
                                        current,
                                        "CSV",
                                        file,
                                        CSV_OPTIONS,
                                        previewed.get("previewDigest").asString(),
                                        "\"answers\":[{\"row\":2,\"sameOne\":\"SAME\"}]")
                                .stringField("id"));
        jdbc.update("UPDATE transactions SET date = DATE '2026-08-20' WHERE id = ?", typed);

        household.owner().delete("/api/imports/" + batch);

        assertThat(
                        jdbc.queryForObject(
                                "SELECT date::text FROM transactions WHERE id = ?",
                                String.class,
                                typed))
                .as("the person's later edit stands")
                .isEqualTo("2026-08-20");
    }

    @Test
    void new_one_skip_and_no_answer_each_do_what_they_say() {
        Household household = seedHousehold();
        UUID current = createAccount(household.owner(), "Current", "2211");
        createTransaction(household.owner(), current, "2026-08-11", "-10.00", null);
        createTransaction(household.owner(), current, "2026-08-11", "-20.00", null);
        createTransaction(household.owner(), current, "2026-08-11", "-30.00", null);
        byte[] file =
                csv(
                        "11/08/2026,ONE,R1,-10.00",
                        "11/08/2026,TWO,R2,-20.00",
                        "11/08/2026,THREE,R3,-30.00");
        JsonNode previewed = previewOf(household.owner(), current, file);
        assertThat(previewed.get("counts").get("suspected").asInt()).isEqualTo(3);

        ApiResponse committed =
                commit(
                        household.owner(),
                        current,
                        "CSV",
                        file,
                        CSV_OPTIONS,
                        previewed.get("previewDigest").asString(),
                        "\"answers\":[{\"row\":2,\"sameOne\":\"NEW\"},{\"row\":3,\"sameOne\":\"SKIP\"}]");

        assertThat(committed.status()).as(committed.body()).isEqualTo(201);
        assertThat(committed.numberField("imported")).as("New one").isEqualTo(1);
        assertThat(committed.numberField("excluded")).as("Skip, and no answer").isEqualTo(2);
        assertThat(count("transactions")).isEqualTo(4);
        assertThat(count("transactions WHERE external_id IS NOT NULL")).isEqualTo(1);
    }

    @Test
    void an_older_client_that_knows_only_the_old_flags_behaves_exactly_as_before() {
        Household household = seedHousehold();
        UUID current = createAccount(household.owner(), "Current", "2211");
        createTransaction(household.owner(), current, "2026-08-11", "-10.00", null);
        createTransaction(household.owner(), current, "2026-08-11", "-20.00", null);
        byte[] file = csv("11/08/2026,ONE,R1,-10.00", "11/08/2026,TWO,R2,-20.00");
        JsonNode previewed = previewOf(household.owner(), current, file);
        String digest = previewed.get("previewDigest").asString();

        ApiResponse none =
                commit(household.owner(), current, "CSV", file, CSV_OPTIONS, digest, null);
        assertThat(none.numberField("imported")).as("left out by default").isZero();
        assertThat(none.numberField("excluded")).isEqualTo(2);
        household.owner().delete("/api/imports/" + none.stringField("id"));

        ApiResponse some =
                commit(
                        household.owner(),
                        current,
                        "CSV",
                        file,
                        CSV_OPTIONS,
                        digest,
                        "\"overrides\":[{\"row\":3,\"include\":true}]");
        assertThat(some.numberField("imported")).as("include means New one").isEqualTo(1);
        household.owner().delete("/api/imports/" + some.stringField("id"));

        ApiResponse all =
                commit(
                        household.owner(),
                        current,
                        "CSV",
                        file,
                        CSV_OPTIONS,
                        digest,
                        "\"suspectedDuplicates\":\"INCLUDE\"");
        assertThat(all.numberField("imported")).isEqualTo(2);
        assertThat(count("import_adoptions")).isZero();
        assertThat(count("import_pairs")).isZero();
    }

    @Test
    void an_answer_names_only_a_likely_match_and_only_once() {
        Household household = seedHousehold();
        UUID current = createAccount(household.owner(), "Current", "2211");
        createTransaction(household.owner(), current, "2026-08-11", "-10.00", null);
        byte[] file = csv("11/08/2026,ONE,R1,-10.00", "11/08/2026,TWO,R2,-77.00");
        JsonNode previewed = previewOf(household.owner(), current, file);
        String digest = previewed.get("previewDigest").asString();

        ApiResponse aNewRow =
                commit(
                        household.owner(),
                        current,
                        "CSV",
                        file,
                        CSV_OPTIONS,
                        digest,
                        "\"answers\":[{\"row\":3,\"sameOne\":\"SAME\"}]");
        ApiResponse notInTheFile =
                commit(
                        household.owner(),
                        current,
                        "CSV",
                        file,
                        CSV_OPTIONS,
                        digest,
                        "\"answers\":[{\"row\":100,\"sameOne\":\"SAME\"}]");
        ApiResponse twice =
                commit(
                        household.owner(),
                        current,
                        "CSV",
                        file,
                        CSV_OPTIONS,
                        digest,
                        "\"answers\":[{\"row\":2,\"sameOne\":\"SAME\"},{\"row\":2,\"sameOne\":\"NEW\"}]");
        ApiResponse noAnswer =
                commit(
                        household.owner(),
                        current,
                        "CSV",
                        file,
                        CSV_OPTIONS,
                        digest,
                        "\"answers\":[{\"row\":2}]");

        assertThat(aNewRow.status()).isEqualTo(400);
        assertThat(aNewRow.body()).contains("\"field\":\"answers\"");
        assertThat(notInTheFile.status()).isEqualTo(400);
        assertThat(twice.status()).isEqualTo(400);
        assertThat(noAnswer.status()).isEqualTo(400);
        assertThat(count("import_batches")).as("each refusal wrote nothing").isZero();
    }

    @Test
    void the_client_never_names_the_recorded_row_and_an_unknown_property_is_refused() {
        Household household = seedHousehold();
        UUID current = createAccount(household.owner(), "Current", "2211");
        UUID typed = createTransaction(household.owner(), current, "2026-08-11", "-10.00", null);
        byte[] file = csv("11/08/2026,ONE,R1,-10.00");
        JsonNode previewed = previewOf(household.owner(), current, file);

        ApiResponse refused =
                commit(
                        household.owner(),
                        current,
                        "CSV",
                        file,
                        CSV_OPTIONS,
                        previewed.get("previewDigest").asString(),
                        "\"answers\":[{\"row\":2,\"sameOne\":\"SAME\",\"transactionId\":\""
                                + typed
                                + "\"}]");

        assertThat(refused.status()).isEqualTo(400);
        assertThat(count("transactions WHERE external_id IS NOT NULL")).isZero();
    }

    @Test
    void a_likely_match_that_changed_since_the_preview_is_refused_by_the_digest() {
        Household household = seedHousehold();
        UUID current = createAccount(household.owner(), "Current", "2211");
        UUID typed = createTransaction(household.owner(), current, "2026-08-11", "-10.00", null);
        byte[] file = csv("11/08/2026,ONE,R1,-10.00");
        JsonNode previewed = previewOf(household.owner(), current, file);
        jdbc.update("DELETE FROM transactions WHERE id = ?", typed);
        UUID another = createTransaction(household.owner(), current, "2026-08-11", "-10.00", null);

        ApiResponse stale =
                commit(
                        household.owner(),
                        current,
                        "CSV",
                        file,
                        CSV_OPTIONS,
                        previewed.get("previewDigest").asString(),
                        "\"answers\":[{\"row\":2,\"sameOne\":\"SAME\"}]");

        assertThat(stale.status()).isEqualTo(409);
        assertThat(stale.stringField("code")).isEqualTo("import-preview-stale");
        assertThat(count("import_batches")).isZero();
        assertThat(
                        jdbc.queryForObject(
                                "SELECT external_id FROM transactions WHERE id = ?",
                                String.class,
                                another))
                .isNull();
    }

    // ========================================================================= #65, recognition

    @Test
    void a_cards_last_four_as_a_whole_word_suggests_that_card() {
        Household household = seedHousehold();
        UUID current = createAccount(household.owner(), "Current", "2211");
        UUID amex = card(household.owner(), "Gold", "1234", "0.00");
        card(household.owner(), "Platinum", "5678", "0.00");

        JsonNode previewed =
                previewOf(
                        household.owner(),
                        current,
                        csv(
                                "03/08/2026,PAYMENT TO CARD 1234,R1,-300.00",
                                "04/08/2026,PAYMENT 991234,R2,-10.00",
                                "05/08/2026,REF 12345,R3,-11.00"));

        assertThat(previewed.get("cardPayments")).as("only the whole word").hasSize(1);
        JsonNode asked = previewed.get("cardPayments").get(0);
        assertThat(asked.get("row").asInt()).as("the first data row").isEqualTo(2);
        assertThat(asked.get("cardPayment").get("side").asString()).isEqualTo("BANK");
        assertThat(asked.get("cardPayment").get("why").asString()).isEqualTo("LAST_FOUR");
        assertThat(asked.get("cardPayment").get("suggested").asString()).isEqualTo(amex.toString());
        assertThat(asked.get("cardPayment").get("cards")).hasSize(2);
        assertThat(count("transactions")).as("a preview writes nothing").isZero();
    }

    @Test
    void a_phrase_with_an_issuer_word_suggests_the_card_whose_name_says_it() {
        Household household = seedHousehold();
        UUID current = createAccount(household.owner(), "Current", "2211");
        UUID amex = card(household.owner(), "My American Express", null, "0.00");
        card(household.owner(), "Visa", null, "0.00");

        JsonNode previewed =
                previewOf(
                        household.owner(),
                        current,
                        csv(
                                "03/08/2026,AMEX EPAYMENT,R1,-300.00",
                                "04/08/2026,AUTOPAY,R2,-20.00",
                                "05/08/2026,AMEX GROCERY,R3,-21.00"));

        assertThat(previewed.get("cardPayments"))
                .as("a phrase needs an issuer word, and an issuer word a phrase")
                .hasSize(1);
        JsonNode asked = previewed.get("cardPayments").get(0).get("cardPayment");
        assertThat(asked.get("why").asString()).isEqualTo("ISSUER");
        assertThat(asked.get("suggested").asString()).isEqualTo(amex.toString());
    }

    @Test
    void an_issuer_that_names_no_card_or_two_suggests_none_but_still_asks() {
        Household household = seedHousehold();
        UUID current = createAccount(household.owner(), "Current", "2211");
        card(household.owner(), "Gold", null, "0.00");
        card(household.owner(), "Platinum", null, "0.00");

        JsonNode previewed =
                previewOf(household.owner(), current, csv("03/08/2026,AMEX EPAYMENT,R1,-300.00"));

        JsonNode asked = previewed.get("cardPayments").get(0).get("cardPayment");
        assertThat(asked.get("suggested").isNull()).isTrue();
        assertThat(asked.get("why").asString()).isEqualTo("ISSUER");
        assertThat(asked.get("cards")).hasSize(2);
    }

    @Test
    void nothing_is_asked_without_an_open_card_in_the_rows_currency_or_for_money_in() {
        Household household = seedHousehold();
        UUID current = createAccount(household.owner(), "Current", "2211");
        UUID eur = account(household.owner(), "Euro card", "CREDIT_CARD", "EUR", "0.00");
        byte[] file =
                csv("03/08/2026,AMEX EPAYMENT,R1,-300.00", "04/08/2026,AMEX EPAYMENT,R2,50.00");

        assertThat(previewOf(household.owner(), current, file).get("cardPayments")).isEmpty();

        UUID gbp = card(household.owner(), "Amex", null, "0.00");
        JsonNode previewed = previewOf(household.owner(), current, file);
        assertThat(previewed.get("cardPayments")).as("the outgoing row only").hasSize(1);
        assertThat(previewed.get("cardPayments").get(0).get("cardPayment").get("cards"))
                .extracting(card -> card.get("accountId").asString())
                .containsExactly(gbp.toString())
                .doesNotContain(eur.toString());

        household.owner().post("/api/accounts/" + gbp + "/archive", null);
        assertThat(previewOf(household.owner(), current, file).get("cardPayments"))
                .as("an archived card is not offered")
                .isEmpty();
    }

    // ================================================================= #65, one card, as Pay a
    // card

    @Test
    void one_card_is_paid_exactly_as_pay_a_card_pays_it() {
        Household household = seedHousehold();
        UUID current = createAccount(household.owner(), "Current", "2211");
        UUID amex = card(household.owner(), "Amex", "1234", "-1000.00");
        UUID older = createTransaction(household.owner(), amex, "2026-08-01", "-40.00", null);
        UUID newer = createTransaction(household.owner(), amex, "2026-08-03", "-30.00", null);
        UUID bill = bill(household.owner(), "Amex payment", "100.00", 15);
        UUID debt = manualDebt(household.owner(), "Amex debt", amex, "1000.00", "25.00", bill);
        byte[] file = csv(today().format(DAY_FIRST) + ",AMEX EPAYMENT 1234,R1,-50.00");
        JsonNode previewed = previewOf(household.owner(), current, file);

        ApiResponse committed =
                commit(
                        household.owner(),
                        current,
                        "CSV",
                        file,
                        CSV_OPTIONS,
                        previewed.get("previewDigest").asString(),
                        "\"cardPayments\":[{\"row\":2,\"kind\":\"CARD\",\"cardAccountId\":\""
                                + amex
                                + "\"}]");

        assertThat(committed.status()).as(committed.body()).isEqualTo(201);
        assertThat(committed.numberField("imported")).isEqualTo(1);
        assertThat(committed.numberField("cardPayments")).isEqualTo(1);
        UUID batch = UUID.fromString(committed.stringField("id"));
        assertThat(count("transactions WHERE transfer_group_id IS NOT NULL")).isEqualTo(2);
        assertThat(
                        count(
                                "transactions WHERE transfer_group_id IS NOT NULL AND"
                                        + " import_batch_id = '"
                                        + batch
                                        + "'"))
                .as("both legs carry the batch")
                .isEqualTo(2);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT external_id FROM transactions WHERE amount < 0 AND"
                                        + " account_id = ? AND transfer_group_id IS NOT NULL",
                                String.class,
                                current))
                .as("the leaving leg is the bank line")
                .startsWith("ref1:");
        assertThat(count("transactions WHERE payee_id IS NOT NULL"))
                .as("a transfer has no payee")
                .isZero();
        assertThat(count("payees")).isZero();
        assertThat(stillOwed(older)).as("the oldest item, in full").isEqualByComparingTo("0");
        assertThat(stillOwed(newer)).as("the rest on the next").isEqualByComparingTo("20.00");
        assertThat(count("debt_payments")).as("the debt's payment").isEqualTo(1);
        assertThat(household.owner().get("/api/debts/" + debt).stringField("balance"))
                .isEqualTo("966.6700");
        assertThat(
                        jdbc.queryForObject(
                                "SELECT status || '/' || status_source FROM bill_occurrences WHERE"
                                        + " bill_id = ?",
                                String.class,
                                bill))
                .as("the bill that pays the card's debt")
                .isEqualTo("PAID/AUTO_MATCHED");
        assertThat(accountBalance(household.owner(), current)).isEqualByComparingTo("50.0000");
    }

    @Test
    void a_reimport_of_a_paid_line_is_a_tier_one_duplicate_and_pays_nothing_twice() {
        Household household = seedHousehold();
        UUID current = createAccount(household.owner(), "Current", "2211");
        UUID amex = card(household.owner(), "Amex", "1234", "0.00");
        byte[] file = csv("03/08/2026,AMEX EPAYMENT 1234,R1,-50.00");
        JsonNode previewed = previewOf(household.owner(), current, file);
        commit(
                household.owner(),
                current,
                "CSV",
                file,
                CSV_OPTIONS,
                previewed.get("previewDigest").asString(),
                "\"cardPayments\":[{\"row\":2,\"kind\":\"CARD\",\"cardAccountId\":\""
                        + amex
                        + "\"}]");

        JsonNode again = previewOf(household.owner(), current, file);

        assertThat(again.get("counts").get("duplicate").asInt()).isEqualTo(1);
        assertThat(again.get("counts").get("new").asInt()).isZero();
        assertThat(again.get("cardPayments")).isEmpty();
        assertThat(count("transactions")).as("two legs, once").isEqualTo(2);
    }

    @Test
    void an_unanswered_or_not_a_card_payment_line_is_an_ordinary_row_as_it_always_was() {
        Household household = seedHousehold();
        UUID current = createAccount(household.owner(), "Current", "2211");
        UUID amex = card(household.owner(), "Amex", "1234", "0.00");
        byte[] file =
                csv(
                        "03/08/2026,AMEX EPAYMENT 1234,R1,-50.00",
                        "04/08/2026,AMEX EPAYMENT 1234,R2,-60.00");
        JsonNode previewed = previewOf(household.owner(), current, file);

        ApiResponse committed =
                commit(
                        household.owner(),
                        current,
                        "CSV",
                        file,
                        CSV_OPTIONS,
                        previewed.get("previewDigest").asString(),
                        "\"cardPayments\":[{\"row\":2,\"kind\":\"NOT_CARD\"}]");

        assertThat(committed.status()).as(committed.body()).isEqualTo(201);
        assertThat(committed.numberField("imported")).isEqualTo(2);
        assertThat(count("transactions WHERE transfer_group_id IS NULL")).isEqualTo(2);
        assertThat(count("transactions WHERE transfer_group_id IS NOT NULL")).isZero();
        assertThat(count("import_card_rules")).as("Not a card payment saves nothing").isZero();
        assertThat(accountBalance(household.owner(), amex)).isEqualByComparingTo("0.0000");
    }

    // ====================================================================== #65, split across
    // cards

    @Test
    void a_split_pays_each_card_in_one_group_that_remembers_the_bank_line() {
        Household household = seedHousehold();
        UUID current = createAccount(household.owner(), "Current", "2211");
        UUID amex = card(household.owner(), "Amex", "1234", "0.00");
        UUID visa = card(household.owner(), "Visa", "5678", "0.00");
        createTransaction(household.owner(), amex, "2026-08-01", "-100.00", null);
        byte[] file = csv("03/08/2026,CARD PMT 1234 5678,R1,-300.00");
        JsonNode previewed = previewOf(household.owner(), current, file);
        String split =
                "\"cardPayments\":[{\"row\":2,\"kind\":\"SPLIT\",\"parts\":[{\"cardAccountId\":\"%s\",\"amount\":\"180.00\"},{\"cardAccountId\":\"%s\",\"amount\":\"120.00\"}]}]"
                        .formatted(amex, visa);

        ApiResponse committed =
                commit(
                        household.owner(),
                        current,
                        "CSV",
                        file,
                        CSV_OPTIONS,
                        previewed.get("previewDigest").asString(),
                        split);

        assertThat(committed.status()).as(committed.body()).isEqualTo(201);
        assertThat(count("card_payment_groups")).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT external_id FROM card_payment_groups", String.class))
                .as("the group holds the bank line")
                .startsWith("ref1:");
        assertThat(count("transactions WHERE transfer_group_id IS NOT NULL")).isEqualTo(4);
        assertThat(count("transactions WHERE external_id IS NOT NULL"))
                .as(
                        "the first leaving leg carries the line too, so the unique index covers a split")
                .isEqualTo(1);
        assertThat(accountBalance(household.owner(), current)).isEqualByComparingTo("-200.0000");
        assertThat(accountBalance(household.owner(), amex)).isEqualByComparingTo("80.0000");
        assertThat(accountBalance(household.owner(), visa)).isEqualByComparingTo("120.0000");
        assertThat(count("card_item_payments")).as("the item was paid").isEqualTo(1);

        JsonNode again = previewOf(household.owner(), current, file);
        assertThat(again.get("counts").get("duplicate").asInt())
                .as("tier 1 checks the group")
                .isEqualTo(1);
        assertThat(again.get("cardPayments")).isEmpty();
        assertThat(count("import_card_rules")).as("a split saves nothing").isZero();
    }

    @Test
    void a_split_must_be_two_to_five_offered_cards_adding_up_exactly() {
        Household household = seedHousehold();
        UUID current = createAccount(household.owner(), "Current", "2211");
        UUID amex = card(household.owner(), "Amex", "1234", "0.00");
        UUID visa = card(household.owner(), "Visa", "5678", "0.00");
        byte[] file = csv("03/08/2026,CARD PMT 1234 5678,R1,-300.00");
        String digest = previewOf(household.owner(), current, file).get("previewDigest").asString();
        String one = "{\"cardAccountId\":\"%s\",\"amount\":\"%s\"}";

        List<ApiResponse> refused = new ArrayList<>();
        // Adds to 299.99, to 300.01, one part, the same card twice, a non-card account, an amount
        // that is not an amount, zero.
        for (String parts :
                List.of(
                        one.formatted(amex, "180.00") + "," + one.formatted(visa, "119.99"),
                        one.formatted(amex, "180.00") + "," + one.formatted(visa, "120.01"),
                        one.formatted(amex, "300.00"),
                        one.formatted(amex, "150.00") + "," + one.formatted(amex, "150.00"),
                        one.formatted(amex, "150.00") + "," + one.formatted(current, "150.00"),
                        one.formatted(amex, "150.00") + "," + one.formatted(visa, "1e2"),
                        one.formatted(amex, "300.00") + "," + one.formatted(visa, "0"))) {
            refused.add(
                    commit(
                            household.owner(),
                            current,
                            "CSV",
                            file,
                            CSV_OPTIONS,
                            digest,
                            "\"cardPayments\":[{\"row\":2,\"kind\":\"SPLIT\",\"parts\":[%s]}]"
                                    .formatted(parts)));
        }
        String six =
                String.join(",", java.util.Collections.nCopies(6, one.formatted(amex, "50.00")));
        refused.add(
                commit(
                        household.owner(),
                        current,
                        "CSV",
                        file,
                        CSV_OPTIONS,
                        digest,
                        "\"cardPayments\":[{\"row\":2,\"kind\":\"SPLIT\",\"parts\":[%s]}]"
                                .formatted(six)));

        assertThat(refused).extracting(ApiResponse::status).containsOnly(400);
        assertThat(count("import_batches")).isZero();
        assertThat(count("transactions")).isZero();
    }

    // ============================================================== #65, pair with the card's own
    // row

    @Test
    void a_line_is_paired_with_the_cards_own_row_and_ends_as_a_pay_a_card_payment_does() {
        Household household = seedHousehold();
        UUID current = createAccount(household.owner(), "Current", "2211");
        UUID amex = card(household.owner(), "Amex", "1234", "-1000.00");
        UUID older = createTransaction(household.owner(), amex, "2026-08-01", "-200.00", null);
        UUID newer = createTransaction(household.owner(), amex, "2026-08-02", "-150.00", null);
        UUID theirRow = createTransaction(household.owner(), amex, "2026-08-04", "300.00", null);
        UUID debt = manualDebt(household.owner(), "Amex debt", amex, "1000.00", "25.00", null);
        byte[] file =
                csv(today().minusDays(3).format(DAY_FIRST) + ",AMEX EPAYMENT 1234,R1,-300.00");
        jdbc.update(
                "UPDATE transactions SET date = ? WHERE id = ?", today().minusDays(2), theirRow);
        JsonNode previewed = previewOf(household.owner(), current, file);
        JsonNode choice =
                previewed.get("cardPayments").get(0).get("cardPayment").get("cards").get(0);
        assertThat(choice.get("pairWith").get("transactionId").asString())
                .isEqualTo(theirRow.toString());

        ApiResponse committed =
                commit(
                        household.owner(),
                        current,
                        "CSV",
                        file,
                        CSV_OPTIONS,
                        previewed.get("previewDigest").asString(),
                        "\"cardPayments\":[{\"row\":2,\"kind\":\"PAIR\",\"cardAccountId\":\""
                                + amex
                                + "\"}]");

        assertThat(committed.status()).as(committed.body()).isEqualTo(201);
        assertThat(committed.numberField("cardPayments")).isEqualTo(1);
        assertThat(count("transactions")).as("two items, the card's row, the bank's").isEqualTo(4);
        UUID group =
                jdbc.queryForObject(
                        "SELECT transfer_group_id FROM transactions WHERE id = ?",
                        UUID.class,
                        theirRow);
        assertThat(group).isNotNull();
        var legs =
                jdbc.queryForList(
                        "SELECT account_id, date::text AS date, external_id, payee_id, category_id"
                                + " FROM transactions WHERE transfer_group_id = ? ORDER BY amount",
                        group);
        assertThat(legs).hasSize(2);
        assertThat(legs.get(0).get("date"))
                .as("each leg keeps its own date")
                .isEqualTo(today().minusDays(3).toString());
        assertThat(legs.get(1).get("date")).isEqualTo(today().minusDays(2).toString());
        assertThat(legs.get(0).get("external_id")).as("the bank's identity stays").isNotNull();
        assertThat(legs.get(0).get("payee_id")).as("a transfer has no payee").isNull();
        assertThat(stillOwed(older))
                .as("items oldest first, as Pay a card")
                .isEqualByComparingTo("0");
        assertThat(stillOwed(newer)).isEqualByComparingTo("50.00");
        assertThat(count("debt_payments")).as("and the debt payment Pay a card logs").isEqualTo(1);
        assertThat(household.owner().get("/api/debts/" + debt).stringField("balance"))
                .isEqualTo("716.6700");
        assertThat(count("import_pairs")).isEqualTo(1);

        UUID batch = UUID.fromString(committed.stringField("id"));
        ApiResponse undone = household.owner().delete("/api/imports/" + batch);

        assertThat(undone.status()).as(undone.body()).isEqualTo(204);
        assertThat(count("transactions")).as("the bank's row went, the card's stays").isEqualTo(3);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT transfer_group_id FROM transactions WHERE id = ?",
                                UUID.class,
                                theirRow))
                .as("split back into an ordinary row")
                .isNull();
        assertThat(count("card_item_payments")).as("the items are unpaid again").isZero();
        assertThat(count("debt_payments")).isZero();
        assertThat(count("import_pairs")).isZero();
    }

    @Test
    void a_cards_cash_back_is_never_offered_for_pairing_and_the_import_commits() {
        Household household = seedHousehold();
        UUID current = createAccount(household.owner(), "Current", "2211");
        UUID amex = card(household.owner(), "Amex", "1234", "-1000.00");
        // A statement credit of the payment's amount, inside the 3-day window (#148).
        ApiResponse credit =
                household
                        .owner()
                        .post(
                                "/api/accounts/" + amex + "/cash-back",
                                "{\"amount\":\"300.00\",\"date\":\"%s\"}"
                                        .formatted(today().minusDays(2)));
        assertThat(credit.status()).as(credit.body()).isEqualTo(201);
        UUID creditRow = UUID.fromString(credit.stringField("transactionId"));
        byte[] file =
                csv(today().minusDays(3).format(DAY_FIRST) + ",AMEX EPAYMENT 1234,R1,-300.00");

        JsonNode previewed = previewOf(household.owner(), current, file);
        JsonNode choice =
                previewed.get("cardPayments").get(0).get("cardPayment").get("cards").get(0);
        assertThat(choice.get("pairWith").isNull()).as("cash back is not a payment").isTrue();

        ApiResponse committed =
                commit(
                        household.owner(),
                        current,
                        "CSV",
                        file,
                        CSV_OPTIONS,
                        previewed.get("previewDigest").asString(),
                        "\"cardPayments\":[{\"row\":2,\"kind\":\"CARD\",\"cardAccountId\":\""
                                + amex
                                + "\"}]");

        assertThat(committed.status()).as(committed.body()).isEqualTo(201);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT transfer_group_id FROM transactions WHERE id = ?",
                                UUID.class,
                                creditRow))
                .as("the cash back stays money in, not a transfer leg")
                .isNull();
        assertThat(count("card_cash_backs")).isEqualTo(1);
    }

    @Test
    void with_cash_back_and_a_real_payment_on_the_card_the_real_one_is_offered() {
        Household household = seedHousehold();
        UUID current = createAccount(household.owner(), "Current", "2211");
        UUID amex = card(household.owner(), "Amex", "1234", "-1000.00");
        ApiResponse credit =
                household
                        .owner()
                        .post(
                                "/api/accounts/" + amex + "/cash-back",
                                "{\"amount\":\"300.00\",\"date\":\"%s\"}"
                                        .formatted(today().minusDays(3)));
        assertThat(credit.status()).as(credit.body()).isEqualTo(201);
        UUID theirRow =
                createTransaction(
                        household.owner(), amex, today().minusDays(2).toString(), "300.00", null);
        byte[] file =
                csv(today().minusDays(3).format(DAY_FIRST) + ",AMEX EPAYMENT 1234,R1,-300.00");

        JsonNode previewed = previewOf(household.owner(), current, file);
        JsonNode choice =
                previewed.get("cardPayments").get(0).get("cardPayment").get("cards").get(0);
        assertThat(choice.get("pairWith").get("transactionId").asString())
                .isEqualTo(theirRow.toString());

        ApiResponse committed =
                commit(
                        household.owner(),
                        current,
                        "CSV",
                        file,
                        CSV_OPTIONS,
                        previewed.get("previewDigest").asString(),
                        "\"cardPayments\":[{\"row\":2,\"kind\":\"PAIR\",\"cardAccountId\":\""
                                + amex
                                + "\"}]");

        assertThat(committed.status()).as(committed.body()).isEqualTo(201);
        assertThat(count("import_pairs")).isEqualTo(1);
    }

    @Test
    void a_cards_row_that_is_already_half_of_a_transfer_is_not_offered_for_pairing() {
        Household household = seedHousehold();
        UUID current = createAccount(household.owner(), "Current", "2211");
        UUID savings = createAccount(household.owner(), "Savings", null);
        UUID amex = card(household.owner(), "Amex", "1234", "-1000.00");
        household
                .owner()
                .post(
                        "/api/transfers",
                        """
                        {"fromAccountId":"%s","toAccountId":"%s","date":"2026-08-04",
                         "amount":"300.00"}
                        """
                                .formatted(savings, amex));

        JsonNode previewed =
                previewOf(
                        household.owner(),
                        current,
                        csv("03/08/2026,AMEX EPAYMENT 1234,R1,-300.00"));

        JsonNode choice =
                previewed.get("cardPayments").get(0).get("cardPayment").get("cards").get(0);
        assertThat(choice.get("pairWith").isNull()).isTrue();
    }

    @Test
    void a_pair_is_only_offered_for_a_card_the_preview_matched_and_never_by_id() {
        Household household = seedHousehold();
        UUID current = createAccount(household.owner(), "Current", "2211");
        UUID amex = card(household.owner(), "Amex", "1234", "0.00");
        byte[] file = csv("03/08/2026,AMEX EPAYMENT 1234,R1,-300.00");
        String digest = previewOf(household.owner(), current, file).get("previewDigest").asString();

        ApiResponse nothingToPair =
                commit(
                        household.owner(),
                        current,
                        "CSV",
                        file,
                        CSV_OPTIONS,
                        digest,
                        "\"cardPayments\":[{\"row\":2,\"kind\":\"PAIR\",\"cardAccountId\":\""
                                + amex
                                + "\"}]");

        assertThat(nothingToPair.status()).isEqualTo(400);
        assertThat(nothingToPair.body()).contains("\"field\":\"cardPayments\"");
        assertThat(count("transactions")).isZero();
    }

    // ================================================================ #65, the card's own
    // statement

    @Test
    void an_incoming_row_on_a_card_offers_the_other_accounts_payment_and_pairs_on_yes() {
        Household household = seedHousehold();
        UUID current = createAccount(household.owner(), "Current", "2211");
        UUID amex = card(household.owner(), "Amex", "1234", "-1000.00");
        UUID older = createTransaction(household.owner(), amex, "2026-08-01", "-200.00", null);
        UUID theirs = createTransaction(household.owner(), current, "2026-08-10", "-80.00", null);
        byte[] file = csv("12/08/2026,PAYMENT THANK YOU,R1,80.00", "13/08/2026,REFUND,R2,5.00");
        JsonNode previewed = previewOf(household.owner(), amex, file);
        assertThat(previewed.get("cardPayments")).as("only the row that has a match").hasSize(1);
        JsonNode asked = previewed.get("cardPayments").get(0).get("cardPayment");
        assertThat(asked.get("side").asString()).isEqualTo("CARD");
        assertThat(asked.get("pairWith").get("transactionId").asString())
                .isEqualTo(theirs.toString());
        assertThat(asked.get("pairWith").get("date").asString()).isEqualTo("2026-08-10");

        ApiResponse committed =
                commit(
                        household.owner(),
                        amex,
                        "CSV",
                        file,
                        CSV_OPTIONS,
                        previewed.get("previewDigest").asString(),
                        "\"cardPayments\":[{\"row\":2,\"kind\":\"PAIR\"}]");

        assertThat(committed.status()).as(committed.body()).isEqualTo(201);
        assertThat(committed.numberField("imported")).isEqualTo(2);
        UUID group =
                jdbc.queryForObject(
                        "SELECT transfer_group_id FROM transactions WHERE id = ?",
                        UUID.class,
                        theirs);
        assertThat(group).isNotNull();
        assertThat(count("transactions WHERE transfer_group_id = '" + group + "'")).isEqualTo(2);
        assertThat(stillOwed(older))
                .as("the payment paid the card's item")
                .isEqualByComparingTo("120.00");
        assertThat(count("transactions")).as("one new row paired, one ordinary").isEqualTo(4);

        ApiResponse undone =
                household.owner().delete("/api/imports/" + committed.stringField("id"));

        assertThat(undone.status()).as(undone.body()).isEqualTo(204);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT transfer_group_id FROM transactions WHERE id = ?",
                                UUID.class,
                                theirs))
                .isNull();
        assertThat(count("transactions"))
                .as("the file's rows went; the typed ones stay")
                .isEqualTo(2);
        assertThat(count("card_item_payments")).isZero();
    }

    @Test
    void an_incoming_card_row_is_never_offered_a_payment_a_debt_payment_names() {
        // #170: that row is a loan's payment; pairing it would make it a transfer leg too.
        Household household = seedHousehold();
        UUID current = createAccount(household.owner(), "Current", "2211");
        UUID amex = card(household.owner(), "Amex", "1234", "-1000.00");
        UUID theirs = createTransaction(household.owner(), current, "2026-08-10", "-80.00", null);
        ApiResponse loan =
                household
                        .owner()
                        .post(
                                "/api/debts",
                                """
                                {"name":"Car loan","kind":"INSTALLMENT","type":"CAR_LOAN",
                                 "balance":"5000.00","balanceDate":"2026-07-01","apr":"6",
                                 "minimumPayment":"80"}
                                """);
        assertThat(loan.status()).as(loan.body()).isEqualTo(201);
        ApiResponse linked =
                household
                        .owner()
                        .post(
                                "/api/debts/" + loan.stringField("id") + "/payments",
                                ("{\"paidDate\":\"2026-08-10\",\"amount\":\"80.00\","
                                                + "\"transactionId\":\"%s\",\"recordTransaction\":false}")
                                        .formatted(theirs));
        assertThat(linked.status()).as(linked.body()).isEqualTo(201);
        byte[] file = csv("12/08/2026,PAYMENT THANK YOU,R1,80.00");

        JsonNode previewed = previewOf(household.owner(), amex, file);

        assertThat(previewed.get("cardPayments")).as("nothing to pair it with").isEmpty();
        assertThat(
                        commit(
                                        household.owner(),
                                        amex,
                                        "CSV",
                                        file,
                                        CSV_OPTIONS,
                                        previewed.get("previewDigest").asString(),
                                        null)
                                .numberField("imported"))
                .isEqualTo(1);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT transfer_group_id FROM transactions WHERE id = ?",
                                UUID.class,
                                theirs))
                .isNull();
    }

    @Test
    void an_incoming_card_row_with_no_match_imports_as_it_always_did() {
        Household household = seedHousehold();
        UUID amex = card(household.owner(), "Amex", "1234", "0.00");
        byte[] file = csv("12/08/2026,PAYMENT THANK YOU,R1,80.00");

        JsonNode previewed = previewOf(household.owner(), amex, file);

        assertThat(previewed.get("cardPayments")).isEmpty();
        assertThat(
                        commit(
                                        household.owner(),
                                        amex,
                                        "CSV",
                                        file,
                                        CSV_OPTIONS,
                                        previewed.get("previewDigest").asString(),
                                        null)
                                .numberField("imported"))
                .isEqualTo(1);
    }

    // ============================================================================== #65, the rules

    @Test
    void a_chosen_card_is_remembered_as_a_rule_that_only_pre_selects_and_can_be_removed() {
        Household household = seedHousehold();
        UUID current = createAccount(household.owner(), "Current", "2211");
        UUID gold = card(household.owner(), "Gold", null, "0.00");
        card(household.owner(), "Platinum", null, "0.00");
        byte[] first = csv("03/08/2026,AMEX EPAYMENT 1234567,R1,-300.00");
        JsonNode previewed = previewOf(household.owner(), current, first);
        assertThat(
                        previewed
                                .get("cardPayments")
                                .get(0)
                                .get("cardPayment")
                                .get("suggested")
                                .isNull())
                .isTrue();
        commit(
                household.owner(),
                current,
                "CSV",
                first,
                CSV_OPTIONS,
                previewed.get("previewDigest").asString(),
                "\"cardPayments\":[{\"row\":2,\"kind\":\"CARD\",\"cardAccountId\":\""
                        + gold
                        + "\"}]");

        ApiResponse listed = household.owner().get("/api/accounts/" + gold + "/import-card-rules");
        assertThat(listed.status()).isEqualTo(200);
        JsonNode rule = JSON.readTree(listed.body()).get("content").get(0);
        assertThat(rule.get("pattern").asString()).isEqualTo("AMEX EPAYMENT");

        JsonNode next =
                previewOf(
                        household.owner(),
                        current,
                        csv("03/09/2026,Amex Epayment 9988776,R9,-45.00"));
        JsonNode asked = next.get("cardPayments").get(0).get("cardPayment");
        assertThat(asked.get("why").asString()).isEqualTo("RULE");
        assertThat(asked.get("suggested").asString()).isEqualTo(gold.toString());
        assertThat(next.get("counts").get("new").asInt())
                .as("pre-selected, never applied unseen")
                .isEqualTo(1);
        assertThat(count("transactions")).as("the preview paid nothing").isEqualTo(2);

        String ruleId = rule.get("id").asString();
        assertThat(
                        household
                                .member()
                                .delete("/api/accounts/" + gold + "/import-card-rules/" + ruleId)
                                .status())
                .isEqualTo(204);
        assertThat(
                        JSON.readTree(
                                        household
                                                .owner()
                                                .get("/api/accounts/" + gold + "/import-card-rules")
                                                .body())
                                .get("content"))
                .isEmpty();
        assertThat(
                        previewOf(
                                        household.owner(),
                                        current,
                                        csv("03/09/2026,Amex Epayment 9988776,R9,-45.00"))
                                .get("cardPayments")
                                .get(0)
                                .get("cardPayment")
                                .get("why")
                                .asString())
                .isEqualTo("ISSUER");
    }

    @Test
    void choosing_another_card_moves_the_rule_and_never_makes_a_second() {
        Household household = seedHousehold();
        UUID current = createAccount(household.owner(), "Current", "2211");
        UUID gold = card(household.owner(), "Gold", null, "0.00");
        UUID platinum = card(household.owner(), "Platinum", null, "0.00");
        for (UUID chosen : List.of(gold, platinum)) {
            byte[] file =
                    csv(
                            "03/08/2026,AMEX EPAYMENT "
                                    + (chosen == gold ? "11111" : "22222")
                                    + ",R1,-30.00");
            JsonNode previewed = previewOf(household.owner(), current, file);
            ApiResponse committed =
                    commit(
                            household.owner(),
                            current,
                            "CSV",
                            file,
                            CSV_OPTIONS,
                            previewed.get("previewDigest").asString(),
                            "\"cardPayments\":[{\"row\":2,\"kind\":\"CARD\",\"cardAccountId\":\""
                                    + chosen
                                    + "\"}]");
            assertThat(committed.status()).as(committed.body()).isEqualTo(201);
            household.owner().delete("/api/imports/" + committed.stringField("id"));
        }

        assertThat(count("import_card_rules")).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT card_account_id FROM import_card_rules", UUID.class))
                .isEqualTo(platinum);
    }

    @Test
    void a_viewer_reads_the_rules_but_cannot_remove_one_and_nothing_else_does() {
        Household household = seedHousehold();
        UUID current = createAccount(household.owner(), "Current", "2211");
        UUID gold = card(household.owner(), "Gold", "1234", "0.00");
        byte[] file = csv("03/08/2026,CARD PMT 1234,R1,-30.00");
        JsonNode previewed = previewOf(household.owner(), current, file);
        commit(
                household.owner(),
                current,
                "CSV",
                file,
                CSV_OPTIONS,
                previewed.get("previewDigest").asString(),
                "\"cardPayments\":[{\"row\":2,\"kind\":\"CARD\",\"cardAccountId\":\""
                        + gold
                        + "\"}]");
        String rules = "/api/accounts/" + gold + "/import-card-rules";
        UUID rule = jdbc.queryForObject("SELECT id FROM import_card_rules", UUID.class);
        UUID savings = createAccount(household.owner(), "Savings", null);

        assertThat(household.viewer().get(rules).status()).isEqualTo(200);
        assertThat(household.viewer().delete(rules + "/" + rule).status()).isEqualTo(403);
        assertThat(household.viewer().delete(rules + "/" + UUID.randomUUID()).status())
                .as("the role first, so an unknown id says the same")
                .isEqualTo(403);
        assertThat(
                        household
                                .owner()
                                .delete("/api/accounts/" + savings + "/import-card-rules/" + rule)
                                .status())
                .as("a rule of another card is not this card's")
                .isEqualTo(404);
        assertThat(
                        household
                                .owner()
                                .get("/api/accounts/" + savings + "/import-card-rules")
                                .status())
                .as("an account that is not a card has no rules")
                .isEqualTo(404);
        assertThat(count("import_card_rules")).isEqualTo(1);
    }

    // ================================================================================= undo,
    // effects

    @Test
    void undoing_the_import_deletes_the_transfer_it_wrote_with_its_effects() {
        Household household = seedHousehold();
        UUID current = createAccount(household.owner(), "Current", "2211");
        UUID amex = card(household.owner(), "Amex", "1234", "-1000.00");
        UUID item = createTransaction(household.owner(), amex, "2026-08-01", "-40.00", null);
        UUID bill = bill(household.owner(), "Amex payment", "100.00", 15);
        UUID debt = manualDebt(household.owner(), "Amex debt", amex, "1000.00", "25.00", bill);
        byte[] file = csv(today().format(DAY_FIRST) + ",AMEX EPAYMENT 1234,R1,-150.00");
        JsonNode previewed = previewOf(household.owner(), current, file);
        ApiResponse committed =
                commit(
                        household.owner(),
                        current,
                        "CSV",
                        file,
                        CSV_OPTIONS,
                        previewed.get("previewDigest").asString(),
                        "\"cardPayments\":[{\"row\":2,\"kind\":\"CARD\",\"cardAccountId\":\""
                                + amex
                                + "\"}]");
        assertThat(count("debt_payments")).isEqualTo(1);

        ApiResponse undone =
                household.owner().delete("/api/imports/" + committed.stringField("id"));

        assertThat(undone.status()).as(undone.body()).isEqualTo(204);
        assertThat(count("transactions WHERE amount < 0 AND account_id = '" + current + "'"))
                .isZero();
        assertThat(count("debt_payments")).as("the debt payment goes").isZero();
        assertThat(household.owner().get("/api/debts/" + debt).stringField("balance"))
                .isEqualTo("1000.0000");
        assertThat(
                        jdbc.queryForObject(
                                "SELECT status FROM bill_occurrences WHERE bill_id = ?",
                                String.class,
                                bill))
                .as("the bill returns to unpaid")
                .isEqualTo("DUE");
        assertThat(stillOwed(item)).isEqualByComparingTo("40.00");
        assertThat(count("import_batches")).isZero();
    }

    @Test
    void undoing_an_import_that_split_a_payment_removes_every_transfer_and_the_group() {
        Household household = seedHousehold();
        UUID current = createAccount(household.owner(), "Current", "2211");
        UUID amex = card(household.owner(), "Amex", "1234", "0.00");
        UUID visa = card(household.owner(), "Visa", "5678", "0.00");
        byte[] file = csv("03/08/2026,CARD PMT 1234 5678,R1,-300.00");
        JsonNode previewed = previewOf(household.owner(), current, file);
        ApiResponse committed =
                commit(
                        household.owner(),
                        current,
                        "CSV",
                        file,
                        CSV_OPTIONS,
                        previewed.get("previewDigest").asString(),
                        "\"cardPayments\":[{\"row\":2,\"kind\":\"SPLIT\",\"parts\":[{\"cardAccountId\":\"%s\",\"amount\":\"100.00\"},{\"cardAccountId\":\"%s\",\"amount\":\"200.00\"}]}]"
                                .formatted(amex, visa));
        assertThat(count("card_payment_groups")).isEqualTo(1);

        ApiResponse undone =
                household.owner().delete("/api/imports/" + committed.stringField("id"));

        assertThat(undone.status()).as(undone.body()).isEqualTo(204);
        assertThat(count("transactions")).isZero();
        assertThat(count("card_payment_groups")).isZero();
        assertThat(previewOf(household.owner(), current, file).get("counts").get("new").asInt())
                .as("the statement offers the line again")
                .isEqualTo(1);
    }

    // ============================================================================== stale and
    // safety

    @Test
    void a_card_added_after_the_preview_makes_the_preview_stale() {
        Household household = seedHousehold();
        UUID current = createAccount(household.owner(), "Current", "2211");
        UUID amex = card(household.owner(), "Amex", "1234", "0.00");
        byte[] file = csv("03/08/2026,AMEX EPAYMENT 1234,R1,-300.00");
        JsonNode previewed = previewOf(household.owner(), current, file);
        card(household.owner(), "Another", null, "0.00");

        ApiResponse stale =
                commit(
                        household.owner(),
                        current,
                        "CSV",
                        file,
                        CSV_OPTIONS,
                        previewed.get("previewDigest").asString(),
                        "\"cardPayments\":[{\"row\":2,\"kind\":\"CARD\",\"cardAccountId\":\""
                                + amex
                                + "\"}]");

        assertThat(stale.status()).isEqualTo(409);
        assertThat(stale.stringField("code")).isEqualTo("import-preview-stale");
        assertThat(count("transactions")).isZero();
    }

    @Test
    void a_card_answer_names_only_an_offered_card_and_only_a_row_that_was_asked() {
        Household household = seedHousehold();
        UUID current = createAccount(household.owner(), "Current", "2211");
        UUID savings = createAccount(household.owner(), "Savings", null);
        UUID amex = card(household.owner(), "Amex", "1234", "0.00");
        byte[] file = csv("03/08/2026,AMEX EPAYMENT 1234,R1,-300.00", "04/08/2026,GROCER,R2,-9.00");
        String digest = previewOf(household.owner(), current, file).get("previewDigest").asString();

        List<ApiResponse> refused =
                List.of(
                        answer(household, current, file, digest, 1, "CARD", savings),
                        answer(household, current, file, digest, 1, "CARD", null),
                        answer(household, current, file, digest, 2, "CARD", amex),
                        answer(household, current, file, digest, 99, "CARD", amex),
                        answer(household, current, file, digest, 1, "NOT_CARD", amex));

        assertThat(refused).extracting(ApiResponse::status).containsOnly(400);
        assertThat(
                        household
                                .owner()
                                .post(
                                        "/api/imports",
                                        body(
                                                current,
                                                "CSV",
                                                file,
                                                CSV_OPTIONS,
                                                "\"previewDigest\":\""
                                                        + digest
                                                        + "\",\"cardPayments\":[{\"row\":2,\"kind\":\"CARD\",\"cardAccountId\":\""
                                                        + amex
                                                        + "\"},{\"row\":2,\"kind\":\"NOT_CARD\"}]"))
                                .status())
                .as("a row is answered once")
                .isEqualTo(400);
        assertThat(count("import_batches")).isZero();
    }

    @Test
    void another_households_card_is_a_404_and_nothing_of_theirs_is_touched() {
        Household household = seedHousehold();
        UUID current = createAccount(household.owner(), "Current", "2211");
        UUID amex = card(household.owner(), "Amex", "1234", "0.00");
        Theirs theirs = seedASecondHousehold();
        byte[] file = csv("03/08/2026,AMEX EPAYMENT 1234,R1,-300.00");
        String digest = previewOf(household.owner(), current, file).get("previewDigest").asString();

        ApiResponse single = answer(household, current, file, digest, 1, "CARD", theirs.card());
        ApiResponse inASplit =
                commit(
                        household.owner(),
                        current,
                        "CSV",
                        file,
                        CSV_OPTIONS,
                        digest,
                        "\"cardPayments\":[{\"row\":2,\"kind\":\"SPLIT\",\"parts\":[{\"cardAccountId\":\"%s\",\"amount\":\"100.00\"},{\"cardAccountId\":\"%s\",\"amount\":\"200.00\"}]}]"
                                .formatted(amex, theirs.card()));

        assertThat(single.status()).isEqualTo(404);
        assertThat(inASplit.status()).isEqualTo(404);
        assertThat(
                        household
                                .owner()
                                .get("/api/accounts/" + theirs.card() + "/import-card-rules")
                                .status())
                .isEqualTo(404);
        assertThat(
                        household
                                .owner()
                                .delete(
                                        "/api/accounts/"
                                                + amex
                                                + "/import-card-rules/"
                                                + theirs.rule())
                                .status())
                .as("their rule through our card")
                .isEqualTo(404);
        assertThat(
                        household
                                .owner()
                                .delete(
                                        "/api/accounts/"
                                                + theirs.card()
                                                + "/import-card-rules/"
                                                + theirs.rule())
                                .status())
                .as("their rule through their card")
                .isEqualTo(404);
        assertThat(count("import_card_rules WHERE id = '" + theirs.rule() + "'")).isEqualTo(1);
        assertThat(count("transactions")).as("nothing was written").isZero();
    }

    @Test
    void a_viewer_is_refused_before_anything_is_parsed_and_csrf_is_required() {
        Household household = seedHousehold();
        UUID current = createAccount(household.owner(), "Current", "2211");
        UUID amex = card(household.owner(), "Amex", "1234", "0.00");
        byte[] file = csv("03/08/2026,AMEX EPAYMENT 1234,R1,-300.00");
        String digest = previewOf(household.owner(), current, file).get("previewDigest").asString();
        String answers =
                "\"answers\":[{\"row\":2,\"sameOne\":\"SAME\"}],\"cardPayments\":[{\"row\":2,\"kind\":\"CARD\",\"cardAccountId\":\""
                        + amex
                        + "\"}]";

        ApiResponse viewer =
                commit(household.viewer(), current, "CSV", file, CSV_OPTIONS, digest, answers);
        ApiResponse viewerOnUnknowns =
                commit(
                        household.viewer(),
                        UUID.randomUUID(),
                        "CSV",
                        file,
                        CSV_OPTIONS,
                        digest,
                        answers);
        ApiResponse noToken =
                commit(
                        signIn(OWNER_EMAIL, OWNER_SECRET).withoutCsrfToken(),
                        current,
                        "CSV",
                        file,
                        CSV_OPTIONS,
                        digest,
                        answers);
        ApiResponse anonymous =
                commit(browser(), current, "CSV", file, CSV_OPTIONS, digest, answers);

        assertThat(viewer.status()).isEqualTo(403);
        assertThat(viewer.stringField("code")).isEqualTo("read-only-role");
        assertThat(viewerOnUnknowns.status()).isEqualTo(403);
        assertThat(noToken.status()).isEqualTo(403);
        assertThat(noToken.stringField("code")).isEqualTo("csrf-token-required");
        assertThat(anonymous.status()).isEqualTo(401);
        assertThat(count("transactions")).isZero();
    }

    @Test
    void a_member_over_the_bearer_transport_gets_the_same_answers() {
        Household household = seedHousehold();
        UUID current = createAccount(household.owner(), "Current", "2211");
        UUID amex = card(household.owner(), "Amex", "1234", "0.00");
        ApiClient phone = mobile(MEMBER_EMAIL, MEMBER_SECRET, "Grace's phone");
        byte[] file = csv("03/08/2026,AMEX EPAYMENT 1234,R1,-300.00");
        JsonNode previewed = previewOf(phone, current, file);
        assertThat(previewed.get("cardPayments")).hasSize(1);

        ApiResponse committed =
                commit(
                        phone,
                        current,
                        "CSV",
                        file,
                        CSV_OPTIONS,
                        previewed.get("previewDigest").asString(),
                        "\"cardPayments\":[{\"row\":2,\"kind\":\"CARD\",\"cardAccountId\":\""
                                + amex
                                + "\"}]");

        assertThat(committed.status()).as(committed.body()).isEqualTo(201);
        assertThat(accountBalance(household.owner(), amex)).isEqualByComparingTo("300.0000");
        ApiClient viewerPhone = mobile(VIEWER_EMAIL, VIEWER_SECRET, "Alan's phone");
        assertThat(viewerPhone.get("/api/accounts/" + amex + "/import-card-rules").status())
                .isEqualTo(200);
    }

    // ================================================================================ concurrency

    /**
     * An import commit and a Pay a card of the same card at the same moment. Both take the card's
     * lock first, so one queues behind the other and finds the items the other paid already paid:
     * nothing is paid twice, and neither deadlocks.
     */
    @Test
    void an_import_commit_racing_pay_a_card_on_the_same_card_pays_no_item_twice() throws Exception {
        Household household = seedHousehold();
        UUID current = createAccount(household.owner(), "Current", "2211");
        UUID checking = account(household.owner(), "Checking", "CHECKING", "1000.00");
        UUID amex = card(household.owner(), "Amex", "1234", "0.00");
        UUID one = createTransaction(household.owner(), amex, "2026-08-01", "-40.00", null);
        UUID two = createTransaction(household.owner(), amex, "2026-08-02", "-25.00", null);
        manualDebt(household.owner(), "Amex debt", amex, "500.00", "25.00", null);
        byte[] file = csv(today().format(DAY_FIRST) + ",AMEX EPAYMENT 1234,R1,-40.00");
        JsonNode previewed = previewOf(household.owner(), current, file);
        String digest = previewed.get("previewDigest").asString();

        CountDownLatch go = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        List<ApiResponse> answers = new ArrayList<>();
        try {
            Future<ApiResponse> importing =
                    pool.submit(
                            () -> {
                                go.await();
                                return commit(
                                        household.owner(),
                                        current,
                                        "CSV",
                                        file,
                                        CSV_OPTIONS,
                                        digest,
                                        "\"cardPayments\":[{\"row\":2,\"kind\":\"CARD\",\"cardAccountId\":\""
                                                + amex
                                                + "\"}]");
                            });
            Future<ApiResponse> paying =
                    pool.submit(
                            () -> {
                                go.await();
                                return payCards(
                                        household.member(),
                                        checking,
                                        today().toString(),
                                        amex,
                                        "25.00");
                            });
            go.countDown();
            answers.add(importing.get(60, TimeUnit.SECONDS));
            answers.add(paying.get(60, TimeUnit.SECONDS));
        } finally {
            pool.shutdownNow();
        }

        assertThat(answers).extracting(ApiResponse::status).containsExactly(201, 201);
        assertThat(stillOwed(one)).isGreaterThanOrEqualTo(BigDecimal.ZERO);
        assertThat(stillOwed(two)).isGreaterThanOrEqualTo(BigDecimal.ZERO);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT sum(amount) FROM card_item_payments", BigDecimal.class))
                .as("the two items were paid once between the two payments")
                .isEqualByComparingTo("65.00");
        assertThat(count("debt_payments")).isEqualTo(2);
    }

    // ===================================================================== review: locks and races

    /** Two commits of one line answered differently: SPLIT and NOT_CARD. It is written once. */
    @Test
    void a_split_and_a_not_a_card_commit_of_one_line_at_once_write_it_exactly_once()
            throws Exception {
        Household household = seedHousehold();
        UUID current = createAccount(household.owner(), "Current", "2211");
        UUID amex = card(household.owner(), "Amex", "1234", "0.00");
        UUID visa = card(household.owner(), "Visa", "5678", "0.00");
        byte[] file = csv("03/08/2026,CARD PMT 1234 5678,R1,-300.00");
        String digest = previewOf(household.owner(), current, file).get("previewDigest").asString();
        String split =
                "\"cardPayments\":[{\"row\":2,\"kind\":\"SPLIT\",\"parts\":[{\"cardAccountId\":\"%s\",\"amount\":\"100.00\"},{\"cardAccountId\":\"%s\",\"amount\":\"200.00\"}]}]"
                        .formatted(amex, visa);
        String notACard = "\"cardPayments\":[{\"row\":2,\"kind\":\"NOT_CARD\"}]";

        CountDownLatch go = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        List<ApiResponse> answers = new ArrayList<>();
        try {
            Future<ApiResponse> one =
                    pool.submit(
                            () -> {
                                go.await();
                                return commit(
                                        household.owner(),
                                        current,
                                        "CSV",
                                        file,
                                        CSV_OPTIONS,
                                        digest,
                                        split);
                            });
            Future<ApiResponse> two =
                    pool.submit(
                            () -> {
                                go.await();
                                return commit(
                                        household.member(),
                                        current,
                                        "CSV",
                                        file,
                                        CSV_OPTIONS,
                                        digest,
                                        notACard);
                            });
            go.countDown();
            answers.add(one.get(60, TimeUnit.SECONDS));
            answers.add(two.get(60, TimeUnit.SECONDS));
        } finally {
            pool.shutdownNow();
        }

        assertThat(answers.stream().filter(answer -> answer.status() == 201).count())
                .as("exactly one commit wrote the line")
                .isEqualTo(1);
        assertThat(answers)
                .filteredOn(answer -> answer.status() != 201)
                .allSatisfy(answer -> assertThat(answer.status()).isIn(200, 409));
        assertThat(count("import_batches")).isEqualTo(1);
        assertThat(count("transactions WHERE external_id IS NOT NULL"))
                .as("the line's identity exists once")
                .isEqualTo(1);
        assertThat(count("transactions")).as("one row, or two transfers").isIn(1L, 4L);
    }

    // ================================================================= review: undo of an adoption

    @Test
    void undo_keeps_the_date_of_an_adopted_row_that_an_envelope_entry_now_holds() {
        Household household = seedHousehold();
        UUID current = createAccount(household.owner(), "Current", "2211");
        UUID typed = adopted(household, current);
        UUID envelope = UUID.randomUUID();
        jdbc.update(
                "INSERT INTO envelopes (id, household_id, name, period, amount) SELECT ?,"
                        + " household_id, 'Food', DATE '2026-08-01', 100 FROM transactions WHERE"
                        + " id = ?",
                envelope,
                typed);
        jdbc.update(
                "INSERT INTO envelope_entries (id, household_id, envelope_id, date, amount,"
                        + " source, transaction_id) SELECT gen_random_uuid(), household_id, ?,"
                        + " date, 54.20, 'SYNCED', id FROM transactions WHERE id = ?",
                envelope,
                typed);

        undoTheOnlyBatch(household);

        assertThat(dateOf(typed))
                .as("the entry follows the date, so it stays")
                .isEqualTo("2026-08-12");
        assertThat(
                        jdbc.queryForObject(
                                "SELECT date::text FROM envelope_entries WHERE transaction_id = ?",
                                String.class,
                                typed))
                .isEqualTo("2026-08-12");
        assertThat(identityOf(typed)).as("the identity is still released").isNull();
    }

    @Test
    void undo_still_returns_the_date_of_an_adopted_row_that_an_asset_sale_now_records() {
        Household household = seedHousehold();
        UUID current = createAccount(household.owner(), "Current", "2211");
        UUID typed = adopted(household, current);
        jdbc.update(
                "INSERT INTO assets (id, household_id, name, kind, currency, valuation, sold_on,"
                        + " sold_amount, sold_transaction_id) SELECT gen_random_uuid(),"
                        + " household_id, 'Bike', 'OTHER', 'GBP', 'MANUAL', date, 54.20, id"
                        + " FROM transactions WHERE id = ?",
                typed);

        undoTheOnlyBatch(household);

        assertThat(dateOf(typed)).isEqualTo("2026-08-11");
    }

    @Test
    void undo_keeps_the_date_of_an_adopted_row_that_is_now_a_transfer_leg() {
        Household household = seedHousehold();
        UUID current = createAccount(household.owner(), "Current", "2211");
        UUID savings = createAccount(household.owner(), "Savings", null);
        UUID typed = adopted(household, current);
        UUID other = createTransaction(household.owner(), savings, "2026-08-12", "54.20", null);
        ApiResponse paired =
                household
                        .owner()
                        .post(
                                "/api/transactions/" + typed + "/pair",
                                "{\"withTransactionId\":\"%s\",\"version\":%d,\"withVersion\":%d}"
                                        .formatted(other, versionOf(typed), versionOf(other)));
        assertThat(paired.status()).as(paired.body()).isEqualTo(200);

        undoTheOnlyBatch(household);

        assertThat(dateOf(typed)).isEqualTo("2026-08-12");
        assertThat(identityOf(typed)).isNull();
    }

    @Test
    void undo_keeps_the_date_of_an_adopted_card_item_that_is_now_paid() {
        Household household = seedHousehold();
        UUID amex = card(household.owner(), "Amex", "2211", "0.00");
        UUID checking = account(household.owner(), "Checking", "CHECKING", "500.00");
        UUID item = createTransaction(household.owner(), amex, "2026-08-11", "-40.00", null);
        byte[] file = csv("12/08/2026,SHOP,R1,-40.00");
        JsonNode previewed = previewOf(household.owner(), amex, file);
        commit(
                household.owner(),
                amex,
                "CSV",
                file,
                CSV_OPTIONS,
                previewed.get("previewDigest").asString(),
                "\"answers\":[{\"row\":2,\"sameOne\":\"SAME\"}]");
        assertThat(dateOf(item)).isEqualTo("2026-08-12");
        assertThat(
                        payCards(household.owner(), checking, today().toString(), amex, "40.00")
                                .status())
                .isEqualTo(201);

        undoTheOnlyBatch(household);

        assertThat(dateOf(item)).as("a paid item keeps its date").isEqualTo("2026-08-12");
        assertThat(identityOf(item)).isNull();
    }

    @Test
    void undo_keeps_the_date_of_an_adopted_row_in_a_reconciled_period() {
        Household household = seedHousehold();
        UUID current = createAccount(household.owner(), "Current", "2211");
        UUID typed = adopted(household, current);
        jdbc.update("UPDATE transactions SET status = 'RECONCILED' WHERE id = ?", typed);

        undoTheOnlyBatch(household);

        assertThat(dateOf(typed)).isEqualTo("2026-08-12");
        assertThat(
                        jdbc.queryForObject(
                                "SELECT status FROM transactions WHERE id = ?",
                                String.class,
                                typed))
                .as("a reconciled row stays reconciled")
                .isEqualTo("RECONCILED");
        assertThat(identityOf(typed)).isNull();
    }

    // ============================================================== review: who may be adopted

    @Test
    void a_row_with_a_bank_identity_or_an_import_is_never_offered_same_one() {
        Household household = seedHousehold();
        UUID current = createAccount(household.owner(), "Current", "2211");
        UUID typed = createTransaction(household.owner(), current, "2026-08-11", "-54.20", null);
        byte[] file = csv("12/08/2026,CAFE ROYAL,R1,-54.20");
        JsonNode plain = previewOf(household.owner(), current, file);
        assertThat(plain.get("attention").get(0).get("likelyMatch").get("sameOffered").asBoolean())
                .isTrue();

        // A row carrying a bank identity, written by hand into the database as an older release
        // might have left it.
        jdbc.update("UPDATE transactions SET external_id = 'ref1:other' WHERE id = ?", typed);
        JsonNode identified = previewOf(household.owner(), current, file);
        assertThat(
                        identified
                                .get("attention")
                                .get(0)
                                .get("likelyMatch")
                                .get("sameOffered")
                                .asBoolean())
                .isFalse();
        assertThat(identified.get("attention").get(0).get("kind").asString())
                .as("still a suspected duplicate")
                .isEqualTo("SUSPECTED_DUPLICATE");
        ApiResponse same =
                commit(
                        household.owner(),
                        current,
                        "CSV",
                        file,
                        CSV_OPTIONS,
                        identified.get("previewDigest").asString(),
                        "\"answers\":[{\"row\":2,\"sameOne\":\"SAME\"}]");
        assertThat(same.status()).isEqualTo(400);
        assertThat(same.body()).contains("\"field\":\"answers\"");
        ApiResponse asNew =
                commit(
                        household.owner(),
                        current,
                        "CSV",
                        file,
                        CSV_OPTIONS,
                        identified.get("previewDigest").asString(),
                        "\"answers\":[{\"row\":2,\"sameOne\":\"NEW\"}]");
        assertThat(asNew.status()).as(asNew.body()).isEqualTo(201);
        assertThat(asNew.numberField("imported")).isEqualTo(1);
    }

    @Test
    void a_row_an_import_wrote_is_not_offered_same_one_for_the_next_statement() {
        Household household = seedHousehold();
        UUID current = createAccount(household.owner(), "Current", "2211");
        byte[] first = csv("12/08/2026,CAFE ROYAL,R1,-54.20");
        previewThenCommit(household.owner(), current, "CSV", first, CSV_OPTIONS);
        byte[] second = csv("13/08/2026,CAFE ROYAL AGAIN,R2,-54.20");

        JsonNode previewed = previewOf(household.owner(), current, second);

        JsonNode likely = previewed.get("attention").get(0).get("likelyMatch");
        assertThat(likely.get("sameOffered").asBoolean()).isFalse();
        ApiResponse same =
                commit(
                        household.owner(),
                        current,
                        "CSV",
                        second,
                        CSV_OPTIONS,
                        previewed.get("previewDigest").asString(),
                        "\"answers\":[{\"row\":2,\"sameOne\":\"SAME\"}]");
        assertThat(same.status()).isEqualTo(400);
        assertThat(count("import_adoptions")).isZero();
    }

    @Test
    void a_row_that_gained_an_identity_since_the_preview_makes_it_stale() {
        Household household = seedHousehold();
        UUID current = createAccount(household.owner(), "Current", "2211");
        UUID typed = createTransaction(household.owner(), current, "2026-08-11", "-54.20", null);
        byte[] file = csv("12/08/2026,CAFE ROYAL,R1,-54.20");
        JsonNode previewed = previewOf(household.owner(), current, file);
        jdbc.update("UPDATE transactions SET external_id = 'ref1:other' WHERE id = ?", typed);

        ApiResponse stale =
                commit(
                        household.owner(),
                        current,
                        "CSV",
                        file,
                        CSV_OPTIONS,
                        previewed.get("previewDigest").asString(),
                        "\"answers\":[{\"row\":2,\"sameOne\":\"SAME\"}]");

        assertThat(stale.status()).isEqualTo(409);
        assertThat(stale.stringField("code")).isEqualTo("import-preview-stale");
    }

    // ============================================================ review: undo and its allocations

    @Test
    void undo_of_a_pair_refuses_when_somebody_added_an_allocation_to_its_payment() {
        Household household = seedHousehold();
        UUID current = createAccount(household.owner(), "Current", "2211");
        UUID amex = card(household.owner(), "Amex", "1234", "-1000.00");
        createTransaction(household.owner(), amex, "2026-08-01", "-100.00", null);
        UUID theirRow = createTransaction(household.owner(), amex, "2026-08-04", "300.00", null);
        byte[] file = csv("03/08/2026,AMEX EPAYMENT 1234,R1,-300.00");
        JsonNode previewed = previewOf(household.owner(), current, file);
        ApiResponse committed =
                commit(
                        household.owner(),
                        current,
                        "CSV",
                        file,
                        CSV_OPTIONS,
                        previewed.get("previewDigest").asString(),
                        "\"cardPayments\":[{\"row\":2,\"kind\":\"PAIR\",\"cardAccountId\":\""
                                + amex
                                + "\"}]");
        assertThat(committed.status()).as(committed.body()).isEqualTo(201);
        assertThat(count("import_pair_allocations")).as("the import's own, recorded").isEqualTo(1);
        // The payment is 300.00 and the import paid 100.00 of it: a person pays 50.00 more.
        UUID later = createTransaction(household.owner(), amex, "2026-08-06", "-50.00", null);
        jdbc.update(
                "INSERT INTO card_item_payments (id, household_id, item_id, payment_id, amount)"
                        + " SELECT gen_random_uuid(), household_id, ?, ?, 50.00 FROM transactions"
                        + " WHERE id = ?",
                later,
                theirRow,
                theirRow);

        ApiResponse refused =
                household.owner().delete("/api/imports/" + committed.stringField("id"));

        assertThat(refused.status()).isEqualTo(409);
        assertThat(refused.stringField("code")).isEqualTo("import-undo-blocked");
        assertThat(refused.body()).contains("changed since");
        assertThat(count("import_batches")).as("nothing was undone").isEqualTo(1);
        assertThat(count("card_item_payments")).isEqualTo(2);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT transfer_group_id FROM transactions WHERE id = ?",
                                UUID.class,
                                theirRow))
                .isNotNull();
    }

    @Test
    void a_pair_split_by_hand_releases_its_items_and_the_import_still_undoes_cleanly() {
        Household household = seedHousehold();
        UUID current = createAccount(household.owner(), "Current", "2211");
        UUID amex = card(household.owner(), "Amex", "1234", "-1000.00");
        createTransaction(household.owner(), amex, "2026-08-01", "-100.00", null);
        UUID theirRow = createTransaction(household.owner(), amex, "2026-08-04", "300.00", null);
        byte[] file = csv("03/08/2026,AMEX EPAYMENT 1234,R1,-300.00");
        JsonNode previewed = previewOf(household.owner(), current, file);
        ApiResponse committed =
                commit(
                        household.owner(),
                        current,
                        "CSV",
                        file,
                        CSV_OPTIONS,
                        previewed.get("previewDigest").asString(),
                        "\"cardPayments\":[{\"row\":2,\"kind\":\"PAIR\",\"cardAccountId\":\""
                                + amex
                                + "\"}]");
        assertThat(committed.status()).as(committed.body()).isEqualTo(201);
        assertThat(count("card_item_payments")).isEqualTo(1);
        UUID group =
                jdbc.queryForObject(
                        "SELECT transfer_group_id FROM transactions WHERE id = ?",
                        UUID.class,
                        theirRow);
        long version = household.owner().get("/api/transfers/" + group).numberField("version");

        // Since 0.8.0 the split takes back what the pairing's settlement paid (ADR-0082); before,
        // the database refused it.
        ApiResponse split =
                household
                        .owner()
                        .post(
                                "/api/transfers/" + group + "/split",
                                "{\"version\":" + version + "}");

        assertThat(split.status()).as(split.body()).isEqualTo(200);
        assertThat(count("card_item_payments")).isZero();
        assertThat(count("import_pair_allocations")).isZero();
        ApiResponse undone =
                household.owner().delete("/api/imports/" + committed.stringField("id"));
        assertThat(undone.status()).as(undone.body()).isEqualTo(204);
        assertThat(count("import_batches")).isZero();
        assertThat(count("transactions")).as("the item and the card's own row stay").isEqualTo(2);
    }

    // ====================================================================== review: batch locks

    @Test
    void an_undo_and_a_retried_commit_wait_for_a_lock_on_the_batch() throws Exception {
        Household household = seedHousehold();
        UUID current = createAccount(household.owner(), "Current", "2211");
        byte[] file = csv("12/08/2026,CAFE ROYAL,R1,-54.20");
        JsonNode previewed = previewOf(household.owner(), current, file);
        String digest = previewed.get("previewDigest").asString();
        ApiResponse first =
                commit(household.owner(), current, "CSV", file, CSV_OPTIONS, digest, null);
        UUID batch = UUID.fromString(first.stringField("id"));

        ExecutorService pool = Executors.newSingleThreadExecutor();
        ApiResponse retried;
        ApiResponse undone;
        try (java.sql.Connection holder = jdbc.getDataSource().getConnection()) {
            holder.setAutoCommit(false);
            lockBatch(holder, batch);
            Future<ApiResponse> retrying =
                    pool.submit(
                            () ->
                                    commit(
                                            household.owner(),
                                            current,
                                            "CSV",
                                            file,
                                            CSV_OPTIONS,
                                            digest,
                                            null));
            awaitABackendBlockedBy(holder);
            holder.commit();
            retried = retrying.get(60, TimeUnit.SECONDS);

            lockBatch(holder, batch);
            Future<ApiResponse> undoing =
                    pool.submit(() -> household.owner().delete("/api/imports/" + batch));
            awaitABackendBlockedBy(holder);
            holder.commit();
            undone = undoing.get(60, TimeUnit.SECONDS);
        } finally {
            pool.shutdownNow();
        }

        assertThat(retried.status()).as("the retry waited, then found the batch").isEqualTo(200);
        assertThat(undone.status()).isEqualTo(204);
        assertThat(count("transactions")).isZero();
    }

    // ================================================================ review: the pair's partner

    @Test
    void a_partner_row_that_moved_while_the_commit_waited_for_it_makes_the_preview_stale()
            throws Exception {
        Household household = seedHousehold();
        UUID current = createAccount(household.owner(), "Current", "2211");
        UUID amex = card(household.owner(), "Amex", "1234", "-1000.00");
        UUID theirRow = createTransaction(household.owner(), amex, "2026-08-04", "300.00", null);
        byte[] file = csv("03/08/2026,AMEX EPAYMENT 1234,R1,-300.00");
        JsonNode previewed = previewOf(household.owner(), current, file);
        String digest = previewed.get("previewDigest").asString();

        ExecutorService pool = Executors.newSingleThreadExecutor();
        ApiResponse stale;
        try (java.sql.Connection holder = jdbc.getDataSource().getConnection()) {
            holder.setAutoCommit(false);
            try (java.sql.PreparedStatement move =
                    holder.prepareStatement(
                            "UPDATE transactions SET date = date + 1 WHERE id = ?")) {
                move.setObject(1, theirRow);
                move.executeUpdate();
            }
            Future<ApiResponse> committing =
                    pool.submit(
                            () ->
                                    commit(
                                            household.owner(),
                                            current,
                                            "CSV",
                                            file,
                                            CSV_OPTIONS,
                                            digest,
                                            "\"cardPayments\":[{\"row\":2,\"kind\":\"PAIR\",\"cardAccountId\":\""
                                                    + amex
                                                    + "\"}]"));
            awaitABackendBlockedBy(holder);
            holder.commit();
            stale = committing.get(60, TimeUnit.SECONDS);
        } finally {
            pool.shutdownNow();
        }

        assertThat(stale.status()).as(stale.body()).isEqualTo(409);
        assertThat(stale.stringField("code")).isEqualTo("import-preview-stale");
        assertThat(count("import_batches")).isZero();
        assertThat(count("transactions")).isEqualTo(1);
    }

    // ================================================================================== internals

    /** A typed row on 11 August that the bank's 12 August line has adopted. Returns its id. */
    private UUID adopted(Household household, UUID account) {
        UUID typed = createTransaction(household.owner(), account, "2026-08-11", "-54.20", null);
        byte[] file = csv("12/08/2026,CAFE ROYAL,R1,-54.20");
        JsonNode previewed = previewOf(household.owner(), account, file);
        ApiResponse committed =
                commit(
                        household.owner(),
                        account,
                        "CSV",
                        file,
                        CSV_OPTIONS,
                        previewed.get("previewDigest").asString(),
                        "\"answers\":[{\"row\":2,\"sameOne\":\"SAME\"}]");
        assertThat(committed.status()).as(committed.body()).isEqualTo(201);
        assertThat(dateOf(typed)).isEqualTo("2026-08-12");
        return typed;
    }

    private void undoTheOnlyBatch(Household household) {
        UUID batch = jdbc.queryForObject("SELECT id FROM import_batches", UUID.class);
        ApiResponse undone = household.owner().delete("/api/imports/" + batch);
        assertThat(undone.status()).as(undone.body()).isEqualTo(204);
    }

    private String dateOf(UUID transaction) {
        return jdbc.queryForObject(
                "SELECT date::text FROM transactions WHERE id = ?", String.class, transaction);
    }

    private String identityOf(UUID transaction) {
        return jdbc.queryForObject(
                "SELECT external_id FROM transactions WHERE id = ?", String.class, transaction);
    }

    private static void lockBatch(java.sql.Connection holder, UUID batch)
            throws java.sql.SQLException {
        try (java.sql.PreparedStatement lock =
                holder.prepareStatement("SELECT id FROM import_batches WHERE id = ? FOR UPDATE")) {
            lock.setObject(1, batch);
            lock.executeQuery();
        }
    }

    private static byte[] csv(String... rows) {
        return utf8("Date,Payee,Reference,Amount\n" + String.join("\n", rows) + "\n");
    }

    private JsonNode previewOf(ApiClient client, UUID account, byte[] file) {
        ApiResponse response = preview(client, account, "CSV", file, CSV_OPTIONS);
        assertThat(response.status()).as(response.body()).isEqualTo(200);
        return JSON.readTree(response.body());
    }

    private ApiResponse answer(
            Household household,
            UUID account,
            byte[] file,
            String digest,
            int row,
            String kind,
            UUID card) {
        return commit(
                household.owner(),
                account,
                "CSV",
                file,
                CSV_OPTIONS,
                digest,
                "\"cardPayments\":[{\"row\":%d,\"kind\":\"%s\"%s}]"
                        .formatted(
                                row + 1,
                                kind,
                                card == null ? "" : ",\"cardAccountId\":\"" + card + "\""));
    }

    private long versionOf(UUID transaction) {
        return jdbc.queryForObject(
                "SELECT version FROM transactions WHERE id = ?", Long.class, transaction);
    }

    private UUID card(ApiClient client, String name, String lastFour, String opening) {
        ApiResponse response =
                client.post(
                        "/api/accounts",
                        """
                        {"name":"%s","lastFour":%s,"type":"CREDIT_CARD","currency":"GBP",
                         "openingBalance":"%s"}
                        """
                                .formatted(
                                        name,
                                        lastFour == null ? "null" : "\"" + lastFour + "\"",
                                        opening));
        if (response.status() != 201) {
            throw new AssertionError("could not create a card: " + response.body());
        }
        return UUID.fromString(response.stringField("id"));
    }

    private UUID account(ApiClient client, String name, String type, String opening) {
        return account(client, name, type, "GBP", opening);
    }

    private UUID account(
            ApiClient client, String name, String type, String currency, String opening) {
        ApiResponse response =
                client.post(
                        "/api/accounts",
                        """
                        {"name":"%s","type":"%s","currency":"%s","openingBalance":"%s"}
                        """
                                .formatted(name, type, currency, opening));
        if (response.status() != 201) {
            throw new AssertionError("could not create an account: " + response.body());
        }
        return UUID.fromString(response.stringField("id"));
    }

    private static ApiResponse payCards(
            ApiClient client, UUID from, String date, UUID card, String amount) {
        return client.post(
                "/api/card-payments",
                "{\"fromAccountId\":\"%s\",\"date\":\"%s\",\"cards\":[{\"accountId\":\"%s\",\"amount\":\"%s\"}]}"
                        .formatted(from, date, card, amount));
    }

    private UUID manualDebt(
            ApiClient client, String name, UUID card, String balance, String minimum, UUID billId) {
        ApiResponse response =
                client.post(
                        "/api/debts",
                        """
                        {"name":"%s","kind":"CREDIT_CARD","balance":"%s","balanceDate":"%s",
                         "apr":"20.000","minimumPayment":"%s","accountId":"%s","billId":%s}
                        """
                                .formatted(
                                        name,
                                        balance,
                                        today().minusDays(20),
                                        minimum,
                                        card,
                                        billId == null ? "null" : "\"" + billId + "\""));
        if (response.status() != 201) {
            throw new AssertionError("could not create a debt: " + response.body());
        }
        return UUID.fromString(response.stringField("id"));
    }

    private UUID bill(ApiClient client, String name, String amount, int dayOfMonth) {
        ApiResponse response =
                client.post(
                        "/api/bills",
                        """
                        {"name":"%s","expectedAmount":"%s",
                         "schedule":{"kind":"MONTHLY","dayOfMonth":%d}}
                        """
                                .formatted(name, amount, dayOfMonth));
        if (response.status() != 201) {
            throw new AssertionError("could not create a bill: " + response.body());
        }
        return UUID.fromString(response.stringField("id"));
    }

    private BigDecimal stillOwed(UUID item) {
        return jdbc.queryForObject(
                """
                SELECT -t.amount - COALESCE(SUM(p.amount), 0)
                  FROM transactions t LEFT JOIN card_item_payments p ON p.item_id = t.id
                 WHERE t.id = ?
                 GROUP BY t.amount
                """,
                BigDecimal.class,
                item);
    }

    private record Theirs(UUID card, UUID rule) {}

    /**
     * A second household with a card and a rule, seeded with plain SQL (see
     * ImportCrossHouseholdIT).
     */
    private Theirs seedASecondHousehold() {
        jdbc.execute("DROP INDEX IF EXISTS uq_households_singleton");
        UUID household = UUID.randomUUID();
        UUID owner = UUID.randomUUID();
        UUID card = UUID.randomUUID();
        UUID rule = UUID.randomUUID();
        new TransactionTemplate(transactionManager)
                .executeWithoutResult(
                        status -> {
                            jdbc.update(
                                    "INSERT INTO users (id, email, display_name) VALUES (?,"
                                            + " 'grace-cards@example.com', 'Grace')",
                                    owner);
                            jdbc.update(
                                    "INSERT INTO households (id, name, base_currency) VALUES (?, ?,"
                                            + " 'GBP')",
                                    household,
                                    THEIR_HOUSEHOLD);
                            jdbc.update(
                                    "INSERT INTO household_members (id, household_id, user_id,"
                                            + " role) VALUES (?, ?, ?, 'OWNER')",
                                    UUID.randomUUID(),
                                    household,
                                    owner);
                            jdbc.update(
                                    "INSERT INTO accounts (id, household_id, name, type, currency,"
                                            + " opening_balance) VALUES (?, ?, 'Their card',"
                                            + " 'CREDIT_CARD', 'GBP', 0)",
                                    card,
                                    household);
                            jdbc.update(
                                    "INSERT INTO import_card_rules (id, household_id, pattern,"
                                            + " card_account_id) VALUES (?, ?, 'THEIR PAYEE', ?)",
                                    rule,
                                    household,
                                    card);
                        });
        return new Theirs(card, rule);
    }
}
