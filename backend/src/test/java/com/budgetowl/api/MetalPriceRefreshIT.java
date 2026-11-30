package com.budgetowl.api;

import static org.assertj.core.api.Assertions.assertThat;

import com.budgetowl.config.MetalPriceProperties;
import com.budgetowl.household.service.MembershipService;
import com.budgetowl.instance.domain.Metal;
import com.budgetowl.instance.persistence.InstanceSettingsRepository;
import com.budgetowl.instance.persistence.MetalPriceRepository;
import com.budgetowl.instance.service.MetalPriceService;
import com.budgetowl.instance.service.MetalPriceSource;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.PlatformTransactionManager;

/**
 * The background refresh against the real database and a stub provider (ADR-0049). The provider is
 * a fake: no test reaches the internet, and the application's own scheduler is off in the suite.
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class MetalPriceRefreshIT extends ApiTestBase {

    @Autowired private MetalPriceRepository prices;
    @Autowired private InstanceSettingsRepository settings;
    @Autowired private MembershipService memberships;
    @Autowired private MetalPriceProperties properties;
    @Autowired private PlatformTransactionManager transactionManager;

    private final MovableClock clock = new MovableClock();
    private final FakeSource provider = new FakeSource();
    private MetalPriceService service;

    @BeforeEach
    void build() {
        service =
                new MetalPriceService(
                        prices,
                        settings,
                        memberships,
                        provider,
                        properties,
                        transactionManager,
                        clock);
        for (Metal metal : Metal.values()) {
            provider.prices.put(metal, new BigDecimal("100.00"));
        }
        provider.prices.put(Metal.GOLD, new BigDecimal("2341.10"));
    }

    @Test
    void with_live_prices_off_nothing_is_requested() {
        assertThat(service.refreshIfDue()).isZero();

        assertThat(provider.asked).isEmpty();
    }

    @Test
    void with_them_on_each_metal_is_asked_for_once_and_stored() {
        switchOn();

        assertThat(service.refreshIfDue()).isEqualTo(4);

        assertThat(provider.asked)
                .containsExactly(Metal.GOLD, Metal.SILVER, Metal.PLATINUM, Metal.PALLADIUM);
        assertThat(service.latest().get(Metal.GOLD).price()).isEqualByComparingTo("2341.10");
    }

    @Test
    void a_price_is_not_fetched_again_until_it_is_four_hours_old() {
        switchOn();
        service.refreshIfDue();
        provider.asked.clear();

        clock.advance(Duration.ofHours(3));
        assertThat(service.refreshIfDue()).isZero();
        clock.advance(Duration.ofHours(1));
        assertThat(service.refreshIfDue()).isEqualTo(4);
    }

    @Test
    void an_absurd_price_is_refused_and_the_last_good_one_kept() {
        switchOn();
        service.refreshIfDue();
        clock.advance(Duration.ofHours(5));
        provider.prices.put(Metal.GOLD, new BigDecimal("23411.00"));

        service.refreshIfDue();

        assertThat(service.latest().get(Metal.GOLD).price()).isEqualByComparingTo("2341.10");
    }

    @Test
    void a_failed_fetch_waits_half_an_hour_before_the_next_try() {
        switchOn();
        provider.failing = true;
        service.refreshIfDue();
        provider.asked.clear();

        clock.advance(Duration.ofMinutes(10));
        service.refreshIfDue();
        assertThat(provider.asked).isEmpty();

        clock.advance(Duration.ofMinutes(25));
        provider.failing = false;
        assertThat(service.refreshIfDue()).isEqualTo(4);
        assertThat(service.latest()).hasSize(4);
    }

    private void switchOn() {
        jdbc.update("UPDATE instance_settings SET metal_prices_enabled = true");
    }

    /** Answers every metal with the price set for it, or fails. Records what it was asked. */
    private final class FakeSource implements MetalPriceSource {

        final Map<Metal, BigDecimal> prices = new EnumMap<>(Metal.class);
        final List<Metal> asked = new CopyOnWriteArrayList<>();
        volatile boolean failing;

        @Override
        public String host() {
            return "prices.example";
        }

        @Override
        public Quote fetch(Metal metal) throws Unavailable {
            asked.add(metal);
            if (failing) {
                throw new Unavailable("unreachable");
            }
            return new Quote(metal, prices.get(metal), clock.instant());
        }
    }

    private static final class MovableClock extends Clock {

        private Instant now = Instant.now();

        void advance(Duration by) {
            now = now.plus(by);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }
}
