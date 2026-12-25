package com.budgetowl.auth.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.budgetowl.auth.domain.CredentialTransport;
import com.budgetowl.auth.domain.PasswordCredential;
import com.budgetowl.auth.domain.UserAccount;
import com.budgetowl.auth.persistence.PasswordCredentialRepository;
import com.budgetowl.auth.persistence.UserAccountRepository;
import com.budgetowl.common.AuthenticationFailedException;
import com.budgetowl.config.SecurityProperties;
import jakarta.persistence.EntityManager;
import java.lang.reflect.Field;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.DelegatingPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.crypto.password.Pbkdf2PasswordEncoder;

/**
 * The one behaviour that cannot be seen from outside: <b>a password comparison happens on every
 * path</b>, including the ones where there was nothing to compare against.
 *
 * <p>An integration test can show that the two responses are identical and that the two take
 * roughly the same time. Only this can show <em>why</em> — that the dummy comparison is actually
 * being run — which is what stops someone deleting it as dead code.
 *
 * <p>The encoder here counts its calls. The repositories are stubbed because the point is what the
 * service does when they find nothing, which is awkward to arrange with the real ones.
 */
class AuthenticationServiceTest {

    private final UserAccountRepository users = Mockito.mock(UserAccountRepository.class);
    private final PasswordCredentialRepository credentials =
            Mockito.mock(PasswordCredentialRepository.class);
    private final com.budgetowl.instance.persistence.InstanceSettingsRepository settings =
            Mockito.mock(com.budgetowl.instance.persistence.InstanceSettingsRepository.class);

    private final AtomicInteger comparisons = new AtomicInteger();
    private final PasswordEncoder countingEncoder =
            new PasswordEncoder() {
                @Override
                public String encode(CharSequence rawPassword) {
                    return "{counted}" + rawPassword;
                }

                @Override
                public boolean matches(CharSequence rawPassword, String encodedPassword) {
                    comparisons.incrementAndGet();
                    return encodedPassword.equals("{counted}" + rawPassword);
                }
            };

    private AuthenticationService service;

    @BeforeEach
    void buildService() {
        when(settings.findCurrent()).thenReturn(Optional.empty());
        service =
                new AuthenticationService(
                        users,
                        credentials,
                        settings,
                        countingEncoder,
                        new AuthRateLimiter(properties(), Clock.systemUTC()),
                        Mockito.mock(EntityManager.class),
                        new PasswordHashUpgrader(credentials, countingEncoder));
        comparisons.set(0);
    }

    @Test
    void comparesAPasswordEvenWhenNoSuchUserExists() {
        when(credentials.findByEmail(anyString())).thenReturn(Optional.empty());

        assertThatThrownBy(() -> authenticate("nobody@example.com", "a-example-passphrase"))
                .isInstanceOf(AuthenticationFailedException.class);

        assertThat(comparisons.get())
                .as(
                        "without this, 'no such user' returns in a millisecond and 'wrong password'"
                                + " does not — a difference measurable across the internet")
                .isEqualTo(1);
    }

    @Test
    void comparesAPasswordEvenWhenTheUserHasNoneSet() {
        when(credentials.findByEmail(anyString()))
                .thenReturn(Optional.of(credentialWithHash(null)));

        assertThatThrownBy(() -> authenticate("oidc@example.com", "a-example-passphrase"))
                .isInstanceOf(AuthenticationFailedException.class);

        assertThat(comparisons.get())
                .as("an OIDC-provisioned user with no password must not be distinguishable")
                .isEqualTo(1);
    }

    @Test
    void comparesExactlyOncePerAttemptForAWrongPassword() {
        when(credentials.findByEmail(anyString()))
                .thenReturn(Optional.of(credentialWithHash("{counted}the-right-example-one")));

        assertThatThrownBy(() -> authenticate("ada@example.com", "the-wrong-example-one"))
                .isInstanceOf(AuthenticationFailedException.class);

        assertThat(comparisons.get()).isEqualTo(1);
    }

    @Test
    void refusesADisabledUserWithTheSameFailureAsAWrongPassword() {
        when(credentials.findByEmail(anyString()))
                .thenReturn(Optional.of(credentialWithHash("{counted}the-right-example-one")));
        UserAccount disabled = UserAccount.member("ada@example.com", "Ada");
        disabled.disable();
        when(users.findByEmail(anyString())).thenReturn(Optional.of(disabled));

        assertThatThrownBy(() -> authenticate("ada@example.com", "the-right-example-one"))
                .as("'this account is disabled' confirms that the address exists")
                .isInstanceOf(AuthenticationFailedException.class);
    }

    @Test
    void refusesAnOverlongPasswordWithoutAskingTheEncoderToHashIt() {
        when(credentials.findByEmail(anyString()))
                .thenReturn(Optional.of(credentialWithHash("{counted}the-right-example-one")));

        assertThatThrownBy(() -> authenticate("ada@example.com", "x".repeat(200)))
                .isInstanceOf(AuthenticationFailedException.class);

        assertThat(comparisons.get())
                .as("still one comparison, so the timing does not give the refusal away")
                .isEqualTo(1);
    }

