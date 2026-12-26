package com.budgetowl.bank.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import com.budgetowl.bank.domain.ProviderId;
import com.budgetowl.bank.domain.SealedSecret;
import com.budgetowl.bank.domain.Secret;
import com.budgetowl.bank.domain.SecretContext;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.util.Base64;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class SecretSealerTest {

    private static final String KEY_A = key((byte) 1);
    private static final String KEY_B = key((byte) 2);
    private static final Secret SECRET = Secret.of("https://u:p@bridge.simplefin.org/simplefin");
    private static final SecretContext CONTEXT =
            new SecretContext(ProviderId.SIMPLEFIN, UUID.randomUUID(), UUID.randomUUID());

    private final SecretSealer sealer = SecretSealer.fromBase64(KEY_A, "");

    private static String key(byte fill) {
        byte[] bytes = new byte[32];
        java.util.Arrays.fill(bytes, fill);
        return Base64.getEncoder().encodeToString(bytes);
    }

    @Test
    void opensWhatItSealed() throws Exception {
        SealedSecret sealed = sealer.seal(SECRET, CONTEXT);

        assertThat(sealer.unseal(sealed, CONTEXT).reveal()).isEqualTo(SECRET.reveal());
        assertThat(sealed.nonce()).hasSize(12);
        assertThat(sealed.keyId()).hasSize(16);
        assertThat(sealed.toString()).doesNotContain("simplefin");
    }

    @Test
    void canOpenSaysWhetherItOpensAndNothingMore() {
        SealedSecret sealed = sealer.seal(SECRET, CONTEXT);
        byte[] ciphertext = sealed.ciphertext();
        ciphertext[0] ^= 1;

        assertThat(sealer.canOpen(sealed, CONTEXT)).isTrue();
        assertThat(SecretSealer.fromBase64(KEY_B, "").canOpen(sealed, CONTEXT)).isFalse();
        assertThat(
                        sealer.canOpen(
                                new SealedSecret(ciphertext, sealed.nonce(), sealed.keyId()),
                                CONTEXT))
                .isFalse();
        assertThat(
                        sealer.canOpen(
                                sealed,
                                new SecretContext(
                                        ProviderId.SIMPLEFIN,
                                        UUID.randomUUID(),
                                        CONTEXT.householdId())))
                .isFalse();
    }

    @Test
    void drawsAFreshNonceEveryTime() {
        SealedSecret first = sealer.seal(SECRET, CONTEXT);
        SealedSecret second = sealer.seal(SECRET, CONTEXT);

        assertThat(first.nonce()).isNotEqualTo(second.nonce());
        assertThat(first.ciphertext()).isNotEqualTo(second.ciphertext());
    }

    @Test
    void refusesAlteredCiphertextAndNonce() {
        SealedSecret sealed = sealer.seal(SECRET, CONTEXT);
        byte[] ciphertext = sealed.ciphertext();
        ciphertext[0] ^= 1;
        byte[] nonce = sealed.nonce();
        nonce[0] ^= 1;

        assertTampered(new SealedSecret(ciphertext, sealed.nonce(), sealed.keyId()), CONTEXT);
        assertTampered(new SealedSecret(sealed.ciphertext(), nonce, sealed.keyId()), CONTEXT);
        assertTampered(new SealedSecret(sealed.ciphertext(), new byte[5], sealed.keyId()), CONTEXT);
    }

    /** The additional data is the context, so changing either changes what authenticates. */
    @Test
    void refusesACiphertextMovedToAnotherConnectionOrHousehold() {
        SealedSecret sealed = sealer.seal(SECRET, CONTEXT);

        assertTampered(
                sealed,
                new SecretContext(ProviderId.SIMPLEFIN, UUID.randomUUID(), CONTEXT.householdId()));
        assertTampered(
                sealed,
                new SecretContext(ProviderId.SIMPLEFIN, CONTEXT.connectionId(), UUID.randomUUID()));
        assertTampered(
                sealed,
                new SecretContext(
                        ProviderId.SIMPLEFIN, CONTEXT.householdId(), CONTEXT.connectionId()));
    }

    @Test
    void bindsAFixedLengthVersionedEncoding() {
        byte[] data = SecretSealer.associatedData(CONTEXT);

        assertThat(data).hasSize("budgetowl:bank-credential".length() + 2 + 32);
        assertThat(new String(data, 0, 25, java.nio.charset.StandardCharsets.US_ASCII))
                .isEqualTo("budgetowl:bank-credential");
    }

    @Test
    void cannotOpenWithAnotherKeyAndSaysTheKeyIsMissing() {
        SealedSecret sealed = sealer.seal(SECRET, CONTEXT);

        UnsealException failure =
                catchThrowableOfType(
                        UnsealException.class,
                        () -> SecretSealer.fromBase64(KEY_B, "").unseal(sealed, CONTEXT));

        assertThat(failure.reason()).isEqualTo(UnsealException.Reason.KEY_UNAVAILABLE);
    }

    @Test
    void rotatesOnceWithAFreshNonce() throws Exception {
        SealedSecret old = sealer.seal(SECRET, CONTEXT);
        SecretSealer rotating = SecretSealer.fromBase64(KEY_B, KEY_A);
        assertThat(rotating.unseal(old, CONTEXT).reveal()).isEqualTo(SECRET.reveal());

        SealedSecret moved = rotating.reseal(old, CONTEXT).orElseThrow();

        assertThat(moved.keyId()).isNotEqualTo(old.keyId());
        assertThat(moved.nonce()).isNotEqualTo(old.nonce());
        assertThat(rotating.reseal(moved, CONTEXT)).isEmpty();
        assertThat(SecretSealer.fromBase64(KEY_B, "").unseal(moved, CONTEXT).reveal())
                .isEqualTo(SECRET.reveal());
    }

    @Test
    void isOffWithoutAKey() {
        SecretSealer off = SecretSealer.fromBase64("", null);
        SealedSecret sealed = sealer.seal(SECRET, CONTEXT);

        assertThat(off.isConfigured()).isFalse();
        assertThat(sealer.isConfigured()).isTrue();
        assertThatThrownBy(() -> off.seal(SECRET, CONTEXT))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> off.unseal(sealed, CONTEXT)).isInstanceOf(UnsealException.class);
    }

    @Test
    void leavesARowAloneWhenThereIsNoCurrentKeyToMoveItTo() throws Exception {
        SealedSecret sealed = sealer.seal(SECRET, CONTEXT);

        assertThat(SecretSealer.fromBase64("", KEY_A).reseal(sealed, CONTEXT)).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "c2hvcnQta2V5LVNFTlRJTkVM",
                "SENTINEL-not-base64!!",
                "   ",
                "U0VOVElORUxTRU5USU5FTFNFTlRJTkVMU0VOVElORUxTRU5USU5FTA=="
            })
    void refusesAMalformedKeyWithoutRepeatingIt(String bad) {
        for (boolean previous : new boolean[] {false, true}) {
            IllegalStateException failure =
                    catchThrowableOfType(
                            IllegalStateException.class,
                            () ->
                                    SecretSealer.fromBase64(
                                            previous ? KEY_A : bad, previous ? bad : ""));

            StringWriter trace = new StringWriter();
            failure.printStackTrace(new PrintWriter(trace));
            assertThat(failure).hasMessageContaining("BUDGETOWL_CONNECTIONS_KEY").hasNoCause();
            if (!bad.isBlank()) {
                assertThat(trace.toString()).doesNotContain(bad);
            }
        }
    }

    private void assertTampered(SealedSecret sealed, SecretContext context) {
        UnsealException failure =
                catchThrowableOfType(UnsealException.class, () -> sealer.unseal(sealed, context));
        assertThat(failure).isNotNull();
        assertThat(failure.reason()).isEqualTo(UnsealException.Reason.TAMPERED);
    }
}
