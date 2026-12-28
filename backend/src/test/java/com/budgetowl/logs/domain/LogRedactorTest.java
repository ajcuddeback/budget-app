package com.budgetowl.logs.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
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

        // The whole Detail goes: the Key rule is the fallback for a line without the label.
        assertThat(LogRedactor.redact(line))
                .doesNotContain("Corner Shop")
                .contains("uq_payees_name")
                .contains("Detail: [redacted]");
        assertThat(LogRedactor.redact("Key (household_id, name)=(1b2c, Corner Shop) exists"))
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

    @ParameterizedTest
    @ValueSource(
            strings = {
                // What PostgreSQL quotes when a constraint refuses a row (gotchas.md).
                "ERROR: violates check constraint \"ck_users_password_hash_encoded\"  Detail:"
                        + " Failing row contains (0b5e, Ada Lovelace, -45.0000, Walmart)",
                "Failing row contains (0b5e, Ada Lovelace, -45.0000, Walmart).",
                "DETAIL: Failing row contains (Ada Lovelace, Walmart)",
                // JSON, as an HTTP error body or a record's JSON.
                "{\"amount\":\"1234.56\",\"payee\":\"Walmart\",\"name\":\"Ada Lovelace\"}",
                // JSON inside a string, as a wrapped error body quotes it.
                "body={\\\"payee\\\":\\\"Walmart\\\",\\\"name\\\":\\\"Ada Lovelace\\\"}",
                // camelCase and compound keys, as a record's toString writes them.
                "Txn[id=1, amountMinor=123456, payeeName=Walmart, accountName=Ada Lovelace]",
                "firstName=Ada lastName=Lovelace",
                "name=Ada Lovelace",
                "accountNumber=12345678 routingNumber=021000021 lastFour=6789",
                "iban=GB82WEST12345698765432",
                "pin=1234 otp=987654",
            })
    void a_row_a_person_or_money_in_any_shape_is_removed(String line) {
        String redacted = LogRedactor.redact(line);

        assertThat(redacted)
                .doesNotContain("Lovelace")
                .doesNotContain("Walmart")
                .doesNotContain("1234.56")
                .doesNotContain("123456")
                .doesNotContain("45.0000")
                .doesNotContain("12345678")
                .doesNotContain("6789")
                .doesNotContain("GB82")
                .doesNotContain("987654")
                .doesNotContain("pin=1234");
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "{\"password\":\"correct horse example staple\"}",
                "password = 'correct horse example staple'",
                "{\\\"password\\\":\\\"correct horse example staple\\\"}",
                "newPassword=correct horse example staple",
                "setupTokenHash: correct horse example staple",
                "code_verifier=correct horse example staple",
            })
    void a_secret_with_spaces_or_in_escaped_json_is_removed_whole(String line) {
        assertThat(LogRedactor.redact(line))
                .contains(LogRedactor.REDACTED)
                .doesNotContain("horse")
                .doesNotContain("staple");
    }

    @ParameterizedTest
    @ValueSource(strings = {"USD 12.34", "45.00 €", "€45.00", "spent $1,204.50 on"})
    void an_amount_with_a_currency_on_either_side_is_removed(String line) {
        assertThat(LogRedactor.redact(line))
                .contains("[amount]")
                .doesNotContainPattern("\\d\\.\\d");
    }

    @Test
    void the_lines_budget_owl_writes_itself_survive_the_new_rules() {
        String[] lines = {
            "request refused code=not-found correlationId=0f9c2d1e-aaaa-bbbb-cccc-111122223333",
            "log level changed byUserId=0f9c2d1e-aaaa-bbbb-cccc-111122223333 area=DEBT level=DEBUG"
                    + " expiresAt=null",
            "bank sync link done runId=0f9c2d1e-aaaa-bbbb-cccc-111122223333 fetched=12 written=10"
                    + " skipped=2 held=0 rejected=0",
            "log purge done retentionDays=14 expired=10 overCap=0 maxRows=200000",
            // The audit trail's token lines (AuthTokenService): a token's row id, not the token.
            "bearer token issued userId=0f9c2d1e-aaaa-bbbb-cccc-111122223333"
                    + " tokenId=3f2504e0-4f89-11d3-9a0c-0305e82c3301 ip=127.0.0.1",
            "bearer token revoked userId=0f9c2d1e-aaaa-bbbb-cccc-111122223333"
                    + " tokenId=3f2504e0-4f89-11d3-9a0c-0305e82c3301 transport=BEARER",
            "device revoked userId=0f9c2d1e-aaaa-bbbb-cccc-111122223333 kind=BEARER",
        };
        for (String line : lines) {
            assertThat(LogRedactor.redact(line)).isEqualTo(line);
        }
    }

    @Test
    void a_cut_before_redacting_goes_back_to_a_word_and_keeps_no_half_token() {
        assertThat(LogRedactor.cutBeforeRedacting("short", 10)).isEqualTo("short");
        assertThat(LogRedactor.cutBeforeRedacting("one two https://u:secret@h", 15))
                .isEqualTo("one two …");
        assertThat(LogRedactor.cutBeforeRedacting("x".repeat(50), 10))
                .isEqualTo(LogRedactor.REDACTED);
    }

    @Test
    void a_null_or_empty_line_is_returned_as_it_was() {
        assertThat(LogRedactor.redact(null)).isNull();
        assertThat(LogRedactor.redact("")).isEmpty();
    }

    @Test
    void a_huge_line_is_cut_before_any_pattern_sees_it() {
        String huge = "word ".repeat(LogRedactor.MAXIMUM_INPUT);

        assertThat(LogRedactor.redact(huge))
                .hasSizeLessThanOrEqualTo(LogRedactor.MAXIMUM_INPUT + 2);
        // One unbroken token that long is kept as nothing: no rule saw where it ended.
        assertThat(LogRedactor.redact("x".repeat(LogRedactor.MAXIMUM_INPUT * 4)))
                .isEqualTo(LogRedactor.REDACTED);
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

    // ------------------------------------------------- the security review's holes (ADR-0090)

    /** Each line, and the part of it that must not survive. */
    static Stream<Arguments> reviewedLeaks() {
        return Stream.of(
                Arguments.of(
                        "Field error in object 'registerRequest' on field 'password':"
                                + " rejected value [correct horse battery staple]",
                        "horse"),
                Arguments.of(
                        "Field error in object 'req' on field 'lastFour': rejected value [9876]",
                        "9876"),
                Arguments.of("IBAN DE89370400440532013000", "DE89370400440532013000"),
                Arguments.of("IBAN DE89 3704 0044 0532 0130 00", "3704 0044"),
                Arguments.of("acct 123456789012 routing 021000021", "123456789012"),
                Arguments.of("acct 123456789012 routing 021000021", "021000021"),
                Arguments.of("pass=hunter2", "hunter2"),
                Arguments.of("db_pass: hunter2", "hunter2"),
                Arguments.of("pwd=hunter2", "hunter2"),
                Arguments.of("newPwd='hunter2'", "hunter2"),
                Arguments.of("mobile token bo_mt_3f9a8b7c6d5e4f3a2b1c0d9e8f7a6b5c", "3f9a8b7c"),
                Arguments.of("token bo_0123456789abcdef", "0123456789abcdef"),
                Arguments.of("binding parameter (1:VARCHAR) <- [hunter2hunter2]", "hunter2"),
                Arguments.of("binding parameter [1] as [VARCHAR] - [hunter2hunter2]", "hunter2"),
                Arguments.of("rejected value [a]b] with a bracket", "a]b"),
                // The reviewer's other probes that a rule can catch.
                Arguments.of("header cookie -> BUDGETOWL_SESSION=YmFkYmFkYmFk", "YmFkYmFkYmFk"),
                Arguments.of("BUDGETOWL_SESSION=8f1c2a3b-4d5e-6f70-8192-a3b4c5d6e7f8", "8f1c2a3b"),
                Arguments.of(
                        "remember-me=YWRhQGV4YW1wbGUuY29tOjE3MDAwMDAwMDA6U0hBMjU2OmFiY2RlZg",
                        "YWRhQGV4"),
                Arguments.of(
                        "access url https://user123:pass%20with space@bridge.simplefin.org/x",
                        "pass%20with"),
                Arguments.of("Invalid header value Basic%20dXNlcjpwYXNzd29yZA%3D%3D", "dXNlcjpw"),
                Arguments.of("card 4111 1111 1111 1111 declined", "1111 1111"),
                Arguments.of("card 4111-1111-1111-1111 declined", "1111-1111"),
                Arguments.of(
                        "insert into users (email, password_hash) values ('ada@example.com',"
                                + " '$2a$12$abcdefghijABCDEFGHIJ0123456789abcdefghijABCDEFGHIJ012')",
                        "abcdefghijABCDEFGHIJ"));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("reviewedLeaks")
    void each_hole_the_review_found_is_closed(String line, String secret) {
        String redacted = LogRedactor.redact(line);

        assertThat(redacted).contains(LogRedactor.REDACTED).doesNotContain(secret);
    }

    @Test
    void a_rejected_value_and_a_bound_parameter_keep_the_words_around_them() {
        assertThat(LogRedactor.redact("rejected value [ada]; codes [x.email]"))
                .isEqualTo("rejected value [redacted]; codes [x.email]");
        assertThat(LogRedactor.redact("on field 'email': rejected value [ada]; codes [x.email]"))
                .isEqualTo("on field 'email': [redacted]; codes [x.email]");
        assertThat(LogRedactor.redact("binding parameter (1:VARCHAR) <- [hunter2hunter2]"))
                .isEqualTo("binding parameter (1:VARCHAR) <- [redacted]");
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "runId=00000000-0000-0000-0000-0000000000a1 rows=12 written=3",
                "householdId=12345678-1234-1234-1234-123456789012 count=1234567",
                "request refused code=not-found correlationId=0f9c2d1e4b5a6978a1b2c3d4e5f60718",
                "at com.budgetowl.logs.web.LogController.export(LogController.java:1234)",
                "took 1234567ns at 2026-12-27T09:00:00.123456789Z on port 8080",
                "http://localhost:8080/api started on thread http-nio-8080-exec-12",
                "jdbc:postgresql://db:5432/budgetowl ready",
                "compass bypass passed=12 spin=3",
            })
    void ordinary_ids_counts_and_short_numbers_survive(String line) {
        assertThat(LogRedactor.redact(line)).isEqualTo(line);
    }

    /**
     * The reviewer measured 50 to 120 ms on 8,000 characters of {@code a.a.a.…}. Every hostile
     * shape here is one line of about 8,000 characters (the most a pattern ever sees), and each
     * must redact in under 20 ms once warm: the best of several runs, so a busy machine's pause is
     * not counted against the redactor.
     */
    @ParameterizedTest(name = "{0}")
    @CsvSource(
            delimiter = '|',
            value = {
                "a.a.a.|a.a.a.a.a.a.a.a.a.a.a.a.a.a.a.a.a.a.a.a.a.|190",
                "tokens|token=x|1100",
                "token spaces|'token= '|1100",
                "names|'aname=b '|1000",
                "words|'a '|4000",
                "dots|.|7990",
                "dashes|-|7990",
                "letters|a|7990",
                "ab1|ab1|2660",
                "a@|a@|3990",
                "schemes|a://|1990",
                "jwts|eyJaaaa.|990",
                "dollars|$1,|2600",
                "digits|1,|3990",
                "colons|a:|4000",
                "quoted keys|\"a\":|2000",
                "rejected|rejected value [|500",
                "arrows|<- [|2000",
                "ibans|'AB12 '|1600",
                "cards|'1234 '|1600",
                "basic|'Basic '|1300",
                "key details|Key (|1600",
                "user-info|https://a:b|700",
            })
    void eight_thousand_hostile_characters_redact_in_under_20_ms(
            String shape, String piece, int times) {
        String hostile = piece.repeat(times);
        for (int warm = 0; warm < 20; warm++) {
            LogRedactor.redact(hostile);
        }
        long best = Long.MAX_VALUE;
        for (int run = 0; run < 7; run++) {
            long started = System.nanoTime();
            LogRedactor.redact(hostile);
            best = Math.min(best, System.nanoTime() - started);
        }

        assertThat(hostile.length()).isBetween(7_000, LogRedactor.MAXIMUM_INPUT + 200);
        assertThat(best / 1_000_000.0).as(shape).isLessThan(20.0);
    }

    @Test
    void a_long_word_before_a_separator_is_still_read_by_its_end() {
        assertThat(LogRedactor.redact("x".repeat(200) + "password=hunter2"))
                .doesNotContain("hunter2");
    }

    @Test
    void only_a_row_id_with_a_uuid_value_is_kept_never_a_session_or_a_token_itself() {
        String uuid = "3f2504e0-4f89-11d3-9a0c-0305e82c3301";

        assertThat(LogRedactor.redact("tokenId=" + uuid)).isEqualTo("tokenId=" + uuid);
        assertThat(LogRedactor.redact("sessionId=" + uuid)).doesNotContain(uuid);
        assertThat(LogRedactor.redact("BUDGETOWL_SESSION=" + uuid)).doesNotContain(uuid);
        assertThat(LogRedactor.redact("tokenId=abc123secretvalue")).doesNotContain("abc123");
        assertThat(LogRedactor.redact("tokenId=" + uuid + "extra")).doesNotContain(uuid);
        assertThat(LogRedactor.redact("token=" + uuid)).doesNotContain(uuid);
    }

    @Test
    void the_word_after_bearer_is_kept_unless_it_looks_like_a_credential() {
        assertThat(LogRedactor.redact("bearer token issued")).isEqualTo("bearer token issued");
        assertThat(LogRedactor.redact("Bearer Zm9vYmFyYmF6cXV4cXV1eHF1dXo"))
                .isEqualTo("Bearer [redacted]");
        assertThat(LogRedactor.redact("Bearer abcdefghijklmnopqrstuvwxyz"))
                .isEqualTo("Bearer [redacted]");
    }
}
