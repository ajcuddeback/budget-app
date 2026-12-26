package com.budgetowl.bankmatch.service;

import com.budgetowl.common.ConflictException;
import com.budgetowl.common.ErrorCode;
import com.budgetowl.common.NotFoundException;
import java.nio.ByteBuffer;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.util.Base64;
import java.util.UUID;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.stereotype.Component;

/**
 * The match token of rule 30: a signed statement of which row, at which version, was offered to
 * which household, and until when.
 *
 * <p>The key is random and held only in memory, so nothing has to be configured or stored. A
 * restart makes outstanding tokens {@code bank-match-stale}, which the client answers by asking
 * again. The token is not authority: the action re-derives the row from its own account, amount and
 * date.
 */
@Component
public class BankMatchTokens {

    static final Duration LIFETIME = Duration.ofMinutes(30);

    private static final String ALGORITHM = "HmacSHA256";
    private static final int PAYLOAD_BYTES = 16 + 16 + 8 + 8;

    private static final SecureRandom RANDOM = new SecureRandom();

    private final SecretKeySpec key;
    private final Clock clock;

    public BankMatchTokens(Clock clock) {
        byte[] secret = new byte[32];
        RANDOM.nextBytes(secret);
        this.key = new SecretKeySpec(secret, ALGORITHM);
        this.clock = clock;
    }

    /** What a token says. */
    record Offer(UUID transactionId, long version) {}

    /**
     * A token for one row of {@code householdId} at {@code version}. The caller has read the row
     * through the household (Needs you's "Was this a payment to {card}?", #176 G11, hands it to Pay
     * a card); the token is only ever accepted back for that household, row and version.
     */
    public String issue(UUID householdId, UUID transactionId, long version) {
        ByteBuffer payload = ByteBuffer.allocate(PAYLOAD_BYTES);
        payload.putLong(householdId.getMostSignificantBits())
                .putLong(householdId.getLeastSignificantBits())
                .putLong(transactionId.getMostSignificantBits())
                .putLong(transactionId.getLeastSignificantBits())
                .putLong(version)
                .putLong(clock.instant().plus(LIFETIME).getEpochSecond());
        byte[] bytes = payload.array();
        Base64.Encoder encoder = Base64.getUrlEncoder().withoutPadding();
        return encoder.encodeToString(bytes) + "." + encoder.encodeToString(sign(bytes));
    }

    /**
     * @throws ConflictException {@code bank-match-stale} for a token that is not ours or has
     *     expired
     * @throws NotFoundException for a genuine token of another household
     */
    Offer read(UUID householdId, String token) {
        int dot = token.indexOf('.');
        byte[] payload;
        byte[] signature;
        try {
            payload = Base64.getUrlDecoder().decode(token.substring(0, Math.max(dot, 0)));
            signature = Base64.getUrlDecoder().decode(token.substring(dot + 1));
        } catch (IllegalArgumentException unreadable) {
            throw stale();
        }
        if (payload.length != PAYLOAD_BYTES || !MessageDigest.isEqual(sign(payload), signature)) {
            throw stale();
        }
        ByteBuffer read = ByteBuffer.wrap(payload);
        UUID issuedTo = new UUID(read.getLong(), read.getLong());
        UUID transactionId = new UUID(read.getLong(), read.getLong());
        long version = read.getLong();
        long expires = read.getLong();
        if (!issuedTo.equals(householdId)) {
            throw new NotFoundException("no such bank transaction");
        }
        if (clock.instant().getEpochSecond() > expires) {
            throw stale();
        }
        return new Offer(transactionId, version);
    }

    static ConflictException stale() {
        return new ConflictException(
                ErrorCode.BANK_MATCH_STALE, "the bank transaction offered is no longer available");
    }

    private byte[] sign(byte[] payload) {
        try {
            Mac mac = Mac.getInstance(ALGORITHM);
            mac.init(key);
            return mac.doFinal(payload);
        } catch (GeneralSecurityException impossible) {
            throw new IllegalStateException(ALGORITHM + " is required by the JDK", impossible);
        }
    }
}
