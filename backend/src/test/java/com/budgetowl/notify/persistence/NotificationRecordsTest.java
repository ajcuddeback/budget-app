package com.budgetowl.notify.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import com.budgetowl.notify.domain.NotificationEvent;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * How the ledger reads what the database answered (ADR-0074 decision 6). The statements themselves,
 * and the race they settle, are proven against PostgreSQL in {@code NotificationJobIT}.
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class NotificationRecordsTest {

    private static final UUID HOUSEHOLD = UUID.fromString("00000000-0000-0000-0000-0000000000a1");
    private static final UUID USER = UUID.fromString("00000000-0000-0000-0000-0000000000b2");
    private static final Instant NOW = Instant.parse("2026-12-24T09:00:00Z");

    /** A database that changes this many rows for any statement. */
    private static final class ChangingRows extends JdbcTemplate {
        private final int rows;

        ChangingRows(int rows) {
            this.rows = rows;
        }

        @Override
        public int update(String sql, Object... args) {
            return rows;
        }
    }

    @Test
    void the_caller_whose_insert_added_the_row_wins_a_new_claim() {
        NotificationRecords records = new NotificationRecords(new ChangingRows(1));

        assertThat(records.claimNew(HOUSEHOLD, USER, NotificationEvent.BILL_DUE, "bill:1", NOW))
                .isTrue();
    }

    @Test
    void a_new_claim_that_met_an_existing_row_is_lost() {
        NotificationRecords records = new NotificationRecords(new ChangingRows(0));

        assertThat(records.claimNew(HOUSEHOLD, USER, NotificationEvent.BILL_DUE, "bill:1", NOW))
                .isFalse();
    }

    @Test
    void the_caller_whose_update_moved_the_row_wins_a_retry() {
        NotificationRecords records = new NotificationRecords(new ChangingRows(1));

        assertThat(records.claimRetry(HOUSEHOLD, USER, "bill:1", 3, NOW)).isTrue();
    }

    @Test
    void a_retry_that_moved_nothing_is_lost() {
        NotificationRecords records = new NotificationRecords(new ChangingRows(0));

        assertThat(records.claimRetry(HOUSEHOLD, USER, "bill:1", 3, NOW)).isFalse();
    }

    @Test
    void a_purge_says_how_many_claims_it_forgot() {
        NotificationRecords records = new NotificationRecords(new ChangingRows(4));

        assertThat(records.purgeBefore(NOW)).isEqualTo(4);
    }

    @Test
    void no_alert_keys_need_no_query_and_have_no_statuses() {
        NotificationRecords records = new NotificationRecords(new JdbcTemplate());

        assertThat(records.statuses(HOUSEHOLD, USER, List.of())).isEmpty();
    }
}