    // ------------------------------------------------------------- upgrading a weaker hash

    private static final UUID ADA = UUID.fromString("00000000-0000-4000-8000-0000000000ad");
    private static final String ADA_SECRET = "the-right-example-one";

    /**
     * The production encoder's shape (SecurityConfig.delegatingPasswordEncoder) at a given cost.
     * Built here because that factory is package-private to {@code config}.
     */
    private static PasswordEncoder productionShapeAt(int bcryptStrength) {
        return new DelegatingPasswordEncoder(
                "bcrypt",
                Map.of(
                        "bcrypt",
                        new BCryptPasswordEncoder(bcryptStrength),
                        "pbkdf2",
                        Pbkdf2PasswordEncoder.defaultsForSpringSecurity_v5_8()));
    }

    private AuthenticationService serviceWith(PasswordEncoder encoder) {
        UserAccount ada = UserAccount.member("ada@example.com", "Ada");
        setField(UserAccount.class, ada, "id", ADA);
        when(users.findByEmail(anyString())).thenReturn(Optional.of(ada));
        return new AuthenticationService(
                users,
                credentials,
                settings,
                encoder,
                new AuthRateLimiter(properties(), Clock.systemUTC()),
                Mockito.mock(EntityManager.class),
                new PasswordHashUpgrader(credentials, encoder));
    }

    /**
     * An install that ran with {@code BCRYPT_STRENGTH=10} and upgrades to a release that refuses
     * anything under 12: its users still sign in, and each one's hash moves to cost 12 as they do.
     */
    @Test
    void signsInWithAHashMadeAtALowerCostAndStoresOneAtTheCurrentCost() {
        String atCostTen = "{bcrypt}" + new BCryptPasswordEncoder(10).encode(ADA_SECRET);
        when(credentials.findByEmail(anyString()))
                .thenReturn(Optional.of(credential(ADA, atCostTen)));
        when(credentials.upgradePassword(eq(ADA), eq(atCostTen), anyString())).thenReturn(1);
        PasswordEncoder atTwelve = productionShapeAt(SecurityProperties.MINIMUM_BCRYPT_STRENGTH);

        serviceWith(atTwelve)
                .authenticate(
                        "ada@example.com", ADA_SECRET, "198.51.100.7", CredentialTransport.SESSION);

        ArgumentCaptor<String> upgraded = ArgumentCaptor.forClass(String.class);
        verify(credentials).upgradePassword(eq(ADA), eq(atCostTen), upgraded.capture());
        assertThat(upgraded.getValue()).startsWith("{bcrypt}$2a$12$");
        assertThat(atTwelve.matches(ADA_SECRET, upgraded.getValue())).isTrue();
        assertThat(atTwelve.upgradeEncoding(upgraded.getValue())).isFalse();
    }

    @Test
    void movesAHashFromAnOlderAlgorithmToBcryptOnSignIn() {
        String pbkdf2 =
                "{pbkdf2}"
                        + Pbkdf2PasswordEncoder.defaultsForSpringSecurity_v5_8().encode(ADA_SECRET);
        when(credentials.findByEmail(anyString())).thenReturn(Optional.of(credential(ADA, pbkdf2)));
        when(credentials.upgradePassword(eq(ADA), eq(pbkdf2), anyString())).thenReturn(1);

        serviceWith(productionShapeAt(4))
                .authenticate(
                        "ada@example.com", ADA_SECRET, "198.51.100.7", CredentialTransport.BEARER);

        verify(credentials).upgradePassword(eq(ADA), eq(pbkdf2), anyString());
    }

    @Test
    void neverRewritesAHashAlreadyAtTheCurrentCost() {
        PasswordEncoder encoder = productionShapeAt(4);
        when(credentials.findByEmail(anyString()))
                .thenReturn(Optional.of(credential(ADA, encoder.encode(ADA_SECRET))));

        serviceWith(encoder)
                .authenticate(
                        "ada@example.com", ADA_SECRET, "198.51.100.7", CredentialTransport.SESSION);

        verify(credentials, never()).upgradePassword(any(), any(), any());
    }

    @Test
    void neverRewritesAWeakerHashOnAWrongPassword() {
        String atCostFour = "{bcrypt}" + new BCryptPasswordEncoder(4).encode(ADA_SECRET);
        when(credentials.findByEmail(anyString()))
                .thenReturn(Optional.of(credential(ADA, atCostFour)));

        assertThatThrownBy(
                        () ->
                                serviceWith(productionShapeAt(5))
                                        .authenticate(
                                                "ada@example.com",
                                                "the-wrong-example-one",
                                                "198.51.100.7",
                                                CredentialTransport.SESSION))
                .isInstanceOf(AuthenticationFailedException.class);

        verify(credentials, never()).upgradePassword(any(), any(), any());
    }

