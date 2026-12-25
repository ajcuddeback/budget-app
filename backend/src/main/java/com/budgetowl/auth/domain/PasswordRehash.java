package com.budgetowl.auth.domain;

import java.util.UUID;

/**
 * Re-encodes a password that has just been verified, when the stored form is weaker than what the
 * encoder makes now: a lower BCrypt cost, or an older algorithm.
 *
 * <p>Exists for the same reason as {@link PasswordMatcher}: {@link PasswordCredential} hands its
 * encoded form to this and to nothing else, so the service layer can upgrade a hash without the
 * entity ever growing a getter for it.
 */
@FunctionalInterface
public interface PasswordRehash {

    /**
     * @param userId whose password this is
     * @param rawPassword the password the user has just proved they know
     * @param encodedPassword the stored form it was verified against. Stored again only where it is
     *     still this one, so a password changed in between is never overwritten by the old one.
     * @return whether a stronger form was stored, or scheduled to be
     */
    boolean rehash(UUID userId, CharSequence rawPassword, String encodedPassword);
}
