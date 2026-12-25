package com.budgetowl.bank.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.budgetowl.bank.domain.ProviderId;
import com.budgetowl.bank.domain.Secret;
import com.budgetowl.bank.domain.SecretContext;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.core.JdbcTemplate;

/** System health's and Admin's key warnings (ADR-0077): a check that cannot tell warns. */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class ConnectionsKeyCheckTest {

    /** 32 zero bytes: a test key, plainly not a secret. */
    private static final String KEY = "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=";

    private final SecretSealer sealer = SecretSealer.fromBase64(KEY, "");
    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);

    @Test
    void stored_rows_that_cannot_be_read_are_reported_not_passed_over() {
        when(jdbc.queryForList(anyString(), eq(String.class)))
                .thenThrow(new DataAccessResourceFailureException("down"));

        assertThat(check(false).warnings()).containsExactly(ConnectionsKeyCheck.STORED_UNREADABLE);
    }

    @Test
    void rows_the_key_opens_give_no_warning() throws Exception {
        String opened =
                sealer.seal(
                                Secret.of("x"),
                                new SecretContext(
                                        ProviderId.SIMPLEFIN, UUID.randomUUID(), UUID.randomUUID()))
                        .keyId();
        when(jdbc.queryForList(anyString(), eq(String.class))).thenReturn(List.of(opened));

        assertThat(check(false).warnings()).isEmpty();
    }

    @Test
    void a_row_the_key_does_not_open_and_an_unused_file_are_both_listed() {
        when(jdbc.queryForList(anyString(), eq(String.class)))
                .thenReturn(List.of("0123456789abcdef"));

        assertThat(check(true).warnings())
                .containsExactly(
                        ConnectionsKeyCheck.STORED_UNREADABLE, ConnectionsKeyCheck.FILE_UNUSED);
    }

    private ConnectionsKeyCheck check(boolean fileUnused) {
        return new ConnectionsKeyCheck(sealer, new ConnectionsKeyNotes(fileUnused), jdbc);
    }
}
