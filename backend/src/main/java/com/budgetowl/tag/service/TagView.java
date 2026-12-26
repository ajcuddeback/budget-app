package com.budgetowl.tag.service;

import java.util.UUID;

/** A tag as a transaction row shows it. */
public record TagView(UUID id, String name) {

    @Override
    public String toString() {
        return "TagView[id=" + id + "]";
    }
}
