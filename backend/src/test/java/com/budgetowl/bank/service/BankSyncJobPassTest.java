package com.budgetowl.bank.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.budgetowl.common.jobs.JobResult;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;

/** How one pass of the bank sync schedule reads on System health (ADR-0070). */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class BankSyncJobPassTest {

    @Test
    void a_server_without_a_connections_key_reads_as_off() {
        assertThat(new BankSyncJob.Pass(false, 0, 0).result()).isEqualTo(JobResult.SKIPPED);
    }

    @Test
    void a_pass_with_nothing_due_or_everything_synced_succeeded() {
        assertThat(new BankSyncJob.Pass(true, 0, 0).result()).isEqualTo(JobResult.SUCCEEDED);
        assertThat(new BankSyncJob.Pass(true, 3, 0).result()).isEqualTo(JobResult.SUCCEEDED);
    }

    @Test
    void some_connections_failing_is_partly_failed_and_all_of_them_is_failed() {
        assertThat(new BankSyncJob.Pass(true, 2, 1).result()).isEqualTo(JobResult.PARTLY_FAILED);
        assertThat(new BankSyncJob.Pass(true, 0, 2).result()).isEqualTo(JobResult.FAILED);
    }

    @Test
    void registers_under_a_stable_key_at_the_schedules_interval() {
        assertThat(BankSyncJob.JOB_KEY).isEqualTo("BANK_SYNC");
        assertThat(BankSyncJob.EVERY).hasMinutes(10);
    }
}
