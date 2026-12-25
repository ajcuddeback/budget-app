package com.budgetowl.bank.domain;

import com.budgetowl.common.DomainException;
import com.budgetowl.common.ErrorCode;

/**
 * A {@code 502}: the bank data provider did not answer usably, with the code that says how ({@code
 * provider-unavailable}, {@code provider-refused}, {@code provider-payment-required}, {@code
 * provider-error} or {@code provider-unreadable}). Carries nothing from the provider (control C10).
 */
public final class ProviderUnavailableException extends DomainException {

    private static final long serialVersionUID = 1L;

    /** Unreachable. */
    public ProviderUnavailableException() {
        this(ProviderFailure.UNREACHABLE);
    }

    /**
     * @param failure one whose code is a {@code 502}
     */
    public ProviderUnavailableException(ProviderFailure failure) {
        super(requireGateway(failure.code()), "the bank data provider did not answer usably");
    }

    private static ErrorCode requireGateway(ErrorCode code) {
        if (code.status() != 502) {
            throw new IllegalArgumentException("not a provider failure: " + code.code());
        }
        return code;
    }
}
