package com.budgetowl.advice.domain;

import static org.assertj.core.api.Assertions.assertThat;

import com.budgetowl.advice.domain.OverByAttribution.EntryGroup;
import com.budgetowl.advice.domain.OverByAttribution.Piece;
import com.budgetowl.advice.domain.OverByAttribution.Shares;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * Over by follows the account each charge was paid from (docs/features/money-flow.md, "Over by";
 * the owner's decision 2), taking the latest charges past the plan first.
 */
class OverByAttributionTest {

    private static final UUID CHECKING = UUID.fromString("00000000-0000-0000-0000-00000000000c");
    private static final UUID AMEX = UUID.fromString("00000000-0000-0000-0000-00000000000a");
    private static final UUID GROCERIES = UUID.fromString("00000000-0000-0000-0000-0000000000e1");

    private static Piece piece(UUID account, String date, String amount) {
        return new Piece(account, LocalDate.parse(date), new BigDecimal(amount));
    }

    @Test
    void the_latest_charges_cover_the_amount_and_are_summed_by_account() {
        Shares shares =
                OverByAttribution.attribute(
                        new BigDecimal("230"),
                        List.of(
                                piece(AMEX, "2026-12-02", "500"),
                                piece(CHECKING, "2026-12-20", "140"),
                                piece(AMEX, "2026-12-18", "90"),
                                piece(CHECKING, "2026-12-10", "60")));

        assertThat(shares.byAccount())
                .containsExactly(
                        Map.entry(CHECKING, new BigDecimal("140")),
                        Map.entry(AMEX, new BigDecimal("90")));
        assertThat(shares.notFromAnAccount()).isEqualByComparingTo("0");
    }

    @Test
    void a_charge_is_split_where_the_amount_runs_out() {
        Shares shares =
                OverByAttribution.attribute(
                        new BigDecimal("100"),
                        List.of(
                                piece(CHECKING, "2026-12-20", "40"),
                                piece(AMEX, "2026-12-19", "90")));

        assertThat(shares.byAccount())
                .containsExactly(
                        Map.entry(AMEX, new BigDecimal("60")),
                        Map.entry(CHECKING, new BigDecimal("40")));
    }

    @Test
    void more_than_the_pieces_hold_takes_all_of_them_and_nothing_more() {
        Shares shares =
                OverByAttribution.attribute(
                        new BigDecimal("1000"), List.of(piece(CHECKING, "2026-12-20", "40")));

        assertThat(shares.byAccount()).containsExactly(Map.entry(CHECKING, new BigDecimal("40")));
    }

    @Test
    void nothing_over_names_no_account() {
        Shares shares =
                OverByAttribution.attribute(
                        BigDecimal.ZERO, List.of(piece(CHECKING, "2026-12-20", "40")));

        assertThat(shares.byAccount()).isEmpty();
    }

    @Test
    void an_envelope_entry_with_no_transaction_is_spending_without_an_account() {
        Shares shares =
                OverByAttribution.attribute(
                        new BigDecimal("50"), List.of(piece(null, "2026-12-20", "50")));

        assertThat(shares.byAccount()).isEmpty();
        assertThat(shares.notFromAnAccount()).isEqualByComparingTo("50");
    }

    @Test
    void an_envelopes_part_past_its_allocation_is_its_latest_entries() {
        List<Piece> pieces =
                OverByAttribution.envelopePieces(
                        Map.of(GROCERIES, new BigDecimal("70")),
                        List.of(
                                new EntryGroup(
                                        GROCERIES,
                                        CHECKING,
                                        LocalDate.parse("2026-12-01"),
                                        new BigDecimal("400")),
                                new EntryGroup(
                                        GROCERIES,
                                        AMEX,
                                        LocalDate.parse("2026-12-15"),
                                        new BigDecimal("50")),
                                new EntryGroup(
                                        GROCERIES,
                                        CHECKING,
                                        LocalDate.parse("2026-12-10"),
                                        new BigDecimal("30"))));

        assertThat(pieces)
                .containsExactly(
                        piece(AMEX, "2026-12-15", "50"), piece(CHECKING, "2026-12-10", "20"));
    }

    @Test
    void an_envelope_with_no_entries_gives_no_pieces() {
        assertThat(
                        OverByAttribution.envelopePieces(
                                Map.of(GROCERIES, new BigDecimal("70")), List.of()))
                .isEmpty();
    }
}
