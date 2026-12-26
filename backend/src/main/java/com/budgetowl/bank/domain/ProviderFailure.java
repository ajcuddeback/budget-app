package com.budgetowl.bank.domain;

import com.budgetowl.common.ErrorCode;

/**
 * Why a call to the bank data provider failed, in the words a person can act on (rule 33a). Each
 * has its own error code, so the screen says what happened instead of "could not be reached".
 */
public enum ProviderFailure {
    /** It refused the credential (401, 403), or the stored address no longer passes the list. */
    REFUSED(ErrorCode.PROVIDER_REFUSED),
    /** It answered 402: the person's SimpleFIN subscription needs attention. */
    PAYMENT_REQUIRED(ErrorCode.PROVIDER_PAYMENT_REQUIRED),
    /**
     * It answered with a redirect (3xx). Never followed: the path would be lost, and the credential
     * would go to another host (control C8).
     */
    REDIRECTED(ErrorCode.PROVIDER_REDIRECTED),
    /** It answered with another error status. */
    PROVIDER_ERROR(ErrorCode.PROVIDER_ERROR),
    /** An answer came, but compressed, too large, or not readable. */
    UNREADABLE(ErrorCode.PROVIDER_UNREADABLE),
    /** No answer in time, or no connection at all. */
    UNREACHABLE(ErrorCode.PROVIDER_UNAVAILABLE),
    /** It refused for volume. */
    RATE_LIMITED(ErrorCode.RATE_LIMITED),
    /** A setup token that was malformed, not allowed, or refused when claimed. */
    SETUP_TOKEN_REJECTED(ErrorCode.SETUP_TOKEN_REJECTED);

    private final ErrorCode code;

    ProviderFailure(ErrorCode code) {
        this.code = code;
    }

    public ErrorCode code() {
        return code;
    }
}
