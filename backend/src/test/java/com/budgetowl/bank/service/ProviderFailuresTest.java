package com.budgetowl.bank.service;

import static org.assertj.core.api.Assertions.assertThat;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.budgetowl.bank.domain.ProviderFailure;
import com.budgetowl.bank.domain.ProviderId;
import com.budgetowl.bank.domain.ProviderUnavailableException;
import com.budgetowl.common.ErrorCode;
import java.util.OptionalInt;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.slf4j.LoggerFactory;

/** Each provider failure has its own outcome, line and stored reason (rule 33a). */
class ProviderFailuresTest {

    private static final ProviderException.Kind DOWN = ProviderException.Kind.PROVIDER_DOWN;

    @ParameterizedTest(name = "{0} {1} {2} -> {3}")
    @CsvSource({
        // The account list and a sync: what SimpleFinProvider.fetchAccounts raises.
        "NEEDS_RECONNECT, status, 401, REFUSED",
        "NEEDS_RECONNECT, status, 403, REFUSED",
        "PROVIDER_DOWN, status, 402, PAYMENT_REQUIRED",
        "NEEDS_RECONNECT, status, 402, PAYMENT_REQUIRED",
        "NEEDS_RECONNECT, access-url, , REFUSED",
        "RATE_LIMITED, status, 429, RATE_LIMITED",
        "PROVIDER_DOWN, status, 500, PROVIDER_ERROR",
        "PROVIDER_DOWN, status, 503, PROVIDER_ERROR",
        "PROVIDER_DOWN, status, 404, PROVIDER_ERROR",
        "PROVIDER_DOWN, status, 301, REDIRECTED",
        "PROVIDER_DOWN, status, 302, REDIRECTED",
        "PROVIDER_DOWN, status, 307, REDIRECTED",
        "PROVIDER_DOWN, unreadable, , UNREADABLE",
        "PROVIDER_DOWN, compressed, , UNREADABLE",
        "PROVIDER_DOWN, too-large, , UNREADABLE",
        "PROVIDER_DOWN, MessageConstraintException, , UNREADABLE",
        "PROVIDER_DOWN, ClientProtocolException, , UNREADABLE",
        "PROVIDER_DOWN, MalformedChunkCodingException, , UNREADABLE",
        "PROVIDER_DOWN, deadline, , UNREACHABLE",
        "PROVIDER_DOWN, interrupted, , UNREACHABLE",
        "PROVIDER_DOWN, UnknownHostException, , UNREACHABLE",
        "PROVIDER_DOWN, ConnectException, , UNREACHABLE",
        "PROVIDER_DOWN, SSLHandshakeException, , UNREACHABLE",
        "PROVIDER_DOWN, SocketTimeoutException, , UNREACHABLE",
        "PROVIDER_DOWN, NoHttpResponseException, , UNREACHABLE",
        // A claim: what SimpleFinProvider.claim raises.
        "SETUP_TOKEN_REJECTED, token, , SETUP_TOKEN_REJECTED",
        "SETUP_TOKEN_REJECTED, status, 403, SETUP_TOKEN_REJECTED",
        "SETUP_TOKEN_REJECTED, status, 402, PAYMENT_REQUIRED",
        "SETUP_TOKEN_REJECTED, access-url, , SETUP_TOKEN_REJECTED",
    })
    void saysWhatEachFailureMeans(
            ProviderException.Kind kind, String failure, Integer status, ProviderFailure said) {
        ProviderException thrown = failure(kind, failure, status);

        assertThat(ProviderFailures.of(thrown)).isEqualTo(said);
        // Read back from the connection, it means the same.
        assertThat(ProviderFailures.read(ProviderFailures.reason(thrown)))
                .hasValueSatisfying(
                        stored -> {
                            assertThat(stored.failure()).isEqualTo(said);
                            assertThat(stored.status())
                                    .isEqualTo(
                                            status == null
                                                    ? OptionalInt.empty()
                                                    : OptionalInt.of(status));
                        });
    }

