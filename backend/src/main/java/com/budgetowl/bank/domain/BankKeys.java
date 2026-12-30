package com.budgetowl.bank.domain;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.UUID;

/**
 * The hashes that identify a bank row (rules 20 and 21). Each part is length-prefixed, so two
 * different splits of the same characters never hash alike. They are identifiers, not a
 * confidentiality control: the inputs are low-entropy.
 */
public final class BankKeys {

    /** The scheme of a synced row's {@code external_id}. */
    public static final String SCHEME = "sfin1:";

    private BankKeys() {}

    /** {@code sfin1:<64 hex>} over (Nightjar Budget account, provider account, provider row). */
    public static String externalId(
            UUID accountId, String providerAccountId, String providerTxnId) {
        return SCHEME + sha256(accountId.toString(), providerAccountId, providerTxnId);
    }

    public static String accountHash(String providerAccountId) {
        return sha256(providerAccountId);
    }

    public static String transactionHash(String providerTxnId) {
        return sha256(providerTxnId);
    }

    public static String sha256(String... parts) {
        MessageDigest digest;
        try {
            digest = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException absent) {
            throw new IllegalStateException("every JDK has SHA-256", absent);
        }
        for (String part : parts) {
            byte[] bytes = part.getBytes(StandardCharsets.UTF_8);
            digest.update(ByteBuffer.allocate(Integer.BYTES).putInt(bytes.length).array());
            digest.update(bytes);
        }
        return HexFormat.of().formatHex(digest.digest());
    }
}
