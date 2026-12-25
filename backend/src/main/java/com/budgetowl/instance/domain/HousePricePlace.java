package com.budgetowl.instance.domain;

/** A state or metro area the stored house price index covers, and FHFA's name for it. */
public record HousePricePlace(HousePriceArea area, String placeId, String name) {}
