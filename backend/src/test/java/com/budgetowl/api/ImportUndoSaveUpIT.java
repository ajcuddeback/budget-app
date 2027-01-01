package com.budgetowl.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.UUID;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;
import tools.jackson.databind.JsonNode;

/**
 * Undoing an import whose charge rule marked a saving-up bill paid (#212, the security review of
 * 93a31058, H3): the payment goes back to due and the move back from savings that was made after it
 * goes with it, so no Savings → Checking transfer is left behind and both balances return.
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
@TestPropertySource(properties = "budgetowl.save-up.enabled=true")
class ImportUndoSaveUpIT extends ImportApiTestBase {

    private static LocalDate today() {
        return LocalDate.now(ZoneOffset.UTC);
    }

    @Test
    void undoing_the_import_takes_the_payment_and_its_move_back_with_it() {
        Household household = seedHousehold();
        ApiClient owner = household.owner();
        UUID checking = createAccount(owner, "Checking", "1111");
        UUID savings = createAccount(owner, "Savings", "2222");
        ApiResponse created =
                owner.post(
                        "/api/bills",
                        """
                        {"name":"Car insurance","expectedAmount":"600.00",
                         "schedule":{"kind":"ONE_TIME","anchorDate":"%s"},
                         "saveUp":{"accountId":"%s"}}
                        """
                                .formatted(today(), savings));
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        UUID bill = UUID.fromString(created.stringField("id"));
        assertThat(
                        owner.post(
                                        "/api/bills/" + bill + "/set-asides",
                                        "{\"date\":\"%s\",\"amount\":\"250.00\",\"fromAccountId\":\"%s\"}"
                                                .formatted(today(), checking))
                                .status())
                .isEqualTo(201);
        // The payee, as an earlier charge wrote it, and the rule the check-in would have kept.
        ApiResponse earlier =
                owner.post(
                        "/api/transactions",
                        "{\"accountId\":\"%s\",\"date\":\"%s\",\"amount\":\"-10.00\",\"payeeName\":\"Insurer Co\"}"
                                .formatted(checking, today().minusMonths(3)));
        assertThat(earlier.status()).isEqualTo(201);
        jdbc.update(
                """
                INSERT INTO charge_rules (id, household_id, bill_id, payee_id, account_id)
                SELECT gen_random_uuid(), b.household_id, b.id, p.id, CAST(? AS uuid)
                  FROM bills b, payees p
                 WHERE b.id = ? AND p.name = ? AND p.household_id = b.household_id
                """,
                checking,
                bill,
                "Insurer Co");
        BigDecimal checkingBefore = accountBalance(owner, checking);
        BigDecimal savingsBefore = accountBalance(owner, savings);
        long transfersBefore = transfers();

        String file =
                "Date,Payee,Reference,Amount\n"
                        + "%s,Insurer Co,ref-1,-600.00\n"
                                .formatted(
                                        DateTimeFormatter.ofPattern("dd/MM/uuuu").format(today()));
        ApiResponse committed = previewThenCommit(owner, checking, "CSV", utf8(file), CSV_OPTIONS);
        assertThat(committed.status()).as(committed.body()).isEqualTo(201);
        assertThat(occurrence(owner, bill).get("statusSource").asString())
                .isEqualTo("AUTO_MATCHED");

        ApiResponse moved =
                owner.post(
                        "/api/bills/" + bill + "/occurrences/" + today() + "/move-from-savings",
                        "{}");
        assertThat(moved.status()).as(moved.body()).isEqualTo(200);
        assertThat(transfers()).isEqualTo(transfersBefore + 2);

        ApiResponse undone = owner.delete("/api/imports/" + committed.stringField("id"));
        assertThat(undone.status()).as(undone.body()).isEqualTo(204);

        JsonNode occurrence = occurrence(owner, bill);
        assertThat(occurrence.get("status").asString()).isEqualTo("DUE");
        assertThat(occurrence.get("fundMoveTransactionId")).isNull();
        assertThat(transfers()).isEqualTo(transfersBefore);
        assertThat(accountBalance(owner, checking)).isEqualByComparingTo(checkingBefore);
        assertThat(accountBalance(owner, savings)).isEqualByComparingTo(savingsBefore);
    }

    private long transfers() {
        return jdbc.queryForObject(
                "SELECT count(*) FROM transactions WHERE transfer_group_id IS NOT NULL",
                Long.class);
    }

    private JsonNode occurrence(ApiClient owner, UUID bill) {
        JsonNode list =
                JSON.readTree(
                        owner.get("/api/bills?period=" + today().toString().substring(0, 7))
                                .body());
        for (JsonNode row : list.get("content")) {
            if (row.get("id").asString().equals(bill.toString())) {
                return row.get("occurrences").get(0);
            }
        }
        throw new AssertionError("the bill is not listed");
    }

    private static final tools.jackson.databind.json.JsonMapper JSON =
            tools.jackson.databind.json.JsonMapper.builder().build();
}
