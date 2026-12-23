package com.budgetowl.bank.domain;

import java.util.Objects;

/**
 * A credential as it is stored: ciphertext, the nonce it was sealed with, and which key sealed it.
 * Immutable.
 */
public final class SealedSecret {

    private final byte[] ciphertext;
    private final byte[] nonce;
    private final String keyId;

    public SealedSecret(byte[] ciphertext, byte[] nonce, String keyId) {
        this.ciphertext = Objects.requireNonNull(ciphertext, "ciphertext").clone();
        this.nonce = Objects.requireNonNull(nonce, "nonce").clone();
        this.keyId = Objects.requireNonNull(keyId, "keyId");
    }

    public byte[] ciphertext() {
        return ciphertext.clone();
    }

    public byte[] nonce() {
        return nonce.clone();
    }

    public String keyId() {
        return keyId;
    }

    @Override
    public String toString() {
        return "SealedSecret[keyId=" + keyId + "]";
    }
}
