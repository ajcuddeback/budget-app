package com.budgetowl.bank.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.budgetowl.api.ApiClient;
import com.budgetowl.api.ApiResponse;
import com.budgetowl.api.CoversMoneyWrites;
import com.budgetowl.debt.service.DebtService;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import javax.sql.DataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * A loan at the bank tracked as a debt (#165, rule 32b, ADR-0078): each sync records what the bank
 * says is owed as the debt's balance for its day, through the debt's own anchor, and never a row.
 */
@CoversMoneyWrites(
        value = {"BankLoanRecorder#record"},
        writers = {com.budgetowl.bank.service.BankLoanRecorder.class})
class BankLoanIT extends BankTestBase {

    private static final String LOAN = "loan1";
    private static final String THEIR_HOUSEHOLD = "Lovelace";

    @Autowired private PlatformTransactionManager transactionManager;
    @Autowired private DataSource dataSource;

    @AfterEach
    void restoreTheSingletonIndex() {
        jdbc.update("DELETE FROM households WHERE name = ?", THEIR_HOUSEHOLD);
        jdbc.execute("DROP INDEX IF EXISTS uq_households_singleton");
        jdbc.execute("CREATE UNIQUE INDEX uq_households_singleton ON households ((true))");
    }

    /** Their loan and their real link to it, on a copy of this household's connection. */
    private record Theirs(UUID debt, UUID link) {}

    private Theirs seedTheirTrackedLoan() {
        jdbc.execute("DROP INDEX IF EXISTS uq_households_singleton");
        UUID household = UUID.randomUUID();
        UUID owner = UUID.randomUUID();
        UUID debt = UUID.randomUUID();
        UUID connection = UUID.randomUUID();
        UUID link = UUID.randomUUID();
        new TransactionTemplate(transactionManager)
                .executeWithoutResult(
                        status -> {
                            jdbc.update(
                                    "INSERT INTO users (id, email, display_name)"
                                            + " VALUES (?, 'ada-elsewhere@example.com', 'Ada')",
                                    owner);
                            jdbc.update(
                                    "INSERT INTO households (id, name, base_currency)"
                                            + " VALUES (?, ?, 'GBP')",
                                    household,
                                    THEIR_HOUSEHOLD);
                            jdbc.update(
                                    "INSERT INTO household_members (id, household_id, user_id,"
                                            + " role) VALUES (?, ?, ?, 'OWNER')",
                                    UUID.randomUUID(),
                                    household,
                                    owner);
                            jdbc.update(
                                    "INSERT INTO debts (id, household_id, name, kind, type,"
                                            + " currency, apr, minimum_payment, anchor_balance,"
                                            + " anchor_date, balance_source) VALUES (?, ?,"
                                            + " 'Her loan', 'INSTALLMENT', 'PERSONAL_LOAN', 'GBP',"
                                            + " 9.5, 150, 3000, CURRENT_DATE, 'CONFIRMED')",
                                    debt,
                                    household);
                            jdbc.update(
                                    "INSERT INTO bank_connections (id, household_id, provider,"
                                            + " secret, nonce, key_id, status, confirmed_marker,"
                                            + " created_by) SELECT ?, ?, provider, secret, nonce,"
                                            + " key_id, 'OK', gen_random_uuid(), ?"
                                            + " FROM bank_connections LIMIT 1",
                                    connection,
                                    household,
                                    owner);
                            jdbc.update(
                                    "INSERT INTO bank_loan_links (id, household_id,"
                                            + " connection_id, debt_id, provider_account_hash,"
                                            + " bank_name, account_name)"
                                            + " VALUES (?, ?, ?, ?, repeat('c', 64), 'Bank',"
                                            + " 'Her loan')",
                                    link,
                                    household,
                                    connection,
                                    debt);
                        });
        return new Theirs(debt, link);
    }

    private long bankCorrections(UUID debt) {
        return jdbc.queryForObject(
                "SELECT count(*) FROM debt_payments WHERE debt_id = ? AND from_bank",
                Long.class,
                debt);
    }

    /** Rows dated before the debt's anchor, so they leave its balance alone. */
    private void seedRows(UUID debt, int count, String provenance, boolean fromBank) {
        jdbc.update(
                """
                INSERT INTO debt_payments (id, household_id, debt_id, paid_date, amount, interest,
                                           principal, balance_after, provenance, from_bank)
                SELECT gen_random_uuid(), household_id, id, CURRENT_DATE - 60 - n, 10.0000,
                       0.0000, 10.0000, 100.0000, ?, ?
                  FROM debts, generate_series(1, ?) AS n
                 WHERE id = ?
                """,
                provenance,
                fromBank,
                count,
                debt);
    }

    private ApiResponse logPayment(ApiClient client, UUID debt) {
        return client.post(
                "/api/debts/" + debt + "/payments",
                "{\"paidDate\":\"" + LocalDate.now(ZoneOffset.UTC) + "\",\"amount\":\"150.0000\"}");
    }

    private UUID createLoan(ApiClient client, String name, String balance) {
        ApiResponse made =
                client.post(
                        "/api/debts",
                        """
                        {"name":"%s","kind":"INSTALLMENT","type":"PERSONAL_LOAN","currency":"GBP",
                         "balance":"%s","balanceDate":"%s","apr":"9.5","minimumPayment":"150"}
                        """
                                .formatted(
                                        name,
                                        balance,
                                        LocalDate.now(ZoneOffset.UTC).minusDays(30)));
        assertThat(made.status()).as(made.body()).isEqualTo(201);
        return UUID.fromString(made.stringField("id"));
    }

    private Bank loanAtTheBank(String balance) {
        Bank loan = bank(LOAN, "Personal Loan");
        loan.balance = balance;
        return loan;
    }

    private static String trackAsLoan(UUID debt) {
        return "{\"accountKey\":\""
                + key(LOAN)
                + "\",\"action\":\"LOAN\",\"debtId\":\""
                + debt
                + "\"}";
    }

    private BigDecimal debtBalance(ApiClient client, UUID debt) {
        return new BigDecimal(ok(client.get("/api/debts/" + debt)).stringField("balance"));
    }

    private String source(ApiClient client, UUID debt) {
        return ok(client.get("/api/debts/" + debt)).stringField("balanceSource");
    }

    private long anchors(UUID debt) {
        return jdbc.queryForObject(
                "SELECT count(*) FROM debt_anchors WHERE debt_id = ?", Long.class, debt);
    }

    private long ledgerRows() {
        return count("transactions");
    }

    @Test
    void keepsTheDebtsBalanceFromTheBankAndWritesNoRow() {
        Household home = seedHousehold();
        UUID debt = createLoan(home.owner(), "Car repair loan", "5000.00");
        // SimpleFIN gives a liability's balance as negative: what is owed is its size.
        loanAtTheBank("-4800.00").row("p1", daysAgo(2), "150.00", "Payment received");
        UUID connection = connect(home.owner());
        listBankAccounts(home.owner(), connection);
        long rowsBefore = ledgerRows();

        ok(save(home.owner(), connection, trackAsLoan(debt)));

        assertThat(debtBalance(home.owner(), debt)).isEqualByComparingTo("4800.00");
        assertThat(source(home.owner(), debt)).isEqualTo("LINKED_STATEMENT");
        assertThat(ledgerRows()).as("a loan syncs no rows").isEqualTo(rowsBefore);
        ApiResponse listed = ok(home.viewer().get("/api/bank-connections"));
        assertThat(listed.body())
                .contains(
                        "\"loans\":[{",
                        "\"debtName\":\"Car repair loan\"",
                        "\"bankBalance\":\"4800.0000\"");
    }

    @Test
    void aPaymentLinkedToARowIsNotCountedTwiceAgainstTheBanksFigure() {
        // #170: a debt payment linked to a row the household recorded, then a sync whose figure
        // already has that payment in it. The bank's figure is the balance; the payment is not
        // taken off it a second time, and the account never moves for the link.
        Household home = seedHousehold();
        UUID debt = createLoan(home.owner(), "Car repair loan", "5000.00");
        Bank loan = loanAtTheBank("-4800.00");
        UUID connection = connect(home.owner());
        listBankAccounts(home.owner(), connection);
        ok(save(home.owner(), connection, trackAsLoan(debt)));
        assertThat(debtBalance(home.owner(), debt)).isEqualByComparingTo("4800.00");
        UUID checking = createAccount(home.owner(), "Checking", null);
        String today = LocalDate.now(ZoneOffset.UTC).toString();
        UUID row = createTransaction(home.owner(), checking, today, "-150.00", null);
        BigDecimal account =
                new BigDecimal(
                        ok(home.owner().get("/api/accounts/" + checking)).stringField("balance"));

        ApiResponse linked =
                home.owner()
                        .post(
                                "/api/debts/" + debt + "/payments",
                                ("{\"paidDate\":\"%s\",\"amount\":\"150.00\","
                                                + "\"transactionId\":\"%s\",\"recordTransaction\":false}")
                                        .formatted(today, row));
        assertThat(linked.status()).as(linked.body()).isEqualTo(201);
        assertThat(debtBalance(home.owner(), debt)).isLessThan(new BigDecimal("4800.00"));

        loan.balance = "-4650.00";
        forgetQuota();
        ok(syncNow(home.owner(), connection));

        assertThat(debtBalance(home.owner(), debt))
                .as("the bank's figure, with the payment in it once")
                .isEqualByComparingTo("4650.00");
        assertThat(
                        new BigDecimal(
                                ok(home.owner().get("/api/accounts/" + checking))
                                        .stringField("balance")))
                .isEqualByComparingTo(account);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM debt_payments WHERE debt_id = ?"
                                        + " AND transaction_id = ?",
                                Long.class,
                                debt,
                                row))
                .isEqualTo(1);
    }

    @Test
    void readsAPositiveFigureAsWhatIsOwedToo() {
        Household home = seedHousehold();
        UUID debt = createLoan(home.owner(), "Student loan", "2000.00");
        loanAtTheBank("1900.00");
        UUID connection = connect(home.owner());
        listBankAccounts(home.owner(), connection);

        ok(save(home.owner(), connection, trackAsLoan(debt)));

        assertThat(debtBalance(home.owner(), debt)).isEqualByComparingTo("1900.00");
    }

    @Test
    void recordsEachNewFigureOnceAndASameFigureNotAtAll() {
        Household home = seedHousehold();
        UUID debt = createLoan(home.owner(), "Loan", "5000.00");
        Bank loan = loanAtTheBank("-4800.00");
        UUID connection = connect(home.owner());
        listBankAccounts(home.owner(), connection);
        ok(save(home.owner(), connection, trackAsLoan(debt)));
        long kept = anchors(debt);
        long corrections =
                jdbc.queryForObject(
                        "SELECT count(*) FROM debt_payments WHERE debt_id = ?", Long.class, debt);

        forgetQuota();
        ok(syncNow(home.owner(), connection));
        assertThat(anchors(debt)).as("the same figure again changes nothing").isEqualTo(kept);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM debt_payments WHERE debt_id = ?",
                                Long.class,
                                debt))
                .isEqualTo(corrections);

        loan.balance = "-4650.00";
        forgetQuota();
        ok(syncNow(home.owner(), connection));
        assertThat(debtBalance(home.owner(), debt)).isEqualByComparingTo("4650.00");
    }

    @Test
    void flagsALoanInAnotherCurrencyAndLeavesTheDebt() {
        Household home = seedHousehold();
        UUID debt = createLoan(home.owner(), "Loan", "5000.00");
        Bank loan = loanAtTheBank("-4800.00");
        UUID connection = connect(home.owner());
        listBankAccounts(home.owner(), connection);
        ok(save(home.owner(), connection, trackAsLoan(debt)));

        loan.currency = "EUR";
        loan.balance = "-100.00";
        forgetQuota();
        ok(syncNow(home.owner(), connection));

        assertThat(debtBalance(home.owner(), debt)).isEqualByComparingTo("4800.00");
        assertThat(ok(home.owner().get("/api/bank-connections")).body())
                .contains("\"flag\":\"CURRENCY_MISMATCH\"");
    }

    @Test
    void refusesALoanInAnotherCurrencyWhenLinking() {
        Household home = seedHousehold();
        UUID debt = createLoan(home.owner(), "Loan", "5000.00");
        loanAtTheBank("-4800.00").currency = "EUR";
        UUID connection = connect(home.owner());
        listBankAccounts(home.owner(), connection);

        ApiResponse refused = save(home.owner(), connection, trackAsLoan(debt));

        assertThat(refused.status()).isEqualTo(422);
        assertThat(refused.stringField("code")).isEqualTo("link-currency-mismatch");
    }

    @Test
    void createsADebtFromTheBanksLoan() {
        Household home = seedHousehold();
        loanAtTheBank("-7250.50");
        UUID connection = connect(home.owner());
        listBankAccounts(home.owner(), connection);

        ok(
                save(
                        home.owner(),
                        connection,
                        "{\"accountKey\":\""
                                + key(LOAN)
                                + "\",\"action\":\"LOAN\",\"name\":\"Riverbank"
                                + " loan\",\"debtType\":\"PERSONAL_LOAN\",\"apr\":\"11.9\","
                                + "\"minimumPayment\":\"310\"}"));

        UUID debt = jdbc.queryForObject("SELECT debt_id FROM bank_loan_links", UUID.class);
        ApiResponse made = ok(home.owner().get("/api/debts/" + debt));
        assertThat(made.stringField("name")).isEqualTo("Riverbank loan");
        assertThat(made.stringField("type")).isEqualTo("PERSONAL_LOAN");
        assertThat(new BigDecimal(made.stringField("balance"))).isEqualByComparingTo("7250.50");
        assertThat(made.stringField("balanceSource")).isEqualTo("LINKED_STATEMENT");
    }

    @Test
    void refusesALineOfCreditOrAnotherHouseholdsDebt() {
        Household home = seedHousehold();
        loanAtTheBank("-4800.00");
        UUID connection = connect(home.owner());
        listBankAccounts(home.owner(), connection);

        assertThat(save(home.owner(), connection, trackAsLoan(UUID.randomUUID())).status())
                .isEqualTo(404);
        ApiResponse badType =
                save(
                        home.owner(),
                        connection,
                        "{\"accountKey\":\""
                                + key(LOAN)
                                + "\",\"action\":\"LOAN\",\"name\":\"x\","
                                + "\"debtType\":\"LINE_OF_CREDIT\",\"apr\":\"1\","
                                + "\"minimumPayment\":\"1\"}");
        assertThat(badType.status()).isEqualTo(400);
        assertThat(count("bank_loan_links")).isZero();
    }

    @Test
    void unlinkingKeepsTheDebtAndItsBalances() {
        Household home = seedHousehold();
        UUID debt = createLoan(home.owner(), "Loan", "5000.00");
        loanAtTheBank("-4800.00");
        UUID connection = connect(home.owner());
        listBankAccounts(home.owner(), connection);
        ok(save(home.owner(), connection, trackAsLoan(debt)));
        UUID link = jdbc.queryForObject("SELECT id FROM bank_loan_links", UUID.class);
        long kept = anchors(debt);

        assertThat(home.member().delete("/api/bank-loan-links/" + link).status()).isEqualTo(403);
        assertThat(home.viewer().delete("/api/bank-loan-links/" + link).status()).isEqualTo(403);
        assertThat(home.owner().delete("/api/bank-loan-links/" + UUID.randomUUID()).status())
                .isEqualTo(404);
        assertThat(home.owner().delete("/api/bank-loan-links/" + link).status()).isEqualTo(204);

        assertThat(count("bank_loan_links")).isZero();
        assertThat(debtBalance(home.owner(), debt)).isEqualByComparingTo("4800.00");
        assertThat(anchors(debt)).isEqualTo(kept);
    }

    @Test
    void refusesMembersAndViewersALoanLink() {
        Household home = seedHousehold();
        UUID debt = createLoan(home.owner(), "Loan", "5000.00");
        loanAtTheBank("-4800.00");
        UUID connection = connect(home.owner());
        listBankAccounts(home.owner(), connection);

        assertThat(save(home.member(), connection, trackAsLoan(debt)).status()).isEqualTo(403);
        assertThat(save(home.viewer(), connection, trackAsLoan(debt)).status()).isEqualTo(403);
        assertThat(count("bank_loan_links")).isZero();
    }

    @Test
    void offersOnlyOpenLoansInTheBanksCurrency() {
        Household home = seedHousehold();
        UUID debt = createLoan(home.owner(), "Loan", "5000.00");
        createDebt(home.owner(), "Card", "300.00", "20", "25", null);
        loanAtTheBank("-4800.00");
        UUID connection = connect(home.owner());

        ApiResponse listed = listBankAccounts(home.owner(), connection);

        assertThat(listed.body())
                .contains("\"linkableDebts\":[{\"debtId\":\"" + debt + "\"")
                .doesNotContain("\"name\":\"Card\"");
    }

    /**
     * A loan with daily interest differs from the arithmetic every day. However often the figure
     * changes in a day, that day keeps one correction, and a figure back at the arithmetic keeps
     * none (rule 32b).
     */
    @Test
    void keepsOneBankCorrectionADay() {
        Household home = seedHousehold();
        UUID debt = createLoan(home.owner(), "Loan", "5000.00");
        Bank loan = loanAtTheBank("-4800.00");
        UUID connection = connect(home.owner());
        listBankAccounts(home.owner(), connection);
        ok(save(home.owner(), connection, trackAsLoan(debt)));
        assertThat(bankCorrections(debt)).isEqualTo(1);

        loan.balance = "-4790.00";
        forgetQuota();
        ok(syncNow(home.owner(), connection));
        loan.balance = "-4785.50";
        forgetQuota();
        ok(syncNow(home.owner(), connection));

        assertThat(bankCorrections(debt)).as("one a day").isEqualTo(1);
        assertThat(debtBalance(home.owner(), debt)).isEqualByComparingTo("4785.50");
        assertThat(
                        jdbc.queryForObject(
                                "SELECT balance_after FROM debt_payments"
                                        + " WHERE debt_id = ? AND from_bank",
                                BigDecimal.class,
                                debt))
                .isEqualByComparingTo("4785.50");

        // What the arithmetic said before the bank's first figure today.
        BigDecimal arithmetic =
                jdbc.queryForObject(
                        "SELECT balance_after + principal FROM debt_payments"
                                + " WHERE debt_id = ? AND from_bank",
                        BigDecimal.class,
                        debt);
        loan.balance = arithmetic.negate().toPlainString();
        forgetQuota();
        ok(syncNow(home.owner(), connection));

        assertThat(bankCorrections(debt)).as("back at the arithmetic").isZero();
        assertThat(debtBalance(home.owner(), debt)).isEqualByComparingTo(arithmetic);
    }

    /** A bank's corrections never fill the cap a household's payments are held to (rule 32b). */
    @Test
    void aDebtFullOfBankCorrectionsStillTakesAPaymentAndTheBanksFigure() {
        Household home = seedHousehold();
        UUID debt = createLoan(home.owner(), "Loan", "5000.00");
        Bank loan = loanAtTheBank("-4800.00");
        UUID connection = connect(home.owner());
        listBankAccounts(home.owner(), connection);
        ok(save(home.owner(), connection, trackAsLoan(debt)));
        seedRows(debt, DebtService.MAXIMUM_PAYMENTS_PER_DEBT, "STATEMENT_CORRECTION", true);

        loan.balance = "-4700.00";
        forgetQuota();
        ok(syncNow(home.owner(), connection));
        assertThat(debtBalance(home.owner(), debt)).isEqualByComparingTo("4700.00");

        ApiResponse paid = logPayment(home.owner(), debt);
        assertThat(paid.status()).as(paid.body()).isEqualTo(201);
    }

    @Test
    void aDebtAtTheCapStillTakesTheBanksFigure() {
        Household home = seedHousehold();
        UUID debt = createLoan(home.owner(), "Loan", "5000.00");
        Bank loan = loanAtTheBank("-4800.00");
        UUID connection = connect(home.owner());
        listBankAccounts(home.owner(), connection);
        ok(save(home.owner(), connection, trackAsLoan(debt)));
        seedRows(debt, DebtService.MAXIMUM_PAYMENTS_PER_DEBT, "USER_LOGGED", false);

        loan.balance = "-4700.00";
        forgetQuota();
        ok(syncNow(home.owner(), connection));

        assertThat(debtBalance(home.owner(), debt)).isEqualByComparingTo("4700.00");
        assertThat(source(home.owner(), debt)).isEqualTo("LINKED_STATEMENT");
        assertThat(logPayment(home.owner(), debt).status())
                .as("the household's own payments are still capped")
                .isEqualTo(409);
    }

    /**
     * A debt deleted while the bank is being asked takes its loan link with it. The sync never
     * holds that link's row, so it cannot go stale under it: every other account still syncs
     * (ADR-0078 §4). The sync is held on the debt's lock, deterministically, while it goes.
     */
    @Test
    void aDebtDeletedMidSyncLeavesTheRestOfTheSyncStanding() throws Exception {
        Household home = seedHousehold();
        UUID debt = createLoan(home.owner(), "Loan", "5000.00");
        Bank loan = loanAtTheBank("-4800.00");
        UUID account = createAccount(home.owner(), "Checking", null);
        Bank everyday = bank("b1", "Everyday");
        UUID connection = connect(home.owner());
        listBankAccounts(home.owner(), connection);
        ok(save(home.owner(), connection, trackAsLoan(debt), link("b1", account, day(30))));
        long before = rows(account);
        loan.balance = "-4790.00";
        everyday.row("t-mid", daysAgo(1), "-12.50", "Corner shop");
        forgetQuota();

        try (Connection holder = dataSource.getConnection()) {
            holder.setAutoCommit(false);
            try (PreparedStatement lock =
                    holder.prepareStatement("SELECT id FROM debts WHERE id = ? FOR UPDATE")) {
                lock.setObject(1, debt);
                lock.executeQuery().close();
            }
            CompletableFuture<ApiResponse> sync =
                    CompletableFuture.supplyAsync(() -> syncNow(home.owner(), connection));
            awaitALockWait();
            try (PreparedStatement delete =
                    holder.prepareStatement("DELETE FROM debts WHERE id = ?")) {
                delete.setObject(1, debt);
                assertThat(delete.executeUpdate()).isEqualTo(1);
            }
            holder.commit();

            ApiResponse done = sync.get(60, TimeUnit.SECONDS);
            assertThat(done.status()).as(done.body()).isEqualTo(200);
        }
        assertThat(count("bank_loan_links")).as("gone with its debt").isZero();
        assertThat(rows(account)).as("the account still synced").isEqualTo(before + 1);
    }

    /** Waits until a session is waiting on a row lock: the sync, held on the debt. */
    private void awaitALockWait() throws InterruptedException {
        Instant deadline = Instant.now().plus(Duration.ofSeconds(30));
        while (Instant.now().isBefore(deadline)) {
            Long waiting =
                    jdbc.queryForObject(
                            "SELECT count(*) FROM pg_stat_activity"
                                    + " WHERE wait_event_type = 'Lock'"
                                    + " AND datname = current_database()",
                            Long.class);
            if (waiting != null && waiting > 0) {
                return;
            }
            Thread.sleep(50);
        }
        throw new AssertionError("the sync never reached the debt's lock");
    }

    /** Another household's real debt and link are not found, not merely refused (ADR-0017). */
    @Test
    void answersNotFoundForAnotherHouseholdsRealDebtAndLink() {
        Household home = seedHousehold();
        loanAtTheBank("-4800.00");
        UUID connection = connect(home.owner());
        listBankAccounts(home.owner(), connection);
        Theirs theirs = seedTheirTrackedLoan();

        ApiResponse intoTheirs = save(home.owner(), connection, trackAsLoan(theirs.debt()));
        ApiResponse unlinkTheirs = home.owner().delete("/api/bank-loan-links/" + theirs.link());

        assertThat(intoTheirs.status()).as(intoTheirs.body()).isEqualTo(404);
        assertThat(unlinkTheirs.status()).isEqualTo(404);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM bank_loan_links WHERE id = ?",
                                Long.class,
                                theirs.link()))
                .as("their link stands")
                .isEqualTo(1);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM bank_loan_links WHERE debt_id = ?",
                                Long.class,
                                theirs.debt()))
                .isEqualTo(1);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT anchor_balance FROM debts WHERE id = ?",
                                BigDecimal.class,
                                theirs.debt()))
                .as("their debt untouched")
                .isEqualByComparingTo("3000");
    }

    /**
     * A bank's correction keeps its day and figure: moving it to another date would free today for
     * another uncapped row. Its note may change, and it may be deleted (rule 32b).
     */
    @Test
    void refusesMovingOrResizingTheBanksCorrection() {
        Household home = seedHousehold();
        UUID debt = createLoan(home.owner(), "Loan", "5000.00");
        loanAtTheBank("-4800.00");
        UUID connection = connect(home.owner());
        listBankAccounts(home.owner(), connection);
        ok(save(home.owner(), connection, trackAsLoan(debt)));
        UUID row =
                jdbc.queryForObject(
                        "SELECT id FROM debt_payments WHERE debt_id = ? AND from_bank",
                        UUID.class,
                        debt);
        LocalDate day =
                jdbc.queryForObject(
                        "SELECT paid_date FROM debt_payments WHERE id = ?", LocalDate.class, row);
        String path = "/api/debts/" + debt + "/payments/" + row;
        long version =
                jdbc.queryForObject(
                        "SELECT version FROM debt_payments WHERE id = ?", Long.class, row);

        ApiResponse moved =
                home.owner()
                        .patch(
                                path,
                                "{\"paidDate\":\""
                                        + day.minusDays(5)
                                        + "\",\"version\":"
                                        + version
                                        + "}");
        ApiResponse resized =
                home.owner().patch(path, "{\"amount\":\"1.0000\",\"version\":" + version + "}");

        assertThat(moved.status()).as(moved.body()).isEqualTo(409);
        assertThat(resized.status()).isEqualTo(409);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT paid_date FROM debt_payments WHERE id = ?",
                                LocalDate.class,
                                row))
                .isEqualTo(day);
        ApiResponse noted =
                home.owner().patch(path, "{\"note\":\"Interest\",\"version\":" + version + "}");
        assertThat(noted.status()).as(noted.body()).isEqualTo(200);
        assertThat(home.owner().delete(path).status()).isEqualTo(204);
        assertThat(bankCorrections(debt)).isZero();
    }
}
