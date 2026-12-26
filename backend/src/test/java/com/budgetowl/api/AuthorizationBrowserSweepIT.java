package com.budgetowl.api;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * The {@code 401} sweep for a browser: every protected endpoint in {@link AuthorizationEndpoints},
 * called with a CSRF token and no session. Part of what {@code AuthorizationIT} was before #171;
 * {@code AuthorizationIT} checks that the list it reads is complete.
 */
class AuthorizationBrowserSweepIT extends ApiTestBase {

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
}
