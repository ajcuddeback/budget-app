package com.budgetowl.instance.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.budgetowl.common.jobs.JobResult;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;

/** How one wake of the investment price check reads on System health (ADR-0070, ADR-0071). */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class SecurityPriceRefreshPassTest {

    @Test
    void switched_off_or_without_a_key_reads_as_off() {
        assertThat(new SecurityPriceService.Refresh(false, 0, 0).result())
                .isEqualTo(JobResult.SKIPPED);
    }

    @Test
    void a_wake_with_nothing_due_or_everything_stored_succeeded() {
        assertThat(new SecurityPriceService.Refresh(true, 0, 0).result())
                .isEqualTo(JobResult.SUCCEEDED);
        assertThat(new SecurityPriceService.Refresh(true, 4, 0).result())
                .isEqualTo(JobResult.SUCCEEDED);
    }

    @Test
    void some_tickers_failing_is_partly_failed_and_all_of_them_is_failed() {
        assertThat(new SecurityPriceService.Refresh(true, 2, 1).result())
                .isEqualTo(JobResult.PARTLY_FAILED);
        assertThat(new SecurityPriceService.Refresh(true, 0, 3).result())
                .isEqualTo(JobResult.FAILED);
    }

    @Test
    void registers_under_a_stable_key() {
        assertThat(SecurityPriceService.JOB_KEY).isEqualTo("INVESTMENT_PRICES");
    }
}
