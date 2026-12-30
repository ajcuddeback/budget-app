package com.budgetowl.imports.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;

/**
 * How a statement line is recognised as a card payment (docs/features/file-import.md rule 13, #65).
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class CardPaymentTextTest {

    // ------------------------------------------------------------------------------ last four

    @Test
    void last_four_is_found_as_a_word_of_its_own() {
        String text = CardPaymentText.words("PAYMENT TO CARD 1234", null);

        assertThat(CardPaymentText.containsLastFour(text, "1234")).isTrue();
    }

    @Test
    void last_four_is_not_found_inside_a_longer_number() {
        assertThat(
                        CardPaymentText.containsLastFour(
                                CardPaymentText.words("REF 991234", null), "1234"))
                .isFalse();
        assertThat(
                        CardPaymentText.containsLastFour(
                                CardPaymentText.words("REF 12345", null), "1234"))
                .isFalse();
        assertThat(
                        CardPaymentText.containsLastFour(
                                CardPaymentText.words("ACCT 4000123412341234", null), "1234"))
                .isFalse();
    }

    @Test
    void last_four_is_not_found_glued_to_letters() {
        assertThat(
                        CardPaymentText.containsLastFour(
                                CardPaymentText.words("REF A1234B", null), "1234"))
                .isFalse();
    }

    @Test
    void last_four_survives_punctuation_around_it() {
        assertThat(
                        CardPaymentText.containsLastFour(
                                CardPaymentText.words("CARD (1234), thanks", null), "1234"))
                .isTrue();
        assertThat(
                        CardPaymentText.containsLastFour(
                                CardPaymentText.words("x-1234-y", null), "1234"))
                .isTrue();
    }

    @Test
    void last_four_is_read_from_the_note_too_and_a_missing_one_is_never_found() {
        String text = CardPaymentText.words("TRANSFER", "to card 1234");

        assertThat(CardPaymentText.containsLastFour(text, "1234")).isTrue();
        assertThat(CardPaymentText.containsLastFour(text, null)).isFalse();
        assertThat(CardPaymentText.containsLastFour(text, "12")).isFalse();
    }

    // ------------------------------------------------------------------------- phrases, issuers

    @Test
    void a_phrase_is_recognised_whatever_its_case_and_punctuation() {
        assertThat(CardPaymentText.hasPhrase(CardPaymentText.words("citi epayment", null)))
                .isTrue();
        assertThat(CardPaymentText.hasPhrase(CardPaymentText.words("CARD-PMT 9981", null)))
                .isTrue();
        assertThat(CardPaymentText.hasPhrase(CardPaymentText.words("Payment, Thank You", null)))
                .isTrue();
        assertThat(CardPaymentText.hasPhrase(CardPaymentText.words("GROCERY STORE", null)))
                .isFalse();
    }

    @Test
    void a_phrase_is_not_found_inside_a_longer_word() {
        assertThat(CardPaymentText.hasPhrase(CardPaymentText.words("SUPERAUTOPAYMENTS", null)))
                .isFalse();
    }

    @Test
    void the_issuers_a_line_names_are_found_by_whole_word() {
        assertThat(CardPaymentText.issuersIn(CardPaymentText.words("AMEX EPAYMENT", null)))
                .containsExactly(List.of("AMEX", "AMERICAN EXPRESS"));
        assertThat(CardPaymentText.issuersIn(CardPaymentText.words("CAPITAL ONE AUTOPAY", null)))
                .containsExactly(List.of("CAPITAL ONE"));
        assertThat(CardPaymentText.issuersIn(CardPaymentText.words("CHASEBANK AUTOPAY", null)))
                .as("not inside a longer word")
                .isEmpty();
    }

    @Test
    void a_card_named_one_way_is_found_by_a_line_that_says_it_the_other() {
        List<String> amex = List.of("AMEX", "AMERICAN EXPRESS");

        assertThat(CardPaymentText.nameIs("American Express Gold", amex)).isTrue();
        assertThat(CardPaymentText.nameIs("My Amex", amex)).isTrue();
        assertThat(CardPaymentText.nameIs("Visa", amex)).isFalse();
    }

    // --------------------------------------------------------------------------- normalisation

    @Test
    void a_pattern_drops_long_digit_runs_and_punctuation_and_is_upper_case() {
        assertThat(CardPaymentText.normalise("Citi Epayment 1234567890 - ACH"))
                .isEqualTo("CITI EPAYMENT ACH");
        assertThat(CardPaymentText.normalise("BARCLAYCARD CREDIT CRD AUTOPAY 240131 5678"))
                .as("a run of six is a date or reference; a run of four stays")
                .isEqualTo("BARCLAYCARD CREDIT CRD AUTOPAY 5678");
        assertThat(CardPaymentText.normalise("  Card   Pmt  ")).isEqualTo("CARD PMT");
    }

    @Test
    void a_pattern_is_the_same_for_the_same_payee_on_another_day() {
        assertThat(CardPaymentText.normalise("CITI EPAYMENT 080126 REF 88123"))
                .isEqualTo(CardPaymentText.normalise("citi epayment 090126 ref 99321"));
    }

    @Test
    void a_line_with_nothing_left_has_no_pattern() {
        assertThat(CardPaymentText.normalise(null)).isNull();
        assertThat(CardPaymentText.normalise("  ")).isNull();
        assertThat(CardPaymentText.normalise("1234567890 --- 99999")).isNull();
    }

    @Test
    void a_pattern_is_never_longer_than_the_column_allows() {
        String key = CardPaymentText.normalise("ABCDEFGHIJ ".repeat(40));

        assertThat(key.length()).isLessThanOrEqualTo(CardPaymentText.PATTERN_LIMIT);
        assertThat(key).doesNotEndWith(" ");
    }
}
