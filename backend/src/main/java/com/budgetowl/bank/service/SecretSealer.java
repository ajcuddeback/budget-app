package com.budgetowl.bank.service;

import com.budgetowl.bank.domain.SealedSecret;
import com.budgetowl.bank.domain.Secret;
import com.budgetowl.bank.domain.SecretBinding;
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
 * C12 and C13). The key comes from the environment or the server's own key file (ADR-0077) and
 * never reaches the database.
 *
 * <p>Each seal draws a fresh random 96-bit nonce. The additional authenticated data is a
 * fixed-length encoding of a purpose, a version, the provider, the connection and the household, so
 * a ciphertext opens only for the row it was sealed for.
 *
 * <p>Other secrets (notification destinations, ADR-0074) are sealed under the same key with a
 * {@link SecretBinding}: its AAD starts with a different version byte and a length-prefixed
 * purpose, so it can never equal a bank credential's AAD, and one purpose's ciphertext never opens
 * as another's.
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

    /** The version byte of a {@link SecretBinding}'s AAD, which a bank AAD never starts with. */
    private static final byte BOUND_AAD_VERSION = 2;

    private static final byte[] KEY_ID_PURPOSE =
            "budgetowl:connections-key-id:v1".getBytes(StandardCharsets.US_ASCII);

    private final Optional<Key> current;
    private final Optional<Key> previous;
    private final ConnectionsKeySource source;
    private final SecureRandom random = new SecureRandom();

    private record Key(SecretKey secret, String id) {
        @Override
        public String toString() {
            return "Key[" + id + "]";
        }
    }

    private SecretSealer(
            Optional<Key> current, Optional<Key> previous, ConnectionsKeySource source) {
        this.current = current;
        this.previous = previous;
        this.source = current.isPresent() ? source : ConnectionsKeySource.UNAVAILABLE;
    }

    /**
     * A key from the environment.
     *
     * @param currentKey base64 of 32 bytes; empty means bank connections are off
     * @param previousKey the key being rotated away from; empty when not rotating
     * @throws IllegalStateException for a key that is set but is not 32 bytes of base64. The
     *     message names the variable and never repeats the value
     */
    public static SecretSealer fromBase64(String currentKey, String previousKey) {
        return fromBase64(currentKey, ConnectionsKeySource.ENVIRONMENT, previousKey);
    }

    /**
     * As {@link #fromBase64(String, String)}, saying where the current key came from (ADR-0077).
     * With no current key the source is {@link ConnectionsKeySource#UNAVAILABLE}, whatever is
     * passed.
     */
    public static SecretSealer fromBase64(
            String currentKey, ConnectionsKeySource source, String previousKey) {
        Objects.requireNonNull(source, "source");
        return new SecretSealer(
                parse(currentKey, "BUDGETOWL_CONNECTIONS_KEY"),
                parse(previousKey, "BUDGETOWL_CONNECTIONS_KEY_PREVIOUS"),
                source);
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

    /**
     * Whether there is a current key. Bank connections also need the administrator's switch
     * (ADR-0077); notifications need their own.
     */
    public boolean isConfigured() {
        return current.isPresent();
    }

    /**
     * Whether the current or previous key is the one a stored secret names (its key id), so a
     * secret sealed under it can be opened. The id is no secret: every row stores it.
     */
    public boolean opens(String keyId) {
        return keyId != null
                && (current.map(k -> k.id().equals(keyId)).orElse(false)
                        || previous.map(k -> k.id().equals(keyId)).orElse(false));
    }

    /** Where the current key came from; the one fact about it that may be shown (ADR-0077). */
    public ConnectionsKeySource source() {
        return source;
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
     * Whether a stored credential opens under the key it names, without ever making it a {@code
     * String}: the plaintext stays in a buffer that is zeroed before this returns (#174). For a
     * check of a connection's state, where only the answer is needed. False for a key this server
     * does not hold, and for a secret altered or moved to another row; {@link #opens(String)} tells
     * the two apart.
     */
    public boolean canOpen(SealedSecret sealed, SecretContext context) {
        Objects.requireNonNull(sealed, "sealed");
        Objects.requireNonNull(context, "context");
        Optional<Key> key =
                current.filter(k -> k.id().equals(sealed.keyId()))
                        .or(() -> previous.filter(k -> k.id().equals(sealed.keyId())));
        byte[] nonce = sealed.nonce();
        if (key.isEmpty() || nonce.length != NONCE_BYTES) {
            return false;
        }
        byte[] plaintext = null;
        try {
            plaintext =
                    cipher(Cipher.DECRYPT_MODE, key.get(), nonce, context)
                            .doFinal(sealed.ciphertext());
            return true;
        } catch (AEADBadTagException altered) {
            return false;
        } catch (GeneralSecurityException impossible) {
            throw new IllegalStateException("AES-256-GCM is unavailable");
        } finally {
            if (plaintext != null) {
                Arrays.fill(plaintext, (byte) 0);
            }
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

    /**
     * Seals a secret that is not a bank credential, bound to its purpose and row (ADR-0074).
     *
     * @throws IllegalStateException with no current key
     */
    public SealedSecret seal(Secret secret, SecretBinding binding) {
        Objects.requireNonNull(binding, "binding");
        return seal(secret, associatedData(binding));
    }

    /** Opens what {@link #seal(Secret, SecretBinding)} sealed under the same binding. */
    public Secret unseal(SealedSecret sealed, SecretBinding binding) throws UnsealException {
        Objects.requireNonNull(binding, "binding");
        return unseal(sealed, associatedData(binding));
    }

    /** As {@link #reseal(SealedSecret, SecretContext)}, for a bound secret. */
    public Optional<SealedSecret> reseal(SealedSecret sealed, SecretBinding binding)
            throws UnsealException {
        if (current.isEmpty() || current.get().id().equals(sealed.keyId())) {
            return Optional.empty();
        }
        return Optional.of(seal(unseal(sealed, binding), binding));
    }

    private SealedSecret seal(Secret secret, byte[] aad) {
        Objects.requireNonNull(secret, "secret");
        Key key =
                current.orElseThrow(
                        () -> new IllegalStateException("no connections key is configured"));
        byte[] nonce = new byte[NONCE_BYTES];
        random.nextBytes(nonce);
        byte[] plaintext = secret.reveal().getBytes(StandardCharsets.UTF_8);
        try {
            Cipher cipher = cipher(Cipher.ENCRYPT_MODE, key, nonce, aad);
            return new SealedSecret(cipher.doFinal(plaintext), nonce, key.id());
        } catch (GeneralSecurityException impossible) {
            throw new IllegalStateException("AES-256-GCM is unavailable");
        } finally {
            Arrays.fill(plaintext, (byte) 0);
        }
    }

    private Secret unseal(SealedSecret sealed, byte[] aad) throws UnsealException {
        Objects.requireNonNull(sealed, "sealed");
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
            Cipher cipher = cipher(Cipher.DECRYPT_MODE, key, nonce, aad);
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

    private static Cipher cipher(int mode, Key key, byte[] nonce, SecretContext context)
            throws GeneralSecurityException {
        return cipher(mode, key, nonce, associatedData(context));
    }

    private static Cipher cipher(int mode, Key key, byte[] nonce, byte[] aad)
            throws GeneralSecurityException {
        Cipher cipher = Cipher.getInstance(TRANSFORMATION);
        cipher.init(mode, key.secret(), new GCMParameterSpec(TAG_BITS, nonce));
        cipher.updateAAD(aad);
        return cipher;
    }

    /**
     * {@code 0x02}, the purpose's length and bytes, then the subject and the household. A bank AAD
     * starts with its purpose's first byte ({@code 'b'}), never {@code 0x02}.
     */
    static byte[] associatedData(SecretBinding binding) {
        byte[] purpose = binding.purpose().getBytes(StandardCharsets.US_ASCII);
        return ByteBuffer.allocate(1 + 1 + purpose.length + 2 * UUID_BYTES)
                .put(BOUND_AAD_VERSION)
                .put((byte) purpose.length)
                .put(purpose)
                .putLong(binding.subjectId().getMostSignificantBits())
                .putLong(binding.subjectId().getLeastSignificantBits())
                .putLong(binding.householdId().getMostSignificantBits())
                .putLong(binding.householdId().getLeastSignificantBits())
                .array();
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
