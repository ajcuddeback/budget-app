package com.budgetowl.tag.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.util.ReflectionTestUtils;

/** A tag's name rules (#96), held by the entity for any caller that skips the controller. */
class TagTest {

    @Test
    void aNameIsTrimmedAndKeepsItsCase() {
        assertThat(Tag.normalise("  Vacation 2027 ")).isEqualTo("Vacation 2027");
    }

    @Test
    void fortyCharactersIsTheLongestName() {
        String forty = "a".repeat(Tag.NAME_MAX_LENGTH);

        assertThat(Tag.normalise(forty)).isEqualTo(forty);
        assertThatIllegalArgumentException().isThrownBy(() -> Tag.normalise(forty + "a"));
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", "   ", "food,fun", "line\nbreak", "tab\there"})
    void aNameThatIsEmptyHasACommaOrAControlCharacterIsRefused(String typed) {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> Tag.normalise(typed))
                .withMessageContaining("no comma");
    }

    @Test
    void renamingNormalisesAndARefusedNameLeavesTheOldOne() {
        Tag tag = tag();

        tag.rename("  Holiday ");
        assertThat(tag.name()).isEqualTo("Holiday");

        assertThatIllegalArgumentException().isThrownBy(() -> tag.rename("a,b"));
        assertThat(tag.name()).isEqualTo("Holiday");
    }

    @Test
    void itAnswersWithItsIdAndHousehold() {
        UUID id = UUID.randomUUID();
        UUID household = UUID.randomUUID();
        Tag tag = tag();
        ReflectionTestUtils.setField(tag, "id", id);
        ReflectionTestUtils.setField(tag, "householdId", household);

        assertThat(tag.id()).isEqualTo(id);
        assertThat(tag.householdId()).isEqualTo(household);
    }

    /** Tags are inserted by TagRepository's own statement; Hibernate builds them on read. */
    static Tag tag() {
        return new Tag();
    }
}
