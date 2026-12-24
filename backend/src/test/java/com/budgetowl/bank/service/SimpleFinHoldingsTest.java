package com.budgetowl.bank.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.budgetowl.bank.domain.ProviderAccount;
import com.budgetowl.bank.domain.ProviderHolding;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * A brokerage's {@code holdings} (#99, rule 32a; SimpleFIN Bridge, unverified) are read
 * defensively: what cannot be read is skipped and counted, and nothing fails the account.
 */
class SimpleFinHoldingsTest {

    private static final Instant NOW = Instant.parse("2026-12-20T12:00:00Z");
    private static final long AT = NOW.getEpochSecond() - 3600;

    private final SimpleFinParser parser = new SimpleFinParser(Clock.fixed(NOW, ZoneOffset.UTC));

    private ProviderAccount brokerage(String holdings) throws ProviderException {
        String account =
                """
                {"org":{"name":"Broker"},"id":"b1","name":"Brokerage","currency":"USD",
                 "balance":"12000.50","balance-date":%d,"transactions":[]%s}
                """
                        .formatted(AT, holdings == null ? "" : ",\"holdings\":" + holdings);
        return parser.parse(
                        ("{\"errors\":[],\"accounts\":[" + account + "]}")
                                .getBytes(StandardCharsets.UTF_8))
                .accounts()
                .getFirst();
    }

    private static String holding(String symbol, String shares, String value) {
        return """
               {"id":"h1","created":%d,"currency":"USD","cost_basis":"1.00","description":"Fund",
                "market_value":%s,"purchase_price":"1","shares":%s,"symbol":%s}
               """
                .formatted(AT, value, shares, symbol);
    }

    @Test
    void reads_a_holdings_list_as_tickers_shares_and_market_values() throws Exception {
        ProviderAccount account =
                brokerage(
                        "["
                                + holding("\"vti\"", "\"10.12345678\"", "\"2500.00\"")
                                + ","
                                + holding("\"BRK.B\"", "3", "1500.25")
                                + "]");

        assertThat(account.holdings())
                .contains(
                        java.util.List.of(
                                new ProviderHolding(
                                        "VTI",
                                        "Fund",
                                        new java.math.BigDecimal("10.12345678"),
                                        new java.math.BigDecimal("2500.00")),
                                new ProviderHolding(
                                        "BRK.B",
                                        "Fund",
                                        new java.math.BigDecimal("3"),
                                        new java.math.BigDecimal("1500.25"))));
        assertThat(account.holdingsSkipped()).isZero();
        // The account itself is read as before.
        assertThat(account.balance()).isPresent();
    }

    @Test
    void no_holdings_key_is_no_list_and_not_an_empty_one() throws Exception {
        assertThat(brokerage(null).holdings()).isEmpty();
        assertThat(brokerage("[]").holdings()).contains(java.util.List.of());
    }

    @ParameterizedTest
    @ValueSource(strings = {"null", "{}", "\"VTI\"", "12"})
    void holdings_that_are_not_a_list_are_no_list_and_fail_nothing(String holdings)
            throws Exception {
        ProviderAccount account = brokerage(holdings);

        assertThat(account.holdings()).isEmpty();
        assertThat(account.balance()).isPresent();
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "{\"symbol\":\"VTI\"}",
                "{\"symbol\":\"VTI\",\"shares\":\"1\"}",
                "{\"symbol\":\"VTI\",\"shares\":\"-1\",\"market_value\":\"1\"}",
                "{\"symbol\":\"VTI\",\"shares\":\"1e9\",\"market_value\":\"1\"}",
                "{\"symbol\":\"VTI\",\"shares\":1e9,\"market_value\":\"1\"}",
                "{\"symbol\":\"VTI\",\"shares\":\"1.123456789\",\"market_value\":\"1\"}",
                "{\"symbol\":\"VTI\",\"shares\":\"1\",\"market_value\":\"abc\"}",
                "{\"symbol\":\"VTI\",\"shares\":\"1\",\"market_value\":\"1\",\"currency\":\"EUR\"}",
                "{\"symbol\":\"BAD TICKER\",\"shares\":\"1\",\"market_value\":\"1\"}",
                "{\"symbol\":\"../x\",\"shares\":\"1\",\"market_value\":\"1\"}",
                "{\"symbol\":12,\"shares\":\"1\",\"market_value\":\"1\"}",
                "{\"shares\":\"1\",\"market_value\":\"1\"}",
                "\"VTI\"",
                "null"
            })
    void a_holding_that_cannot_be_read_is_skipped_and_counted(String holding) throws Exception {
        ProviderAccount account =
                brokerage("[" + holding + "," + holding("\"VTI\"", "\"1\"", "\"2\"") + "]");

        assertThat(account.holdings().orElseThrow()).hasSize(1);
        assertThat(account.holdingsSkipped()).isEqualTo(1);
    }

    @Test
    void a_description_is_cleaned_and_cut_as_any_bank_text() throws Exception {
        String name = "Fund\u202e " + "x".repeat(200);
        ProviderAccount account =
                brokerage(
                        "[{\"symbol\":\"VTI\",\"shares\":\"1\",\"market_value\":\"2\","
                                + "\"description\":\""
                                + name
                                + "\"}]");

        String read = account.holdings().orElseThrow().getFirst().name();
        assertThat(read).doesNotContain("\u202e").hasSizeLessThanOrEqualTo(100);
    }

    @Test
    void past_two_hundred_the_rest_are_skipped() throws Exception {
        String many =
                IntStream.range(0, 205)
                        .mapToObj(i -> holding("\"T" + i + "\"", "\"1\"", "\"1\""))
                        .collect(Collectors.joining(",", "[", "]"));

        ProviderAccount account = brokerage(many);

        assertThat(account.holdings().orElseThrow()).hasSize(SimpleFinParser.MAXIMUM_HOLDINGS);
        assertThat(account.holdingsSkipped()).isEqualTo(5);
    }

    @Test
    void the_holdings_never_say_what_they_hold_in_a_log() {
        assertThat(
                        new ProviderHolding(
                                        "VTI",
                                        "Fund",
                                        java.math.BigDecimal.ONE,
                                        java.math.BigDecimal.ONE)
                                .toString())
                .doesNotContain("VTI");
    }
}
