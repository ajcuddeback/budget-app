package com.budgetowl.bank.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.budgetowl.bank.domain.ProviderId;
import com.budgetowl.bank.domain.SealedSecret;
import com.budgetowl.bank.domain.Secret;
import com.budgetowl.bank.domain.SecretBinding;
import com.budgetowl.bank.domain.SecretContext;
import java.util.Arrays;
import java.util.Base64;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** Purpose-bound sealing for secrets that are not bank credentials (ADR-0074 decision 2). */
class SecretBindingSealTest {

    private static final String KEY_A = key((byte) 1);
    private static final String KEY_B = key((byte) 2);
    private static final UUID MEMBER = UUID.randomUUID();
    private static final UUID HOUSEHOLD = UUID.randomUUID();
    private static final Secret URL = Secret.of("https://ntfy.example.org/secret-topic");
    private static final SecretBinding TARGET =
            new SecretBinding("budgetowl:notification-target", MEMBER, HOUSEHOLD);

    private final SecretSealer sealer = SecretSealer.fromBase64(KEY_A, "");

    private static String key(byte fill) {
        byte[] bytes = new byte[32];
        Arrays.fill(bytes, fill);
        return Base64.getEncoder().encodeToString(bytes);
    }

    @Test
    void opensWhatItSealedUnderTheSameBinding() throws Exception {
        SealedSecret sealed = sealer.seal(URL, TARGET);

        assertThat(sealer.unseal(sealed, TARGET).reveal()).isEqualTo(URL.reveal());
    }

    @Test
    void doesNotOpenForAnotherMemberAnotherHouseholdOrAnotherPurpose() {
        SealedSecret sealed = sealer.seal(URL, TARGET);

        for (SecretBinding other :
                new SecretBinding[] {
                    new SecretBinding(TARGET.purpose(), UUID.randomUUID(), HOUSEHOLD),
                    new SecretBinding(TARGET.purpose(), MEMBER, UUID.randomUUID()),
                    new SecretBinding("budgetowl:notification-token", MEMBER, HOUSEHOLD)
                }) {
            assertThatThrownBy(() -> sealer.unseal(sealed, other))
                    .isInstanceOfSatisfying(
                            UnsealException.class,
                            thrown ->
                                    assertThat(thrown.reason())
                                            .isEqualTo(UnsealException.Reason.TAMPERED));
        }
    }

    @Test
    void aBoundCiphertextNeverOpensAsABankCredentialNorTheOtherWayRound() {
        SecretContext bank = new SecretContext(ProviderId.SIMPLEFIN, MEMBER, HOUSEHOLD);
        SealedSecret notification = sealer.seal(URL, TARGET);
        SealedSecret credential = sealer.seal(URL, bank);

        assertThatThrownBy(() -> sealer.unseal(notification, bank))
                .isInstanceOf(UnsealException.class);
        assertThatThrownBy(() -> sealer.unseal(credential, TARGET))
                .isInstanceOf(UnsealException.class);
        assertThat(SecretSealer.associatedData(TARGET)[0])
                .isNotEqualTo(SecretSealer.associatedData(bank)[0]);
    }

    @Test
    void refusesTheBankPurposeAndAnythingThatIsNotAPurpose() {
        assertThatThrownBy(() -> new SecretBinding("budgetowl:bank-credential", MEMBER, HOUSEHOLD))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new SecretBinding("notification", MEMBER, HOUSEHOLD))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void resealsUnderTheCurrentKeyAndOnlyOnce() throws Exception {
        SealedSecret old = sealer.seal(URL, TARGET);
        SecretSealer rotated = SecretSealer.fromBase64(KEY_B, KEY_A);

        SealedSecret fresh = rotated.reseal(old, TARGET).orElseThrow();

        assertThat(fresh.keyId()).isNotEqualTo(old.keyId());
        assertThat(rotated.unseal(fresh, TARGET).reveal()).isEqualTo(URL.reveal());
        assertThat(rotated.reseal(fresh, TARGET)).isEmpty();
    }

    @Test
    void withoutTheKeyItSaysSoRatherThanTampered() {
        SealedSecret sealed = sealer.seal(URL, TARGET);
        SecretSealer other = SecretSealer.fromBase64(KEY_B, "");

        assertThatThrownBy(() -> other.unseal(sealed, TARGET))
                .isInstanceOfSatisfying(
                        UnsealException.class,
                        thrown ->
                                assertThat(thrown.reason())
                                        .isEqualTo(UnsealException.Reason.KEY_UNAVAILABLE));
    }
}
