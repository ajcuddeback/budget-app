package com.budgetowl.common;

import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;

/**
 * A person was offered the bank's row and chose to record a new one ({@code bankRowsDeclined},
 * docs/features/bank-connections.md rule 28a). Held for the length of the request, so it reaches
 * the end of whichever transaction writes the rows. It only stops that question being raised:
 * nothing else reads it.
 */
public final class DeclinedBankRows {

    private static final String ATTRIBUTE = DeclinedBankRows.class.getName();

    private DeclinedBankRows() {}

    /**
     * @param declined the request's field; null and false mean what they always did
     */
    public static void declare(Boolean declined) {
        if (Boolean.TRUE.equals(declined)) {
            RequestContextHolder.currentRequestAttributes()
                    .setAttribute(ATTRIBUTE, true, RequestAttributes.SCOPE_REQUEST);
        }
    }

    /** False outside a web request. */
    public static boolean declared() {
        RequestAttributes request = RequestContextHolder.getRequestAttributes();
        return request != null
                && request.getAttribute(ATTRIBUTE, RequestAttributes.SCOPE_REQUEST) != null;
    }
}
