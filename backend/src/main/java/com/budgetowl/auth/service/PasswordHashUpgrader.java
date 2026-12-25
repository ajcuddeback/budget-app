package com.budgetowl.auth.service;

import com.budgetowl.auth.persistence.PasswordCredentialRepository;
import java.util.UUID;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Stores a stronger hash of a password that has just been verified, in a transaction of its own.
 *
 * <p>{@link AuthenticationService} calls this only after the sign-in's own transaction has
 * committed, so a failure here (a locked row, a full disk, a read-only failover) can never turn a
 * correct sign-in into an error. {@code REQUIRES_NEW} because it runs from {@code afterCommit},
 * where the sign-in's transaction is finished and cannot be joined.
 */
@Service
public class PasswordHashUpgrader {

    private final PasswordCredentialRepository credentials;
    private final PasswordEncoder passwordEncoder;

    public PasswordHashUpgrader(
            PasswordCredentialRepository credentials, PasswordEncoder passwordEncoder) {
        this.credentials = credentials;
        this.passwordEncoder = passwordEncoder;
    }

    /** Whether the encoder would make something stronger than {@code encodedPassword} now. */
    public boolean isWeaker(String encodedPassword) {
        return passwordEncoder.upgradeEncoding(encodedPassword);
    }

    /**
     * @param verified the stored hash {@code rawPassword} was verified against. The new hash is
     *     written only where the stored one is still this, so a password changed in between wins.
     * @return whether a stronger hash was stored
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean upgrade(UUID userId, CharSequence rawPassword, String verified) {
        if (!isWeaker(verified)) {
            return false;
        }
        return credentials.upgradePassword(userId, verified, passwordEncoder.encode(rawPassword))
                == 1;
    }
}
