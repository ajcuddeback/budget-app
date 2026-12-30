package com.budgetowl.api;

import static org.assertj.core.api.Assertions.assertThat;

import com.budgetowl.debt.service.PayoffPlanService;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Debts, their terms and their payments, over real HTTP against real PostgreSQL.
 *
 * <p>Most of this is about the two things that would be wrong silently: <b>which figures are stored
 * and which are derived</b>, and <b>what a {@code PATCH} means when a field is absent</b>. A solved
 * field that got stored, or an absent field read as a release, both produce a page that looks
 * entirely plausible and tells the household the wrong payoff date.
 *
 * <p>The arithmetic itself is proved without a database in {@code DebtTermsSolverTest} and {@code
 * PayoffLadderTest}. What is proved here is that the right arithmetic reaches the wire with every
 * digit intact, that authorization holds on both transports, and that the links to the ledger
 * behave as ADR-0035 says.
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
@CoversMoneyWrites(
        value = {
            "DebtService#archive",
            "DebtService#confirmBalance",
            "DebtService#create",
            "DebtService#delete",
            "DebtService#unarchive",
            "DebtService#update",
            "PayoffPlanService#update"
        },
        writers = {
            com.budgetowl.debt.service.DebtService.class,
            com.budgetowl.debt.service.PayoffPlanService.class
        })
class DebtIT extends ApiTestBase {

    private static String today() {
        return LocalDate.now(ZoneOffset.UTC).toString();
    }

    @org.springframework.beans.factory.annotation.Autowired private PayoffPlanService plans;

    // ----------------------------------------------------------------------- the terms solver

    @Test
    void a_debt_needs_nothing_but_a_name_a_kind_a_balance_a_date_a_rate_and_a_minimum() {
        Household household = seedHousehold();

        ApiResponse created =
                household
                        .owner()
                        .post(
                                "/api/debts",
                                """
                                {"name":"Visa","kind":"CREDIT_CARD","balance":"6180.0000",
                                 "balanceDate":"%s","apr":"22.900","minimumPayment":"118.0000"}
                                """
                                        .formatted(today()));

        assertThat(created.status()).isEqualTo(201);
        assertThat(created.header("location")).isPresent();
        // The rate alone is enough: the payment comes from the plan, or falls back to the
        // minimum. That is what makes onboarding's three fields a complete debt.
        assertThat(created.stringField("apr")).isEqualTo("22.900");
        assertThat(created.stringField("aprSource")).isEqualTo("ENTERED");
        assertThat(created.stringField("balance")).isEqualTo("6180.0000");
        assertThat(created.stringField("balanceSource")).isEqualTo("CONFIRMED");
    }

    // ------------------------------------------------------------------------------- types

    @Test
    void a_debt_without_a_type_takes_its_kinds_own_as_an_older_client_sends_it() {
        Household household = seedHousehold();

        ApiResponse card = createOfKind(household, "Visa", "CREDIT_CARD", null);
        ApiResponse loan = createOfKind(household, "Car", "INSTALLMENT", null);

        assertThat(card.status()).isEqualTo(201);
        assertThat(card.stringField("type")).isEqualTo("CREDIT_CARD");
        assertThat(loan.status()).isEqualTo(201);
        assertThat(loan.stringField("kind")).isEqualTo("INSTALLMENT");
        assertThat(loan.stringField("type")).isEqualTo("OTHER");
    }

    @Test
    void a_type_is_stored_beside_its_kind_and_listed_with_the_debt() {
        Household household = seedHousehold();

        ApiResponse created = createOfKind(household, "Home", "INSTALLMENT", "MORTGAGE");

        assertThat(created.status()).isEqualTo(201);
        assertThat(created.stringField("kind")).isEqualTo("INSTALLMENT");
        assertThat(created.stringField("type")).isEqualTo("MORTGAGE");
        assertThat(household.owner().get("/api/debts").body())
                .contains("\"kind\":\"INSTALLMENT\",\"type\":\"MORTGAGE\"");
    }

    @Test
    void a_line_of_credit_revolves_like_a_card() {
        Household household = seedHousehold();

        ApiResponse created = createOfKind(household, "Overdraft", "CREDIT_CARD", "LINE_OF_CREDIT");
        ApiResponse asALoan = createOfKind(household, "Overdraft", "INSTALLMENT", "LINE_OF_CREDIT");

        assertThat(created.status()).isEqualTo(201);
        assertThat(created.stringField("kind")).isEqualTo("CREDIT_CARD");
        assertThat(created.stringField("type")).isEqualTo("LINE_OF_CREDIT");
        assertThat(asALoan.status()).isEqualTo(400);
        assertThat(asALoan.body()).contains("\"field\":\"type\"");
        // An older client's kind alone keeps it, because it fits.
        UUID id = UUID.fromString(created.stringField("id"));
        assertThat(patchKind(household, id, "CREDIT_CARD").stringField("type"))
                .isEqualTo("LINE_OF_CREDIT");
    }

    @Test
    void a_type_of_the_other_kind_or_no_kind_at_all_is_refused_and_stores_nothing() {
        Household household = seedHousehold();

        ApiResponse revolvingMortgage = createOfKind(household, "Home", "CREDIT_CARD", "MORTGAGE");
        ApiResponse installmentCard = createOfKind(household, "Visa", "INSTALLMENT", "CREDIT_CARD");
        ApiResponse unknown = createOfKind(household, "Boat", "INSTALLMENT", "BOAT_LOAN");

        for (ApiResponse refused : List.of(revolvingMortgage, installmentCard, unknown)) {
            assertThat(refused.status()).isEqualTo(400);
            assertThat(refused.stringField("code")).isEqualTo("validation-failed");
            assertThat(refused.body()).contains("\"field\":\"type\"");
        }
        assertThat(jdbc.queryForObject("SELECT count(*) FROM debts", Long.class)).isZero();
    }

    @Test
    void a_patch_naming_a_type_changes_the_kind_with_it() {
        Household household = seedHousehold();
        UUID debt = createDebt(household.owner(), "Visa", "6180.00", "22.900", "118.00", null);
        long version = household.owner().get("/api/debts/" + debt).numberField("version");

        ApiResponse retyped =
                household
                        .owner()
                        .patch(
                                "/api/debts/" + debt,
                                """
                                {"type":"STUDENT_LOAN","version":%d}
                                """
                                        .formatted(version));

        assertThat(retyped.status()).isEqualTo(200);
        assertThat(retyped.stringField("type")).isEqualTo("STUDENT_LOAN");
        assertThat(retyped.stringField("kind")).isEqualTo("INSTALLMENT");
    }

    @Test
    void a_patch_with_an_unknown_type_or_a_type_its_kind_disagrees_with_is_refused_unechoed() {
        Household household = seedHousehold();
        UUID debt =
                UUID.fromString(
                        createOfKind(household, "Car", "INSTALLMENT", "CAR_LOAN")
                                .stringField("id"));
        long version = household.owner().get("/api/debts/" + debt).numberField("version");

        ApiResponse unknown =
                household
                        .owner()
                        .patch(
                                "/api/debts/" + debt,
                                """
                                {"type":"HOVERCRAFT_LOAN","version":%d}
                                """
                                        .formatted(version));
        ApiResponse disagreeing =
                household
                        .owner()
                        .patch(
                                "/api/debts/" + debt,
                                """
                                {"kind":"CREDIT_CARD","type":"MEDICAL","version":%d}
                                """
                                        .formatted(version));
        ApiResponse tooLong =
                household
                        .owner()
                        .patch(
                                "/api/debts/" + debt,
                                """
                                {"type":"%s","version":%d}
                                """
                                        .formatted("Q".repeat(33), version));

        for (ApiResponse refused : List.of(unknown, disagreeing, tooLong)) {
            assertThat(refused.status()).isEqualTo(400);
            assertThat(refused.stringField("code")).isEqualTo("validation-failed");
            assertThat(refused.body())
                    .contains("\"field\":\"type\"")
                    .doesNotContain("HOVERCRAFT")
                    .doesNotContain("MEDICAL")
                    .doesNotContain("QQQQ");
        }
        ApiResponse after = household.owner().get("/api/debts/" + debt);
        assertThat(after.stringField("type")).isEqualTo("CAR_LOAN");
        assertThat(after.stringField("kind")).isEqualTo("INSTALLMENT");
    }

    @Test
    void an_older_clients_kind_alone_keeps_a_type_that_fits_and_replaces_one_that_does_not() {
        Household household = seedHousehold();
        UUID debt =
                UUID.fromString(
                        createOfKind(household, "Car", "INSTALLMENT", "CAR_LOAN")
                                .stringField("id"));

        ApiResponse sameKind = patchKind(household, debt, "INSTALLMENT");
        ApiResponse otherKind = patchKind(household, debt, "CREDIT_CARD");

        assertThat(sameKind.stringField("type")).isEqualTo("CAR_LOAN");
        assertThat(otherKind.status()).isEqualTo(200);
        assertThat(otherKind.stringField("kind")).isEqualTo("CREDIT_CARD");
        assertThat(otherKind.stringField("type")).isEqualTo("CREDIT_CARD");
    }

    private static ApiResponse createOfKind(
            Household household, String name, String kind, String type) {
        return household
                .owner()
                .post(
                        "/api/debts",
                        """
                        {"name":"%s","kind":"%s",%s"balance":"6180.0000","balanceDate":"%s",
                         "apr":"22.900","minimumPayment":"118.0000"}
                        """
                                .formatted(
                                        name,
                                        kind,
                                        type == null ? "" : "\"type\":\"" + type + "\",",
                                        today()));
    }

    private static ApiResponse patchKind(Household household, UUID debt, String kind) {
        long version = household.owner().get("/api/debts/" + debt).numberField("version");
        return household
                .owner()
                .patch(
                        "/api/debts/" + debt,
                        """
                        {"kind":"%s","version":%d}
                        """
                                .formatted(kind, version));
    }

    @Test
    void amounts_and_the_rate_keep_every_digit_across_the_wire() {
        Household household = seedHousehold();

        UUID debt =
                UUID.fromString(
                        household
                                .owner()
                                .post(
                                        "/api/debts",
                                        """
                                        {"name":"Visa","kind":"CREDIT_CARD",
                                         "balance":"6180.1234","balanceDate":"%s",
                                         "apr":"22.901","minimumPayment":"118.4400"}
                                        """
                                                .formatted(today()))
                                .stringField("id"));

        ApiResponse read = household.owner().get("/api/debts/" + debt);
        assertThat(read.stringField("balance")).isEqualTo("6180.1234");
        assertThat(read.stringField("apr")).isEqualTo("22.901");
        assertThat(read.stringField("minimumPayment")).isEqualTo("118.4400");
        // Strings, not JSON numbers: most parsers read a JSON number as a double, and 22.901
        // multiplies a balance (ADR-0006).
        assertThat(read.body()).contains("\"balance\":\"6180.1234\"", "\"apr\":\"22.901\"");
    }

    @Test
    void a_json_number_for_an_amount_or_a_rate_is_refused() {
        Household household = seedHousehold();

        ApiResponse numericBalance =
                household
                        .owner()
                        .post(
                                "/api/debts",
                                """
                                {"name":"Visa","kind":"CREDIT_CARD","balance":6180.00,
                                 "balanceDate":"%s","apr":"22.900","minimumPayment":"118.00"}
                                """
                                        .formatted(today()));
        ApiResponse numericRate =
                household
                        .owner()
                        .post(
                                "/api/debts",
                                """
                                {"name":"Visa","kind":"CREDIT_CARD","balance":"6180.00",
                                 "balanceDate":"%s","apr":22.9,"minimumPayment":"118.00"}
                                """
                                        .formatted(today()));

        assertThat(numericBalance.status()).isEqualTo(400);
        assertThat(numericRate.status()).isEqualTo(400);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM debts", Long.class)).isZero();
    }

