package com.budgetowl.notify.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.budgetowl.api.ApiResponse;
import com.budgetowl.api.ApiTestBase;
import org.junit.jupiter.api.Test;

/**
 * The notifications switch on an instance with <b>no</b> instance key (ADR-0074 decision 2): the
 * default test context, which sets none.
 */
class NotificationAdminIT extends ApiTestBase {

    @Test
    void turningNotificationsOnWithoutTheKeyIsRefused() {
        Household household = seedHousehold();
        long version = household.owner().get("/api/admin/settings").numberField("version");

        ApiResponse on =
                household
                        .owner()
                        .patch(
                                "/api/admin/settings",
                                "{\"notificationsEnabled\":true,\"version\":%d}"
                                        .formatted(version));

        assertThat(on.status()).isEqualTo(422);
        assertThat(on.body()).contains("notifications-no-key").contains("notificationsEnabled");
        assertThat(household.owner().get("/api/admin/settings").body())
                .contains("\"notificationsEnabled\":false")
                .contains("\"notificationsConfigured\":false");
    }

    @Test
    void turningThemOffWithoutTheKeyIsAllowed() {
        Household household = seedHousehold();
        long version = household.owner().get("/api/admin/settings").numberField("version");

        ApiResponse off =
                household
                        .owner()
                        .patch(
                                "/api/admin/settings",
                                "{\"notificationsEnabled\":false,\"version\":%d}"
                                        .formatted(version));

        assertThat(off.status()).isEqualTo(200);
    }
}
