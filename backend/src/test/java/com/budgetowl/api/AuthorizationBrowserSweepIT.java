package com.budgetowl.api;

import static org.assertj.core.api.Assertions.assertThat;

import org.assertj.core.api.SoftAssertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * The {@code 401} sweep for a browser: every protected endpoint in {@link AuthorizationEndpoints},
 * called with a CSRF token and no session. Part of what {@code AuthorizationIT} was before #171;
 * {@code AuthorizationIT} checks that the list it reads is complete. And the CSRF sweep: every
 * protected write, called with a live session and no CSRF token (testing-style rule 6).
 */
class AuthorizationBrowserSweepIT extends ApiTestBase {

    private static final String SESSION_COOKIE = "BUDGETOWL_SESSION";

    @ParameterizedTest(name = "{0}")
    @MethodSource("com.budgetowl.api.AuthorizationEndpoints#protectedEndpoints")
    void answers401ToAnUnauthenticatedBrowser(Endpoint endpoint) {
        seedHousehold();

        // A browser that has a CSRF token but no session: the request reaches the authorization
        // check rather than being turned away earlier for a different reason.
        ApiResponse response = endpoint.callWith(browser());

        assertThat(response.status()).isEqualTo(401);
        assertThat(response.stringField("code")).isEqualTo("not-authenticated");
    }

    /**
     * A hostile page riding the administrator's session cookie (a top-level navigation or a form
     * post carries a {@code SameSite=Lax} cookie) but unable to read the token: refused on every
     * write, the log download among them (ADR-0090). The seeded owner is also the instance
     * administrator, so nothing but the token is missing.
     *
     * <p>One session and one reset for the whole list rather than one per case: the CSRF filter
     * answers before any handler, so no case changes anything a later one reads, and the last
     * assertion proves the session was not even signed out by the forged logout.
     */
    @Test
    void answers403ToASessionWithNoCsrfTokenOnEveryWrite() {
        Household household = seedHousehold();
        ApiClient forged =
                anonymous()
                        .withCookie(
                                SESSION_COOKIE,
                                household.owner().cookie(SESSION_COOKIE).orElseThrow())
                        .withoutCsrfToken();

        SoftAssertions softly = new SoftAssertions();
        for (Endpoint endpoint : AuthorizationEndpoints.protectedWrites()) {
            ApiResponse response = endpoint.callWith(forged);
            softly.assertThat(response.status()).as(endpoint.toString()).isEqualTo(403);
            // Read from the body rather than with stringField, which throws on a body without a
            // code and would stop the sweep at the first odd answer instead of listing them all.
            softly.assertThat(response.body())
                    .as(endpoint.toString())
                    .containsPattern("\"code\"\\s*:\\s*\"csrf-token-required\"");
        }
        softly.assertAll();
        assertThat(forged.get("/api/auth/me").status()).isEqualTo(200);
    }
}