    @Test
    void over_determined_terms_are_refused_and_store_nothing() {
        Household household = seedHousehold();

        ApiResponse refused =
                household
                        .owner()
                        .post(
                                "/api/debts",
                                """
                                {"name":"Car loan","kind":"INSTALLMENT","balance":"10650.0000",
                                 "balanceDate":"%s","apr":"6.400","minimumPayment":"342.0000",
                                 "payment":"342.0000","monthsLeft":36}
                                """
                                        .formatted(today()));

        // One equation among four quantities has three degrees of freedom. The answer is never to
        // drop one of the three numbers somebody typed.
        assertThat(refused.status()).isEqualTo(422);
        assertThat(refused.stringField("code")).isEqualTo("terms-over-determined");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM debts", Long.class)).isZero();
    }

    @Test
    void the_check_constraint_refuses_a_third_entered_solver_field_at_the_database_level_too() {
        Household household = seedHousehold();
        UUID debt = createDebt(household.owner(), "Visa", "6180.00", "22.900", "118.00", null);

        // The edge check above is the good path. This is the half an importer, a hand-run UPDATE
        // or a caller nobody has written yet cannot bypass.
        Throwable refused =
                org.assertj.core.api.Assertions.catchThrowable(
                        () ->
                                jdbc.update(
                                        "UPDATE debts SET payment = 445.0000, months_left = 31"
                                                + " WHERE id = ?",
                                        debt));

        assertThat(refused).isNotNull();
        assertThat(refused.getMessage()).contains("ck_debts_degrees_of_freedom");
    }

    @Test
    void a_released_field_becomes_null_in_the_row_and_comes_back_solved() {
        Household household = seedHousehold();
        UUID debt = createDebt(household.owner(), "Car loan", "10650.00", "6.400", "342.00", null);
        long version = household.owner().get("/api/debts/" + debt).numberField("version");

        // The client releases the rate and enters a payment and a horizon in its place: the rate
        // is now the solver's to work out. An explicit null is the release; absence would be
        // "leave it alone".
        ApiResponse released =
                household
                        .owner()
                        .patch(
                                "/api/debts/" + debt,
                                """
                                {"apr":null,"payment":"342.0000","monthsLeft":36,"version":%d}
                                """
                                        .formatted(version));

        assertThat(released.status()).isEqualTo(200);
        assertThat(released.stringField("aprSource")).isEqualTo("SOLVED");
        assertThat(released.stringField("paymentSource")).isEqualTo("ENTERED");
        assertThat(released.stringField("horizonSource")).isEqualTo("ENTERED");
        // A solved field is NULL in the row. Storing it would be a second copy of a derivable
        // fact, and the copy is what a reader would act on after the fact moved.
        assertThat(jdbc.queryForObject("SELECT apr FROM debts WHERE id = ?", String.class, debt))
                .isNull();
        assertThat(released.stringField("apr")).isNotBlank();
    }

    @Test
    void an_absent_field_is_left_alone_rather_than_released() {
        Household household = seedHousehold();
        UUID debt = createDebt(household.owner(), "Visa", "6180.00", "22.900", "118.00", null);
        long version = household.owner().get("/api/debts/" + debt).numberField("version");

        // A rename mentions nothing else. If absence meant release, this would silently turn the
        // household's own rate into one the app worked out.
        ApiResponse renamed =
                household
                        .owner()
                        .patch(
                                "/api/debts/" + debt,
                                """
                                {"name":"Visa 8823","version":%d}
                                """
                                        .formatted(version));

        assertThat(renamed.status()).isEqualTo(200);
        assertThat(renamed.stringField("name")).isEqualTo("Visa 8823");
        assertThat(renamed.stringField("apr")).isEqualTo("22.900");
        assertThat(renamed.stringField("aprSource")).isEqualTo("ENTERED");
        assertThat(
                        jdbc.queryForObject(
                                "SELECT apr::text FROM debts WHERE id = ?", String.class, debt))
                .isEqualTo("22.900");
    }

    @Test
    void entering_a_horizon_makes_the_payment_the_solved_field() {
        Household household = seedHousehold();
        UUID debt = createDebt(household.owner(), "Visa", "6180.00", "22.900", "118.00", null);
        long version = household.owner().get("/api/debts/" + debt).numberField("version");

        ApiResponse byDecember =
                household
                        .owner()
                        .patch(
                                "/api/debts/" + debt,
                                """
                                {"payoffMonth":"%s","version":%d}
                                """
                                        .formatted(
                                                YearMonth.now(ZoneOffset.UTC).plusMonths(23),
                                                version));

        assertThat(byDecember.status()).isEqualTo(200);
        assertThat(byDecember.stringField("paymentSource")).isEqualTo("SOLVED");
        assertThat(byDecember.stringField("horizonSource")).isEqualTo("ENTERED");
        // The required payment, not the plan's allocation.
        assertThat(byDecember.stringField("payment")).isNotEqualTo("118.0000");
    }

    @Test
    void a_minimum_that_never_clears_the_balance_is_accepted_and_says_why() {
        Household household = seedHousehold();

        // At 22.9% on $6,180 the monthly interest is $117.94, so $118 a month barely moves and
        // $100 never will. This is the common real case for a card, not an exotic one: a real
        // minimum is a percentage of the balance.
        ApiResponse created =
                household
                        .owner()
                        .post(
                                "/api/debts",
                                """
                                {"name":"Visa","kind":"CREDIT_CARD","balance":"6180.0000",
                                 "balanceDate":"%s","apr":"22.900","minimumPayment":"100.0000"}
                                """
                                        .formatted(today()));

        assertThat(created.status()).isEqualTo(201);
        assertThat(created.stringField("projectionReason")).isEqualTo("never-clears");
        assertThat(created.body())
                .contains(
                        "\"monthsLeft\":null",
                        "\"payoffMonth\":null",
                        "\"totalInterestLeft\":null");
    }

    @Test
    void a_debt_created_at_zero_is_refused_because_there_is_nothing_to_reduce() {
        Household household = seedHousehold();

        ApiResponse refused =
                household
                        .owner()
                        .post(
                                "/api/debts",
                                """
                                {"name":"Settled","kind":"CREDIT_CARD","balance":"0.0000",
                                 "balanceDate":"%s","apr":"22.900","minimumPayment":"118.0000"}
                                """
                                        .formatted(today()));

        // Distinct from a debt that has REACHED zero, which is how one is paid off.
        assertThat(refused.status()).isEqualTo(422);
        assertThat(refused.stringField("code")).isEqualTo("terms-unsolvable");
    }

    @Test
    void a_debt_with_no_rate_needs_a_payment_and_a_horizon_together() {
        Household household = seedHousehold();

        ApiResponse refused =
                household
                        .owner()
                        .post(
                                "/api/debts",
                                """
                                {"name":"Nelnet","kind":"INSTALLMENT","balance":"20000.0000",
                                 "balanceDate":"%s","minimumPayment":"404.5800"}
                                """
                                        .formatted(today()));
        ApiResponse accepted =
                household
                        .owner()
                        .post(
                                "/api/debts",
                                """
                                {"name":"Nelnet","kind":"INSTALLMENT","balance":"20000.0000",
                                 "balanceDate":"%s","minimumPayment":"404.5800",
                                 "payment":"404.5800","monthsLeft":60}
                                """
                                        .formatted(today()));

        assertThat(refused.status()).isEqualTo(400);
        assertThat(refused.body()).contains("\"field\":\"apr\"");
        assertThat(accepted.status()).isEqualTo(201);
        // 20,000 over 60 months at 404.58 recovers 7.900% — the installment-loan case, where a
        // statement names everything except the rate.
        assertThat(accepted.stringField("aprSource")).isEqualTo("SOLVED");
        assertThat(accepted.stringField("apr")).startsWith("7.9");
    }

    @Test
    void both_faces_of_the_horizon_at_once_are_refused() {
        Household household = seedHousehold();

        ApiResponse refused =
                household
                        .owner()
                        .post(
                                "/api/debts",
                                """
                                {"name":"Car loan","kind":"INSTALLMENT","balance":"10650.0000",
                                 "balanceDate":"%s","minimumPayment":"342.0000",
                                 "payment":"342.0000","monthsLeft":36,"payoffMonth":"2029-04"}
                                """
                                        .formatted(today()));

        // monthsLeft and payoffMonth are one unknown with two faces. Two stored answers to it can
        // disagree, which is why neither the row nor the request may hold both.
        assertThat(refused.status()).isEqualTo(400);
        assertThat(refused.body()).contains("payoffMonth");
    }

    // ------------------------------------------------------------------------------- payments

    @Test
    void a_payment_moves_the_derived_balance_and_splits_exactly() {
        Household household = seedHousehold();
        UUID debt = createDebt(household.owner(), "Visa", "6180.00", "22.900", "118.00", null);

        ApiResponse logged =
                household
                        .owner()
                        .post(
                                "/api/debts/" + debt + "/payments",
                                """
                                {"paidDate":"%s","amount":"445.0000"}
                                """
                                        .formatted(today()));

        assertThat(logged.status()).isEqualTo(201);
        // 6180 × 22.9 ÷ 1200 = 117.935 exactly, rounded half-even to the cent = 117.94. The
        // principal takes the remainder, 445.00 − 117.94 = 327.06, and the balance after is
        // 6180.00 − 327.06 = 5852.94: three cent figures, and interest + principal = 445.00.
        assertThat(logged.stringField("interest")).isEqualTo("117.9400");
        assertThat(logged.stringField("principal")).isEqualTo("327.0600");
        assertThat(logged.stringField("balanceAfter")).isEqualTo("5852.9400");
        assertThat(logged.stringField("provenance")).isEqualTo("USER_LOGGED");

        // The balance is the anchor rolled forward by the payments after it — nothing stored it.
        assertThat(household.owner().get("/api/debts/" + debt).stringField("balance"))
                .isEqualTo("5852.9400");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM transactions", Long.class))
                .as("a debt payment writes no ledger row (ADR-0035)")
                .isZero();
    }

