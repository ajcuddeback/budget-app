package com.budgetowl.bank.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.assertj.core.api.Assertions.tuple;

import com.budgetowl.bank.domain.ProviderAccount;
import com.budgetowl.bank.domain.ProviderAccounts;
import com.budgetowl.bank.domain.ProviderTransaction;
import com.budgetowl.bank.domain.RejectedRow;
import com.budgetowl.common.Money;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class SimpleFinParserTest {

    private static final Instant NOW = Instant.parse("2026-12-20T12:00:00Z");
    private static final long POSTED = NOW.getEpochSecond() - 3600;

    private final SimpleFinParser parser = new SimpleFinParser(Clock.fixed(NOW, ZoneOffset.UTC));

    private ProviderAccounts parse(String json) throws ProviderException {
        return parser.parse(json.getBytes(StandardCharsets.UTF_8));
    }

    private static String account(String id, String currency, String transactions) {
        return """
               {"org":{"domain":"bank.test"},"id":"%s","name":"Savings","currency":"%s",
                "balance":"-10.5","balance-date":%d,"transactions":[%s]}
               """
                .formatted(id, currency, POSTED, transactions);
    }

    private static String accounts(String... entries) {
        return "{\"errors\":[],\"accounts\":[" + String.join(",", entries) + "]}";
    }

    private static String row(String id, String amount, Object posted) {
        return "{\"id\":\"%s\",\"amount\":%s,\"posted\":%s}".formatted(id, amount, posted);
    }

    private ProviderAccount only(String... rows) throws ProviderException {
        return parse(accounts(account("a1", "USD", String.join(",", rows)))).accounts().getFirst();
    }

    @Test
    void readsAnAccountAndItsPostedRows() throws Exception {
        ProviderAccount account =
                only(
                        "{\"id\":\"t1\",\"amount\":\"+12.3400\",\"posted\":"
                                + POSTED
                                + ",\"payee\":\"Shop\",\"description\":\"POS SHOP\",\"memo\":\"m\"}");

        assertThat(account.id()).isEqualTo("a1");
        assertThat(account.bankName()).isEqualTo("bank.test");
        assertThat(account.name()).isEqualTo("Savings");
        assertThat(account.isSyncable()).isTrue();
        assertThat(account.balance()).contains(Money.of("-10.5", "USD"));
        assertThat(account.balanceAt()).contains(Instant.ofEpochSecond(POSTED));
        assertThat(account.transactions())
                .containsExactly(
                        new ProviderTransaction(
                                "t1",
                                Instant.ofEpochSecond(POSTED),
                                Money.of("12.34", "USD"),
                                "Shop",
                                "POS SHOP",
                                "m"));
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "\"1e600000000\"",
                "\"1E3\"",
                "\"1.00000\"",
                "\"0.00001\"",
                "\"1234567890123456\"",
                "\"1,000.00\"",
                "\" 5\"",
                "\"5\\n\"",
                "\"NaN\"",
                "\"\"",
                "\"--1\"",
                "\"\\u0661\"",
                "12.5",
                "1e600000000",
                "null"
            })
    void refusesAnAmountThatIsNotPlainBoundedText(String amount) throws Exception {
        ProviderAccount account = only(row("t1", amount, POSTED));

        assertThat(account.transactions()).isEmpty();
        assertThat(account.rejected())
                .containsExactly(new RejectedRow("t1", RejectedRow.Reason.BAD_AMOUNT));
    }

    @Test
    void acceptsTheLargestAmountTheColumnHolds() throws Exception {
        assertThat(only(row("t1", "\"-999999999999999.9999\"", POSTED)).transactions())
                .singleElement()
                .satisfies(
                        t ->
                                assertThat(t.amount())
                                        .isEqualTo(Money.of("-999999999999999.9999", "USD")));
    }

    @Test
    void refusesAZeroAmount() throws Exception {
        assertThat(only(row("t1", "\"0.00\"", POSTED)).rejected())
                .containsExactly(new RejectedRow("t1", RejectedRow.Reason.ZERO_AMOUNT));
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "-5", "1.5", "\"1797000000\"", "null", "1e30"})
    void refusesADateThatIsNotAPositiveWholeNumber(String posted) throws Exception {
        assertThat(only(row("t1", "\"1\"", posted)).rejected())
                .containsExactly(new RejectedRow("t1", RejectedRow.Reason.BAD_DATE));
    }

    @Test
    void refusesAFutureDate() throws Exception {
        long latest = NOW.plus(SimpleFinParser.FUTURE_TOLERANCE).getEpochSecond();

        ProviderAccount account =
                only(
                        row("ok", "\"1\"", latest),
                        row("late", "\"1\"", latest + 1),
                        row("huge", "\"1\"", Long.MAX_VALUE));

        assertThat(account.transactions())
                .extracting(ProviderTransaction::id)
                .containsExactly("ok");
        assertThat(account.rejected())
                .extracting(RejectedRow::reason)
                .containsExactly(RejectedRow.Reason.FUTURE_DATE, RejectedRow.Reason.FUTURE_DATE);
    }

    /** Banks date weekend and holiday rows ahead; a week is believed, a moment more is not. */
    @Test
    void takesRowsDatedUpToAWeekAhead() throws Exception {
        long week = NOW.plus(java.time.Duration.ofDays(7)).getEpochSecond();

        ProviderAccount account =
                only(
                        row(
                                "monday",
                                "\"1\"",
                                NOW.plus(java.time.Duration.ofHours(39)).getEpochSecond()),
                        row("edge", "\"1\"", week),
                        row("beyond", "\"1\"", week + 1));

        assertThat(SimpleFinParser.FUTURE_TOLERANCE).isEqualTo(java.time.Duration.ofDays(7));
        assertThat(account.transactions())
                .extracting(ProviderTransaction::id)
                .containsExactly("monday", "edge");
        assertThat(account.rejected())
                .containsExactly(new RejectedRow("beyond", RejectedRow.Reason.FUTURE_DATE));
    }

    @Test
    void keepsPendingRowsApartAndLeavesPostedRowsAsTheyWere() throws Exception {
        long transacted = POSTED - 7200;
        ProviderAccount account =
                only(
                        "{\"id\":\"p\",\"amount\":\"-23.31\",\"posted\":0,\"transacted_at\":"
                                + transacted
                                + ",\"payee\":\"Walmart.com\",\"description\":\"WAL-MART\""
                                + ",\"pending\":true}",
                        "{\"id\":\"n\",\"amount\":\"1\",\"posted\":"
                                + POSTED
                                + ",\"pending\":false}",
                        "{\"id\":\"m\",\"amount\":\"2\",\"posted\":" + POSTED + "}");

        assertThat(account.transactions())
                .extracting(ProviderTransaction::id)
                .containsExactly("n", "m");
        assertThat(account.rejected()).isEmpty();
        assertThat(account.pending())
                .containsExactly(
                        new ProviderTransaction(
                                "p",
                                Instant.ofEpochSecond(transacted),
                                Money.of("-23.31", "USD"),
                                "Walmart.com",
                                "WAL-MART",
                                ""));
    }

    @Test
    void aPendingRowIsDatedByPostedWhenTheBankGivesOne() throws Exception {
        ProviderAccount account =
                only(
                        "{\"id\":\"p\",\"amount\":\"-5\",\"posted\":"
                                + POSTED
                                + ",\"transacted_at\":1,\"pending\":true}");

        assertThat(account.pending())
                .extracting(ProviderTransaction::postedAt)
                .containsExactly(Instant.ofEpochSecond(POSTED));
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                // No date at all, a bad amount, a zero, no id, a future date.
                "{\"id\":\"p\",\"amount\":\"-1\",\"posted\":0,\"pending\":true}",
                "{\"id\":\"p\",\"amount\":\"-1.23456\",\"posted\":POSTED,\"pending\":true}",
                "{\"id\":\"p\",\"amount\":-1,\"posted\":POSTED,\"pending\":true}",
                "{\"id\":\"p\",\"amount\":\"0.00\",\"posted\":POSTED,\"pending\":true}",
                "{\"amount\":\"-1\",\"posted\":POSTED,\"pending\":true}",
                "{\"id\":\"p\",\"amount\":\"-1\",\"posted\":99999999999,\"pending\":true}"
            })
    void aPendingRowThatFailsTheChecksIsDroppedNotListedAsUnreadable(String row) throws Exception {
        ProviderAccount account = only(row.replace("POSTED", Long.toString(POSTED)));

        assertThat(account.pending()).isEmpty();
        assertThat(account.transactions()).isEmpty();
        // Nobody should type a pending charge by hand: it is checked again once it posts.
        assertThat(account.rejected()).isEmpty();
    }

    @Test
    void aPendingRowTheSameAnswerSendsAsPostedHasPosted() throws Exception {
        ProviderAccount account =
                only(
                        "{\"id\":\"t1\",\"amount\":\"-9\",\"posted\":"
                                + POSTED
                                + ",\"pending\":true}",
                        "{\"id\":\"t1\",\"amount\":\"-9\",\"posted\":"
                                + POSTED
                                + ",\"pending\":false}");

        assertThat(account.transactions())
                .extracting(ProviderTransaction::id)
                .containsExactly("t1");
        assertThat(account.pending()).isEmpty();
        assertThat(account.rejected()).isEmpty();
    }

    @Test
    void theSamePendingIdTwiceIsKeptOnce() throws Exception {
        String pending =
                "{\"id\":\"p\",\"amount\":\"-9\",\"posted\":" + POSTED + ",\"pending\":true}";

        assertThat(only(pending, pending).pending()).hasSize(1);
    }

    @Test
    void pendingTextIsCleanedAndCutLikeAnyDisplayText() throws Exception {
        ProviderAccount account =
                only(
                        "{\"id\":\"p\",\"amount\":\"-9\",\"posted\":"
                                + POSTED
                                + ",\"payee\":\"Shop\\u202e\\u0007  Two\",\"description\":\""
                                + "x".repeat(SimpleFinParser.MAXIMUM_TEXT_LENGTH + 50)
                                + "\",\"pending\":true}");

        ProviderTransaction row = account.pending().getFirst();
        assertThat(row.payee()).isEqualTo("Shop Two");
        assertThat(row.description()).hasSize(SimpleFinParser.MAXIMUM_TEXT_LENGTH);
    }

    @Test
    void pendingRowsAreBoundedPerAccount() throws Exception {
        String rows =
                IntStream.range(0, SimpleFinParser.MAXIMUM_PENDING + 25)
                        .mapToObj(
                                index ->
                                        "{\"id\":\"p%d\",\"amount\":\"-1\",\"posted\":%d,\"pending\":true}"
                                                .formatted(index, POSTED))
                        .collect(Collectors.joining(","));

        ProviderAccount account = only(rows);

        assertThat(account.pending()).hasSize(SimpleFinParser.MAXIMUM_PENDING);
        assertThat(account.rejected()).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "1", "\"false\"", "\"yes\"", "{}", "[]"})
    void rejectsAPendingValueThatIsNotABoolean(String pending) throws Exception {
        ProviderAccount account =
                only(
                        "{\"id\":\"t1\",\"amount\":\"1\",\"posted\":"
                                + POSTED
                                + ",\"pending\":"
                                + pending
                                + "}");

        assertThat(account.transactions()).isEmpty();
        assertThat(account.rejected())
                .containsExactly(new RejectedRow("t1", RejectedRow.Reason.BAD_PENDING));
    }

    /** SimpleFIN's {@code pending} is optional and false when left out (rule 18d, ADR-0087). */
    @ParameterizedTest
    @ValueSource(strings = {"", ",\"pending\":null"})
    void aDatedRowWithNoPendingFlagIsPosted(String flag) throws Exception {
        ProviderAccount account =
                only(
                        "{\"id\":\"t1\",\"amount\":\"-4\",\"posted\":"
                                + POSTED
                                + ",\"transacted_at\":"
                                + (POSTED - 7200)
                                + flag
                                + "}");

        assertThat(account.transactions())
                .extracting(ProviderTransaction::id, ProviderTransaction::postedAt)
                .containsExactly(tuple("t1", Instant.ofEpochSecond(POSTED)));
        assertThat(account.pending()).isEmpty();
        assertThat(account.rejected()).isEmpty();
    }

    /**
     * No posted date but a transaction date is SimpleFIN's other sign of a pending row: shown
     * apart, never written, and never listed as unreadable for somebody to type by hand.
     */
    @ParameterizedTest
    @ValueSource(
            strings = {
                "\"posted\":0,",
                "\"posted\":null,",
                "",
                "\"posted\":0,\"pending\":null,",
                "\"posted\":0,\"pending\":false,"
            })
    void aRowWithNoPostedDateButATransactionDateIsPending(String fields) throws Exception {
        long transacted = POSTED - 7200;

        ProviderAccount account =
                only(
                        "{\"id\":\"p\",\"amount\":\"-23.31\","
                                + fields
                                + "\"transacted_at\":"
                                + transacted
                                + ",\"payee\":\"Walmart.com\"}");

        assertThat(account.transactions()).isEmpty();
        assertThat(account.rejected()).isEmpty();
        assertThat(account.pending())
                .containsExactly(
                        new ProviderTransaction(
                                "p",
                                Instant.ofEpochSecond(transacted),
                                Money.of("-23.31", "USD"),
                                "Walmart.com",
                                "",
                                ""));
    }

    /** Neither date usable, or a flag that is not a boolean: unreadable, as before. */
    @ParameterizedTest
    @ValueSource(
            strings = {
                "{\"id\":\"t1\",\"amount\":\"-1\",\"posted\":0}",
                "{\"id\":\"t1\",\"amount\":\"-1\",\"posted\":0,\"transacted_at\":0}",
                "{\"id\":\"t1\",\"amount\":\"-1\",\"posted\":0,\"transacted_at\":\"1797000000\"}",
                "{\"id\":\"t1\",\"amount\":\"-1\",\"posted\":0,\"transacted_at\":99999999999}",
                "{\"id\":\"t1\",\"amount\":\"-1\",\"posted\":-5,\"transacted_at\":TRANSACTED}"
            })
    void aRowWithNeitherDateUsableIsStillABadDate(String row) throws Exception {
        ProviderAccount account = only(row.replace("TRANSACTED", Long.toString(POSTED)));

        assertThat(account.pending()).isEmpty();
        assertThat(account.transactions()).isEmpty();
        assertThat(account.rejected())
                .containsExactly(new RejectedRow("t1", RejectedRow.Reason.BAD_DATE));
    }

    @Test
    void aRowWithNoPostedDateAndAPendingValueThatIsNotABooleanIsStillBadPending() throws Exception {
        ProviderAccount account =
                only(
                        "{\"id\":\"t1\",\"amount\":\"-1\",\"posted\":0,\"transacted_at\":"
                                + POSTED
                                + ",\"pending\":\"no\"}");

        assertThat(account.pending()).isEmpty();
        assertThat(account.rejected())
                .containsExactly(new RejectedRow("t1", RejectedRow.Reason.BAD_PENDING));
    }

    @ParameterizedTest
    @ValueSource(strings = {"{}", "\"none\"", "0", "false"})
    void leavesOutAnAccountWhoseRowsAreNotAList(String rows) throws Exception {
        ProviderAccounts answer =
                parse(
                        accounts(
                                "{\"id\":\"bad\",\"currency\":\"USD\",\"transactions\":"
                                        + rows
                                        + "}",
                                "{\"id\":\"none\",\"currency\":\"USD\",\"transactions\":null}",
                                "{\"id\":\"absent\",\"currency\":\"USD\"}"));

        assertThat(answer.accounts())
                .extracting(ProviderAccount::id)
                .containsExactly("none", "absent");
        assertThat(answer.unreadableAccounts()).isEqualTo(1);
    }

    @Test
    void keepsARepeatedIdOnce() throws Exception {
        ProviderAccount account = only(row("t1", "\"1\"", POSTED), row("t1", "\"2\"", POSTED));

        assertThat(account.transactions()).singleElement();
        assertThat(account.rejected())
                .containsExactly(new RejectedRow("t1", RejectedRow.Reason.DUPLICATE_ID));
    }

    @Test
    void refusesARowWithoutAUsableId() throws Exception {
        ProviderAccount account =
                only(
                        "7",
                        row("", "\"1\"", POSTED),
                        row("x".repeat(256), "\"1\"", POSTED),
                        row("a\\u202eb", "\"1\"", POSTED),
                        "{\"id\":5,\"amount\":\"1\"}");

        assertThat(account.rejected())
                .extracting(RejectedRow::reason)
                .containsExactly(
                        RejectedRow.Reason.NOT_A_ROW,
                        RejectedRow.Reason.BAD_ID,
                        RejectedRow.Reason.BAD_ID,
                        RejectedRow.Reason.BAD_ID,
                        RejectedRow.Reason.BAD_ID);
    }

    @Test
    void stripsControlAndDirectionCharactersAndCapsText() throws Exception {
        String json =
                "{\"errors\":[\"a\\u0000b\\u202ec\\u2066d\\u200be\\r\\n\\tf\\ud800\",5,\""
                        + "m".repeat(400)
                        + "\"],\"accounts\":["
                        + account(
                                "a1",
                                "USD",
                                "{\"id\":\"t\",\"amount\":\"1\",\"posted\":"
                                        + POSTED
                                        + ",\"description\":\" x \\u202e "
                                        + "y".repeat(600)
                                        + "\"}")
                        + "]}";

        ProviderAccounts answer = parse(json);

        assertThat(answer.messages()).containsExactly("abcde f", "m".repeat(300));
        assertThat(answer.accounts().getFirst().transactions().getFirst().description())
                .isEqualTo("x " + "y".repeat(498));
    }

    @Test
    void keepsAtMostTenMessages() throws Exception {
        String many =
                IntStream.range(0, 30).mapToObj(i -> "\"e\"").collect(Collectors.joining(","));

        assertThat(parse("{\"errors\":[" + many + "],\"accounts\":[]}").messages()).hasSize(10);
    }

    @ParameterizedTest
    @ValueSource(strings = {"https://bank.test/points", "usd", "ZZZ", "XXX", "XAU", ""})
    void marksAnAccountInAnythingButAnIsoCurrencyAsUnsyncable(String currency) throws Exception {
        ProviderAccount account =
                parse(accounts(account("a1", currency, row("t", "\"1\"", POSTED))))
                        .accounts()
                        .getFirst();

        assertThat(account.isSyncable()).isFalse();
        assertThat(account.balance()).isEmpty();
        assertThat(account.transactions()).isEmpty();
    }

    @Test
    void leavesOutABalanceItCannotRead() throws Exception {
        ProviderAccounts answer =
                parse(
                        accounts(
                                "{\"id\":\"a\",\"currency\":\"USD\",\"balance\":\"1e9\","
                                        + "\"balance-date\":5}",
                                "{\"id\":\"b\",\"currency\":\"USD\",\"balance\":\"1\"}"));

        assertThat(answer.accounts())
                .allSatisfy(
                        a -> {
                            assertThat(a.balance()).isEmpty();
                            assertThat(a.balanceAt()).isEmpty();
                        });
    }

    @Test
    void countsAccountsItCannotIdentify() throws Exception {
        ProviderAccounts answer =
                parse(accounts(account("a", "USD", ""), account("a", "USD", ""), "{}"));

        assertThat(answer.accounts()).hasSize(1);
        assertThat(answer.unreadableAccounts()).isEqualTo(2);
    }

    @Test
    void keepsNothingFromAnAccountWithTooManyRows() throws Exception {
        String rows =
                IntStream.rangeClosed(0, SimpleFinParser.MAXIMUM_ROWS)
                        .mapToObj(i -> row("t" + i, "\"1\"", POSTED))
                        .collect(Collectors.joining(","));

        ProviderAccount account = only(rows);

        assertThat(account.tooManyRows()).isTrue();
        assertThat(account.transactions()).isEmpty();
    }

    @Test
    void refusesMoreThanAHundredAccounts() {
        String many =
                IntStream.rangeClosed(0, 100)
                        .mapToObj(i -> "{\"id\":\"a" + i + "\"}")
                        .collect(Collectors.joining(","));

        assertUnreadable(accounts(many));
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "",
                "not json",
                "[]",
                "{}",
                "{\"accounts\":{}}",
                "{\"accounts\":[]} trailing",
                "{\"accounts\":[],\"accounts\":[]}"
            })
    void refusesAnAnswerThatIsNotOne(String json) {
        assertUnreadable(json);
    }

    @Test
    void refusesDeepNestingAndHugeStringsAndNumbers() {
        assertUnreadable("{\"accounts\":[],\"x\":" + "[".repeat(50) + "]".repeat(50) + "}");
        assertUnreadable("{\"accounts\":[],\"x\":\"" + "a".repeat(10_001) + "\"}");
        assertUnreadable("{\"accounts\":[],\"x\":" + "9".repeat(41) + "}");
    }

    @Test
    void printsNoAmountsOrText() throws Exception {
        ProviderAccounts answer =
                parse(accounts(account("a1", "USD", row("t", "\"77.77\"", POSTED))));

        assertThat(
                        answer.toString()
                                + answer.accounts().getFirst()
                                + answer.accounts().getFirst().transactions().getFirst())
                .doesNotContain("77.77", "Savings", "10.5");
    }

    private void assertUnreadable(String json) {
        ProviderException failure =
                catchThrowableOfType(ProviderException.class, () -> parse(json));
        assertThat(failure).isNotNull();
        assertThat(failure.kind()).isEqualTo(ProviderException.Kind.PROVIDER_DOWN);
        assertThat(failure.getCause()).isNull();
    }
}
