package com.budgetowl.bank.domain;

import com.budgetowl.common.DomainException;
import com.budgetowl.common.ErrorCode;

/** {@code 502 provider-unavailable}. Carries nothing from the provider (control C10). */
public final class ProviderUnavailableException extends DomainException {

    private static final long serialVersionUID = 1L;

    public ProviderUnavailableException() {
        super(ErrorCode.PROVIDER_UNAVAILABLE, "the bank data provider did not answer usably");
    }
}