    @ParameterizedTest(name = "{0} {1} reached={2}")
    @CsvSource({
        "PROVIDER_DOWN, UnknownHostException, false",
        "PROVIDER_DOWN, ConnectException, false",
        "PROVIDER_DOWN, HttpHostConnectException, false",
        "PROVIDER_DOWN, SSLHandshakeException, false",
        "PROVIDER_DOWN, SSLPeerUnverifiedException, false",
        "NEEDS_RECONNECT, access-url, false",
        // A plain SSLException can be a reset while reading the answer: sent, so counted.
        "PROVIDER_DOWN, SSLException, true",
        "PROVIDER_DOWN, deadline, true",
        "PROVIDER_DOWN, NoHttpResponseException, true",
        "PROVIDER_DOWN, unreadable, true",
        "PROVIDER_DOWN, something-new, true",
    })
    void countsOnlyARequestThatMayHaveReachedSimpleFin(
            ProviderException.Kind kind, String failure, boolean reached) {
        assertThat(ProviderFailures.reachedProvider(ProviderException.of(kind, failure)))
                .isEqualTo(reached);
    }

    @Test
    void leavesTheStateAloneOnlyForAPayment() {
        assertThat(ProviderFailures.leavesState(ProviderException.status(DOWN, 402))).isTrue();
        assertThat(ProviderFailures.leavesState(ProviderException.status(DOWN, 503))).isFalse();
        assertThat(
                        ProviderFailures.leavesState(
                                ProviderException.status(
                                        ProviderException.Kind.NEEDS_RECONNECT, 401)))
                .isFalse();
        assertThat(
                        ProviderFailures.leavesState(
                                ProviderException.status(ProviderException.Kind.RATE_LIMITED, 429)))
                .isFalse();
    }

    @Test
    void countsEveryAnswerWithAStatus() {
        assertThat(ProviderFailures.reachedProvider(ProviderException.status(DOWN, 503))).isTrue();
    }

    @Test
    void givesEachLinkFailureItsOwnCode() {
        assertThat(ProviderFailure.REFUSED.code()).isEqualTo(ErrorCode.PROVIDER_REFUSED);
        assertThat(ProviderFailure.PAYMENT_REQUIRED.code())
                .isEqualTo(ErrorCode.PROVIDER_PAYMENT_REQUIRED);
        assertThat(ProviderFailure.PROVIDER_ERROR.code()).isEqualTo(ErrorCode.PROVIDER_ERROR);
        assertThat(ProviderFailure.UNREADABLE.code()).isEqualTo(ErrorCode.PROVIDER_UNREADABLE);
        assertThat(ProviderFailure.UNREACHABLE.code()).isEqualTo(ErrorCode.PROVIDER_UNAVAILABLE);
        assertThat(ProviderFailure.REDIRECTED.code()).isEqualTo(ErrorCode.PROVIDER_REDIRECTED);
        assertThat(new ProviderUnavailableException().errorCode())
                .isEqualTo(ErrorCode.PROVIDER_UNAVAILABLE);
        for (ProviderFailure failure :
                new ProviderFailure[] {
                    ProviderFailure.REFUSED,
                    ProviderFailure.PAYMENT_REQUIRED,
                    ProviderFailure.PROVIDER_ERROR,
                    ProviderFailure.UNREADABLE,
                    ProviderFailure.UNREACHABLE,
                    ProviderFailure.REDIRECTED
                }) {
            assertThat(new ProviderUnavailableException(failure).errorCode().status())
                    .isEqualTo(502);
        }
    }

