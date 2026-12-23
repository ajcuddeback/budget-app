package com.budgetowl.bank.service;

import com.budgetowl.bank.domain.SealedSecret;
import com.budgetowl.bank.domain.Secret;
import com.budgetowl.bank.domain.SecretContext;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Objects;
import java.util.Optional;
import javax.crypto.AEADBadTagException;
import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * Seals bank credentials with AES-256-GCM under the instance's connections key (ADR-0066, controls
 * C12 and C13). The key lives in the environment and never reaches the database.
 *
 * <p>Each seal draws a fresh random 96-bit nonce. The additional authenticated data is a
 * fixed-length encoding of a purpose, a version, the provider, the connection and the household, so
 * a ciphertext opens only for the row it was sealed for.
 */
public final class SecretSealer {

    private static final String TRANSFORMATION = "AES/GCM/NoPadding";
    private static final int KEY_BYTES = 32;
    private static final int NONCE_BYTES = 12;
    private static final int TAG_BITS = 128;
    private static final int KEY_ID_BYTES = 8;
    private static final int UUID_BYTES = 16;

    private static final byte[] AAD_PURPOSE =
            "budgetowl:bank-credential".getBytes(StandardCharsets.US_ASCII);
    private static final byte AAD_VERSION = 1;
    private static final byte[] KEY_ID_PURPOSE =
            "budgetowl:connections-key-id:v1".getBytes(StandardCharsets.US_ASCII);

    private final Optional<Key> current;
    private final Optional<Key> previous;
    private final SecureRandom random = new SecureRandom();

    private record Key(SecretKey secret, String id) {
        @Override
        public String toString() {
            return "Key[" + id + "]";
        }
    }

    private SecretSealer(Optional<Key> current, Optional<Key> previous) {
        this.current = current;
        this.previous = previous;
    }

    /**
     * @param currentKey base64 of 32 bytes; empty means bank connections are off
     * @param previousKey the key being rotated away from; empty when not rotating
     * @throws IllegalStateException for a key that is set but is not 32 bytes of base64. The
     *     message names the variable and never repeats the value
     */
    public static SecretSealer fromBase64(String currentKey, String previousKey) {
        return new SecretSealer(
                parse(currentKey, "BUDGETOWL_CONNECTIONS_KEY"),
                parse(previousKey, "BUDGETOWL_CONNECTIONS_KEY_PREVIOUS"));
    }

    private static Optional<Key> parse(String text, String variable) {
        if (text == null || text.isEmpty()) {
            return Optional.empty();
        }
        byte[] bytes;
        try {
            bytes = Base64.getDecoder().decode(text.strip());
        } catch (IllegalArgumentException notBase64) {
            // Not chained: the decoder's message quotes a character of the key.
            throw malformed(variable);
        }
        try {
            if (bytes.length != KEY_BYTES) {
                throw malformed(variable);
            }
            return Optional.of(new Key(new SecretKeySpec(bytes, "AES"), keyId(bytes)));
        } finally {
            Arrays.fill(bytes, (byte) 0);
        }
    }

    private static IllegalStateException malformed(String variable) {
        return new IllegalStateException(
                variable
                        + " is set but is not 32 bytes of base64. Generate one with: openssl rand"
                        + " -base64 32. To turn bank connections off, remove the line.");
    }

    private static String keyId(byte[] key) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            digest.update(KEY_ID_PURPOSE);
            digest.update(key);
            return HexFormat.of().formatHex(digest.digest(), 0, KEY_ID_BYTES);
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 is unavailable", impossible);
        }
    }

    /** Whether there is a current key, which is what turns the feature on (rule 1). */
    public boolean isConfigured() {
        return current.isPresent();
    }

    /**
     * @throws IllegalStateException with no current key
     */
    public SealedSecret seal(Secret secret, SecretContext context) {
        Objects.requireNonNull(secret, "secret");
        Objects.requireNonNull(context, "context");
        Key key =
                current.orElseThrow(
                        () -> new IllegalStateException("no connections key is configured"));
        byte[] nonce = new byte[NONCE_BYTES];
        random.nextBytes(nonce);
        byte[] plaintext = secret.reveal().getBytes(StandardCharsets.UTF_8);
        try {
            Cipher cipher = cipher(Cipher.ENCRYPT_MODE, key, nonce, context);
            return new SealedSecret(cipher.doFinal(plaintext), nonce, key.id());
        } catch (GeneralSecurityException impossible) {
            throw new IllegalStateException("AES-256-GCM is unavailable");
        } finally {
            Arrays.fill(plaintext, (byte) 0);
        }
    }

    /** Opens with whichever of the current and previous keys sealed it. */
    public Secret unseal(SealedSecret sealed, SecretContext context) throws UnsealException {
        Objects.requireNonNull(sealed, "sealed");
        Objects.requireNonNull(context, "context");
        Key key =
                current.filter(k -> k.id().equals(sealed.keyId()))
                        .or(() -> previous.filter(k -> k.id().equals(sealed.keyId())))
                        .orElseThrow(
                                () -> new UnsealException(UnsealException.Reason.KEY_UNAVAILABLE));
        byte[] nonce = sealed.nonce();
        if (nonce.length != NONCE_BYTES) {
            throw new UnsealException(UnsealException.Reason.TAMPERED);
        }
        try {
            Cipher cipher = cipher(Cipher.DECRYPT_MODE, key, nonce, context);
            byte[] plaintext = cipher.doFinal(sealed.ciphertext());
            try {
                return Secret.of(new String(plaintext, StandardCharsets.UTF_8));
            } finally {
                Arrays.fill(plaintext, (byte) 0);
            }
        } catch (AEADBadTagException altered) {
            throw new UnsealException(UnsealException.Reason.TAMPERED);
        } catch (GeneralSecurityException impossible) {
            throw new IllegalStateException("AES-256-GCM is unavailable");
        }
    }

    /**
     * The same credential under the current key with a fresh nonce, or empty when it is already
     * there (or there is no current key), so running a rotation twice changes nothing.
     */
    public Optional<SealedSecret> reseal(SealedSecret sealed, SecretContext context)
            throws UnsealException {
        if (current.isEmpty() || current.get().id().equals(sealed.keyId())) {
            return Optional.empty();
        }
        return Optional.of(seal(unseal(sealed, context), context));
    }

    private static Cipher cipher(int mode, Key key, byte[] nonce, SecretContext context)
            throws GeneralSecurityException {
        Cipher cipher = Cipher.getInstance(TRANSFORMATION);
        cipher.init(mode, key.secret(), new GCMParameterSpec(TAG_BITS, nonce));
        cipher.updateAAD(associatedData(context));
        return cipher;
    }

    static byte[] associatedData(SecretContext context) {
        return ByteBuffer.allocate(AAD_PURPOSE.length + 2 + 2 * UUID_BYTES)
                .put(AAD_PURPOSE)
                .put(AAD_VERSION)
                .put(context.provider().code())
                .putLong(context.connectionId().getMostSignificantBits())
                .putLong(context.connectionId().getLeastSignificantBits())
                .putLong(context.householdId().getMostSignificantBits())
                .putLong(context.householdId().getLeastSignificantBits())
                .array();
    }
}
