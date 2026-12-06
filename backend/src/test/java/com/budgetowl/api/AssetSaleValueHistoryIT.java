package com.budgetowl.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.UUID;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Value over time after a whole sale (#105), over real HTTP: a home sold today drops to zero on
 * its kind's chart and its own line, the days before stay, a sale before the range's start reads
 * zero from the start, and undoing the sale puts the line back.
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class AssetSaleValueHistoryIT extends ApiTestBase {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private static final LocalDate TODAY = LocalDate.now(ZoneOffset.UTC);

    @Test
    void a_home_sold_today_drops_to_zero_today_on_the_kind_chart_and_its_own_line() {
        Household household = seedHousehold();
        UUID home = createHome(household.owner(), "Home", "410000.00", TODAY.minusDays(60));
        createHome(household.owner(), "Cabin", "90000.00", TODAY.minusDays(60));

        sell(household.owner(), home, TODAY);

        JsonNode kind =
                json(household.owner().get("/api/assets/values/history?kind=PROPERTY&range=3m"));
        JsonNode homeLine = line(kind, "Home");
        // Worth its value up to the day before, nothing from the day it was sold.
        assertThat(valueOn(homeLine, TODAY.minusDays(1))).isEqualByComparingTo("410000");
        // The line ends on the latest day anywhere on Earth, which may be tomorrow in UTC.
        assertThat(LocalDate.parse(last(homeLine).path("day").asString())).isAfterOrEqualTo(TODAY);
        assertThat(valueOn(homeLine, TODAY)).isEqualByComparingTo("0");
        assertThat(value(last(homeLine))).isEqualByComparingTo("0");
        // The kind's total follows: only the cabin is left today, and the home counted before.
        JsonNode total = kind.path("total");
        assertThat(value(last(total))).isEqualByComparingTo("90000");
        assertThat(valueOn(total, TODAY.minusDays(1))).isEqualByComparingTo("500000");

        JsonNode own =
                json(
                        household
                                .owner()
                                .get("/api/assets/" + home + "/value-history?range=3m"));
        assertThat(value(last(own.path("points")))).isEqualByComparingTo("0");
    }

    @Test
    void a_sale_before_the_ranges_start_reads_zero_from_the_start_and_undo_restores_it() {
        Household household = seedHousehold();
        UUID home = createHome(household.owner(), "Home", "410000.00", TODAY.minusDays(100));
        createHome(household.owner(), "Cabin", "90000.00", TODAY.minusDays(100));

        sell(household.owner(), home, TODAY.minusDays(20));

        JsonNode week =
                json(household.owner().get("/api/assets/values/history?kind=PROPERTY&range=1w"));
        JsonNode homeLine = line(week, "Home");
        assertThat(homeLine.path("points").get(0).path("day").asString())
                .isEqualTo(TODAY.minusDays(7).toString());
        assertThat(value(homeLine.path("points").get(0))).isEqualByComparingTo("0");
        assertThat(value(last(homeLine))).isEqualByComparingTo("0");
        assertThat(value(last(week.path("total")))).isEqualByComparingTo("90000");

        assertThat(household.owner().delete("/api/assets/" + home + "/sale").status())
                .isEqualTo(204);
        JsonNode restored =
                json(household.owner().get("/api/assets/values/history?kind=PROPERTY&range=1w"));
        assertThat(value(last(line(restored, "Home")))).isEqualByComparingTo("410000");
        assertThat(value(last(restored.path("total")))).isEqualByComparingTo("500000");
    }

    private void sell(ApiClient owner, UUID home, LocalDate day) {
        ApiResponse sold =
                owner.post(
                        "/api/assets/" + home + "/sale",
                        "{\"date\":\"%s\",\"amount\":\"400000.00\"}".formatted(day));
        assertThat(sold.status()).as(sold.body()).isEqualTo(200);
    }

    private UUID createHome(ApiClient owner, String name, String value, LocalDate valued) {
        ApiResponse created =
                owner.post(
                        "/api/assets",
                        """
                        {"name":"%s","kind":"PROPERTY","valuation":"MANUAL","value":"%s",
                         "valueAsOf":"%s"}
                        """
                                .formatted(name, value, valued));
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        return UUID.fromString(created.stringField("id"));
    }

    private static JsonNode line(JsonNode kindHistory, String name) {
        for (JsonNode series : kindHistory.path("series")) {
            if (name.equals(series.path("name").asString())) {
                return series;
            }
        }
        throw new AssertionError("no line named " + name + " in " + kindHistory);
    }

    /** The last point of a line given as `{points: [...]}` or as the array itself. */
    private static JsonNode last(JsonNode lineOrPoints) {
        JsonNode points = lineOrPoints.has("points") ? lineOrPoints.path("points") : lineOrPoints;
        return points.get(points.size() - 1);
    }

    /** The value a step line carries on a day: that of the last point on or before it. */
    private static BigDecimal valueOn(JsonNode lineOrPoints, LocalDate day) {
        JsonNode points = lineOrPoints.has("points") ? lineOrPoints.path("points") : lineOrPoints;
        BigDecimal found = null;
        for (JsonNode point : points) {
            if (!LocalDate.parse(point.path("day").asString()).isAfter(day)) {
                found = value(point);
            }
        }
        assertThat(found).as("a point on or before " + day).isNotNull();
        return found;
    }

    private static BigDecimal value(JsonNode point) {
        return new BigDecimal(point.path("value").asString());
    }

    private static JsonNode json(ApiResponse response) {
        return JSON.readTree(response.body());
    }
}
