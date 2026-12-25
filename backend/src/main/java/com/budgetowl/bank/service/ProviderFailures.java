package com.budgetowl.bank.service;

import com.budgetowl.bank.domain.ProviderFailure;
import com.budgetowl.bank.domain.ProviderId;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * What a {@link ProviderException} means to a person, how it is logged, and how it is kept on the
 * connection (rule 33a).
 *
 * <p>Everything here is built from the exception's kind, its failure word and its status. The
 * failure word is a fixed word of ours or an exception's simple class name, so neither the log line
 * nor the stored reason can carry the access URL, a credential, the answer's body, an account name
 * or an amount (control C10).
 */
final class ProviderFailures {

    private static final Logger log = LoggerFactory.getLogger(ProviderFailures.class);

    /** Which call failed, for the log line. */
    enum Call {
        CLAIM,
        ACCOUNT_LIST,
        SYNC
    }

    /**
     * An answer arrived but could not be used. The rest of the failure words (a deadline, or an
     * {@code IOException} such as {@code UnknownHostException}, {@code ConnectException} or {@code
     * SSLHandshakeException}) mean nothing usable came back at all.
     */
    private static final Set<String> UNREADABLE =
            Set.of(
                    "unreadable",
                    "compressed",
                    "too-large",
                    // The HTTP client's own refusals of a malformed or oversized answer.
                    "MessageConstraintException",
                    "ClientProtocolException",
                    "ProtocolException",
                    "MalformedChunkCodingException",
                    "ParseException",
                    "UnsupportedHttpVersionException",
                    "ContentTooLongException");

    private static final Pattern WORD = Pattern.compile("^[A-Za-z0-9-]{1,80}$");

    /**
     * Failures that mean no request was sent (rule 15b): our own refusal of a stored address, or a
     * name, connection or TLS handshake that failed first. Anything else, a deadline or a plain
     * {@code SSLException} (a reset while reading) included, may have reached SimpleFIN and counts.
     */
    private static final Set<String> NOT_SENT =
            Set.of(
                    "access-url",
                    "token",
                    "UnknownHostException",
                    "ConnectException",
                    "NoRouteToHostException",
                    "PortUnreachableException",
                    "HttpHostConnectException",
                    "SSLHandshakeException",
                    "SSLPeerUnverifiedException");

    /**
     * {@code KIND (failure)} or {@code KIND (failure 503)}: what {@link ProviderException} says.
     */
    private static final Pattern STORED =
            Pattern.compile("^([A-Z_]{1,40}) \\(([A-Za-z0-9-]{1,80})(?: ([1-5][0-9]{2}))?\\)$");

    private ProviderFailures() {}

    /** What the person is told. */
    static ProviderFailure of(ProviderException failure) {
        return classify(failure.kind(), failure.failure(), failure.status());
    }

    static ProviderFailure classify(
            ProviderException.Kind kind, String failure, OptionalInt status) {
        if (kind == ProviderException.Kind.RATE_LIMITED) {
            return ProviderFailure.RATE_LIMITED;
        }
        if (status.isPresent() && status.getAsInt() == 402) {
            return ProviderFailure.PAYMENT_REQUIRED;
        }
        if (status.isPresent() && status.getAsInt() >= 300 && status.getAsInt() < 400) {
            return ProviderFailure.REDIRECTED;
        }
        return switch (kind) {
            case SETUP_TOKEN_REJECTED -> ProviderFailure.SETUP_TOKEN_REJECTED;
            case NEEDS_RECONNECT -> ProviderFailure.REFUSED;
            default -> {
                if (status.isPresent()) {
                    yield ProviderFailure.PROVIDER_ERROR;
                }
                yield UNREADABLE.contains(failure)
                        ? ProviderFailure.UNREADABLE
                        : ProviderFailure.UNREACHABLE;
            }
        };
    }

    /**
     * A failure that says nothing about this connection: SimpleFIN wants its subscription paid
     * (rule 33a). The access URL still works afterwards, so the state stays and only the reason is
     * kept.
     */
    static boolean leavesState(ProviderException failure) {
        return of(failure) == ProviderFailure.PAYMENT_REQUIRED;
    }

    /** Whether the request may have reached the provider, so it counts against the budget. */
    static boolean reachedProvider(ProviderException failure) {
        return failure.status().isPresent() || !NOT_SENT.contains(failure.failure());
    }

    /** The reason a connection keeps in {@code last_error}: the same text the log line has. */
    static String reason(ProviderException failure) {
        return failure.kind()
                + " ("
                + word(failure)
                + (failure.status().isPresent() ? " " + failure.status().getAsInt() : "")
                + ")";
    }

    /**
     * The failure word as it may be written down: always a fixed word or a class's simple name
     * today, and held to that shape so nothing longer or stranger can ever reach a log or a row.
     */
    private static String word(ProviderException failure) {
        String word = failure.failure();
        return word != null && WORD.matcher(word).matches() ? word : "other";
    }

    /** A reason read back from {@code last_error}; empty for anything that is not one of ours. */
    record Stored(ProviderFailure failure, OptionalInt status) {}

    static Optional<Stored> read(String lastError) {
        if (lastError == null) {
            return Optional.empty();
        }
        Matcher parts = STORED.matcher(lastError);
        if (!parts.matches()) {
            return Optional.empty();
        }
        ProviderException.Kind kind;
        try {
            kind = ProviderException.Kind.valueOf(parts.group(1));
        } catch (IllegalArgumentException unknown) {
            return Optional.empty();
        }
        OptionalInt status =
                parts.group(3) == null
                        ? OptionalInt.empty()
                        : OptionalInt.of(Integer.parseInt(parts.group(3)));
        return Optional.of(new Stored(classify(kind, parts.group(2), status), status));
    }

    /**
     * The one line a failed provider call leaves in the log. Ids, fixed words and a status only.
     *
     * @param connectionId null for a first claim, which has no connection yet
     */
    static void warn(Call call, ProviderId provider, UUID connectionId, ProviderException failure) {
        ProviderException.Answer answer = failure.answer();
        log.warn(
                "bank provider call failed provider={} call={} connectionId={} kind={} failure={}"
                        + " status={} contentType={} bytes={} redirectHost={} outcome={}",
                provider,
                call,
                connectionId == null ? "new" : connectionId,
                failure.kind(),
                word(failure),
                failure.status().isPresent()
                        ? Integer.toString(failure.status().getAsInt())
                        : "none",
                answer.contentType(),
                answer.bytes() < 0 ? "unknown" : Long.toString(answer.bytes()),
                answer.redirectHost() == null ? "none" : answer.redirectHost(),
                of(failure));
    }
}
