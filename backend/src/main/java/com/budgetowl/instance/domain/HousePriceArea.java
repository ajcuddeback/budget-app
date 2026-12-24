package com.budgetowl.instance.domain;

/** What kind of place a house price index covers (ADR-0072). */
public enum HousePriceArea {
    /** A state, or the District of Columbia, by its postal code. */
    STATE("^[A-Z]{2}$"),

    /** A metropolitan area (a CBSA, or a division of a large one), by its five-digit code. */
    METRO("^[0-9]{5}$");

    private final String placeIdPattern;

    HousePriceArea(String placeIdPattern) {
        this.placeIdPattern = placeIdPattern;
    }

    /** Whether {@code placeId} is the shape of this area's ids, as {@code V77}'s checks say. */
    public boolean isPlaceId(String placeId) {
        return placeId != null && placeId.matches(placeIdPattern);
    }
}
