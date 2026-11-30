package com.budgetowl.api;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** {@code GET /api/release-notes}: the public changelog, for signed-in members only. */
class ReleaseNotesIT extends ApiTestBase {

    @Test
    void refusesACallerWithoutASession() {
        assertThat(anonymous().get("/api/release-notes").status()).isEqualTo(401);
    }

    @Test
    void aViewerReadsItNewestFirst() {
        Household household = seedHousehold();

        ApiResponse response = household.viewer().get("/api/release-notes");

        assertThat(response.status()).isEqualTo(200);
        assertThat(response.body())
                .startsWith("{\"releases\":[{\"version\":\"0.2.0\",\"date\":\"2026-11-28\"")
                .contains("{\"version\":\"0.1.0\"")
                .contains(
                        "Debts have a type: credit card, car loan, mortgage and more. See the guide.")
                .doesNotContain("Unreleased")
                .doesNotContain("Not out yet")
                .doesNotContain("Upgrade the server")
                .doesNotContain("**");
    }
}
