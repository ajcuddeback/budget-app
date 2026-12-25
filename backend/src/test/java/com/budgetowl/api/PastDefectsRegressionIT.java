package com.budgetowl.api;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/**
 * Regressions for past defects that have no better home: each test names the behaviour, and its
 * comment names the defect it keeps from coming back (docs/domain/legacy-app.md, "What it got
 * wrong", and docs/memory/gotchas.md). Defects that belong to one area are tested in that area's
 * class instead.
 */
class PastDefectsRegressionIT extends ApiTestBase {

    @Test
    void answersABodyItCannotParseWithAProblemThatHoldsNoneOfTheParsersWords() {
        // Legacy defect 9: raw errors reached the client. A Jackson message names our classes, the
        // offending token and its line and column.
        Household household = seedHousehold();

        ApiResponse response =
                household
                        .owner()
                        .post(
                                "/api/accounts",
                                "{\"name\":{\"nested\":\"SENTINEL-TOKEN\"},\"type\":\"CHECKING\","
                                        + "\"currency\":\"GBP\",\"openingBalance\":\"1.00\"}");

        assertThat(response.status()).isEqualTo(400);
        assertThat(response.stringField("code")).isEqualTo("malformed-request");
        assertThat(response.stringField("correlationId")).isNotBlank();
        assertThat(response.body())
                .doesNotContain("SENTINEL-TOKEN")
                .doesNotContain("com.budgetowl")
                .doesNotContain("jackson")
                .doesNotContain("line:")
                .doesNotContainIgnoringCase("exception");
    }

    @Test
    void answersATruncatedBodyWithAProblemThatHoldsNoneOfTheParsersWords() {
        // Legacy defect 9: raw errors reached the client.
        Household household = seedHousehold();

        ApiResponse response =
                household.owner().post("/api/accounts", "{\"name\":\"SENTINEL-TOKEN");

        assertThat(response.status()).isEqualTo(400);
        assertThat(response.stringField("code")).isEqualTo("malformed-request");
        assertThat(response.body())
                .doesNotContain("SENTINEL-TOKEN")
                .doesNotContain("jackson")
                .doesNotContain("line:")
                .doesNotContainIgnoringCase("exception");
    }
}