    @Test
    void keepsTheReasonInTheShapeThatWasAlwaysStored() {
        assertThat(ProviderFailures.reason(ProviderException.status(DOWN, 503)))
                .isEqualTo("PROVIDER_DOWN (status 503)");
        assertThat(ProviderFailures.reason(ProviderException.of(DOWN, "deadline")))
                .isEqualTo("PROVIDER_DOWN (deadline)");
        assertThat(
                        ProviderFailures.reason(
                                ProviderException.status(
                                        ProviderException.Kind.NEEDS_RECONNECT, 401)))
                .isEqualTo("NEEDS_RECONNECT (status 401)");
        // What 0.7.0 wrote reads the same way.
        assertThat(ProviderFailures.read("PROVIDER_DOWN (status 500)"))
                .hasValueSatisfying(
                        stored ->
                                assertThat(stored.failure())
                                        .isEqualTo(ProviderFailure.PROVIDER_ERROR));
    }

    @Test
    void readsNothingFromAReasonThatIsNotOurs() {
        assertThat(ProviderFailures.read(null)).isEmpty();
        assertThat(ProviderFailures.read("")).isEmpty();
        assertThat(ProviderFailures.read("SOMETHING_ELSE (status 500)")).isEmpty();
        assertThat(ProviderFailures.read("PROVIDER_DOWN (status 500) and more")).isEmpty();
        assertThat(ProviderFailures.read("PROVIDER_DOWN (https://user:pass@host)")).isEmpty();
    }

    @Test
    void writesAnUnexpectedFailureWordAsOther() {
        ProviderException odd = ProviderException.of(DOWN, "has spaces and https://x");

        assertThat(ProviderFailures.reason(odd)).isEqualTo("PROVIDER_DOWN (other)");
        assertThat(ProviderFailures.of(odd)).isEqualTo(ProviderFailure.UNREACHABLE);
    }

    @Test
    void logsOneLineOfIdsFixedWordsAndAStatus() {
        Logger logger = (Logger) LoggerFactory.getLogger(ProviderFailures.class);
        ListAppender<ILoggingEvent> captured = new ListAppender<>();
        captured.start();
        logger.addAppender(captured);
        UUID connection = UUID.fromString("00000000-0000-0000-0000-00000000c0de");
        try {
            ProviderFailures.warn(
                    ProviderFailures.Call.ACCOUNT_LIST,
                    ProviderId.SIMPLEFIN,
                    connection,
                    ProviderException.status(DOWN, 402)
                            .describing(new ProviderException.Answer("text/html", 42, null)));
            ProviderFailures.warn(
                    ProviderFailures.Call.CLAIM,
                    ProviderId.SIMPLEFIN,
                    null,
                    ProviderException.of(
                            DOWN, "https://SENTINELUSER:SENTINELPASS@bridge/accounts"));
        } finally {
            logger.detachAppender(captured);
        }

        assertThat(captured.list).hasSize(2).allMatch(event -> event.getLevel() == Level.WARN);
        assertThat(captured.list.getFirst().getFormattedMessage())
                .isEqualTo(
                        "bank provider call failed provider=SIMPLEFIN call=ACCOUNT_LIST"
                                + " connectionId=00000000-0000-0000-0000-00000000c0de"
                                + " kind=PROVIDER_DOWN failure=status status=402"
                                + " contentType=text/html bytes=42 redirectHost=none"
                                + " outcome=PAYMENT_REQUIRED");
        assertThat(captured.list.get(1).getFormattedMessage())
                .isEqualTo(
                        "bank provider call failed provider=SIMPLEFIN call=CLAIM connectionId=new"
                                + " kind=PROVIDER_DOWN failure=other status=none contentType=none"
                                + " bytes=unknown redirectHost=none outcome=UNREACHABLE");
        assertThat(captured.list).allMatch(event -> event.getThrowableProxy() == null);
    }

    private static ProviderException failure(
            ProviderException.Kind kind, String failure, Integer status) {
        return status == null
                ? ProviderException.of(kind, failure)
                : "status".equals(failure)
                        ? ProviderException.status(kind, status)
                        : ProviderException.of(kind, failure);
    }
}
