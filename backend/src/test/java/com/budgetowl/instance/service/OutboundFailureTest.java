package com.budgetowl.instance.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.ConnectException;
import java.net.http.HttpConnectTimeoutException;
import java.net.http.HttpTimeoutException;
import java.util.concurrent.ExecutionException;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;

/** The word an outbound failure is reported as, whichever deadline fires first. */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class OutboundFailureTest {

    @Test
    void the_clients_own_timeout_is_a_timeout() {
        assertThat(OutboundFailure.reason(new ExecutionException(new HttpTimeoutException("x"))))
                .isEqualTo("timeout");
        assertThat(
                        OutboundFailure.reason(
                                new ExecutionException(new HttpConnectTimeoutException("x"))))
                .isEqualTo("timeout");
    }

    @Test
    void anything_else_is_unreachable() {
        assertThat(OutboundFailure.reason(new ExecutionException(new ConnectException("x"))))
                .isEqualTo("unreachable");
        assertThat(OutboundFailure.reason(new ExecutionException(null))).isEqualTo("unreachable");
    }
}
