package com.budgetowl.asset.service;

import com.budgetowl.asset.domain.Asset;
import java.util.Locale;

/** How a typed VIN is read: surrounding space dropped, letters upper-cased, nothing else. */
final class VinText {

    private VinText() {}

    /**
     * @return the VIN in its stored form, or {@code null} for {@code null}; whether it is a VIN is
     *     {@link Asset#VIN}'s question
     */
    static String normalize(String typed) {
        return typed == null ? null : typed.strip().toUpperCase(Locale.ROOT);
    }

    /** 17 characters, digits and capitals without I, O or Q. */
    static boolean isVin(String normalized) {
        return normalized != null && Asset.VIN.matcher(normalized).matches();
    }
}
