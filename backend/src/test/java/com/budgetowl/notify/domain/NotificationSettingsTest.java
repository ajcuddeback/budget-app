package com.budgetowl.notify.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

import com.budgetowl.bank.domain.SealedSecret;
import com.budgetowl.bank.domain.SecretBinding;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.util.ReflectionTestUtils;

/** One member's alert choices and destination (ADR-0074, notifications.md). */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class NotificationSettingsTest {

    private static final UUID USER = UUID.fromString("00000000-0000-0000-0000-00000000000a");
    private static final UUID HOUSEHOLD = UUID.fromString("00000000-0000-0000-0000-00000000000b");
    private static final Instant NOW = Instant.parse("2026-12-24T09:00:00Z");

    private static NotificationSettings fresh() {
        return NotificationSettings.newFor(USER, HOUSEHOLD);
    }

    private static SealedSecret sealed(String text, String keyId) {
        return new SealedSecret(
                text.getBytes(StandardCharsets.UTF_8),
                ("nonce-" + text).getBytes(StandardCharsets.UTF_8),
                keyId);
    }

    private static NotificationSettings withDestination(Optional<SealedSecret> token) {
        NotificationSettings settings = fresh();
        settings.sendTo(
                DestinationKind.NTFY, "ntfy.example.test", sealed("test-topic", "key-1"), token);
        return settings;
    }

    @Test
    void a_new_member_has_every_alert_off_one_day_ahead_and_no_destination() {
        NotificationSettings settings = fresh();

        assertThat(settings.userId()).isEqualTo(USER);
        assertThat(settings.householdId()).isEqualTo(HOUSEHOLD);
        assertThat(settings.billsDue()).isFalse();
        assertThat(settings.debtPaymentsDue()).isFalse();
        assertThat(settings.bankSync()).isFalse();
        assertThat(settings.systemHealth()).isFalse();
        assertThat(settings.includeDetails()).isFalse();
        assertThat(settings.leadDays()).isEqualTo(1);
        assertThat(settings.hasDestination()).isFalse();
        assertThat(settings.kind()).isEmpty();
        assertThat(settings.host()).isEmpty();
        assertThat(settings.hasToken()).isFalse();
        assertThat(settings.sealedTarget()).isEmpty();
        assertThat(settings.sealedToken()).isEmpty();
        assertThat(settings.version()).isZero();
    }

    @Test
    void a_member_and_a_household_are_required() {
        assertThatNullPointerException()
                .isThrownBy(() -> NotificationSettings.newFor(null, HOUSEHOLD));
        assertThatNullPointerException().isThrownBy(() -> NotificationSettings.newFor(USER, null));
    }

    @Test
    void each_alert_is_chosen_on_its_own() {
        NotificationSettings settings = fresh();

        settings.chooseAlerts(true, false, true, false);

        assertThat(settings.billsDue()).isTrue();
        assertThat(settings.debtPaymentsDue()).isFalse();
        assertThat(settings.bankSync()).isTrue();
        assertThat(settings.systemHealth()).isFalse();
    }

    @Test
    void the_other_alerts_are_chosen_on_their_own_too() {
        NotificationSettings settings = fresh();
        settings.chooseAlerts(true, false, true, false);

        settings.chooseAlerts(false, true, false, true);

        assertThat(settings.billsDue()).isFalse();
        assertThat(settings.debtPaymentsDue()).isTrue();
        assertThat(settings.bankSync()).isFalse();
        assertThat(settings.systemHealth()).isTrue();
    }

    @Test
    void details_can_be_included_and_left_out_again() {
        NotificationSettings settings = fresh();

        settings.includeDetails(true);
        assertThat(settings.includeDetails()).isTrue();

        settings.includeDetails(false);
        assertThat(settings.includeDetails()).isFalse();
    }

    @ParameterizedTest
    @ValueSource(ints = {1, 3})
    void a_reminder_goes_one_or_three_days_ahead(int days) {
        NotificationSettings settings = fresh();

        settings.remindDaysAhead(days);

        assertThat(settings.leadDays()).isEqualTo(days);
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 2, 4, 7, -1})
    void any_other_number_of_days_is_refused(int days) {
        NotificationSettings settings = fresh();

        assertThatIllegalArgumentException().isThrownBy(() -> settings.remindDaysAhead(days));
        assertThat(settings.leadDays()).isEqualTo(1);
    }

    @Test
    void a_destination_shows_its_kind_and_host_and_holds_its_url_only_sealed() {
        NotificationSettings settings = fresh();

        settings.sendTo(
                DestinationKind.WEBHOOK,
                "hooks.example.test:8443",
                sealed("test-hook", "key-1"),
                Optional.empty());

        assertThat(settings.hasDestination()).isTrue();
        assertThat(settings.kind()).contains(DestinationKind.WEBHOOK);
        assertThat(settings.host()).contains("hooks.example.test:8443");
        assertThat(settings.hasToken()).isFalse();
        assertThat(settings.sealedToken()).isEmpty();
        SealedSecret target = settings.sealedTarget().orElseThrow();
        assertThat(target.ciphertext()).isEqualTo("test-hook".getBytes(StandardCharsets.UTF_8));
        assertThat(target.nonce()).isEqualTo("nonce-test-hook".getBytes(StandardCharsets.UTF_8));
        assertThat(target.keyId()).isEqualTo("key-1");
    }

    @Test
    void a_destination_with_a_token_holds_the_token_sealed_as_well() {
        NotificationSettings settings = withDestination(Optional.of(sealed("test-token", "key-2")));

        assertThat(settings.hasToken()).isTrue();
        SealedSecret token = settings.sealedToken().orElseThrow();
        assertThat(token.ciphertext()).isEqualTo("test-token".getBytes(StandardCharsets.UTF_8));
        assertThat(token.nonce()).isEqualTo("nonce-test-token".getBytes(StandardCharsets.UTF_8));
        assertThat(token.keyId()).isEqualTo("key-2");
    }

    @Test
    void a_destination_needs_a_kind_a_host_and_a_target() {
        NotificationSettings settings = fresh();
        SealedSecret target = sealed("test-topic", "key-1");

        assertThatNullPointerException()
                .isThrownBy(() -> settings.sendTo(null, "h.test", target, Optional.empty()));
        assertThatNullPointerException()
                .isThrownBy(
                        () ->
                                settings.sendTo(
                                        DestinationKind.NTFY, null, target, Optional.empty()));
        assertThatNullPointerException()
                .isThrownBy(
                        () ->
                                settings.sendTo(
                                        DestinationKind.NTFY, "h.test", null, Optional.empty()));
    }

    @Test
    void a_new_destination_clears_the_old_ones_history_and_token() {
        NotificationSettings settings = withDestination(Optional.of(sealed("test-token", "key-1")));
        settings.recordSuccess(NOW.minusSeconds(60));
        settings.recordFailure(NOW, DeliveryFailure.REJECTED, 500);

        settings.sendTo(
                DestinationKind.WEBHOOK,
                "other.example.test",
                sealed("test-hook", "key-1"),
                Optional.empty());

        assertThat(settings.hasToken()).isFalse();
        assertThat(settings.lastSuccessAt()).isEmpty();
        assertThat(settings.lastFailureAt()).isEmpty();
        assertThat(settings.lastFailure()).isEmpty();
        assertThat(settings.lastFailureStatus()).isEmpty();
        assertThat(settings.consecutiveFailures()).isZero();
        assertThat(settings.retryAfter()).isEmpty();
        assertThat(settings.isBackingOff(NOW)).isFalse();
    }

    @Test
    void resealing_the_target_changes_only_its_key() {
        NotificationSettings settings = withDestination(Optional.of(sealed("test-token", "key-1")));
        settings.recordFailure(NOW, DeliveryFailure.UNREACHABLE, null);

        settings.resealTarget(sealed("test-topic-2", "key-2"));

        assertThat(settings.sealedTarget().orElseThrow().keyId()).isEqualTo("key-2");
        assertThat(settings.sealedTarget().orElseThrow().ciphertext())
                .isEqualTo("test-topic-2".getBytes(StandardCharsets.UTF_8));
        assertThat(settings.sealedToken().orElseThrow().keyId()).isEqualTo("key-1");
        assertThat(settings.kind()).contains(DestinationKind.NTFY);
        assertThat(settings.consecutiveFailures()).isEqualTo(1);
    }

    @Test
    void resealing_the_token_changes_only_the_token() {
        NotificationSettings settings = withDestination(Optional.of(sealed("test-token", "key-1")));

        settings.resealToken(sealed("test-token-2", "key-2"));

        assertThat(settings.sealedToken().orElseThrow().keyId()).isEqualTo("key-2");
        assertThat(settings.sealedToken().orElseThrow().ciphertext())
                .isEqualTo("test-token-2".getBytes(StandardCharsets.UTF_8));
        assertThat(settings.sealedTarget().orElseThrow().keyId()).isEqualTo("key-1");
    }

    @Test
    void resealing_needs_something_to_seal() {
        NotificationSettings settings = withDestination(Optional.empty());

        assertThatNullPointerException().isThrownBy(() -> settings.resealTarget(null));
        assertThatNullPointerException().isThrownBy(() -> settings.resealToken(null));
    }

    @Test
    void removing_the_destination_forgets_it_and_its_history_but_keeps_the_alerts() {
        NotificationSettings settings = withDestination(Optional.of(sealed("test-token", "key-1")));
        settings.chooseAlerts(true, true, false, false);
        settings.recordSuccess(NOW.minusSeconds(60));
        settings.recordFailure(NOW, DeliveryFailure.REJECTED, 404);

        settings.removeDestination();

        assertThat(settings.hasDestination()).isFalse();
        assertThat(settings.kind()).isEmpty();
        assertThat(settings.host()).isEmpty();
        assertThat(settings.sealedTarget()).isEmpty();
        assertThat(settings.sealedToken()).isEmpty();
        assertThat(settings.hasToken()).isFalse();
        assertThat(settings.lastSuccessAt()).isEmpty();
        assertThat(settings.lastFailureAt()).isEmpty();
        assertThat(settings.lastFailure()).isEmpty();
        assertThat(settings.lastFailureStatus()).isEmpty();
        assertThat(settings.consecutiveFailures()).isZero();
        assertThat(settings.retryAfter()).isEmpty();
        assertThat(settings.billsDue()).isTrue();
        assertThat(settings.debtPaymentsDue()).isTrue();
    }

    @Test
    void the_url_and_the_token_are_sealed_for_different_purposes_bound_to_this_member() {
        NotificationSettings settings = fresh();

        assertThat(settings.targetBinding())
                .isEqualTo(new SecretBinding(NotificationSettings.TARGET_PURPOSE, USER, HOUSEHOLD));
        assertThat(settings.tokenBinding())
                .isEqualTo(new SecretBinding(NotificationSettings.TOKEN_PURPOSE, USER, HOUSEHOLD));
    }

    @Test
    void a_failure_is_recorded_with_its_status_and_a_first_wait_of_fifteen_minutes() {
        NotificationSettings settings = withDestination(Optional.empty());

        settings.recordFailure(NOW, DeliveryFailure.REJECTED, 503);

        assertThat(settings.lastFailureAt()).contains(NOW);
        assertThat(settings.lastFailure()).contains(DeliveryFailure.REJECTED);
        assertThat(settings.lastFailureStatus()).contains(503);
        assertThat(settings.consecutiveFailures()).isEqualTo(1);
        assertThat(settings.retryAfter()).contains(NOW.plus(Duration.ofMinutes(15)));
    }

    @Test
    void a_second_failure_in_a_row_waits_twice_as_long() {
        NotificationSettings settings = withDestination(Optional.empty());
        settings.recordFailure(NOW.minusSeconds(3600), DeliveryFailure.UNREACHABLE, null);

        settings.recordFailure(NOW, DeliveryFailure.UNREACHABLE, null);

        assertThat(settings.consecutiveFailures()).isEqualTo(2);
        assertThat(settings.lastFailureStatus()).isEmpty();
        assertThat(settings.retryAfter()).contains(NOW.plus(Duration.ofMinutes(30)));
    }

    @Test
    void a_failure_needs_a_time_and_a_reason() {
        NotificationSettings settings = withDestination(Optional.empty());

        assertThatNullPointerException()
                .isThrownBy(() -> settings.recordFailure(null, DeliveryFailure.REJECTED, 500));
        assertThatNullPointerException().isThrownBy(() -> settings.recordFailure(NOW, null, null));
    }

    @Test
    void the_count_of_failures_stops_at_a_thousand() {
        NotificationSettings settings = withDestination(Optional.empty());

        for (int i = 0; i < 1_001; i++) {
            settings.recordFailure(NOW, DeliveryFailure.UNREACHABLE, null);
        }

        assertThat(settings.consecutiveFailures()).isEqualTo(1_000);
        assertThat(settings.retryAfter()).contains(NOW.plus(Duration.ofHours(12)));
    }

    @Test
    void a_success_ends_the_run_of_failures_and_the_wait_but_keeps_the_last_failure() {
        NotificationSettings settings = withDestination(Optional.empty());
        settings.recordFailure(NOW.minusSeconds(60), DeliveryFailure.UNREACHABLE, null);
        settings.recordFailure(NOW.minusSeconds(30), DeliveryFailure.UNREACHABLE, null);

        settings.recordSuccess(NOW);

        assertThat(settings.lastSuccessAt()).contains(NOW);
        assertThat(settings.consecutiveFailures()).isZero();
        assertThat(settings.retryAfter()).isEmpty();
        assertThat(settings.isBackingOff(NOW.minusSeconds(1))).isFalse();
        assertThat(settings.lastFailure()).contains(DeliveryFailure.UNREACHABLE);
    }

    @Test
    void a_success_needs_a_time() {
        NotificationSettings settings = withDestination(Optional.empty());

        assertThatNullPointerException().isThrownBy(() -> settings.recordSuccess(null));
    }

    @Test
    void it_backs_off_until_the_retry_time_and_not_from_that_instant() {
        NotificationSettings settings = withDestination(Optional.empty());
        settings.recordFailure(NOW, DeliveryFailure.UNREACHABLE, null);
        Instant retry = NOW.plus(Duration.ofMinutes(15));

        assertThat(settings.isBackingOff(retry.minusNanos(1))).isTrue();
        assertThat(settings.isBackingOff(retry)).isFalse();
        assertThat(settings.isBackingOff(retry.plusSeconds(1))).isFalse();
    }

    @Test
    void with_no_failure_it_never_backs_off() {
        assertThat(withDestination(Optional.empty()).isBackingOff(NOW)).isFalse();
    }

    @ParameterizedTest
    @CsvSource({
        "0, PT15M",
        "1, PT15M",
        "2, PT30M",
        "3, PT1H",
        "4, PT2H",
        "5, PT4H",
        "6, PT8H",
        "7, PT12H",
        "8, PT12H",
        "1000, PT12H"
    })
    void the_wait_doubles_from_fifteen_minutes_and_stops_at_twelve_hours(
            int failures, Duration wait) {
        assertThat(NotificationSettings.backoff(failures)).isEqualTo(wait);
    }

    @Test
    void a_saved_row_reports_its_version() {
        NotificationSettings settings = fresh();
        ReflectionTestUtils.setField(settings, "version", 3L);

        assertThat(settings.version()).isEqualTo(3L);
    }

    @Test
    void its_text_names_the_member_and_kind_and_no_host() {
        NotificationSettings settings = withDestination(Optional.empty());

        assertThat(settings.toString())
                .isEqualTo("NotificationSettings[userId=" + USER + ", kind=NTFY]")
                .doesNotContain("ntfy.example.test");
    }
}
