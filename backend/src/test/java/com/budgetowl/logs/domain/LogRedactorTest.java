package com.budgetowl.logs.domain;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** Every pattern of docs/features/logs.md rule 6, and the ordinary lines that must survive. */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class LogRedactorTest {

    @Test
    void a_urls_user_info_is_removed_and_its_host_kept() {
        String line =
                "claim answered https://user1:p4ssw0rd-example@bridge.simplefin.org/simplefin";

        assertThat(LogRedactor.redact(line))
                .isEqualTo("claim answered https://[redacted]@bridge.simplefin.org/simplefin")
                .doesNotContain("p4ssw0rd");
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "Authorization: Basic dXNlcjpwYXNz",
                "authorization=Bearer abc.def",
                "Proxy-Authorization: Basic Zm9vOmJhcg==",
                "Cookie: BUDGETOWL_SESSION=abc123; XSRF-TOKEN=def456",
                "Set-Cookie: BUDGETOWL_SESSION=abc123; Path=/; HttpOnly",
                "X-XSRF-TOKEN: 0f9c2d1e-aaaa",
                "\"Authorization\":\"Bearer zzz\""
            })
    void a_credential_header_loses_its_value(String line) {
        String redacted = LogRedactor.redact(line);

        assertThat(redacted).contains(LogRedactor.REDACTED);
        assertThat(redacted)
                .doesNotContain("dXNlcjpwYXNz")
                .doesNotContain("abc123")
                .doesNotContain("def456")
                .doesNotContain("Zm9vOmJhcg")
                .doesNotContain("0f9c2d1e")
                .doesNotContain("zzz")
                .doesNotContain("abc.def");
    }

    @Test
    void a_bearer_token_is_removed_wherever_it_appears() {
        assertThat(LogRedactor.redact("sent with bearer tok_live_51Hxyz to the hook"))
                .isEqualTo("sent with Bearer [redacted] to the hook");
    }

    @Test
    void anything_shaped_like_a_jwt_is_removed() {
        String jwt =
                "eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiIxMjM0NTY3ODkwIn0.dozjgNryP4J3jVmNHl0w5N_XgL0n3I9P";

        assertThat(LogRedactor.redact("token was " + jwt + " and expired"))
                .doesNotContain("eyJhbGciOiJIUzI1NiJ9")
                .doesNotContain("dozjgNryP4J3jVmN")
                .endsWith("and expired");
    }

    @ParameterizedTest
    @CsvSource(
            delimiter = '|',
            value = {
                "password=hunter2-example|hunter2-example",
                "setupToken: aHR0cHM6Ly9icmlkZ2U|aHR0cHM6Ly9icmlkZ2U",
                "\"clientSecret\":\"s3cr3t-value\"|s3cr3t-value",
                "api_key=k-123|k-123",
                "accessKey = AKIAEXAMPLE|AKIAEXAMPLE",
                "token=opaque-value|opaque-value",
                "?access_token=qq11&x=1|qq11",
                "credentials=alice:pw|alice:pw",
                "sessionId=3F2504E0|3F2504E0",
                "passphrase: correct horse|correct"
            })
    void a_value_named_like_a_secret_is_removed(String line, String secret) {
        String redacted = LogRedactor.redact(line);

        assertThat(redacted).doesNotContain(secret).contains(LogRedactor.REDACTED);
    }

    @Test
    void a_long_opaque_run_with_digits_is_removed() {
        // A SimpleFIN setup token is base64 of a URL: long, mixed, no separators.
        String setupToken =
                "aHR0cHM6Ly9iZXRhLWJyaWRnZS5zaW1wbGVmaW4ub3JnL3NpbXBsZWZpbi9jbGFpbS8xMjM0";

        assertThat(LogRedactor.redact("claiming " + setupToken + " now"))
                .isEqualTo("claiming [redacted] now");
    }

    @Test
    void an_email_address_is_removed() {
        assertThat(LogRedactor.redact("invite for ada.lovelace+home@example.co.uk failed"))
                .isEqualTo("invite for [email] failed");
    }

    @Test
    void postgresqls_key_detail_loses_the_value_it_quotes() {
        String line =
                "ERROR: duplicate key value violates unique constraint \"uq_payees_name\""
                        + " Detail: Key (household_id, name)=(1b2c, Corner Shop) already exists.";

        assertThat(LogRedactor.redact(line))
                .doesNotContain("Corner Shop")
                .contains("Key (household_id, name)=([redacted])");
    }

    @Test
    void fields_that_name_a_person_or_money_lose_their_value() {
        String redacted =
                LogRedactor.redact("row amount=-42.10 payee=\"Corner Shop\" email=x memo=rent");

        assertThat(redacted)
                .doesNotContain("42.10")
                .doesNotContain("Corner Shop")
                .doesNotContain("rent")
                .contains("amount=[redacted]");
    }

    @Test
    void an_amount_after_a_currency_symbol_is_removed() {
        assertThat(LogRedactor.redact("paid $1,234.56 and €12"))
                .isEqualTo("paid [amount] and [amount]");
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "bank sync link done runId=3f2504e0-4f89-11d3-9a0c-0305e82c3301 fetched=12"
                        + " written=3 skipped=9 held=0 rejected=0",
                "request refused code=not-found correlationId=0f9c2d1e4b5a6978a1b2c3d4e5f60718",
                "at com.budgetowl.bank.service.BankSyncWriter.write(BankSyncWriter.java:212)",
                "HandlerMethodArgumentResolverCompositeAndSomethingLonger failed",
                "log purge done retentionDays=14 expired=120 overCap=0 maxRows=200000"
            })
    void an_ordinary_line_is_unchanged(String line) {
        assertThat(LogRedactor.redact(line)).isEqualTo(line);
    }

    @Test
    void a_null_or_empty_line_is_returned_as_it_was() {
        assertThat(LogRedactor.redact(null)).isNull();
        assertThat(LogRedactor.redact("")).isEmpty();
    }

    @Test
    void a_huge_line_is_cut_before_any_pattern_sees_it() {
        String huge = "x".repeat(LogRedactor.MAXIMUM_INPUT * 4);

        assertThat(LogRedactor.redact(huge)).hasSize(LogRedactor.MAXIMUM_INPUT);
    }

    @Test
    void a_hostile_line_finishes_quickly() {
        // Long runs of the characters each pattern repeats over, with no match at the end.
        String hostile =
                "password".repeat(500)
                        + "=".repeat(500)
                        + "a@".repeat(1000)
                        + "https://".repeat(300)
                        + "Key (".repeat(400);
        long started = System.nanoTime();

        LogRedactor.redact(hostile);

        assertThat((System.nanoTime() - started) / 1_000_000).isLessThan(2_000);
    }

    @Test
    void a_cap_ends_in_an_ellipsis_and_never_splits_a_character() {
        assertThat(LogRedactor.cap("abcdef", 4)).isEqualTo("abc…");
        assertThat(LogRedactor.cap("abc", 4)).isEqualTo("abc");
        assertThat(LogRedactor.cap(null, 4)).isNull();
        // An emoji is two chars; the cut falls inside it and moves back.
        assertThat(LogRedactor.cap("ab\uD83D\uDE00cd", 4)).isEqualTo("ab…");
    }
}
