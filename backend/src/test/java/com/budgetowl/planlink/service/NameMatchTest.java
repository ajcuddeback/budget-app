package com.budgetowl.planlink.service;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class NameMatchTest {

    @Test
    void aPayeeThatCarriesAllTheWordsOfTheBillMatches() {
        assertThat(NameMatch.matches("SPOTIFY AB", "Spotify")).isTrue();
        assertThat(NameMatch.matches("Netflix.com", "Netflix")).isTrue();
        assertThat(NameMatch.matches("Gym Co", "Gym")).isTrue();
        assertThat(NameMatch.matches("Spotify", "Spotify AB")).isTrue();
    }

    @Test
    void caseAccentsAndPunctuationDoNotMatter() {
        assertThat(NameMatch.matches("CAFÉ  nero!", "cafe Nero")).isTrue();
    }

    @Test
    void aSubstringThatIsNotAWholeWordIsNotAMatch() {
        // The owner's case: a $65 payment to ENT must not look like Entergy.
        assertThat(NameMatch.matches("ENT", "Entergy")).isFalse();
        assertThat(NameMatch.matches("VOLTA", "ENT")).isFalse();
        assertThat(NameMatch.matches("Gymnasium", "Gym")).isFalse();
    }

    @Test
    void aNameOfLessThanThreeCharactersIsNeverAReason() {
        assertThat(NameMatch.matches("Go", "Go")).isFalse();
        assertThat(NameMatch.matches("A B", "A")).isFalse();
    }

    @Test
    void wordsThatOnlyOverlapPartlyDoNotMatch() {
        assertThat(NameMatch.matches("Verizon Wireless", "Verizon Internet")).isFalse();
    }

    @Test
    void nothingMatchesNothing() {
        assertThat(NameMatch.matches(null, "Gym")).isFalse();
        assertThat(NameMatch.matches("Gym", null)).isFalse();
        assertThat(NameMatch.matches("  ", "Gym")).isFalse();
        assertThat(NameMatch.matches("***", "Gym")).isFalse();
    }
}
