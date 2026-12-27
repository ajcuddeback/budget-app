package com.budgetowl.logs.service.capture;

import static org.assertj.core.api.Assertions.assertThat;

import ch.qos.logback.classic.spi.ThrowableProxy;
import com.budgetowl.logs.domain.LogRedactor;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.orm.jpa.JpaSystemException;

/**
 * The exception summary: copied on the logging thread with nothing redacted, redacted on the
 * writer's, and a database chain keeps no message (docs/features/logs.md rule 2, ADR-0090).
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class ExceptionSummaryTest {

    @Test
    void the_snapshot_only_copies_and_the_render_redacts() {
        IllegalStateException thrown =
                new IllegalStateException("asked https://u:hunter2-pass@bridge.example.org");

        ExceptionSummary.Snapshot snapshot = ExceptionSummary.snapshot(new ThrowableProxy(thrown));

        // On the thread that logged: the raw text, no pattern has run.
        assertThat(snapshot.causes().getFirst().message()).contains("hunter2-pass");
        // On the writer's: redacted.
        assertThat(snapshot.render())
                .startsWith("java.lang.IllegalStateException: asked https://[redacted]@")
                .doesNotContain("hunter2");
    }

    @Test
    void a_long_message_is_cut_at_a_word_before_it_waits_and_after_it_is_redacted() {
        String message = "word ".repeat(400) + "password=hunter2";

        ExceptionSummary.Snapshot snapshot =
                ExceptionSummary.snapshot(new ThrowableProxy(new IllegalStateException(message)));

        assertThat(snapshot.causes().getFirst().message())
                .hasSizeLessThanOrEqualTo(ExceptionSummary.RAW_MESSAGE + 2)
                .doesNotContain("hunter2");
        assertThat(snapshot.render().lines().findFirst().orElseThrow())
                .hasSizeLessThan(ExceptionSummary.MAXIMUM_MESSAGE + 60);
    }

    @Test
    void a_jpa_system_exception_keeps_no_message_at_any_depth() {
        RuntimeException thrown =
                new IllegalStateException(
                        "outer hunter2",
                        new JpaSystemException(new RuntimeException("Key (email)=(ada@x.org)")));

        ExceptionSummary.Snapshot snapshot = ExceptionSummary.snapshot(new ThrowableProxy(thrown));

        assertThat(snapshot.causes()).allSatisfy(cause -> assertThat(cause.message()).isNull());
        assertThat(snapshot.render())
                .contains("java.lang.IllegalStateException")
                .contains("Caused by: org.springframework.orm.jpa.JpaSystemException")
                .doesNotContain("hunter2")
                .doesNotContain("ada@");
    }

    @Test
    void a_lock_failure_keeps_its_constraint_and_class_and_nothing_else() {
        RuntimeException thrown =
                new CannotAcquireLockException(
                        "could not lock; constraint \"uq_users_email\" for ada@example.org");

        String rendered = ExceptionSummary.snapshot(new ThrowableProxy(thrown)).render();

        assertThat(rendered)
                .startsWith(
                        "org.springframework.dao.CannotAcquireLockException: constraint"
                                + " uq_users_email")
                .doesNotContain("ada@")
                .doesNotContain("could not lock");
    }

    @Test
    void a_cause_with_line_breaks_stays_on_one_line() {
        RuntimeException thrown =
                new IllegalArgumentException("bad\n2026-12-27T09:00:00Z ERROR [AUTH] forged line");

        String rendered = ExceptionSummary.snapshot(new ThrowableProxy(thrown)).render();

        assertThat(rendered.lines().filter(line -> line.startsWith("2026"))).isEmpty();
        assertThat(rendered).contains("bad 2026-12-27T09:00:00Z");
    }

    @Test
    void the_chain_is_tested_by_type_whatever_the_names() {
        assertThat(
                        ExceptionSummary.anyLinkIsTheDatabases(
                                new JpaSystemException(new RuntimeException("x"))))
                .isTrue();
        assertThat(
                        ExceptionSummary.anyLinkIsTheDatabases(
                                new RuntimeException(new CannotAcquireLockException("x"))))
                .isTrue();
        assertThat(
                        ExceptionSummary.anyLinkIsTheDatabases(
                                new RuntimeException(
                                        new jakarta.persistence.PersistenceException("x"))))
                .isTrue();
        assertThat(ExceptionSummary.anyLinkIsTheDatabases(new IllegalStateException("x")))
                .isFalse();
        assertThat(LogRedactor.REDACTED).isEqualTo("[redacted]");
    }
}
