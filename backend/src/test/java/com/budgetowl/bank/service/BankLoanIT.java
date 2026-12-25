package com.budgetowl.bank.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.budgetowl.api.ApiClient;
import com.budgetowl.api.ApiResponse;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * A loan at the bank tracked as a debt (#165, rule 32b, ADR-0078): each sync records what the bank
 * says is owed as the debt's balance for its day, through the debt's own anchor, and never a row.
 */
class BankLoanIT extends BankTestBase {

    private static final String LOAN = "loan1";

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
                                + "\",\"action\":\"LOAN\",\"name\":\"SoFi"
                                + " loan\",\"debtType\":\"PERSONAL_LOAN\",\"apr\":\"11.9\","
                                + "\"minimumPayment\":\"310\"}"));

        UUID debt = jdbc.queryForObject("SELECT debt_id FROM bank_loan_links", UUID.class);
        ApiResponse made = ok(home.owner().get("/api/debts/" + debt));
        assertThat(made.stringField("name")).isEqualTo("SoFi loan");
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
}
