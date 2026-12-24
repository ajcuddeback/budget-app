package com.budgetowl.advice.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

import com.budgetowl.domain.Ids;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;

/** A tip the household hid (V73, money-flow.md "Tips"). */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class DismissedTipTest {

    private static final UUID HOUSEHOLD = UUID.fromString("00000000-0000-0000-0000-0000000000a1");
    private static final UUID MEMBER = UUID.fromString("00000000-0000-0000-0000-0000000000b2");
    private static final UUID ID = UUID.fromString("00000000-0000-0000-0000-0000000000c3");
    private static final Instant AT = Instant.parse("2026-12-24T08:30:00Z");
    private static final String KEY = "CARD_UTILISATION:2026-12";

    @Test
    void it_keeps_the_household_the_tip_who_hid_it_and_when() {
        DismissedTip tip = DismissedTip.of(HOUSEHOLD, KEY, MEMBER, AT);

        assertThat(tip.householdId()).isEqualTo(HOUSEHOLD);
        assertThat(tip.tipKey()).isEqualTo(KEY);
        assertThat(tip.dismissedBy()).isEqualTo(MEMBER);
        assertThat(tip.dismissedAt()).isEqualTo(AT);
    }

    @Test
    void who_hid_it_may_be_unknown() {
        DismissedTip tip = DismissedTip.of(HOUSEHOLD, KEY, null, AT);

        assertThat(tip.dismissedBy()).isNull();
    }

    @Test
    void the_household_the_tip_and_the_time_are_required() {
        assertThatNullPointerException().isThrownBy(() -> DismissedTip.of(null, KEY, MEMBER, AT));
        assertThatNullPointerException()
                .isThrownBy(() -> DismissedTip.of(HOUSEHOLD, null, MEMBER, AT));
        assertThatNullPointerException()
                .isThrownBy(() -> DismissedTip.of(HOUSEHOLD, KEY, MEMBER, null));
    }

    @Test
    void its_text_is_its_id_and_never_the_tip() {
        DismissedTip tip = Ids.withId(DismissedTip.of(HOUSEHOLD, KEY, MEMBER, AT), ID);

        assertThat(tip.id()).isEqualTo(ID);
        assertThat(tip.toString()).isEqualTo("DismissedTip[id=" + ID + "]");
    }
}
