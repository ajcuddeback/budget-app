package com.budgetowl.bank.domain;

import static org.assertj.core.api.Assertions.assertThat;

import com.budgetowl.domain.Ids;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class PendingMatchTest {

    private static final UUID HOUSEHOLD = UUID.fromString("00000000-0000-0000-0000-00000000000a");
    private static final UUID LINK = UUID.fromString("00000000-0000-0000-0000-00000000000b");
    private static final UUID RESEMBLES = UUID.fromString("00000000-0000-0000-0000-00000000000c");
    private static final UUID WRITTEN = UUID.fromString("00000000-0000-0000-0000-00000000000d");
    private static final UUID MATCH = UUID.fromString("00000000-0000-0000-0000-00000000000e");
    private static final LocalDate MARCH_10 = LocalDate.of(2026, 3, 10);

    private static PendingMatch aHeldRow() {
        return PendingMatch.hold(
                HOUSEHOLD,
                LINK,
                "txn-hash",
                "TXN-1",
                MARCH_10,
                new BigDecimal("-42.5000"),
                "Corner Grocer",
                "weekly shop",
                RESEMBLES);
    }

    @Test
    void aHeldRowKeepsTheBanksRowAndWhatItResembles() {
        PendingMatch match = aHeldRow();

        assertThat(match.householdId()).isEqualTo(HOUSEHOLD);
        assertThat(match.linkId()).isEqualTo(LINK);
        assertThat(match.providerTxnHash()).isEqualTo("txn-hash");
        assertThat(match.externalId()).isEqualTo("TXN-1");
        assertThat(match.date()).isEqualTo(MARCH_10);
        assertThat(match.amount()).isEqualByComparingTo("-42.50");
        assertThat(match.payee()).isEqualTo("Corner Grocer");
        assertThat(match.note()).isEqualTo("weekly shop");
        assertThat(match.resemblesTransactionId()).isEqualTo(RESEMBLES);
    }

    @Test
    void aHeldRowIsNotAboutAWrittenRow() {
        assertThat(aHeldRow().writtenTransactionId()).isEmpty();
    }

    @Test
    void theReverseQuestionNamesTheRowAlreadyInTheLedger() {
        PendingMatch match = aHeldRow();

        PendingMatch reverse = match.aboutWrittenRow(WRITTEN);

        assertThat(reverse).isSameAs(match);
        assertThat(reverse.writtenTransactionId()).contains(WRITTEN);
        assertThat(reverse.resemblesTransactionId()).isEqualTo(RESEMBLES);
    }

    @Test
    void aSavedMatchReportsItsIdAndCreation() {
        Instant noon = Instant.parse("2026-03-10T12:00:00Z");

        PendingMatch match = Ids.withInstant(Ids.withId(aHeldRow(), MATCH), "createdAt", noon);

        assertThat(match.id()).isEqualTo(MATCH);
        assertThat(match.createdAt()).isEqualTo(noon);
    }

    @Test
    void toStringShowsTheIdAndNeverTheBanksText() {
        assertThat(Ids.withId(aHeldRow(), MATCH)).hasToString("PendingMatch[id=" + MATCH + "]");
    }
}
