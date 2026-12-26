package com.budgetowl.api;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * The role sweeps (testing-style rule 7): a {@code VIEWER} refused every household write, and a
 * {@code MEMBER} every owner-only one, over the lists in {@link AuthorizationEndpoints}. Part of
 * what {@code AuthorizationIT} was before #171.
 */
class AuthorizationRoleSweepIT extends ApiTestBase {

    @ParameterizedTest(name = "{0}")
    @MethodSource("com.budgetowl.api.AuthorizationEndpoints#householdWrites")
    void answers403ToAViewerOnEveryWrite(Endpoint endpoint) {
        Household household = seedHousehold();

        ApiResponse response = call(household.viewer(), endpoint);

        assertThat(response.status()).isEqualTo(403);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("com.budgetowl.api.AuthorizationEndpoints#householdWrites")
    void answers403ToAMemberOnEveryOwnerOnlyEndpoint(Endpoint endpoint) {
        Household household = seedHousehold();

        ApiResponse response = call(household.member(), endpoint);

        assertThat(response.status()).as("every one of these is an owner's to do").isEqualTo(403);
        assertThat(response.stringField("code")).isIn("owner-only", "read-only-role");
    }

    /**
     * The role half of the matrix over every write, not only the household's own (testing-style
     * rule 7): each feature's IT checks its own routes, and this sweep makes sure none of them was
     * left out. The ids are unknown, so the refusal has to come before any lookup — a {@code 404}
     * here would mean the role is checked after the row is found, or not at all.
     */
    @ParameterizedTest(name = "{0}")
    @MethodSource("com.budgetowl.api.AuthorizationEndpoints#everyHouseholdWrite")
    void answers403ToAViewerOnEveryHouseholdWrite(Endpoint endpoint) {
        Household household = seedHousehold();

        ApiResponse response = call(household.viewer(), endpoint);

        assertThat(response.status()).as(response.body()).isEqualTo(403);
        assertThat(response.stringField("code"))
                .isIn("read-only-role", "owner-only", "not-instance-admin");
    }

    /** One call, so the lists above read as a table rather than as five overloads. */
    /**
     * Resolves {@code {member}} to a membership that really exists, so a refusal is a refusal
     * rather than a 404 for an id that was never there — the two are different answers to different
     * questions, and only one of them is what these tests are about.
     */
    private ApiResponse call(ApiClient client, Endpoint endpoint) {
        String path = endpoint.path().replace("{member}", membershipIdOf(OWNER_EMAIL).toString());
        return client.send(endpoint.method(), path, endpoint.body());
    }
}
