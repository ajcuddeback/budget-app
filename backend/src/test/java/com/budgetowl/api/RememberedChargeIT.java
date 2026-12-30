package com.budgetowl.api;

import static org.assertj.core.api.Assertions.assertThat;

import com.budgetowl.bank.service.BankRowsWritten;
import com.budgetowl.billmatch.service.BillAutoMark;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;

/**
 * <i>Remember: {payee} charges of about {amount} to {account} pay this bill</i> (0.8.2): a
 * remembered mapping marks a bill paid only when the payee, the account <b>and</b> the amount fit,
 * and picks between bills one payee charges for by the account, then the amount, then the date.
 *
 * <p>The owner's cases: Volt Motors charges one card for a subscription and for a driving package,
 * so a payee alone cannot say which; and two PhoneCo phone lines at the same price are charged to
 * two cards on different days.
 *
 * <p>The household's day is fixed at Monday 28 December 2026. Rows arrive as a bank sync writes
 * them, through the sync's own bill matcher.
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
@Import(ReportTestBase.ReportClock.class)
class RememberedChargeIT extends ApiTestBase {

    @Autowired private ReportTestBase.MovableClock clock;
    @Autowired private BillAutoMark autoMark;

    private int synced;
    private ApiClient owner;
    private UUID household;

    @BeforeEach
    void aHousehold() {
        clock.moveTo(Instant.now());
        owner = seedHousehold().owner();
        clock.moveTo(Instant.parse("2026-12-28T12:00:00Z"));
    }

    private UUID account(String name) {
        UUID id = createAccount(owner, name, null);
        household =
                jdbc.queryForObject(
                        "SELECT household_id FROM accounts WHERE id = ?", UUID.class, id);
        return id;
    }

    private UUID bill(String name, String amount, int day, String varies) {
        ApiResponse made =
                owner.post(
                        "/api/bills",
                        """
                        {"name":"%s","expectedAmount":"%s","schedule":{"kind":"MONTHLY",
                         "dayOfMonth":%d}%s}
                        """
                                .formatted(name, amount, day, varies));
        assertThat(made.status()).as(made.body()).isEqualTo(201);
        return UUID.fromString(made.stringField("id"));
    }

    private UUID sync(UUID account, String date, String amount, String payee) {
        UUID payeeId =
                jdbc
                        .query(
                                "SELECT id FROM payees WHERE household_id = ? AND name = ?",
                                (row, index) -> row.getObject(1, UUID.class),
                                household,
                                payee)
                        .stream()
                        .findFirst()
                        .orElseGet(
                                () -> {
                                    UUID made = UUID.randomUUID();
                                    jdbc.update(
                                            "INSERT INTO payees (id, household_id, name)"
                                                    + " VALUES (?, ?, ?)",
                                            made,
                                            household,
                                            payee);
                                    return made;
                                });
        UUID row = UUID.randomUUID();
        jdbc.update(
                """
                INSERT INTO transactions (id, household_id, account_id, date, amount, payee_id,
                                          status, external_id)
                VALUES (?, ?, ?, CAST(? AS date), CAST(? AS numeric), ?, 'CLEARED', ?)
                """,
                row,
                household,
                account,
                date,
                amount,
                payeeId,
                "sfin1:" + String.format("%064d", ++synced));
        autoMark.onSynced(new BankRowsWritten(household, List.of(row), false));
        autoMark.afterPairing(household, List.of(row));
        return row;
    }

    /** Links a row to a bill date with <i>Remember</i> ticked, as both clients send it. */
    private void remember(UUID row, UUID bill, String due) {
        ApiResponse linked =
                owner.post(
                        "/api/transactions/" + row + "/plan-link",
                        "{\"billId\":\"%s\",\"dueDate\":\"%s\",\"rememberRule\":true}"
                                .formatted(bill, due));
        assertThat(linked.status()).as(linked.body()).isEqualTo(200);
    }

    private String status(UUID bill, String due) {
        return jdbc
                .queryForList(
                        "SELECT status FROM bill_occurrences WHERE bill_id = ? AND due_date ="
                                + " CAST(? AS date)",
                        String.class,
                        bill,
                        due)
                .stream()
                .findFirst()
                .orElse("DUE");
    }

    private Map<String, Object> outcome(UUID row) {
        return jdbc.queryForMap(
                "SELECT kind, reason, bill_id FROM bill_match_outcomes WHERE transaction_id = ?",
                row);
    }

    // ------------------------------------------------------------------ one payee, one bill

    @Test
    void the_same_payee_at_another_amount_is_asked_about_never_marked() {
        UUID citi = account("Rewards Card");
        UUID service = bill("Volt Service", "12.45", 27, "");
        remember(sync(citi, "2026-11-27", "-12.45", "Volt Motors"), service, "2026-11-27");

        UUID fsd = sync(citi, "2026-12-26", "-99.00", "Volt Motors");

        assertThat(status(service, "2026-12-27")).as("not marked").isEqualTo("DUE");
        assertThat(outcome(fsd))
                .containsEntry("kind", "ASKED")
                .containsEntry("reason", "OUT_OF_RANGE");
        assertThat(accountBalance(owner, citi))
                .as("both charges left the card once each; nothing else moved")
                .isEqualByComparingTo("-11.45");
    }

    @Test
    void the_same_payee_at_the_remembered_amount_is_marked_once() {
        UUID citi = account("Rewards Card");
        UUID service = bill("Volt Service", "12.45", 27, "");
        remember(sync(citi, "2026-11-27", "-12.45", "Volt Motors"), service, "2026-11-27");

        UUID row = sync(citi, "2026-12-26", "-12.45", "Volt Motors");

        assertThat(status(service, "2026-12-27")).isEqualTo("PAID");
        assertThat(outcome(row)).containsEntry("kind", "MARKED");
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM bill_occurrences WHERE transaction_id = ?",
                                Long.class,
                                row))
                .isEqualTo(1L);
        assertThat(accountBalance(owner, citi)).isEqualByComparingTo("75.10");
    }

    @Test
    void a_bill_whose_amount_varies_is_marked_within_its_give_or_take() {
        UUID citi = account("Rewards Card");
        UUID service =
                bill("Volt Service", "12.45", 27, ",\"amountVaries\":true,\"tolerance\":\"2.00\"");
        remember(sync(citi, "2026-11-27", "-12.45", "Volt Motors"), service, "2026-11-27");

        UUID within = sync(citi, "2026-12-26", "-12.99", "Volt Motors");

        assertThat(outcome(within)).containsEntry("kind", "MARKED");
        assertThat(status(service, "2026-12-27")).isEqualTo("PAID");
        assertThat(accountBalance(owner, citi)).isEqualByComparingTo("74.56");
    }

    // ------------------------------------------------------- one payee, several bills

    @Test
    void one_payee_billing_two_things_on_one_card_is_told_apart_by_the_amount() {
        UUID citi = account("Rewards Card");
        UUID service = bill("Volt Service", "12.45", 27, "");
        UUID fsd = bill("Volt Drive", "104.80", 27, "");
        remember(sync(citi, "2026-11-27", "-12.45", "Volt Motors"), service, "2026-11-27");
        remember(sync(citi, "2026-11-27", "-104.80", "Volt Motors"), fsd, "2026-11-27");

        UUID selfDriving = sync(citi, "2026-12-26", "-104.80", "Volt Motors");
        UUID subscription = sync(citi, "2026-12-26", "-12.45", "Volt Motors");
        UUID visit = sync(citi, "2026-12-26", "-99.00", "Volt Motors");

        assertThat(outcome(selfDriving))
                .containsEntry("kind", "MARKED")
                .containsEntry("bill_id", fsd);
        assertThat(outcome(subscription))
                .containsEntry("kind", "MARKED")
                .containsEntry("bill_id", service);
        assertThat(outcome(visit))
                .as("a service visit fits neither: asked, nothing marked")
                .containsEntry("kind", "ASKED")
                .containsEntry("reason", "SEVERAL_BILLS");
        assertThat(status(service, "2026-12-27")).isEqualTo("PAID");
        assertThat(status(fsd, "2026-12-27")).isEqualTo("PAID");
        assertThat(accountBalance(owner, citi))
                .isEqualByComparingTo("-233.50"); // 100 - 12.45 - 104.80 - 104.80 - 12.45 - 99.00
    }

    // ------------------------------------------------- two PhoneCo lines, two cards

    @Test
    void two_lines_at_one_price_on_two_cards_each_go_to_their_own_bill() {
        UUID usBank = account("US Bank");
        UUID citi = account("Rewards Card");
        UUID mine = bill("PhoneCo", "25.00", 5, "");
        UUID mom = bill("PhoneCo (family)", "25.00", 20, "");
        remember(sync(usBank, "2026-11-05", "-25.00", "PhoneCo"), mine, "2026-11-05");
        remember(sync(citi, "2026-11-20", "-25.00", "PhoneCo"), mom, "2026-11-20");

        UUID onUsBank = sync(usBank, "2026-12-05", "-25.00", "PhoneCo");
        UUID onCiti = sync(citi, "2026-12-20", "-25.00", "PhoneCo");

        assertThat(outcome(onUsBank))
                .containsEntry("kind", "MARKED")
                .containsEntry("bill_id", mine);
        assertThat(outcome(onCiti)).containsEntry("kind", "MARKED").containsEntry("bill_id", mom);
        assertThat(status(mine, "2026-12-05")).isEqualTo("PAID");
        assertThat(status(mom, "2026-12-20")).isEqualTo("PAID");
        assertThat(accountBalance(owner, usBank)).isEqualByComparingTo("50.00");
        assertThat(accountBalance(owner, citi)).isEqualByComparingTo("50.00");
    }

    @Test
    void the_account_wins_a_charge_on_one_card_never_pays_the_other_cards_line() {
        UUID usBank = account("US Bank");
        UUID citi = account("Rewards Card");
        UUID mine = bill("PhoneCo", "25.00", 5, "");
        UUID mom = bill("PhoneCo (family)", "25.00", 20, "");
        remember(sync(usBank, "2026-11-05", "-25.00", "PhoneCo"), mine, "2026-11-05");
        remember(sync(citi, "2026-11-20", "-25.00", "PhoneCo"), mom, "2026-11-20");

        // On US Bank, but near the CITI line's date and nowhere near its own.
        UUID row = sync(usBank, "2026-12-20", "-25.00", "PhoneCo");

        assertThat(status(mom, "2026-12-20")).as("never the other card's line").isEqualTo("DUE");
        assertThat(outcome(row)).containsEntry("bill_id", mine);
        assertThat(accountBalance(owner, citi)).isEqualByComparingTo("75.00");
        assertThat(accountBalance(owner, usBank)).isEqualByComparingTo("50.00");
    }

    @Test
    void two_lines_alike_in_payee_account_amount_and_date_are_asked_about_never_guessed() {
        UUID usBank = account("US Bank");
        UUID mine = bill("PhoneCo", "25.00", 5, "");
        UUID mom = bill("PhoneCo (family)", "25.00", 7, "");
        for (UUID each : List.of(mine, mom)) {
            ApiResponse names =
                    owner.put(
                            "/api/bills/" + each + "/statement-names",
                            "{\"names\":[{\"matchText\":\"PhoneCo\"}]}");
            assertThat(names.status()).as(names.body()).isEqualTo(200);
        }

        UUID row = sync(usBank, "2026-12-06", "-25.00", "PhoneCo");

        assertThat(outcome(row))
                .containsEntry("kind", "ASKED")
                .containsEntry("reason", "SEVERAL_BILLS");
        assertThat(status(mine, "2026-12-05")).isEqualTo("DUE");
        assertThat(status(mom, "2026-12-07")).isEqualTo("DUE");
        assertThat(accountBalance(owner, usBank)).isEqualByComparingTo("75.00");
    }

    @Test
    void a_line_already_paid_for_that_date_leaves_the_row_to_its_open_twin() {
        UUID usBank = account("US Bank");
        UUID mine = bill("PhoneCo", "25.00", 5, "");
        UUID mom = bill("PhoneCo (family)", "25.00", 7, "");
        for (UUID each : List.of(mine, mom)) {
            owner.put(
                    "/api/bills/" + each + "/statement-names",
                    "{\"names\":[{\"matchText\":\"PhoneCo\"}]}");
        }
        UUID first = sync(usBank, "2026-12-05", "-25.00", "PhoneCo");
        // Asked (two alike); answered by hand: this one is mine.
        assertThat(
                        owner.post(
                                        "/api/transactions/" + first + "/plan-link",
                                        "{\"billId\":\"%s\",\"dueDate\":\"2026-12-05\"}"
                                                .formatted(mine))
                                .status())
                .isEqualTo(200);

        UUID second = sync(usBank, "2026-12-07", "-25.00", "PhoneCo");

        assertThat(outcome(second)).containsEntry("kind", "MARKED").containsEntry("bill_id", mom);
        assertThat(status(mom, "2026-12-07")).isEqualTo("PAID");
        assertThat(accountBalance(owner, usBank)).isEqualByComparingTo("50.00");
    }

    @Test
    void remembering_a_payee_for_a_second_bill_keeps_the_first_bills_name_once() {
        UUID citi = account("Rewards Card");
        UUID service = bill("Volt Service", "12.45", 27, "");
        UUID fsd = bill("Volt Drive", "104.80", 27, "");
        remember(sync(citi, "2026-10-27", "-12.45", "Volt Motors"), service, "2026-10-27");
        remember(sync(citi, "2026-10-27", "-104.80", "Volt Motors"), fsd, "2026-10-27");
        // A $12.45 charge is now marked on its own (both bills keep the name; the amount picks).
        UUID marked = sync(citi, "2026-11-27", "-12.45", "Volt Motors");
        assertThat(outcome(marked))
                .containsEntry("kind", "MARKED")
                .containsEntry("bill_id", service);
        // And back again, from a charge that fits neither: the rule moves, and neither bill gains a
        // second copy of the name.
        remember(sync(citi, "2026-12-26", "-12.00", "Volt Motors"), service, "2026-12-27");

        for (UUID bill : List.of(service, fsd)) {
            assertThat(
                            jdbc.queryForObject(
                                    "SELECT count(*) FROM bill_statement_names WHERE bill_id = ?",
                                    Long.class,
                                    bill))
                    .as("one name each")
                    .isEqualTo(1L);
        }
        UUID row = sync(citi, "2026-12-26", "-104.80", "Volt Motors");
        assertThat(outcome(row)).containsEntry("kind", "MARKED").containsEntry("bill_id", fsd);
        assertThat(accountBalance(owner, citi))
                .isEqualByComparingTo("-146.50"); // 100 - 12.45 - 104.80 - 12.45 - 12.00 - 104.80
    }

    @Test
    void a_bill_paid_from_the_rows_card_wins_over_its_twin_paid_from_another() {
        UUID usBank = account("US Bank");
        UUID citi = account("Rewards Card");
        UUID mine = bill("PhoneCo", "25.00", 5, ",\"paidFromAccountId\":\"" + usBank + "\"");
        UUID mom = bill("PhoneCo (family)", "25.00", 7, "");
        for (UUID each : List.of(mine, mom)) {
            owner.put(
                    "/api/bills/" + each + "/statement-names",
                    "{\"names\":[{\"matchText\":\"PhoneCo\"}]}");
        }

        UUID row = sync(usBank, "2026-12-06", "-25.00", "PhoneCo");

        assertThat(outcome(row)).containsEntry("kind", "MARKED").containsEntry("bill_id", mine);
        assertThat(status(mom, "2026-12-07")).isEqualTo("DUE");
        assertThat(accountBalance(owner, usBank)).isEqualByComparingTo("75.00");
        assertThat(accountBalance(owner, citi)).isEqualByComparingTo("100.00");
    }
}
