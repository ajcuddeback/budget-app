package com.budgetowl.bank.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.budgetowl.bank.domain.ProviderAccount;
import com.budgetowl.bank.domain.ProviderAccounts;
import com.budgetowl.bank.domain.ProviderHolding;
import com.budgetowl.bank.domain.ProviderTransaction;
import com.budgetowl.bank.domain.RejectedRow;
import com.budgetowl.common.Money;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;

/**
 * SimpleFIN's public demo answer, saved byte for byte from {@code GET /accounts} at
 * beta-bridge.simplefin.org with its published demo credential, on 2026-12-25 (public data). It is
 * the one real answer this suite holds, so it proves the parser reads what the bridge actually
 * sends: an {@code org} block with extra keys, {@code available-balance}, {@code transacted_at} and
 * {@code mcc}, holdings with cost basis, and rows the demo dates a day and a half ahead.
 */
class SimpleFinDemoAnswerTest {

    /** The demo's {@code balance-date}: when it was asked. */
    private static final Instant ASKED = Instant.ofEpochSecond(1_798_160_417L);

    private static byte[] demo() throws IOException {
        try (InputStream in =
                SimpleFinDemoAnswerTest.class.getResourceAsStream(
                        "/bank/simplefin-demo-accounts.json")) {
            assertThat(in).as("the fixture").isNotNull();
            return in.readAllBytes();
        }
    }

    private static ProviderAccounts parsedAt(Instant now) throws Exception {
        return new SimpleFinParser(Clock.fixed(now, ZoneOffset.UTC)).parse(demo());
    }

    @Test
    void readsEveryAccountItsBalanceAndItsHoldings() throws Exception {
        ProviderAccounts answer = parsedAt(ASKED);

        assertThat(answer.messages()).isEmpty();
        assertThat(answer.unreadableAccounts()).isZero();
        assertThat(answer.accounts())
                .extracting(ProviderAccount::id)
                .containsExactly("Demo Savings", "Demo Checking", "Demo Empty Account");
        ProviderAccount savings = answer.accounts().getFirst();
        assertThat(savings.bankName()).isEqualTo("SimpleFIN Demo");
        assertThat(savings.name()).isEqualTo("SimpleFIN Savings");
        assertThat(savings.balance()).contains(Money.of(new BigDecimal("114125.51"), usd()));
        assertThat(savings.balanceAt()).contains(ASKED);
        assertThat(savings.holdings()).isPresent();
        assertThat(savings.holdings().get())
                .containsExactly(
                        new ProviderHolding(
                                "AAPL",
                                "Shares of Apple",
                                new BigDecimal("550.0"),
                                new BigDecimal("105884.8")));
        assertThat(savings.holdingsSkipped()).isZero();
        ProviderAccount empty = answer.accounts().get(2);
        assertThat(empty.transactions()).isEmpty();
        assertThat(empty.holdings()).contains(java.util.List.of());
    }

    /** The demo dates its rows 31 and 39 hours after it was asked: inside the week (rule 18a). */
    @Test
    void takesTheRowsTheDemoDatesADayAndAHalfAhead() throws Exception {
        ProviderAccount checking = parsedAt(ASKED).accounts().get(1);

        assertThat(checking.rejected()).isEmpty();
        assertThat(checking.transactions())
                .extracting(ProviderTransaction::id, ProviderTransaction::amount)
                .containsExactly(
                        org.assertj.core.groups.Tuple.tuple(
                                "1798272017", Money.of(new BigDecimal("-170.01"), usd())),
                        org.assertj.core.groups.Tuple.tuple(
                                "1798300817", Money.of(new BigDecimal("-13.31"), usd())));
        assertThat(checking.transactions().getFirst().postedAt())
                .isEqualTo(ASKED.plus(Duration.ofHours(31)));
        assertThat(checking.transactions().getFirst().payee()).isEqualTo("John's Fishin Shack");
    }

    /** Read more than a week before the rows' dates, the same rows are the future: listed only. */
    @Test
    void refusesTheSameRowsWhenTheyAreMoreThanAWeekAhead() throws Exception {
        Instant early =
                Instant.ofEpochSecond(1_798_272_017L).minus(Duration.ofDays(7)).minusSeconds(1);

        ProviderAccount checking = parsedAt(early).accounts().get(1);

        assertThat(checking.transactions()).isEmpty();
        assertThat(checking.rejected())
                .extracting(RejectedRow::reason)
                .containsOnly(RejectedRow.Reason.FUTURE_DATE);
    }

