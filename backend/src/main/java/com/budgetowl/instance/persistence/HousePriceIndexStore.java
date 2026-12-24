package com.budgetowl.instance.persistence;

import com.budgetowl.instance.domain.HousePriceArea;
import com.budgetowl.instance.domain.HousePricePlace;
import com.budgetowl.instance.domain.HousePriceSeries;
import com.budgetowl.instance.domain.IndexQuarter;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * The stored house price index (V77, ADR-0072). Public statistics with no household, so nothing
 * here takes one. JDBC rather than entities: a download replaces tens of thousands of rows, which
 * is a batch, not a persistence context.
 */
@Component
public class HousePriceIndexStore {

    /** Rows per batched insert. */
    private static final int BATCH = 1_000;

    private final JdbcTemplate jdbc;

    public HousePriceIndexStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * The download's bookkeeping.
     *
     * @param triedAt the last download tried, whatever came of it; null for never
     * @param loadedAt the last download stored; null for never
     * @param dueAt set when the administrator switched the index on; null for not asked
     */
    public record Refresh(Instant triedAt, Instant loadedAt, Instant dueAt) {}

    public Refresh refresh() {
        return jdbc.queryForObject(
                "SELECT tried_at, loaded_at, due_at FROM house_price_index_refresh WHERE id = 1",
                (row, n) ->
                        new Refresh(
                                instant(row.getTimestamp("tried_at")),
                                instant(row.getTimestamp("loaded_at")),
                                instant(row.getTimestamp("due_at"))));
    }

    /** A download was tried. Clears the request for one, which it answered. */
    public void tried(Instant at) {
        jdbc.update(
                "UPDATE house_price_index_refresh SET tried_at = ?, due_at = NULL, updated_at = ?"
                        + " WHERE id = 1",
                Timestamp.from(at),
                Timestamp.from(at));
    }

    public void loaded(Instant at) {
        jdbc.update(
                "UPDATE house_price_index_refresh SET loaded_at = ?, updated_at = ? WHERE id = 1",
                Timestamp.from(at),
                Timestamp.from(at));
    }

    /** Asks for a download at the next check: the administrator has just switched the index on. */
    public void due(Instant at) {
        jdbc.update(
                "UPDATE house_price_index_refresh SET due_at = ?, updated_at = ? WHERE id = 1",
                Timestamp.from(at),
                Timestamp.from(at));
    }

    /** Every place with a stored series, by area then name. */
    public List<HousePricePlace> places() {
        return jdbc.query(
                """
                SELECT p.area, p.place_id, p.name FROM house_price_index_places p
                 WHERE EXISTS (SELECT 1 FROM house_price_index_values v
                                WHERE v.area = p.area AND v.place_id = p.place_id)
                 ORDER BY p.area, p.name, p.place_id
                """,
                (row, n) ->
                        new HousePricePlace(
                                HousePriceArea.valueOf(row.getString("area")),
                                row.getString("place_id"),
                                row.getString("name")));
    }

    public Optional<String> name(HousePriceArea area, String placeId) {
        return jdbc
                .queryForList(
                        "SELECT name FROM house_price_index_places WHERE area = ? AND place_id = ?",
                        String.class,
                        area.name(),
                        placeId)
                .stream()
                .findFirst();
    }

    /** One place's names, for several places at once. */
    public Map<String, String> names(HousePriceArea area, List<String> placeIds) {
        Map<String, String> found = new HashMap<>();
        if (placeIds.isEmpty()) {
            return found;
        }
        jdbc.query(
                "SELECT place_id, name FROM house_price_index_places WHERE area = ?"
                        + " AND place_id = ANY (?)",
                row -> {
                    found.put(row.getString("place_id"), row.getString("name"));
                },
                area.name(),
                placeIds.toArray(String[]::new));
        return found;
    }

    /** One place's index under one series, oldest first. Empty when none is stored. */
    public TreeMap<IndexQuarter, BigDecimal> series(
            HousePriceArea area, String placeId, HousePriceSeries series) {
        TreeMap<IndexQuarter, BigDecimal> points = new TreeMap<>();
        jdbc.query(
                """
                SELECT year, quarter, index_value FROM house_price_index_values
                 WHERE area = ? AND place_id = ? AND series = ?
                """,
                row -> {
                    points.put(
                            new IndexQuarter(row.getInt("year"), row.getInt("quarter")),
                            row.getBigDecimal("index_value"));
                },
                area.name(),
                placeId,
                series.name());
        return points;
    }

    /** The most recent quarter any stored series has, for the admin console. */
    public Optional<IndexQuarter> latestQuarter() {
        return jdbc
                .query(
                        "SELECT year, quarter FROM house_price_index_values"
                                + " ORDER BY year DESC, quarter DESC LIMIT 1",
                        (row, n) -> new IndexQuarter(row.getInt("year"), row.getInt("quarter")))
                .stream()
                .findFirst();
    }

    /** Names a place, or renames it as FHFA now names it. */
    public void place(HousePriceArea area, String placeId, String name, Instant at) {
        jdbc.update(
                """
                INSERT INTO house_price_index_places (area, place_id, name, created_at, updated_at)
                VALUES (?, ?, ?, ?, ?)
                ON CONFLICT (area, place_id)
                DO UPDATE SET name = EXCLUDED.name, updated_at = EXCLUDED.updated_at
                 WHERE house_price_index_places.name <> EXCLUDED.name
                """,
                area.name(),
                placeId,
                name,
                Timestamp.from(at),
                Timestamp.from(at));
    }

    /** Replaces one series with the one given. The caller holds the transaction. */
    public void replace(
            HousePriceArea area,
            String placeId,
            HousePriceSeries series,
            TreeMap<IndexQuarter, BigDecimal> points,
            Instant at) {
        jdbc.update(
                "DELETE FROM house_price_index_values WHERE area = ? AND place_id = ? AND series = ?",
                area.name(),
                placeId,
                series.name());
        List<Object[]> rows = new ArrayList<>(Math.min(points.size(), BATCH));
        Timestamp stamp = Timestamp.from(at);
        for (Map.Entry<IndexQuarter, BigDecimal> point : points.entrySet()) {
            rows.add(
                    new Object[] {
                        area.name(),
                        placeId,
                        series.name(),
                        point.getKey().year(),
                        point.getKey().quarter(),
                        point.getValue(),
                        stamp,
                        stamp
                    });
            if (rows.size() == BATCH) {
                insert(rows);
                rows.clear();
            }
        }
        if (!rows.isEmpty()) {
            insert(rows);
        }
    }

    private void insert(List<Object[]> rows) {
        jdbc.batchUpdate(
                """
                INSERT INTO house_price_index_values
                    (area, place_id, series, year, quarter, index_value, created_at, updated_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                """,
                rows);
    }

    private static Instant instant(Timestamp stamp) {
        return stamp == null ? null : stamp.toInstant();
    }
}
