package com.budgetowl.api;

import static org.assertj.core.api.Assertions.assertThat;

import com.budgetowl.instance.service.InstanceTimeZone;
import java.time.ZoneId;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/** The instance's time zone, set from the admin console (ADR-0053). */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class InstanceTimeZoneIT extends ApiTestBase {

    @Autowired private InstanceTimeZone timeZone;

    /** The zone is instance-wide state, shared with every other test in this context. */
    @AfterEach
    void back_to_utc() {
        timeZone.use("UTC");
    }

    private ApiResponse patch(ApiClient client, String body) {
        return client.patch("/api/admin/settings", body);
    }

    private static String zoneBody(String zone, long version) {
        return "{\"timeZone\":" + zone + ",\"version\":" + version + "}";
    }

    @Test
    void a_new_instance_has_no_zone_chosen_and_reads_utc() {
        Household household = seedHousehold();

        assertThat(household.owner().get("/api/admin/settings").body())
                .contains("\"timeZone\":null");
        assertThat(timeZone.clock().getZone()).isEqualTo(ZoneId.of("UTC"));
    }

    @Test
    void the_administrator_sets_it_and_the_clock_follows_without_a_restart() {
        Household household = seedHousehold();
        long version = household.owner().get("/api/admin/settings").numberField("version");

        ApiResponse saved = patch(household.owner(), zoneBody("\"America/New_York\"", version));

        assertThat(saved.status()).isEqualTo(200);
        assertThat(saved.stringField("timeZone")).isEqualTo("America/New_York");
        assertThat(household.owner().get("/api/admin/settings").stringField("timeZone"))
                .isEqualTo("America/New_York");
        assertThat(timeZone.clock().getZone()).isEqualTo(ZoneId.of("America/New_York"));
    }

    @Test
    void anyone_else_is_refused_and_nothing_changes() {
        Household household = seedHousehold();
        long version = household.owner().get("/api/admin/settings").numberField("version");

        ApiResponse byMember = patch(household.member(), zoneBody("\"Asia/Tokyo\"", version));

        assertThat(byMember.status()).isEqualTo(403);
        assertThat(household.owner().get("/api/admin/settings").body())
                .contains("\"timeZone\":null");
        assertThat(timeZone.clock().getZone()).isEqualTo(ZoneId.of("UTC"));
    }

    @Test
    void a_name_that_is_not_a_zone_is_refused_and_nothing_changes() {
        Household household = seedHousehold();
        long version = household.owner().get("/api/admin/settings").numberField("version");

        for (String junk :
                new String[] {
                    "\"Mars/Olympus_Mons\"",
                    "\"\"",
                    "\"   \"",
                    "\"+05:00\"",
                    "\"UTC+5\"",
                    "\"Z\"",
                    "\"america/new_york\"",
                    "\"" + "x".repeat(65) + "\"",
                }) {
            ApiResponse refused = patch(household.owner(), zoneBody(junk, version));

            assertThat(refused.status()).as(junk).isEqualTo(400);
        }
        assertThat(household.owner().get("/api/admin/settings").body())
                .contains("\"timeZone\":null");
        assertThat(timeZone.clock().getZone()).isEqualTo(ZoneId.of("UTC"));
    }

    @Test
    void leaving_it_out_leaves_it_as_it_is() {
        Household household = seedHousehold();
        long version = household.owner().get("/api/admin/settings").numberField("version");
        ApiResponse set = patch(household.owner(), zoneBody("\"Europe/Paris\"", version));

        ApiResponse other =
                patch(
                        household.owner(),
                        "{\"registrationOpen\":true,\"version\":"
                                + set.numberField("version")
                                + "}");

        assertThat(other.status()).isEqualTo(200);
        assertThat(other.stringField("timeZone")).isEqualTo("Europe/Paris");
        assertThat(timeZone.clock().getZone()).isEqualTo(ZoneId.of("Europe/Paris"));
    }
}