    // ------------------------------------------------------------------ version 2 (what we ask)

    /**
     * The same demo asked with {@code version=2}, as Nightjar Budget now asks: saved the same day.
     */
    private static final Instant ASKED_V2 = Instant.ofEpochSecond(1_798_162_303L);

    private static ProviderAccounts versionTwo(String json) throws Exception {
        return new SimpleFinParser(Clock.fixed(ASKED_V2, ZoneOffset.UTC))
                .parse(json.getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    private static String versionTwoFixture() throws IOException {
        try (InputStream in =
                SimpleFinDemoAnswerTest.class.getResourceAsStream(
                        "/bank/simplefin-demo-accounts-v2.json")) {
            assertThat(in).as("the fixture").isNotNull();
            return new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
        }
    }

    @Test
    void readsVersionTwoNamingEachBankByItsConnection() throws Exception {
        ProviderAccounts answer = versionTwo(versionTwoFixture());

        assertThat(answer.messages()).isEmpty();
        assertThat(answer.accounts())
                .extracting(ProviderAccount::id, ProviderAccount::bankName)
                .containsExactly(
                        org.assertj.core.groups.Tuple.tuple("Demo Savings", "SimpleFIN Demo"),
                        org.assertj.core.groups.Tuple.tuple("Demo Checking", "SimpleFIN Demo"),
                        org.assertj.core.groups.Tuple.tuple(
                                "Demo Empty Account", "SimpleFIN Demo"));
        ProviderAccount savings = answer.accounts().getFirst();
        assertThat(savings.transactions()).hasSize(2);
        assertThat(savings.rejected()).isEmpty();
        assertThat(savings.holdings().orElseThrow())
                .extracting(ProviderHolding::symbol)
                .containsExactly("AAPL");
    }

    /** SimpleFIN's guide: always show errlist. Each is named by its connection when it says one. */
    @Test
    void showsTheStructuredErrorsNamedByConnection() throws Exception {
        String json =
                versionTwoFixture()
                        .replace(
                                "\"errlist\":[]",
                                "\"errlist\":[{\"code\":\"con.auth\",\"msg\":\"Sign in again"
                                        + " \\u202eat your bank\",\"conn_id\":\"CON-SIMPLEFIN-DEMO\"},"
                                        + "{\"code\":\"gen.x\",\"msg\":\"General notice\"},"
                                        + "{\"code\":\"gen.y\"},5,\"Plain text\"]");

        assertThat(versionTwo(json).messages())
                .containsExactly(
                        "SimpleFIN Demo: Sign in again at your bank",
                        "General notice",
                        "Plain text");
    }

    /**
     * An account at SimpleFIN with no bank connected yet answers no accounts: nothing to link, and
     * not a failure, with SimpleFIN's words when it gives any.
     */
    @Test
    void takesNoAccountsAsNothingToLinkYet() throws Exception {
        assertThat(versionTwo("{\"errlist\":[],\"accounts\":[],\"connections\":[]}").accounts())
                .isEmpty();
        ProviderAccounts said =
                versionTwo(
                        "{\"errlist\":[{\"code\":\"gen.none\",\"msg\":\"No connections\"}],"
                                + "\"connections\":[]}");
        assertThat(said.accounts()).isEmpty();
        assertThat(said.messages()).containsExactly("No connections");
    }

    @Test
    void stillRefusesAnAnswerWithNoListAndNothingSaid() {
        for (String json :
                new String[] {
                    "{\"errlist\":[],\"connections\":[]}",
                    "{\"errlist\":[{\"code\":\"x\"}]}",
                    "{\"accounts\":{},\"errlist\":[{\"msg\":\"m\"}]}",
                    "<html>Sign in</html>"
                }) {
            ProviderException failure =
                    org.assertj.core.api.Assertions.catchThrowableOfType(
                            ProviderException.class, () -> versionTwo(json));
            assertThat(failure).as(json).isNotNull();
            assertThat(failure.failure()).isEqualTo("unreadable");
        }
    }

    private static java.util.Currency usd() {
        return java.util.Currency.getInstance("USD");
    }
}
