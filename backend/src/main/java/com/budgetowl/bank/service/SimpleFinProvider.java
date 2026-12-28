package com.budgetowl.bank.service;

import com.budgetowl.bank.domain.FetchWindow;
import com.budgetowl.bank.domain.ProviderAccounts;
import com.budgetowl.bank.domain.ProviderId;
import com.budgetowl.bank.domain.Secret;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.util.Base64;
import java.util.Objects;
import java.util.Optional;

/**
 * SimpleFIN (ADR-0066): a setup token is the base64 of a single-use claim URL; {@code POST}ing to
 * it answers the access URL, whose user info is the credential.
 *
 * <p>URLs are checked by {@link ProviderUrlPolicy} before every use, so narrowing the allowlist
 * also stops a credential that was claimed earlier.
 */
public final class SimpleFinProvider implements BankDataProvider {

    static final int MAXIMUM_TOKEN_LENGTH = 4096;
    static final int MAXIMUM_CLAIM_BYTES = 4 * 1024;
    static final int MAXIMUM_ACCOUNTS_BYTES = 10 * 1024 * 1024;

    private static final Duration DEADLINE = Duration.ofSeconds(30);

    private final ProviderUrlPolicy policy;
    private final SimpleFinHttpClient http;
    private final SimpleFinParser parser;

    SimpleFinProvider(ProviderUrlPolicy policy, SimpleFinHttpClient http, Clock clock) {
        this.policy = Objects.requireNonNull(policy, "policy");
        this.http = Objects.requireNonNull(http, "http");
        this.parser = new SimpleFinParser(Objects.requireNonNull(clock, "clock"));
    }

    /** The production provider: public addresses, port 443, no proxy. Makes no call. */
    public static SimpleFinProvider direct(ProviderUrlPolicy policy, Clock clock) {
        return new SimpleFinProvider(policy, SimpleFinHttpClient.direct(DEADLINE), clock);
    }

    @Override
    public ProviderId id() {
        return ProviderId.SIMPLEFIN;
    }

    @Override
    public Secret claim(Secret setupToken) throws ProviderException {
        ProviderUrlPolicy.Endpoint claim =
                decode(setupToken).flatMap(policy::claimUrl).orElseThrow(() -> rejected("token"));
        SimpleFinHttpClient.Answer answer =
                http.exchange(
                        new SimpleFinHttpClient.Call(
                                "POST",
                                claim.host(),
                                claim.path(),
                                Optional.empty(),
                                MAXIMUM_CLAIM_BYTES));
        int status = answer.status();
        if (status != 200) {
            ProviderException.Kind kind = ProviderException.Kind.PROVIDER_DOWN;
            if (status == 429) {
                kind = ProviderException.Kind.RATE_LIMITED;
            } else if (status >= 400 && status < 500) {
                kind = ProviderException.Kind.SETUP_TOKEN_REJECTED;
            }
            throw ProviderException.status(kind, status).describing(answer.described());
        }
        String accessUrl = new String(answer.body(), StandardCharsets.UTF_8).strip();
        if (policy.accessUrl(accessUrl).isEmpty()) {
            throw rejected("access-url");
        }
        return Secret.of(accessUrl);
    }

    @Override
    public ProviderAccounts fetchAccounts(Secret credential, FetchWindow window)
            throws ProviderException {
        ProviderUrlPolicy.Access access =
                policy.accessUrl(credential.reveal())
                        .orElseThrow(
                                () ->
                                        ProviderException.of(
                                                ProviderException.Kind.NEEDS_RECONNECT,
                                                "access-url"));
        String path =
                access.endpoint().path().replaceAll("/+$", "")
                        + "/accounts?start-date="
                        + window.start().getEpochSecond()
                        + "&end-date="
                        + window.end().getEpochSecond()
                        // Pending rows too: shown apart, never ledgered (rule 18d, ADR-0087). A row
                        // without the optional flag is posted, unless it has no posted date.
                        + "&pending=1"
                        // Structured errors and connection names (SimpleFIN's developer guide).
                        + "&version=2";
        SimpleFinHttpClient.Answer answer =
                http.exchange(
                        new SimpleFinHttpClient.Call(
                                "GET",
                                access.endpoint().host(),
                                path,
                                Optional.of(access.authorization()),
                                MAXIMUM_ACCOUNTS_BYTES));
        int status = answer.status();
        if (status != 200) {
            ProviderException.Kind kind =
                    switch (status) {
                        // A 402 is SimpleFIN's subscription, not this access URL, which still
                        // works once it is paid: no reconnect (rule 33a).
                        case 401, 403 -> ProviderException.Kind.NEEDS_RECONNECT;
                        case 429 -> ProviderException.Kind.RATE_LIMITED;
                        default -> ProviderException.Kind.PROVIDER_DOWN;
                    };
            throw ProviderException.status(kind, status).describing(answer.described());
        }
        try {
            return parser.parse(answer.body());
        } catch (ProviderException unreadable) {
            throw unreadable.describing(answer.described());
        }
    }

    private static ProviderException rejected(String failure) {
        return ProviderException.of(ProviderException.Kind.SETUP_TOKEN_REJECTED, failure);
    }

    private static Optional<String> decode(Secret setupToken) {
        String token = setupToken.reveal().strip();
        if (token.isEmpty() || token.length() > MAXIMUM_TOKEN_LENGTH) {
            return Optional.empty();
        }
        try {
            byte[] decoded = Base64.getDecoder().decode(token);
            return Optional.of(new String(decoded, StandardCharsets.UTF_8).strip());
        } catch (IllegalArgumentException notBase64) {
            return Optional.empty();
        }
    }
}
