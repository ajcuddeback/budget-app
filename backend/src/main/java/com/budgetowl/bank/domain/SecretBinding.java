package com.budgetowl.bank.domain;

import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * What a sealed secret other than a bank credential belongs to (ADR-0074): a purpose, the row it
 * was sealed for, and its household. Unsealing under any other binding fails, so a ciphertext moved
 * to another member's row, or to another purpose, cannot be read.
 *
 * @param purpose {@code budgetowl:} and a lowercase name, fixed in code per kind of secret. Never
 *     the bank credential's, which has its own {@link SecretContext}
 */
public record SecretBinding(String purpose, UUID subjectId, UUID householdId) {

    private static final Pattern PURPOSE = Pattern.compile("budgetowl:[a-z][a-z0-9-]{0,62}");

    /** The bank credential's purpose, which only {@link SecretContext} may use. */
    private static final String BANK_PURPOSE = "budgetowl:bank-credential";

    public SecretBinding {
        Objects.requireNonNull(purpose, "purpose");
        Objects.requireNonNull(subjectId, "subjectId");
        Objects.requireNonNull(householdId, "householdId");
        if (!PURPOSE.matcher(purpose).matches() || BANK_PURPOSE.equals(purpose)) {
            throw new IllegalArgumentException("not a sealing purpose: " + purpose);
        }
    }
}