    @Test
    void a_statement_correction_reconciles_the_balance_and_is_recorded_rather_than_applied() {
        Household household = seedHousehold();
        UUID debt = createDebt(household.owner(), "Visa", "6180.00", "22.900", "118.00", null);
        household
                .owner()
                .post(
                        "/api/debts/" + debt + "/payments",
                        """
                        {"paidDate":"%s","amount":"445.0000"}
                        """
                                .formatted(today()));

        ApiResponse confirmed =
                household
                        .owner()
                        .post(
                                "/api/debts/" + debt + "/balance",
                                """
                                {"balance":"5857.04","balanceDate":"%s"}
                                """
                                        .formatted(today()));

        assertThat(confirmed.status()).isEqualTo(200);
        assertThat(confirmed.stringField("balance")).isEqualTo("5857.0400");
        assertThat(confirmed.stringField("balanceSource")).isEqualTo("CONFIRMED");
        // "Statement corrected +$4.10": the gap is a ROW, not an edit. History is never silently
        // adjusted to agree with the present. Derived: 6180.00 + 117.94 − 445.00 = 5852.94; the
        // statement says 5857.04, so the row is −(5857.04 − 5852.94) = −4.10.
        assertThat(
                        jdbc.queryForObject(
                                "SELECT amount::text FROM debt_payments"
                                        + " WHERE provenance = 'STATEMENT_CORRECTION'",
                                String.class))
                .isEqualTo("-4.1000");
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM debt_payments WHERE debt_id = ?",
                                Long.class,
                                debt))
                .as("the original payment still stands beside the correction")
                .isEqualTo(2L);
    }

    @Test
    void deleting_the_linked_transaction_leaves_the_payment_and_does_not_move_the_balance() {
        Household household = seedHousehold();
        UUID account = createAccount(household.owner(), "Current", null);
        UUID charge = createTransaction(household.owner(), account, today(), "-445.0000", null);
        UUID debt = createDebt(household.owner(), "Visa", "6180.00", "22.900", "118.00", null);
        household
                .owner()
                .post(
                        "/api/debts/" + debt + "/payments",
                        """
                        {"paidDate":"%s","amount":"445.0000","transactionId":"%s"}
                        """
                                .formatted(today(), charge));

        assertThat(household.owner().delete("/api/transactions/" + charge).status()).isEqualTo(204);

        // The payment stands with its link cleared, its provenance unchanged, and the balance
        // exactly where it was (ADR-0035). The alternative — removing the payment with the
        // transaction — would mean tidying up a mistyped ledger row silently changed what the
        // household owes.
        ApiResponse payments = household.owner().get("/api/debts/" + debt + "/payments");
        assertThat(payments.numberField("totalElements")).isEqualTo(1L);
        assertThat(payments.body()).contains("\"transactionId\":null");
        assertThat(household.owner().get("/api/debts/" + debt).stringField("balance"))
                .isEqualTo("5852.9400");
    }

    @Test
    void a_payment_records_which_account_it_came_from_without_touching_that_account() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Current", null);
        UUID debt = createDebt(household.owner(), "Visa", "6180.00", "22.900", "118.00", null);

        ApiResponse logged =
                household
                        .owner()
                        .post(
                                "/api/debts/" + debt + "/payments",
                                """
                                {"paidDate":"%s","amount":"445.0000","paidFromAccountId":"%s"}
                                """
                                        .formatted(today(), checking));

        assertThat(logged.status()).isEqualTo(201);
        assertThat(logged.stringField("paidFromAccountId")).isEqualTo(checking.toString());
        // "Paid from" is not a transaction (ADR-0035): the account has no rows and its balance is
        // its opening balance still. A debt screen that wrote to an account would be editing data
        // that belongs to a different part of the app.
        assertThat(jdbc.queryForObject("SELECT count(*) FROM transactions", Long.class)).isZero();
        assertThat(household.owner().get("/api/accounts/" + checking).stringField("balance"))
                .isEqualTo(
                        household
                                .owner()
                                .get("/api/accounts/" + checking)
                                .stringField("openingBalance"));
    }

    @Test
    void another_households_account_cannot_be_named_as_where_a_payment_came_from() {
        Household ours = seedHousehold();
        UUID debt = createDebt(ours.owner(), "Visa", "6180.00", "22.900", "118.00", null);
        UUID theirs = createAccount(ours.member(), "Current", null);
        // The member is in OUR household, so take an account that is genuinely elsewhere: an id
        // that resolves for nobody here. A foreign id in a body is a lookup key, never evidence.
        UUID foreign = UUID.randomUUID();

        ApiResponse refused =
                ours.owner()
                        .post(
                                "/api/debts/" + debt + "/payments",
                                """
                                {"paidDate":"%s","amount":"445.0000","paidFromAccountId":"%s"}
                                """
                                        .formatted(today(), foreign));

        // 404, not 403: a 403 would confirm the row exists somewhere.
        assertThat(refused.status()).isEqualTo(404);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM debt_payments", Long.class)).isZero();
        assertThat(theirs).isNotNull();
    }

    @Test
    void deleting_the_account_a_payment_came_from_leaves_the_payment_standing() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Current", null);
        UUID debt = createDebt(household.owner(), "Visa", "6180.00", "22.900", "118.00", null);
        household
                .owner()
                .post(
                        "/api/debts/" + debt + "/payments",
                        """
                        {"paidDate":"%s","amount":"445.0000","paidFromAccountId":"%s"}
                        """
                                .formatted(today(), checking));

        // The account is empty — no ledger rows were written — so it can be deleted. The FK is
        // ON DELETE SET NULL in the COLUMN-LIST form; the bare form would try to null
        // household_id and refuse this delete instead, which is the trap transactions.md hit on
        // category_id.
        assertThat(household.owner().delete("/api/accounts/" + checking).status()).isEqualTo(204);

        ApiResponse payments = household.owner().get("/api/debts/" + debt + "/payments");
        assertThat(payments.numberField("totalElements")).isEqualTo(1L);
        assertThat(payments.body()).contains("\"paidFromAccountId\":null");
        assertThat(household.owner().get("/api/debts/" + debt).stringField("balance"))
                .as("the balance is derived from the payment, not from the account")
                .isEqualTo("5852.9400");
    }

    @Test
    void correcting_where_a_payment_came_from_is_three_way() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Current", null);
        UUID savings = createAccount(household.owner(), "Savings", null);
        UUID debt = createDebt(household.owner(), "Visa", "6180.00", "22.900", "118.00", null);
        ApiResponse logged =
                household
                        .owner()
                        .post(
                                "/api/debts/" + debt + "/payments",
                                """
                                {"paidDate":"%s","amount":"445.0000","paidFromAccountId":"%s"}
                                """
                                        .formatted(today(), checking));
        UUID payment = UUID.fromString(logged.stringField("id"));
        String path = "/api/debts/" + debt + "/payments/" + payment;

        // Not mentioned: left alone. A PATCH that omits a field must never be read as "clear it".
        ApiResponse untouched =
                household
                        .owner()
                        .patch(
                                path,
                                "{\"amount\":\"450.0000\",\"version\":"
                                        + logged.numberField("version")
                                        + "}");
        assertThat(untouched.status()).isEqualTo(200);
        assertThat(untouched.stringField("paidFromAccountId")).isEqualTo(checking.toString());

        // Named: moved.
        ApiResponse moved =
                household
                        .owner()
                        .patch(
                                path,
                                "{\"paidFromAccountId\":\""
                                        + savings
                                        + "\",\"version\":"
                                        + untouched.numberField("version")
                                        + "}");
        assertThat(moved.status()).isEqualTo(200);
        assertThat(moved.stringField("paidFromAccountId")).isEqualTo(savings.toString());

        // Explicitly null: cleared.
        ApiResponse cleared =
                household
                        .owner()
                        .patch(
                                path,
                                "{\"paidFromAccountId\":null,\"version\":"
                                        + moved.numberField("version")
                                        + "}");
        assertThat(cleared.status()).isEqualTo(200);
        assertThat(cleared.body()).contains("\"paidFromAccountId\":null");
    }

    @ParameterizedTest
    // A literal tab cannot appear unescaped inside a JSON string, so it is sent as an escape.
    // U+3000 is in the list because an ASCII-only blank check passes it.
    @ValueSource(strings = {" ", "   ", "\\t", "\u3000"})
    void a_blank_name_on_a_patch_is_refused_rather_than_failing(String blank) {
        Household household = seedHousehold();
        UUID debt = createDebt(household.owner(), "Visa", "6180.00", "22.900", "118.00", null);
        long version = household.owner().get("/api/debts/" + debt).numberField("version");

        ApiResponse refused =
                household
                        .owner()
                        .patch(
                                "/api/debts/" + debt,
                                "{\"name\":\"" + blank + "\",\"version\":" + version + "}");

        // @Size(max) alone passes whitespace, which then reaches Debt.rename, strips to empty and
        // throws IllegalArgumentException — a 500 with a stack trace at ERROR, from any
        // authenticated caller, in a loop, on a machine in somebody's house. Slice 3's audit
        // found exactly this on /api/accounts and this DTO reintroduced it. U+3000 is in the list
        // because an ASCII-only check passes it.
        assertThat(refused.status()).isEqualTo(400);
        assertThat(refused.stringField("code")).isEqualTo("validation-failed");
        assertThat(household.owner().get("/api/debts/" + debt).stringField("name"))
                .isEqualTo("Visa");
    }

    @Test
    void a_payoff_month_beyond_what_a_projection_covers_is_refused_not_a_crash() {
        Household household = seedHousehold();

        // Far beyond the 600-month cap but an ordinary date: 422, naming the field.
        ApiResponse farOut =
                household
                        .owner()
                        .post(
                                "/api/debt-terms/solve",
                                """
                                {"balance":"1000.0000","currency":"GBP","apr":"10.000",
                                 "payoffMonth":"2200-01"}
                                """);

        assertThat(farOut.status()).isEqualTo(422);
        assertThat(farOut.stringField("code")).isEqualTo("terms-unsolvable");

        // A year wide enough to overflow the month arithmetic. YearMonth.parse accepts
        // "+999999999-12", so this reached Math.toIntExact inside Horizon.endingIn — an
        // ArithmeticException, which is not a DomainException, so it left as a 500 with a stack
        // trace. The deserializer turns out to refuse it first, which is why this asserts a
        // REFUSAL rather than a specific code: what matters is that it is answered, not thrown.
        // The guarantee itself now lives in Horizon.isSolvableSpan — see HorizonTest, which
        // exercises the overflow directly rather than through a parser that may or may not reach
        // it.
        ApiResponse absurd =
                household
                        .owner()
                        .post(
                                "/api/debt-terms/solve",
                                """
                                {"balance":"1000.0000","currency":"GBP","apr":"10.000",
                                 "payoffMonth":"+999999999-12"}
                                """);

        assertThat(absurd.status()).isIn(400, 422);
        assertThat(absurd.body()).doesNotContain("internal-error");

        // And the stored route, which must not land on a PostgreSQL date-range error and surface
        // as a 409 — also wrong, and unexplainable to a client.
        ApiResponse created =
                household
                        .owner()
                        .post(
                                "/api/debts",
                                """
                                {"name":"Visa","kind":"CREDIT_CARD","balance":"6180.00",
                                 "balanceDate":"%s","apr":"22.900","minimumPayment":"118.00",
                                 "payoffMonth":"2200-01"}
                                """
                                        .formatted(today()));

        assertThat(created.status()).isEqualTo(422);
        assertThat(created.stringField("code")).isEqualTo("terms-unsolvable");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM debts", Long.class)).isZero();
    }

    @Test
    void a_first_payment_month_outside_a_sane_window_is_refused_not_a_crash() {
        Household household = seedHousehold();

        ApiResponse refused =
                household
                        .owner()
                        .post(
                                "/api/debt-terms/solve",
                                """
                                {"balance":"1000.0000","currency":"GBP","apr":"10.000",
                                 "payment":"100.0000","firstPaymentMonth":"4000-01"}
                                """);

        // The solver calls plusMonths on this, so an absurd value threw DateTimeException. A
        // century either side of now is more than any debt could mean.
        assertThat(refused.status()).isEqualTo(422);
        assertThat(refused.stringField("code")).isEqualTo("terms-unsolvable");
    }

    @Test
    void two_rows_on_the_same_day_come_back_in_the_order_they_were_written() {
        Household household = seedHousehold();
        UUID debt = createDebt(household.owner(), "Visa", "6180.00", "22.900", "118.00", null);

        // A payment, and then the statement that followed it — both dated today, which is the
        // ordinary case rather than a contrived one.
        household
                .owner()
                .post(
                        "/api/debts/" + debt + "/payments",
                        """
                        {"paidDate":"%s","amount":"445.0000"}
                        """
                                .formatted(today()));
        assertThat(
                        household
                                .owner()
                                .post(
                                        "/api/debts/" + debt + "/balance",
                                        """
                                        {"balance":"5800.0000","balanceDate":"%s"}
                                        """
                                                .formatted(today()))
                                .status())
                .isEqualTo(200);

        ApiResponse history = household.owner().get("/api/debts/" + debt + "/payments");

        // Newest first means the CORRECTION first: it was written second. Ordering by the id
        // instead put them in an arbitrary order, because the id is a random UUID — and the
        // balanceAfter column is a running figure, so an arbitrary order makes the history stop
        // reconciling with the balance printed above it.
        assertThat(history.numberField("totalElements")).isEqualTo(2L);
        int correction = history.body().indexOf("STATEMENT_CORRECTION");
        int logged = history.body().indexOf("USER_LOGGED");
        assertThat(correction)
                .as("the statement correction was written second, so it is listed first")
                .isLessThan(logged);

        // And the first row's closing balance is the one the debt now reports.
        assertThat(household.owner().get("/api/debts/" + debt).stringField("balance"))
                .isEqualTo("5800.0000");
        assertThat(history.body()).contains("\"balanceAfter\":\"5800.0000\"");
    }

    /** Asks what logging {@code amount} would record. A POST so the amount stays out of URLs. */
    private static ApiResponse preview(ApiClient client, UUID debt, String amount) {
        return client.post(
                "/api/debts/" + debt + "/payments/preview", "{\"amount\":\"" + amount + "\"}");
    }

    @Test
    void the_preview_is_exactly_what_logging_then_records() {
        Household household = seedHousehold();
        UUID debt = createDebt(household.owner(), "Visa", "6180.00", "22.900", "118.00", null);

        ApiResponse preview = preview(household.owner(), debt, "445.00");
        ApiResponse logged =
                household
                        .owner()
                        .post(
                                "/api/debts/" + debt + "/payments",
                                """
                                {"paidDate":"%s","amount":"445.00"}
                                """
                                        .formatted(today()));

        // The whole reason the preview is a server call rather than arithmetic in the browser:
        // the figure the household is shown before committing must be the figure it gets after.
        // Both come off DebtPaymentService.draft, and this is what fails if an edit ever routes
        // one of them around it.
        assertThat(preview.status()).isEqualTo(200);
        assertThat(logged.status()).isEqualTo(201);
        assertThat(preview.stringField("interest")).isEqualTo(logged.stringField("interest"));
        assertThat(preview.stringField("principal")).isEqualTo(logged.stringField("principal"));
        assertThat(preview.stringField("balanceAfter"))
                .isEqualTo(logged.stringField("balanceAfter"));
        // 6180 × 22.9 ÷ 1200 = 117.935, rounded half-even to the cent in ONE division = 117.94.
        assertThat(preview.stringField("interest")).isEqualTo("117.9400");
        assertThat(preview.stringField("balanceBefore")).isEqualTo("6180.0000");
    }

    @Test
    void the_preview_writes_nothing() {
        Household household = seedHousehold();
        UUID debt = createDebt(household.owner(), "Visa", "6180.00", "22.900", "118.00", null);

        for (int asked = 0; asked < 3; asked++) {
            assertThat(preview(household.owner(), debt, "445.00").status()).isEqualTo(200);
        }

        assertThat(jdbc.queryForObject("SELECT count(*) FROM debt_payments", Long.class)).isZero();
        assertThat(household.owner().get("/api/debts/" + debt).stringField("balance"))
                .as("asking what a payment would do must not do it")
                .isEqualTo("6180.0000");
    }

    @Test
    void a_viewer_cannot_preview_because_only_a_writer_logs_payments() {
        Household household = seedHousehold();
        UUID debt = createDebt(household.owner(), "Visa", "6180.00", "22.900", "118.00", null);

        // It writes nothing, and it would disclose nothing a VIEWER cannot already work out. But it
        // is a POST — the amount belongs in a body, not a URL every layer logs — and this
        // repository
        // treats a non-GET as a write a VIEWER is refused. It serves only the log-a-payment sheet,
        // which a VIEWER never sees, so refusing it costs them nothing.
        ApiResponse refused = preview(household.viewer(), debt, "445.00");

        assertThat(refused.status()).isEqualTo(403);
        assertThat(refused.stringField("code")).isEqualTo("read-only-role");
    }

    @ParameterizedTest
    @ValueSource(strings = {"1e999", "-445.00", "445.123456", "abc", "0"})
    void a_preview_amount_that_is_not_a_positive_decimal_is_refused(String amount) {
        Household household = seedHousehold();
        UUID debt = createDebt(household.owner(), "Visa", "6180.00", "22.900", "118.00", null);

        ApiResponse refused = preview(household.owner(), debt, amount);

        // The @Pattern on the body field refuses the first four at the edge. "1e999" matters: the
        // parser behind it would have accepted it. "0" passes the pattern and is refused by the
        // parser instead, because a payment of nothing previews nothing. All five are 400s and none
        // is a 500 — which is the thing @Validated would have broken.
        assertThat(refused.status()).isEqualTo(400);
        assertThat(refused.stringField("code")).isEqualTo("validation-failed");
    }

    @ParameterizedTest
    @ValueSource(strings = {"abc", "1e999", "-905.00", "905.123456"})
    void a_what_if_amount_that_is_not_a_decimal_is_refused_rather_than_failing(String amount) {
        Household household = seedHousehold();
        createDebt(household.owner(), "Visa", "6180.00", "22.900", "118.00", null);

        // The viewer, deliberately: this was reachable by every member including a read-only one,
        // on an unmetered GET. DebtPlanController was @Validated, so "?monthlyAmount=abc" went
        // through the AOP proxy and came back a 500 with a stack trace at ERROR. It shipped in the
        // first slice-10 commit and the security review did not catch it.
        ApiResponse refused =
                household.viewer().get("/api/debt-plan/projection?monthlyAmount=" + amount);

        assertThat(refused.status()).isEqualTo(400);
        assertThat(refused.stringField("code")).isEqualTo("validation-failed");
    }

    @Test
    void another_households_debt_cannot_be_previewed() {
        Household household = seedHousehold();

        ApiResponse refused = preview(household.owner(), UUID.randomUUID(), "445.00");

        assertThat(refused.status()).isEqualTo(404);
    }

    @Test
    void a_transaction_cannot_settle_two_debt_payments() {
        Household household = seedHousehold();
        UUID account = createAccount(household.owner(), "Current", null);
        UUID charge = createTransaction(household.owner(), account, today(), "-445.0000", null);
        UUID visa = createDebt(household.owner(), "Visa", "6180.00", "22.900", "118.00", null);
        UUID card = createDebt(household.owner(), "Store card", "900.00", "29.900", "40.00", null);
        String body =
                """
                {"paidDate":"%s","amount":"445.0000","transactionId":"%s"}
                """
                        .formatted(today(), charge);

        assertThat(household.owner().post("/api/debts/" + visa + "/payments", body).status())
                .isEqualTo(201);
        ApiResponse second = household.owner().post("/api/debts/" + card + "/payments", body);

        // ADR-0031's argument about one transaction and one envelope entry. Counting one charge
        // against two debts would understate both balances plausibly.
        assertThat(second.status()).isEqualTo(409);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM debt_payments", Long.class))
                .isEqualTo(1L);
    }

    @Test
    void deleting_a_debt_takes_its_payments_and_no_transactions() {
        Household household = seedHousehold();
        UUID account = createAccount(household.owner(), "Current", null);
        UUID charge = createTransaction(household.owner(), account, today(), "-445.0000", null);
        UUID debt = createDebt(household.owner(), "Visa", "6180.00", "22.900", "118.00", null);
        household
                .owner()
                .post(
                        "/api/debts/" + debt + "/payments",
                        """
                        {"paidDate":"%s","amount":"445.0000","transactionId":"%s"}
                        """
                                .formatted(today(), charge));

        assertThat(household.owner().delete("/api/debts/" + debt).status()).isEqualTo(204);

        assertThat(jdbc.queryForObject("SELECT count(*) FROM debt_payments", Long.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM transactions", Long.class))
                .as("a transaction outlives any plan it was filed under")
                .isEqualTo(1L);
    }

    @Test
    void a_payment_that_clears_the_balance_settles_the_debt_and_refuses_the_next_one() {
        Household household = seedHousehold();
        UUID debt = createDebt(household.owner(), "Store card", "100.00", "0.000", "40.00", null);

        ApiResponse cleared =
                household
                        .owner()
                        .post(
                                "/api/debts/" + debt + "/payments",
                                """
                                {"paidDate":"%s","amount":"120.0000"}
                                """
                                        .formatted(today()));
        ApiResponse again =
                household
                        .owner()
                        .post(
                                "/api/debts/" + debt + "/payments",
                                """
                                {"paidDate":"%s","amount":"10.0000"}
                                """
                                        .formatted(today()));

        assertThat(cleared.status()).isEqualTo(201);
        // Overpaying is not clamped: the screen says the debt is overpaid by that much, because
        // clamping would hide a real error in somebody's favour.
        assertThat(cleared.stringField("balanceAfter")).isEqualTo("-20.0000");
        assertThat(again.status()).isEqualTo(409);
        assertThat(again.stringField("code")).isEqualTo("debt-paid-off");

        ApiResponse settled = household.owner().get("/api/debts/" + debt);
        assertThat(settled.body()).doesNotContain("\"paidOffAt\":null");
        assertThat(settled.body()).contains("\"rung\":null");
    }

    @Test
    void correcting_a_payment_keeps_the_interest_that_was_true_on_the_day() {
        Household household = seedHousehold();
        UUID debt = createDebt(household.owner(), "Visa", "6180.00", "22.900", "118.00", null);
        ApiResponse logged =
                household
                        .owner()
                        .post(
                                "/api/debts/" + debt + "/payments",
                                """
                                {"paidDate":"%s","amount":"445.0000"}
                                """
                                        .formatted(today()));
        UUID payment = UUID.fromString(logged.stringField("id"));

        ApiResponse corrected =
                household
                        .owner()
                        .patch(
                                "/api/debts/" + debt + "/payments/" + payment,
                                """
                                {"amount":"500.0000","version":%d}
                                """
                                        .formatted(logged.numberField("version")));

        assertThat(corrected.status()).isEqualTo(200);
        // The household is saying what they paid, not that the rate was different. Recomputing
        // the interest against today's APR would rewrite history to agree with the present.
        // Interest stays at the day's 117.94; principal 500.00 − 117.94 = 382.06; balance after
        // 6180.00 − 382.06 = 5797.94.
        assertThat(corrected.stringField("interest")).isEqualTo("117.9400");
        assertThat(corrected.stringField("principal")).isEqualTo("382.0600");
        assertThat(corrected.stringField("balanceAfter")).isEqualTo("5797.9400");
    }

    @Test
    void deleting_a_payment_moves_the_balance_back() {
        Household household = seedHousehold();
        UUID debt = createDebt(household.owner(), "Visa", "6180.00", "22.900", "118.00", null);
        UUID payment =
                UUID.fromString(
                        household
                                .owner()
                                .post(
                                        "/api/debts/" + debt + "/payments",
                                        """
                                        {"paidDate":"%s","amount":"445.0000"}
                                        """
                                                .formatted(today()))
                                .stringField("id"));

        assertThat(household.owner().delete("/api/debts/" + debt + "/payments/" + payment).status())
                .isEqualTo(204);

        assertThat(household.owner().get("/api/debts/" + debt).stringField("balance"))
                .isEqualTo("6180.0000");
    }

    @Test
    void a_payment_dated_in_the_future_is_refused() {
        Household household = seedHousehold();
        UUID debt = createDebt(household.owner(), "Visa", "6180.00", "22.900", "118.00", null);

        ApiResponse refused =
                household
                        .owner()
                        .post(
                                "/api/debts/" + debt + "/payments",
                                """
                                {"paidDate":"%s","amount":"445.0000"}
                                """
                                        .formatted(LocalDate.now(ZoneOffset.UTC).plusDays(2)));

        // A payment somebody intends to make is not a payment: the balance would move for a month
        // that has not happened. Two days, not one: tomorrow by UTC can already be today in
        // UTC+14, and a household there may date a payment with its own today (ADR-0043).
        assertThat(refused.status()).isEqualTo(400);
        assertThat(refused.body()).contains("paidDate");
    }

    // ----------------------------------------------------------------------------------- plan

    @Test
    void the_plan_computes_both_strategies_whichever_one_is_selected() {
        Household household = seedHousehold();
        createDebt(household.owner(), "Visa", "6180.00", "22.900", "185.00", null);
        createDebt(household.owner(), "Car loan", "10650.00", "6.400", "342.00", null);
        createDebt(household.owner(), "Nelnet", "9650.00", "4.500", "118.00", null);
        household
                .owner()
                .put(
                        "/api/debt-plan",
                        """
                        {"strategy":"AVALANCHE","monthlyAmount":"905.0000","version":0}
                        """);

        ApiResponse plan = household.owner().get("/api/debt-plan");

        assertThat(plan.status()).isEqualTo(200);
        assertThat(plan.stringField("strategy")).isEqualTo("AVALANCHE");
        assertThat(plan.stringField("minimums")).isEqualTo("645.0000");
        // Both named strategies, always: the comparison card is a product requirement rather than
        // a view of the selection.
        assertThat(plan.body()).contains("\"avalanche\":", "\"snowball\":", "\"selected\":");
        assertThat(plan.body()).contains("\"rung\":1");
        assertThat(plan.numberField("debtCount")).isEqualTo(3L);
    }

    @Test
    void the_surplus_goes_to_rung_one_and_the_rest_get_their_minimum() {
        Household household = seedHousehold();
        createDebt(household.owner(), "Visa", "6180.00", "22.900", "185.00", null);
        createDebt(household.owner(), "Car loan", "10650.00", "6.400", "342.00", null);
        createDebt(household.owner(), "Nelnet", "9650.00", "4.500", "118.00", null);
        household
                .owner()
                .put(
                        "/api/debt-plan",
                        """
                        {"strategy":"AVALANCHE","monthlyAmount":"905.0000","version":0}
                        """);

        ApiResponse debts = household.owner().get("/api/debts");

        // "$185 minimum + $260 extra" on rung 1, and "minimum until the rung above clears" below
        // it. 905 − 645 = 260 of surplus, all of it on the highest rate.
        assertThat(debts.body()).contains("\"planExtra\":\"260.0000\"");
        assertThat(debts.body()).contains("\"planExtra\":\"0.0000\"");
        assertThat(debts.stringField("strategy")).isEqualTo("AVALANCHE");
        assertThat(debts.stringField("owed")).isEqualTo("26480.0000");
    }

    @Test
    void the_extra_goes_on_top_of_the_minimums_and_the_total_follows_them() {
        Household household = seedHousehold();
        createDebt(household.owner(), "Visa", "6180.00", "22.900", "185.00", null);
        createDebt(household.owner(), "Car loan", "10650.00", "6.400", "342.00", null);

        ApiResponse saved =
                household
                        .owner()
                        .put(
                                "/api/debt-plan",
                                """
                                {"strategy":"AVALANCHE","extraAmount":"100.00","version":0}
                                """);

        assertThat(saved.status()).isEqualTo(200);
        assertThat(saved.stringField("extraAmount")).isEqualTo("100.0000");
        assertThat(saved.stringField("monthlyAmount")).isEqualTo("627.0000");
        assertThat(saved.body()).contains("\"belowMinimums\":false");

        // A third debt's minimum joins the total; the extra stays what the household chose.
        createDebt(household.owner(), "Nelnet", "9650.00", "4.500", "118.00", null);
        ApiResponse plan = household.owner().get("/api/debt-plan");
        assertThat(plan.stringField("extraAmount")).isEqualTo("100.0000");
        assertThat(plan.stringField("monthlyAmount")).isEqualTo("745.0000");
        assertThat(jdbc.queryForObject("SELECT extra_amount::text FROM payoff_plans", String.class))
                .isEqualTo("100.0000");
    }

    @Test
    void the_chart_gets_the_same_order_at_its_minimums_from_the_server() {
        Household household = seedHousehold();
        createDebt(household.owner(), "Visa", "6180.00", "22.900", "185.00", null);
        createDebt(household.owner(), "Car loan", "10650.00", "6.400", "342.00", null);
        createDebt(household.owner(), "Nelnet", "9650.00", "4.500", "118.00", null);
        household
                .owner()
                .put(
                        "/api/debt-plan",
                        """
                        {"strategy":"AVALANCHE","extraAmount":"260.00","version":0}
                        """);

        var group =
                CanvasWeek.json(household.owner().get("/api/debt-plan")).get("currencies").get(0);
        var withExtra = group.get("selected");
        var minimumsOnly = group.get("minimumsOnly");

        assertThat(minimumsOnly.get("strategy").asText()).isEqualTo("AVALANCHE");
        assertThat(minimumsOnly.get("rungs")).isEmpty();
        assertThat(minimumsOnly.get("series").size()).isGreaterThan(1);
        int months =
                Math.toIntExact(
                        java.time.temporal.ChronoUnit.MONTHS.between(
                                YearMonth.parse(withExtra.get("debtFreeMonth").asText()),
                                YearMonth.parse(minimumsOnly.get("debtFreeMonth").asText())));
        assertThat(months).isPositive();
        assertThat(group.get("monthsSavedByExtra").asInt()).isEqualTo(months);
        assertThat(new java.math.BigDecimal(group.get("interestSavedByExtra").asText()))
                .isEqualByComparingTo(
                        new java.math.BigDecimal(minimumsOnly.get("totalInterest").asText())
                                .subtract(
                                        new java.math.BigDecimal(
                                                withExtra.get("totalInterest").asText())))
                .isPositive();

        // At no extra the plan IS the minimums, and there is nothing to compare it with.
        household
                .owner()
                .put(
                        "/api/debt-plan",
                        """
                        {"extraAmount":"0","version":%d}
                        """
                                .formatted(
                                        household
                                                .owner()
                                                .get("/api/debt-plan")
                                                .numberField("version")));
        var none =
                CanvasWeek.json(household.owner().get("/api/debt-plan")).get("currencies").get(0);
        assertThat(none.get("minimumsOnly").isNull()).isTrue();
        assertThat(none.get("monthsSavedByExtra").isNull()).isTrue();
        assertThat(none.get("selected").get("debtFreeMonth").isNull()).isFalse();
    }

    @Test
    void an_older_clients_total_is_stored_as_the_extra_above_the_minimums() {
        Household household = seedHousehold();
        createDebt(household.owner(), "Visa", "6180.00", "22.900", "185.00", null);
        createDebt(household.owner(), "Car loan", "10650.00", "6.400", "342.00", null);

        ApiResponse above =
                household
                        .owner()
                        .put(
                                "/api/debt-plan",
                                """
                                {"strategy":"AVALANCHE","monthlyAmount":"627.00","version":0}
                                """);
        assertThat(above.stringField("extraAmount")).isEqualTo("100.0000");
        assertThat(above.stringField("monthlyAmount")).isEqualTo("627.0000");

        // A total below the minimums from such a client is a total, and puts nothing on top of
        // them. V23 read a stored one as the extra; a live write is not read that way.
        ApiResponse below =
                household
                        .owner()
                        .put(
                                "/api/debt-plan",
                                """
                                {"monthlyAmount":"100.00","version":%d}
                                """
                                        .formatted(above.numberField("version")));
        assertThat(below.status()).isEqualTo(200);
        assertThat(below.stringField("extraAmount")).isEqualTo("0.0000");
        assertThat(below.stringField("monthlyAmount")).isEqualTo("527.0000");
        assertThat(below.body()).doesNotContain("plan-below-minimums");
        assertThat(below.body()).contains("\"belowMinimums\":false");

        ApiResponse whatIf =
                household.owner().get("/api/debt-plan/projection?monthlyAmount=677.00");
        assertThat(whatIf.stringField("extraAmount")).isEqualTo("150.0000");
    }

    @Test
    void a_debt_paid_off_keeps_its_minimum_in_the_plan_and_moves_no_later_date() {
        Household household = seedHousehold();
        UUID visa = createDebt(household.owner(), "Visa", "300.00", "22.900", "185.00", null);
        UUID car = createDebt(household.owner(), "Car loan", "10650.00", "6.400", "342.00", null);
        createDebt(household.owner(), "Nelnet", "9650.00", "4.500", "118.00", null);
        household
                .owner()
                .put(
                        "/api/debt-plan",
                        """
                        {"strategy":"AVALANCHE","extraAmount":"260.00","version":0}
                        """);
        var before = CanvasWeek.json(household.owner().get("/api/debt-plan"));
        var rungsBefore = before.get("currencies").get(0).get("selected").get("rungs");
        assertThat(rungsBefore.get(0).get("name").asString()).isEqualTo("Visa");
        // What this month's plan gives the Visa is all that is left to clear it.
        String clearing = rungsBefore.get(0).get("monthlyAmount").asString();

        ApiResponse paid =
                household
                        .owner()
                        .post(
                                "/api/debts/" + visa + "/payments",
                                """
                                {"paidDate":"%s","amount":"%s"}
                                """
                                        .formatted(today(), clearing));
        assertThat(paid.stringField("balanceAfter")).isEqualTo("0.0000");

        var after = CanvasWeek.json(household.owner().get("/api/debt-plan"));
        assertThat(after.get("monthlyAmount").asString()).isEqualTo("905.0000");
        assertThat(after.get("extraAmount").asString()).isEqualTo("260.0000");
        assertThat(after.get("minimums").asString()).isEqualTo("460.0000");
        assertThat(after.get("freedAmount").asString()).isEqualTo("185.0000");
        assertThat(after.get("freedFrom").get(0).get("name").asString()).isEqualTo("Visa");
        var rungsAfter = after.get("currencies").get(0).get("selected").get("rungs");
        assertThat(rungsAfter).hasSize(2);
        for (int rung = 0; rung < 2; rung++) {
            assertThat(rungsAfter.get(rung).get("name").asString())
                    .isEqualTo(rungsBefore.get(rung + 1).get("name").asString());
            assertThat(rungsAfter.get(rung).get("payoffMonth").asString())
                    .as("a rung below the one paid off keeps its date")
                    .isEqualTo(rungsBefore.get(rung + 1).get("payoffMonth").asString());
        }
        assertThat(after.get("currencies").get(0).get("selected").get("debtFreeMonth"))
                .isEqualTo(before.get("currencies").get(0).get("selected").get("debtFreeMonth"));

        // The check-in's what-if starts from the same plan, freed minimum and all.
        String carBalance = household.owner().get("/api/debts/" + car).stringField("balance");
        PayoffPlanService.OneOffPayoff whatIf =
                plans.oneOffPayment(
                        userIdOf(OWNER_EMAIL),
                        car,
                        com.budgetowl.common.Money.of(carBalance, "GBP"),
                        false);
        assertThat(whatIf.payoffMonthNow().toString())
                .isEqualTo(rungsAfter.get(0).get("payoffMonth").asString());
        assertThat(whatIf.debtFreeMonthNow().toString())
                .isEqualTo(
                        after.get("currencies")
                                .get(0)
                                .get("selected")
                                .get("debtFreeMonth")
                                .asString());

        // A correction that reopens it takes the freed minimum back: the Visa is a rung again.
        household.owner().delete("/api/debts/" + visa + "/payments/" + paid.stringField("id"));
        var reopened = CanvasWeek.json(household.owner().get("/api/debt-plan"));
        assertThat(reopened.get("freedAmount").asString()).isEqualTo("0.0000");
        assertThat(reopened.get("freedFrom")).isEmpty();
        assertThat(reopened.get("monthlyAmount").asString()).isEqualTo("905.0000");
        assertThat(reopened.get("debtCount").asInt()).isEqualTo(3);
    }

    @Test
    void archiving_a_debt_takes_its_minimum_out_of_the_plan_even_once_it_is_paid_off() {
        Household household = seedHousehold();
        UUID store = createDebt(household.owner(), "Store card", "100.00", "0.000", "40.00", null);
        UUID visa = createDebt(household.owner(), "Visa", "6180.00", "22.900", "185.00", null);
        createDebt(household.owner(), "Car loan", "10650.00", "6.400", "342.00", null);
        household
                .owner()
                .put(
                        "/api/debt-plan",
                        """
                        {"strategy":"AVALANCHE","extraAmount":"100.00","version":0}
                        """);
        assertThat(household.owner().get("/api/debt-plan").stringField("monthlyAmount"))
                .isEqualTo("667.0000");

        household.owner().post("/api/debts/" + visa + "/archive", null);
        assertThat(household.owner().get("/api/debt-plan").stringField("monthlyAmount"))
                .as("the household took the Visa out of the plan, minimum and all")
                .isEqualTo("482.0000");

        household
                .owner()
                .post(
                        "/api/debts/" + store + "/payments",
                        """
                        {"paidDate":"%s","amount":"100.0000"}
                        """
                                .formatted(today()));
        ApiResponse settled = household.owner().get("/api/debt-plan");
        assertThat(settled.stringField("freedAmount")).isEqualTo("40.0000");
        assertThat(settled.stringField("monthlyAmount")).isEqualTo("482.0000");

        household.owner().post("/api/debts/" + store + "/archive", null);
        ApiResponse archived = household.owner().get("/api/debt-plan");
        assertThat(archived.stringField("freedAmount")).isEqualTo("0.0000");
        assertThat(archived.stringField("monthlyAmount")).isEqualTo("442.0000");
    }

    @Test
    void a_plan_frees_only_payoffs_after_it_and_confirming_zero_again_frees_nothing_more() {
        Household household = seedHousehold();
        UUID store = createDebt(household.owner(), "Store card", "100.00", "0.000", "40.00", null);
        createDebt(household.owner(), "Visa", "6180.00", "22.900", "185.00", null);
        household
                .owner()
                .post(
                        "/api/debts/" + store + "/payments",
                        """
                        {"paidDate":"%s","amount":"100.0000"}
                        """
                                .formatted(today()));

        ApiResponse noRow = household.owner().get("/api/debt-plan");
        assertThat(noRow.stringField("freedAmount"))
                .as("a household with no plan row is planned at its minimums")
                .isEqualTo("0.0000");
        assertThat(noRow.stringField("monthlyAmount")).isEqualTo("185.0000");

        ApiResponse created =
                household
                        .owner()
                        .put(
                                "/api/debt-plan",
                                """
                                {"extraAmount":"100.00","version":0}
                                """);
        assertThat(created.stringField("freedAmount"))
                .as("a payoff before the plan existed frees nothing into it")
                .isEqualTo("0.0000");
        assertThat(created.stringField("monthlyAmount")).isEqualTo("285.0000");

        String paidOffAt =
                jdbc.queryForObject(
                        "SELECT paid_off_at::text FROM debts WHERE id = ?", String.class, store);
        assertThat(confirmBalance(household, store, "0").status()).isEqualTo(200);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT paid_off_at::text FROM debts WHERE id = ?",
                                String.class,
                                store))
                .as("confirming a settled debt's $0 keeps the moment it was paid off")
                .isEqualTo(paidOffAt);
        assertThat(household.owner().get("/api/debt-plan").stringField("monthlyAmount"))
                .isEqualTo("285.0000");

        // Reopened and paid off again, it frees from the new payoff.
        confirmBalance(household, store, "40.00");
        confirmBalance(household, store, "0");
        ApiResponse again = household.owner().get("/api/debt-plan");
        assertThat(again.stringField("freedAmount")).isEqualTo("40.0000");
        assertThat(again.stringField("monthlyAmount")).isEqualTo("325.0000");
    }

    @Test
    void a_debt_the_estimate_cleared_is_freed_once_if_it_cleared_after_the_plan() {
        Household household = seedHousehold();
        UUID store = createDebt(household.owner(), "Store card", "100.00", "0.000", "40.00", null);
        createDebt(household.owner(), "Visa", "6180.00", "22.900", "185.00", null);
        household
                .owner()
                .put(
                        "/api/debt-plan",
                        """
                        {"extraAmount":"100.00","version":0}
                        """);
        // Three assumed $40 minimums clear $100: the estimate takes it to zero, unsettled.
        LocalDate anchored = LocalDate.parse(today()).minusMonths(3);
        jdbc.update("UPDATE debts SET anchor_date = ? WHERE id = ?", anchored, store);
        ApiResponse estimated = household.owner().get("/api/debts/" + store);
        assertThat(estimated.stringField("balance")).isEqualTo("0.0000");
        assertThat(estimated.stringField("balanceSource")).isEqualTo("ESTIMATED");

        ApiResponse before = household.owner().get("/api/debt-plan");
        assertThat(before.stringField("freedAmount"))
                .as("it cleared before the plan was set")
                .isEqualTo("0.0000");
        assertThat(before.stringField("monthlyAmount")).isEqualTo("285.0000");

        jdbc.update("UPDATE payoff_plans SET freed_since = freed_since - interval '1 year'");
        ApiResponse after = household.owner().get("/api/debt-plan");
        assertThat(after.stringField("freedAmount")).isEqualTo("40.0000");
        assertThat(CanvasWeek.json(after).get("freedFrom").get(0).get("name").asString())
                .isEqualTo("Store card");
        assertThat(after.numberField("debtCount")).as("not a rung as well").isEqualTo(1L);
        assertThat(after.stringField("monthlyAmount")).isEqualTo("325.0000");

        // Confirming the zero settles it when the estimate cleared it, so nothing moves.
        assertThat(confirmBalance(household, store, "0").status()).isEqualTo(200);
        assertThat(
                        jdbc.queryForObject(
                                        "SELECT paid_off_at FROM debts WHERE id = ?",
                                        java.sql.Timestamp.class,
                                        store)
                                .toInstant())
                .isEqualTo(anchored.plusMonths(3).atStartOfDay(ZoneOffset.UTC).toInstant());
        assertThat(household.owner().get("/api/debt-plan").stringField("monthlyAmount"))
                .isEqualTo("325.0000");
    }

    @Test
    void deleting_a_payment_on_a_debt_the_estimate_cleared_before_the_plan_frees_nothing() {
        Household household = seedHousehold();
        UUID store = createDebt(household.owner(), "Store card", "100.00", "0.000", "40.00", null);
        createDebt(household.owner(), "Visa", "6180.00", "22.900", "185.00", null);
        ApiResponse paid =
                household
                        .owner()
                        .post(
                                "/api/debts/" + store + "/payments",
                                """
                                {"paidDate":"%s","amount":"10.0000"}
                                """
                                        .formatted(today()));
        // Anchor and payment four months back: $90 less three assumed $40 minimums is zero, so
        // the estimate cleared it a month ago, unsettled.
        LocalDate back = LocalDate.parse(today()).minusMonths(4);
        jdbc.update("UPDATE debts SET anchor_date = ? WHERE id = ?", back, store);
        jdbc.update("UPDATE debt_payments SET paid_date = ? WHERE debt_id = ?", back, store);
        assertThat(household.owner().get("/api/debts/" + store).stringField("balance"))
                .isEqualTo("0.0000");

        ApiResponse plan =
                household
                        .owner()
                        .put(
                                "/api/debt-plan",
                                """
                                {"extraAmount":"100.00","version":0}
                                """);
        assertThat(plan.stringField("monthlyAmount")).isEqualTo("285.0000");

        assertThat(
                        household
                                .owner()
                                .delete(
                                        "/api/debts/"
                                                + store
                                                + "/payments/"
                                                + paid.stringField("id"))
                                .status())
                .isEqualTo(204);

        ApiResponse after = household.owner().get("/api/debt-plan");
        assertThat(after.stringField("freedAmount"))
                .as("it left the ladder before the plan existed")
                .isEqualTo("0.0000");
        assertThat(after.stringField("monthlyAmount")).isEqualTo("285.0000");
    }

    @Test
    void a_strategy_only_change_is_refused_when_the_minimums_have_outgrown_the_stored_extra() {
        Household household = seedHousehold();
        createDebt(household.owner(), "Visa", "6180.00", "22.900", "185.00", null);
        ApiResponse largest =
                household
                        .owner()
                        .put(
                                "/api/debt-plan",
                                """
                                {"extraAmount":"999999999999814.9999","version":0}
                                """);
        assertThat(largest.status()).isEqualTo(200);
        createDebt(household.owner(), "Car loan", "10650.00", "6.400", "342.00", null);

        ApiResponse strategy =
                household
                        .owner()
                        .put(
                                "/api/debt-plan",
                                """
                                {"strategy":"SNOWBALL","version":%d}
                                """
                                        .formatted(largest.numberField("version")));

        assertThat(strategy.status()).isEqualTo(400);
        assertThat(strategy.body()).contains("\"field\":\"extraAmount\"");
    }

    private ApiResponse confirmBalance(Household household, UUID debt, String balance) {
        return household
                .owner()
                .post(
                        "/api/debts/" + debt + "/balance",
                        """
                        {"balance":"%s","balanceDate":"%s"}
                        """
                                .formatted(balance, today()));
    }

    @Test
    void an_extra_too_large_to_store_with_the_minimums_is_refused_naming_the_field() {
        Household household = seedHousehold();
        createDebt(household.owner(), "Visa", "6180.00", "22.900", "185.00", null);

        ApiResponse extra =
                household
                        .owner()
                        .put(
                                "/api/debt-plan",
                                """
                                {"extraAmount":"999999999999999.0000","version":0}
                                """);
        ApiResponse whatIf =
                household.owner().get("/api/debt-plan/projection?extraAmount=999999999999999.0000");
        ApiResponse largest =
                household
                        .owner()
                        .put(
                                "/api/debt-plan",
                                """
                                {"extraAmount":"999999999999814.9999","version":0}
                                """);

        assertThat(extra.status()).isEqualTo(400);
        assertThat(extra.body()).contains("\"field\":\"extraAmount\"");
        assertThat(whatIf.status()).isEqualTo(400);
        assertThat(largest.status()).isEqualTo(200);
        assertThat(largest.stringField("monthlyAmount")).isEqualTo("999999999999999.9999");
    }

    @Test
    void naming_both_the_total_and_the_extra_is_refused() {
        Household household = seedHousehold();
        createDebt(household.owner(), "Visa", "6180.00", "22.900", "185.00", null);

        ApiResponse put =
                household
                        .owner()
                        .put(
                                "/api/debt-plan",
                                """
                                {"monthlyAmount":"300.00","extraAmount":"100.00","version":0}
                                """);
        ApiResponse get =
                household
                        .owner()
                        .get("/api/debt-plan/projection?monthlyAmount=300&extraAmount=100");

        assertThat(put.status()).isEqualTo(400);
        assertThat(get.status()).isEqualTo(400);
    }

    @Test
    void the_what_if_writes_nothing() {
        Household household = seedHousehold();
        createDebt(household.owner(), "Visa", "6180.00", "22.900", "185.00", null);
        household
                .owner()
                .put(
                        "/api/debt-plan",
                        """
                        {"strategy":"AVALANCHE","monthlyAmount":"300.0000","version":0}
                        """);
        long snapshots =
                jdbc.queryForObject("SELECT count(*) FROM payoff_plan_snapshots", Long.class);

        ApiResponse whatIf =
                household.owner().get("/api/debt-plan/projection?monthlyAmount=600.0000");

        assertThat(whatIf.status()).isEqualTo(200);
        assertThat(whatIf.stringField("monthlyAmount")).isEqualTo("600.0000");
        assertThat(household.owner().get("/api/debt-plan").stringField("monthlyAmount"))
                .as("the stored plan is untouched by a what-if")
                .isEqualTo("300.0000");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM payoff_plan_snapshots", Long.class))
                .isEqualTo(snapshots);
    }

    @Test
    void changing_the_plan_takes_a_snapshot_so_next_month_has_something_to_compare_against() {
        Household household = seedHousehold();
        createDebt(household.owner(), "Visa", "6180.00", "22.900", "185.00", null);

        household
                .owner()
                .put(
                        "/api/debt-plan",
                        """
                        {"strategy":"AVALANCHE","monthlyAmount":"400.0000","version":0}
                        """);

        // A snapshot cannot be backfilled: a projection computed later from later debts is a
        // different answer. Slice 10 writes it; the screen that renders the delta is a later one.
        assertThat(jdbc.queryForObject("SELECT count(*) FROM payoff_plan_snapshots", Long.class))
                .isEqualTo(1L);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT monthly_amount::text FROM payoff_plan_snapshots",
                                String.class))
                .isEqualTo("400.0000");
    }

    @Test
    void a_stale_plan_version_is_refused_rather_than_overwriting_the_other_members_choice() {
        Household household = seedHousehold();
        createDebt(household.owner(), "Visa", "6180.00", "22.900", "185.00", null);
        // The first PUT inserts the row, and an insert does not bump @Version — so both members
        // legitimately hold version 0 until somebody updates it.
        household
                .owner()
                .put(
                        "/api/debt-plan",
                        """
                        {"strategy":"AVALANCHE","monthlyAmount":"400.0000","version":0}
                        """);
        assertThat(
                        household
                                .owner()
                                .put(
                                        "/api/debt-plan",
                                        """
                                        {"monthlyAmount":"500.0000","version":0}
                                        """)
                                .numberField("version"))
                .isEqualTo(1L);

        ApiResponse collision =
                household
                        .member()
                        .put(
                                "/api/debt-plan",
                                """
                                {"strategy":"SNOWBALL","monthlyAmount":"400.0000","version":0}
                                """);

        assertThat(collision.status()).isEqualTo(409);
        assertThat(collision.stringField("code")).isEqualTo("stale-version");
    }

    @Test
    void a_custom_order_is_the_whole_order_and_names_only_this_households_debts() {
        Household household = seedHousehold();
        UUID visa = createDebt(household.owner(), "Visa", "6180.00", "22.900", "185.00", null);
        UUID car = createDebt(household.owner(), "Car loan", "10650.00", "6.400", "342.00", null);

        ApiResponse saved =
                household
                        .owner()
                        .put(
                                "/api/debt-plan",
                                """
                                {"strategy":"CUSTOM","monthlyAmount":"905.0000",
                                 "customOrder":["%s","%s"],"version":0}
                                """
                                        .formatted(car, visa));

        assertThat(saved.status()).isEqualTo(200);
        assertThat(saved.body()).contains("\"rung\":1,\"debtId\":\"" + car + "\"");
        assertThat(
                        jdbc.queryForObject(
                                "SELECT custom_order FROM debts WHERE id = ?", Integer.class, car))
                .isZero();

        ApiResponse foreign =
                household
                        .owner()
                        .put(
                                "/api/debt-plan",
                                """
                                {"customOrder":["%s"],"version":%d}
                                """
                                        .formatted(
                                                UUID.randomUUID(),
                                                household
                                                        .owner()
                                                        .get("/api/debt-plan")
                                                        .numberField("version")));
        assertThat(foreign.status()).isEqualTo(404);
    }

    @Test
    void an_empty_plan_is_an_empty_state_rather_than_a_debt_free_date_of_today() {
        Household household = seedHousehold();

        ApiResponse plan = household.owner().get("/api/debt-plan");

        assertThat(plan.status()).isEqualTo(200);
        assertThat(plan.numberField("debtCount")).isZero();
        // A household with no debt being told it is debt-free THIS MONTH reads as a bug, not a
        // congratulation.
        assertThat(plan.body()).contains("\"currencies\":[]");
    }

    // ------------------------------------------------------------------------------ the solver

    @Test
    void the_solve_endpoint_fills_in_the_one_field_that_was_left_out() {
        Household household = seedHousehold();

        ApiResponse solved =
                household
                        .owner()
                        .post(
                                "/api/debt-terms/solve",
                                """
                                {"balance":"20000.0000","currency":"GBP","payment":"404.5800",
                                 "monthsLeft":60,"firstPaymentMonth":"2027-01"}
                                """);

        assertThat(solved.status()).isEqualTo(200);
        assertThat(solved.stringField("solvedField")).isEqualTo("apr");
        assertThat(solved.stringField("apr")).isEqualTo("7.900");
        // The bound on the search is a control, so the step count is reported: a control that is
        // not observable is a control nobody can test.
        assertThat(solved.numberField("bisectionSteps")).isPositive();
    }

    @Test
    void the_solve_endpoint_refuses_an_over_determined_set_and_an_under_determined_one() {
        Household household = seedHousehold();

        ApiResponse over =
                household
                        .owner()
                        .post(
                                "/api/debt-terms/solve",
                                """
                                {"balance":"20000.0000","currency":"GBP","apr":"7.900",
                                 "payment":"404.5800","monthsLeft":60}
                                """);
        ApiResponse under =
                household
                        .owner()
                        .post(
                                "/api/debt-terms/solve",
                                """
                                {"balance":"20000.0000","currency":"GBP","apr":"7.900"}
                                """);

        assertThat(over.status()).isEqualTo(422);
        assertThat(over.stringField("code")).isEqualTo("terms-over-determined");
        assertThat(under.status()).isEqualTo(400);
    }

    @Test
    void the_solve_endpoint_reads_no_stored_data_at_all() {
        Household household = seedHousehold();
        createDebt(household.owner(), "Visa", "6180.00", "22.900", "118.00", null);

        ApiResponse solved =
                household
                        .owner()
                        .post(
                                "/api/debt-terms/solve",
                                """
                                {"balance":"1000.0000","currency":"GBP","apr":"0.000",
                                 "payment":"100.0000","firstPaymentMonth":"2027-01"}
                                """);

        // Arithmetic over a request body: 1,000 at 0% at 100 a month is ten months, whatever the
        // household's own debts say. It discloses nothing because it knows nothing.
        assertThat(solved.numberField("monthsLeft")).isEqualTo(10L);
        assertThat(solved.stringField("totalInterest")).isEqualTo("0.0000");
        assertThat(solved.stringField("payoffMonth")).isEqualTo("2027-10");
    }

    // ------------------------------------------------------------------- scoping and the roles

    /** The sixteen routes of the API table, with {@code {id}} to be substituted. */
    static List<Endpoint> everyRoute() {
        String today = LocalDate.now(ZoneOffset.UTC).toString();
        return List.of(
                new Endpoint("GET", "/api/debts", null),
                new Endpoint(
                        "POST",
                        "/api/debts",
                        """
                        {"name":"New","kind":"CREDIT_CARD","balance":"100.0000",
                         "balanceDate":"%s","apr":"1.000","minimumPayment":"10.0000"}
                        """
                                .formatted(today)),
                new Endpoint("GET", "/api/debts/{id}", null),
                new Endpoint("PATCH", "/api/debts/{id}", "{\"name\":\"Renamed\",\"version\":0}"),
                new Endpoint("DELETE", "/api/debts/{id}", null),
                new Endpoint("POST", "/api/debts/{id}/archive", null),
                new Endpoint("POST", "/api/debts/{id}/unarchive", null),
                new Endpoint(
                        "POST",
                        "/api/debts/{id}/follow-card",
                        "{\"accountId\":\"00000000-0000-0000-0000-000000000001\",\"version\":0}"),
                new Endpoint("GET", "/api/debts/{id}/payments", null),
                new Endpoint("GET", "/api/debts/{id}/schedule", null),
                new Endpoint(
                        "POST",
                        "/api/debts/{id}/payments",
                        "{\"paidDate\":\"" + today + "\",\"amount\":\"10.0000\"}"),
                // Writes nothing, but it is a POST and a VIEWER is refused it, so it belongs in the
                // list every authorization test sweeps: 401 anonymous, 403 without a CSRF token,
                // 403 for a VIEWER, 404 for another household's debt, on both transports.
                new Endpoint(
                        "POST", "/api/debts/{id}/payments/preview", "{\"amount\":\"10.0000\"}"),
                new Endpoint(
                        "PATCH",
                        "/api/debts/{id}/payments/" + UUID.randomUUID(),
                        "{\"amount\":\"10.0000\",\"version\":0}"),
                new Endpoint("DELETE", "/api/debts/{id}/payments/" + UUID.randomUUID(), null),
                new Endpoint(
                        "POST",
                        "/api/debts/{id}/balance",
                        "{\"balance\":\"90.0000\",\"balanceDate\":\"" + today + "\"}"),
                // The history of a debt's terms (ADR-0056).
                new Endpoint("GET", "/api/debts/{id}/terms", null),
                new Endpoint("DELETE", "/api/debts/{id}/terms/" + UUID.randomUUID(), null),
                new Endpoint("GET", "/api/debt-plan", null),
                new Endpoint("PUT", "/api/debt-plan", "{\"strategy\":\"SNOWBALL\",\"version\":0}"),
                new Endpoint("GET", "/api/debt-plan/projection", null),
                new Endpoint(
                        "POST",
                        "/api/debt-terms/solve",
                        """
                        {"balance":"1000.0000","currency":"GBP","apr":"0.000",
                         "payment":"100.0000"}
                        """));
    }

    /** The ones that change something. A {@code VIEWER} gets {@code 403} from every one. */
    static List<Endpoint> everyWrite() {
        return everyRoute().stream()
                .filter(endpoint -> !"GET".equals(endpoint.method()))
                // The solver changes nothing: it is arithmetic over a request body, and a VIEWER
                // may use it for the same reason it may read every figure.
                .filter(endpoint -> !endpoint.path().contains("debt-terms"))
                .toList();
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("everyRoute")
    void an_unauthenticated_request_is_refused(Endpoint endpoint) {
        seedHousehold();

        // A browser that has fetched a CSRF token and nothing else, so the refusal is about
        // authentication rather than about the token: a session-less client sending no token is
        // turned away by the CSRF check first, which proves something else (see AdminIT).
        ApiResponse refused = endpoint.callWith(browser(), UUID.randomUUID());

        assertThat(refused.status()).isEqualTo(401);
        assertThat(refused.stringField("code")).isEqualTo("not-authenticated");
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("everyRoute")
    void an_anonymous_caller_with_no_csrf_token_learns_nothing_either(Endpoint endpoint) {
        seedHousehold();

        ApiResponse refused = endpoint.callWith(anonymous(), UUID.randomUUID());

        // 401 for a read and 403 csrf-token-required for a write, because that check runs first.
        // Either way the caller is turned away before anything reads a debt.
        assertThat(refused.status()).isIn(401, 403);
        // No figure of any kind: nothing but the members every problem has, and no amount in any
        // of them. The correlation id and the instance path are left out of that search, because
        // both carry random UUIDs whose digits can spell any figure.
        ObjectNode problem = (ObjectNode) JsonMapper.builder().build().readTree(refused.body());
        assertThat(problem.propertyNames())
                .isSubsetOf(
                        "type", "title", "status", "detail", "instance", "code", "correlationId");
        problem.remove(List.of("correlationId", "instance"));
        assertThat(problem.toString()).doesNotContain("6180");
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("everyWrite")
    void a_viewer_may_read_everything_and_write_nothing(Endpoint endpoint) {
        Household household = seedHousehold();
        UUID debt = createDebt(household.owner(), "Visa", "6180.00", "22.900", "118.00", null);

        ApiResponse refused = endpoint.callWith(household.viewer(), debt);

        assertThat(refused.status()).isEqualTo(403);
        assertThat(refused.stringField("code")).isEqualTo("read-only-role");
    }

    @Test
    void a_viewer_sees_the_plan_every_balance_and_the_whole_history() {
        Household household = seedHousehold();
        UUID debt = createDebt(household.owner(), "Visa", "6180.00", "22.900", "118.00", null);
        household
                .owner()
                .post(
                        "/api/debts/" + debt + "/payments",
                        """
                        {"paidDate":"%s","amount":"445.0000"}
                        """
                                .formatted(today()));

        assertThat(household.viewer().get("/api/debts").status()).isEqualTo(200);
        assertThat(household.viewer().get("/api/debts/" + debt).status()).isEqualTo(200);
        assertThat(
                        household
                                .viewer()
                                .get("/api/debts/" + debt + "/payments")
                                .numberField("totalElements"))
                .isEqualTo(1L);
        assertThat(household.viewer().get("/api/debt-plan").status()).isEqualTo(200);
        assertThat(household.viewer().get("/api/debt-plan/projection?monthlyAmount=600").status())
                .isEqualTo(200);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("everyWrite")
    void a_write_without_a_csrf_token_is_refused_on_the_cookie_transport(Endpoint endpoint) {
        Household household = seedHousehold();
        UUID debt = createDebt(household.owner(), "Visa", "6180.00", "22.900", "118.00", null);

        ApiResponse refused =
                endpoint.callWith(signIn(OWNER_EMAIL, OWNER_SECRET).withoutCsrfToken(), debt);

        assertThat(refused.status()).isEqualTo(403);
        assertThat(refused.stringField("code")).isEqualTo("csrf-token-required");
        assertThat(household.owner().get("/api/debts/" + debt).stringField("balance"))
                .isEqualTo("6180.0000");
    }

    @Test
    void the_bearer_transport_authorizes_identically() {
        Household household = seedHousehold();
        UUID debt = createDebt(household.owner(), "Visa", "6180.00", "22.900", "118.00", null);
        ApiClient phone = mobile(OWNER_EMAIL, OWNER_SECRET, "Ada's phone");
        ApiClient viewersPhone = mobile(VIEWER_EMAIL, VIEWER_SECRET, "Alan's phone");

        assertThat(phone.get("/api/debts/" + debt).status()).isEqualTo(200);
        assertThat(
                        phone.post(
                                        "/api/debts/" + debt + "/payments",
                                        """
                                        {"paidDate":"%s","amount":"445.0000"}
                                        """
                                                .formatted(today()))
                                .status())
                .as("CSRF does not apply to a bearer request; authorization still does")
                .isEqualTo(201);
        assertThat(
                        viewersPhone
                                .post(
                                        "/api/debts/" + debt + "/payments",
                                        """
                                        {"paidDate":"%s","amount":"445.0000"}
                                        """
                                                .formatted(today()))
                                .status())
                .as("neither transport may skip a check the other applies (ADR-0018)")
                .isEqualTo(403);

        // The preview, on the bearer transport: it works for a writer's phone and is refused to a
        // viewer's, exactly as it is for a browser — the same check, not a second one.
        assertThat(preview(phone, debt, "445.00").status())
                .as("a writer's phone may preview a payment")
                .isEqualTo(200);
        assertThat(preview(viewersPhone, debt, "445.00").status())
                .as("a viewer's phone may not, on either transport")
                .isEqualTo(403);
    }

    @Test
    void an_id_that_belongs_to_nothing_is_a_404_on_every_route_that_names_one() {
        Household household = seedHousehold();

        for (Endpoint endpoint : everyRoute()) {
            if (!endpoint.path().contains("{id}")) {
                continue;
            }
            assertThat(endpoint.callWith(household.owner(), UUID.randomUUID()).status())
                    .as("%s", endpoint)
                    .isEqualTo(404);
        }
    }

    @Test
    void a_stale_debt_version_is_refused_rather_than_overwriting_somebody_elses_edit() {
        Household household = seedHousehold();
        UUID debt = createDebt(household.owner(), "Visa", "6180.00", "22.900", "118.00", null);
        long stale = household.owner().get("/api/debts/" + debt).numberField("version");

        household
                .owner()
                .patch(
                        "/api/debts/" + debt,
                        """
                        {"name":"Visa 8823","version":%d}
                        """
                                .formatted(stale));
        ApiResponse second =
                household
                        .member()
                        .patch(
                                "/api/debts/" + debt,
                                """
                                {"name":"Northbank","version":%d}
                                """
                                        .formatted(stale));

        assertThat(second.status()).isEqualTo(409);
        assertThat(second.stringField("code")).isEqualTo("stale-version");
    }

    @Test
    void an_archived_debt_leaves_the_ladder_and_keeps_its_history() {
        Household household = seedHousehold();
        UUID debt = createDebt(household.owner(), "Visa", "6180.00", "22.900", "118.00", null);
        household
                .owner()
                .post(
                        "/api/debts/" + debt + "/payments",
                        """
                        {"paidDate":"%s","amount":"445.0000"}
                        """
                                .formatted(today()));

        assertThat(household.owner().post("/api/debts/" + debt + "/archive", null).status())
                .isEqualTo(200);

        assertThat(household.owner().get("/api/debts").body()).doesNotContain("Visa");
        assertThat(household.owner().get("/api/debts?includeArchived=true").body())
                .contains("Visa");
        assertThat(household.owner().get("/api/debt-plan").numberField("debtCount")).isZero();
        assertThat(
                        household
                                .owner()
                                .get("/api/debts/" + debt + "/payments")
                                .numberField("totalElements"))
                .as("an archived debt is retired, not erased")
                .isEqualTo(1L);
        assertThat(household.owner().post("/api/debts/" + debt + "/unarchive", null).status())
                .isEqualTo(200);
        assertThat(household.owner().get("/api/debt-plan").numberField("debtCount")).isEqualTo(1L);
    }

    @Test
    void progress_is_absent_when_there_is_no_original_balance() {
        Household household = seedHousehold();
        UUID without = createDebt(household.owner(), "Visa", "6180.00", "22.900", "118.00", null);
        UUID with =
                UUID.fromString(
                        household
                                .owner()
                                .post(
                                        "/api/debts",
                                        """
                                        {"name":"Car loan","kind":"INSTALLMENT",
                                         "balance":"6180.0000","balanceDate":"%s","apr":"6.400",
                                         "minimumPayment":"342.0000",
                                         "originalBalance":"10650.0000"}
                                        """
                                                .formatted(today()))
                                .stringField("id"));

        // Absent rather than 0%: a progress bar at zero on a revolving card is a claim nobody
        // made.
        assertThat(household.owner().get("/api/debts/" + without).body())
                .contains("\"progressPercent\":null", "\"paidOffSoFar\":null");
        ApiResponse baseline = household.owner().get("/api/debts/" + with);
        assertThat(baseline.stringField("paidOffSoFar")).isEqualTo("4470.0000");
        assertThat(baseline.stringField("progressPercent")).isEqualTo("42.0");
    }

    @Test
    void an_estimated_balance_assumes_the_minimums_and_the_interest_in_between() {
        Household household = seedHousehold();
        LocalDate threeMonthsAgo = LocalDate.now(ZoneOffset.UTC).minusMonths(3);
        UUID debt =
                UUID.fromString(
                        household
                                .owner()
                                .post(
                                        "/api/debts",
                                        """
                                        {"name":"Visa","kind":"CREDIT_CARD",
                                         "balance":"9254.0000","balanceDate":"%s","apr":"22.900",
                                         "minimumPayment":"118.0000"}
                                        """
                                                .formatted(threeMonthsAgo))
                                .stringField("id"));

        ApiResponse estimated = household.owner().get("/api/debts/" + debt);

        // The designs' own estimate screen shows 9,254 less three 118 payments as exactly 8,900,
        // which forgets three months of interest. The implementation follows the arithmetic: the
        // balance RISES, because 118 does not cover the interest on 9,254.
        assertThat(estimated.stringField("balanceSource")).isEqualTo("ESTIMATED");
        assertThat(estimated.numberField("estimatedMonths")).isEqualTo(3L);
        assertThat(estimated.stringField("balance")).isNotEqualTo("8900.0000");
        assertThat(new java.math.BigDecimal(estimated.stringField("balance")))
                .isGreaterThan(new java.math.BigDecimal("9254.0000"));
        assertThat(estimated.stringField("anchorBalance")).isEqualTo("9254.0000");
    }

    @Test
    void a_debt_cannot_be_held_at_an_account_in_another_currency() {
        Household household = seedHousehold();
        UUID euros =
                UUID.fromString(
                        household
                                .owner()
                                .post(
                                        "/api/accounts",
                                        """
                                        {"name":"Euro card","type":"CREDIT_CARD",
                                         "currency":"EUR","openingBalance":"0.0000"}
                                        """)
                                .stringField("id"));

        ApiResponse refused =
                household
                        .owner()
                        .post(
                                "/api/debts",
                                """
                                {"name":"Visa","kind":"CREDIT_CARD","balance":"6180.0000",
                                 "balanceDate":"%s","apr":"22.900","minimumPayment":"118.0000",
                                 "currency":"GBP","accountId":"%s"}
                                """
                                        .formatted(today(), euros));
        ApiResponse accepted =
                household
                        .owner()
                        .post(
                                "/api/debts",
                                """
                                {"name":"Visa","kind":"CREDIT_CARD","balance":"6180.0000",
                                 "balanceDate":"%s","apr":"22.900","minimumPayment":"118.0000",
                                 "accountId":"%s"}
                                """
                                        .formatted(today(), euros));

        // The account owns the currency of anything held at it, exactly as it does for a
        // transaction. Asking for a different one is refused rather than ignored.
        assertThat(refused.status()).isEqualTo(400);
        assertThat(accepted.status()).isEqualTo(201);
        assertThat(accepted.stringField("currency")).isEqualTo("EUR");
    }
}
