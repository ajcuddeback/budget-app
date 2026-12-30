package com.budgetowl.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.doAnswer;

import com.budgetowl.planlink.service.OpenBillOccurrences;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

/**
 * A person marks a bill paid between the moment a statement name's decision reads the bill's unpaid
 * dates and the moment it links the row (#163, audit Medium 2). What the mark did is read under the
 * bill's lock, so its Undo puts back exactly what the person left: paid, with no transaction, at
 * their amount.
 *
 * <p>The interleaving is forced in a fixed order: the decision's read of the open dates is spied,
 * and the person's Mark paid is sent, and answered, before that read returns.
 */
class BillMatchRaceIT extends ApiTestBase {

    private static final LocalDate DUE = BillStatementNameIT.due();

    @MockitoSpyBean private OpenBillOccurrences openBills;

    @Test
    void undo_puts_back_the_paid_a_person_recorded_while_the_row_was_being_decided() {
        Household home = seedHousehold();
        UUID checking = createAccount(home.owner(), "Checking", null);
        ApiResponse made =
                home.owner()
                        .post(
                                "/api/bills",
                                """
                                {"name":"VOLTA","expectedAmount":"65.00",
                                 "schedule":{"kind":"MONTHLY","dayOfMonth":%d}}
                                """
                                        .formatted(DUE.getDayOfMonth()));
        assertThat(made.status()).as(made.body()).isEqualTo(201);
        String volta = made.stringField("id");
        assertThat(
                        home.owner()
                                .put(
                                        "/api/bills/" + volta + "/statement-names",
                                        "{\"names\":[{\"matchText\":\"volta\"}]}")
                                .status())
                .isEqualTo(200);

        AtomicReference<Integer> personsAnswer = new AtomicReference<>();
        doAnswer(
                        invocation -> {
                            Object read = invocation.callRealMethod();
                            if (personsAnswer.get() == null) {
                                // The person's Mark paid lands now: after the read, before the
                                // link.
                                personsAnswer.set(
                                        home.member()
                                                .put(
                                                        "/api/bills/"
                                                                + volta
                                                                + "/occurrences/"
                                                                + DUE,
                                                        "{\"status\":\"PAID\",\"actualAmount\":"
                                                                + "\"64.00\",\"paidDate\":\""
                                                                + DUE
                                                                + "\"}")
                                                .status());
                            }
                            return read;
                        })
                .when(openBills)
                .around(any(), any(), any(), anyInt());

        ApiResponse charged =
                home.owner()
                        .post(
                                "/api/transactions",
                                """
                                {"accountId":"%s","date":"%s","amount":"-65.00","payeeName":"VOLTA"}
                                """
                                        .formatted(checking, DUE));
        assertThat(charged.status()).as(charged.body()).isEqualTo(201);
        UUID row = UUID.fromString(charged.stringField("id"));

        assertThat(personsAnswer.get()).as("the person's Mark paid went through").isEqualTo(200);
        Map<String, Object> outcome =
                jdbc.queryForMap("SELECT kind, paid_before_fill FROM bill_match_outcomes");
        assertThat(outcome.get("kind")).isEqualTo("MARKED");
        assertThat((BigDecimal) outcome.get("paid_before_fill"))
                .as("what the link really did, read under the bill's lock")
                .isEqualByComparingTo("64.00");
        assertThat(occurrence(volta).get("transaction_id")).isEqualTo(row);

        String id =
                jdbc.queryForObject("SELECT id FROM bill_match_outcomes", UUID.class).toString();
        assertThat(home.owner().post("/api/bill-matches/" + id + "/undo", null).status())
                .isEqualTo(204);

        Map<String, Object> back = occurrence(volta);
        assertThat(back.get("status")).as("the person's paid stands").isEqualTo("PAID");
        assertThat(back.get("transaction_id")).isNull();
        assertThat((BigDecimal) back.get("actual_amount")).isEqualByComparingTo("64.00");
        assertThat(back.get("status_source")).isEqualTo("MANUAL");
    }

    private Map<String, Object> occurrence(String bill) {
        return jdbc.queryForMap(
                "SELECT status, transaction_id, actual_amount, status_source FROM bill_occurrences"
                        + " WHERE bill_id = ?::uuid AND due_date = ?",
                bill,
                DUE);
    }
}
