package com.budgetowl.bank.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import org.junit.jupiter.api.Test;

class BankDomainTest {

    @Test
    void aSecretNeverPrintsItsValue() {
        Secret secret = Secret.of("SENTINEL");

        assertThat(String.valueOf(secret)).isEqualTo("[redacted]");
        assertThat(secret.reveal()).isEqualTo("SENTINEL");
    }

    @Test
    void aSealedSecretCannotBeChangedThroughItsAccessors() {
        byte[] ciphertext = {1};
        SealedSecret sealed = new SealedSecret(ciphertext, new byte[] {2}, "id");
        ciphertext[0] = 9;
        sealed.ciphertext()[0] = 9;
        sealed.nonce()[0] = 9;

        assertThat(sealed.ciphertext()).containsExactly(1);
        assertThat(sealed.nonce()).containsExactly(2);
    }

    @Test
    void aWindowStartsBeforeItEnds() {
        assertThatThrownBy(() -> new FetchWindow(Instant.EPOCH, Instant.EPOCH))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
