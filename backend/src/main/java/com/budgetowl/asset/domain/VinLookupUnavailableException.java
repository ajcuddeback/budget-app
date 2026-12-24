package com.budgetowl.asset.domain;

import com.budgetowl.common.DomainException;
import com.budgetowl.common.ErrorCode;

/**
 * The VIN decoder could not be asked, was slow, or answered with something unreadable (ADR-0073). A
 * {@code 502}: the request was fine; the service behind it was not. Carries no VIN and no response
 * text.
 */
public final class VinLookupUnavailableException extends DomainException {

    private static final long serialVersionUID = 1L;

    public VinLookupUnavailableException() {
        super(ErrorCode.VIN_LOOKUP_UNAVAILABLE, "the VIN lookup service did not answer usably");
    }
}
