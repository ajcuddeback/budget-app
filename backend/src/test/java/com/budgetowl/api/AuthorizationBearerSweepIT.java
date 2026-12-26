package com.budgetowl.api;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * The {@code 401} sweep for the bearer transport (ADR-0018): every protected endpoint in {@link
 * AuthorizationEndpoints}, called with a token nobody issued. The browser's half is {@code
 * AuthorizationBrowserSweepIT}; the two transports must refuse alike (testing-style rule 5).
 */
class AuthorizationBearerSweepIT extends ApiTestBase {

    @ParameterizedTest(name = "{0}")
    @MethodSource("com.budgetowl.api.AuthorizationEndpoints#protectedEndpoints")
    void answers401ToAnUnknownBearerToken(Endpoint endpoint) {
        seedHousehold();

        ApiResponse response =
                endpoint.callWith(anonymous().withBearerToken("not-a-token-anybody-issued"));

        assertThat(response.status()).isEqualTo(401);
    }
}