    @Test
    void neverRewritesTheHashOfADisabledUser() {
        String atCostFour = "{bcrypt}" + new BCryptPasswordEncoder(4).encode(ADA_SECRET);
        when(credentials.findByEmail(anyString()))
                .thenReturn(Optional.of(credential(ADA, atCostFour)));
        AuthenticationService atFive = serviceWith(productionShapeAt(5));
        UserAccount disabled = UserAccount.member("ada@example.com", "Ada");
        disabled.disable();
        when(users.findByEmail(anyString())).thenReturn(Optional.of(disabled));

        assertThatThrownBy(
                        () ->
                                atFive.authenticate(
                                        "ada@example.com",
                                        ADA_SECRET,
                                        "198.51.100.7",
                                        CredentialTransport.SESSION))
                .isInstanceOf(AuthenticationFailedException.class);

        verify(credentials, never()).upgradePassword(any(), any(), any());
    }

    @Test
    void stillSignsInWhenAPasswordChangeWonTheRaceToTheRow() {
        // upgradePassword matched no row: the hash it read is no longer the stored one. The
        // sign-in was against a password that was right when it was checked; it is not undone.
        String atCostFour = "{bcrypt}" + new BCryptPasswordEncoder(4).encode(ADA_SECRET);
        when(credentials.findByEmail(anyString()))
                .thenReturn(Optional.of(credential(ADA, atCostFour)));
        when(credentials.upgradePassword(any(), any(), any())).thenReturn(0);

        assertThat(
                        serviceWith(productionShapeAt(5))
                                .authenticate(
                                        "ada@example.com",
                                        ADA_SECRET,
                                        "198.51.100.7",
                                        CredentialTransport.SESSION))
                .isNotNull();
    }

    @Test
    void stillSignsInWhenStoringTheStrongerHashFails() {
        // A locked row, a full disk, a read-only failover: a correct password is still correct.
        String atCostFour = "{bcrypt}" + new BCryptPasswordEncoder(4).encode(ADA_SECRET);
        when(credentials.findByEmail(anyString()))
                .thenReturn(Optional.of(credential(ADA, atCostFour)));
        when(credentials.upgradePassword(any(), any(), any()))
                .thenThrow(new org.springframework.dao.CannotAcquireLockException("row locked"));

        assertThat(
                        serviceWith(productionShapeAt(5))
                                .authenticate(
                                        "ada@example.com",
                                        ADA_SECRET,
                                        "198.51.100.7",
                                        CredentialTransport.SESSION))
                .isNotNull();
        verify(credentials).upgradePassword(eq(ADA), eq(atCostFour), anyString());
    }

    /**
     * Forms the production encoder has no reader for. Each made {@code matches} throw, which was a
     * 500 on the sign-in route; now it is the same failure as a wrong password.
     */
    @Test
    void refusesAHashInAFormTheEncoderCannotReadAsAnOrdinaryFailure() {
        String bare = new BCryptPasswordEncoder(4).encode(ADA_SECRET);
        for (String unreadable :
                List.of(
                        "{argon2}$argon2id$v=19$m=16384,t=2,p=1$c2FsdHNhbHQ$aGFzaGhhc2g",
                        "{scrypt}$e0801$c2FsdHNhbHQ=$aGFzaGhhc2g=",
                        "{sha256}0123456789abcdef0123456789abcdef",
                        bare)) {
            when(credentials.findByEmail(anyString()))
                    .thenReturn(Optional.of(credential(ADA, unreadable)));

            assertThatThrownBy(
                            () ->
                                    serviceWith(productionShapeAt(4))
                                            .authenticate(
                                                    "ada@example.com",
                                                    ADA_SECRET,
                                                    "198.51.100.7",
                                                    CredentialTransport.SESSION))
                    .as(unreadable)
                    .isInstanceOf(AuthenticationFailedException.class);
        }
        verify(credentials, never()).upgradePassword(any(), any(), any());
    }

    private static PasswordCredential credential(UUID userId, String hash) {
        PasswordCredential credential = credentialWithHash(hash);
        setField(PasswordCredential.class, credential, "userId", userId);
        return credential;
    }

    private static <T> void setField(Class<T> type, T target, String name, Object value) {
        try {
            Field field = type.getDeclaredField(name);
            field.setAccessible(true);
            field.set(target, value);
        } catch (ReflectiveOperationException cannotSet) {
            throw new IllegalStateException(cannotSet);
        }
    }

    private void authenticate(String email, String password) {
        service.authenticate(email, password, "198.51.100.7", CredentialTransport.SESSION);
    }

    private static PasswordCredential credentialWithHash(String hash) {
        try {
            var constructor = PasswordCredential.class.getDeclaredConstructor();
            constructor.setAccessible(true);
            PasswordCredential credential = constructor.newInstance();
            Field field = PasswordCredential.class.getDeclaredField("passwordHash");
            field.setAccessible(true);
            field.set(credential, hash);
            return credential;
        } catch (ReflectiveOperationException cannotBuild) {
            throw new IllegalStateException(cannotBuild);
        }
    }

    private static SecurityProperties properties() {
        return new SecurityProperties(
                SecurityProperties.MINIMUM_BCRYPT_STRENGTH,
                new SecurityProperties.Session(Duration.ofHours(12)),
                new SecurityProperties.Token(Duration.ofDays(30), Duration.ofDays(180)),
                new SecurityProperties.RateLimit(
                        100, Duration.ofSeconds(1), Duration.ofMinutes(1)));
    }
}
