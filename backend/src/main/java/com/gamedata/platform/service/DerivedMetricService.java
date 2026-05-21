package com.gamedata.platform.service;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

@Service
public class DerivedMetricService {

    private final JdbcTemplate jdbcTemplate;
    private final MetricCalculator metricCalculator;

    public DerivedMetricService(JdbcTemplate jdbcTemplate, MetricCalculator metricCalculator) {
        this.jdbcTemplate = jdbcTemplate;
        this.metricCalculator = metricCalculator;
    }

    public void recalculateGameMetrics(long gameId) {
        MetricInputs inputs = latestInputs(gameId).orElse(null);
        if (inputs == null) {
            return;
        }

        double popularityScore = metricCalculator.popularityScore(inputs.currentPlayers(), inputs.totalReviews());
        double satisfactionScore = metricCalculator.satisfactionScore(
                inputs.positiveReviews(),
                inputs.totalReviews(),
                inputs.positiveRatio(),
                inputs.igdbRating(),
                inputs.igdbAggregatedRating(),
                inputs.igdbTotalRating());

        Map<String, Object> inputMap = new LinkedHashMap<>();
        inputMap.put("current_players", inputs.currentPlayers());
        inputMap.put("total_reviews", inputs.totalReviews());
        inputMap.put("positive_reviews", inputs.positiveReviews());
        inputMap.put("negative_reviews", inputs.negativeReviews());
        inputMap.put("positive_ratio", inputs.positiveRatio());
        inputMap.put("igdb_rating", inputs.igdbRating());
        inputMap.put("igdb_aggregated_rating", inputs.igdbAggregatedRating());
        inputMap.put("igdb_total_rating", inputs.igdbTotalRating());

        insertMetric(gameId, "popularity_score", popularityScore, inputMap);
        insertMetric(gameId, "satisfaction_score", satisfactionScore, inputMap);
    }

    private Optional<MetricInputs> latestInputs(long gameId) {
        return jdbcTemplate.query("""
                        SELECT
                            COALESCE(players.player_count, 0) AS current_players,
                            COALESCE(reviews.total_reviews, 0) AS total_reviews,
                            COALESCE(reviews.positive_reviews, 0) AS positive_reviews,
                            COALESCE(reviews.negative_reviews, 0) AS negative_reviews,
                            reviews.positive_ratio,
                            igdb_rating.metric_value AS igdb_rating,
                            igdb_aggregated.metric_value AS igdb_aggregated_rating,
                            igdb_total.metric_value AS igdb_total_rating
                        FROM games g
                        LEFT JOIN LATERAL (
                            SELECT cps.player_count
                            FROM current_player_snapshots cps
                            WHERE cps.game_id = g.id
                            ORDER BY cps.collected_at DESC
                            LIMIT 1
                        ) players ON true
                        LEFT JOIN LATERAL (
                            SELECT
                                rs.total_reviews,
                                rs.positive_reviews,
                                rs.negative_reviews,
                                rs.positive_ratio
                            FROM review_snapshots rs
                            WHERE rs.game_id = g.id
                            ORDER BY rs.collected_at DESC
                            LIMIT 1
                        ) reviews ON true
                        LEFT JOIN LATERAL (
                            SELECT dm.metric_value
                            FROM derived_metrics dm
                            WHERE dm.game_id = g.id AND dm.metric_name = 'igdb_rating'
                            ORDER BY dm.calculated_at DESC
                            LIMIT 1
                        ) igdb_rating ON true
                        LEFT JOIN LATERAL (
                            SELECT dm.metric_value
                            FROM derived_metrics dm
                            WHERE dm.game_id = g.id AND dm.metric_name = 'igdb_aggregated_rating'
                            ORDER BY dm.calculated_at DESC
                            LIMIT 1
                        ) igdb_aggregated ON true
                        LEFT JOIN LATERAL (
                            SELECT dm.metric_value
                            FROM derived_metrics dm
                            WHERE dm.game_id = g.id AND dm.metric_name = 'igdb_total_rating'
                            ORDER BY dm.calculated_at DESC
                            LIMIT 1
                        ) igdb_total ON true
                        WHERE g.id = ?
                        """,
                (rs, rowNum) -> new MetricInputs(
                        rs.getInt("current_players"),
                        rs.getInt("total_reviews"),
                        rs.getInt("positive_reviews"),
                        rs.getInt("negative_reviews"),
                        nullableDouble(rs, "positive_ratio"),
                        nullableDouble(rs, "igdb_rating"),
                        nullableDouble(rs, "igdb_aggregated_rating"),
                        nullableDouble(rs, "igdb_total_rating")),
                gameId).stream().findFirst();
    }

    private void insertMetric(long gameId, String metricName, double metricValue, Map<String, Object> inputs) {
        jdbcTemplate.update("""
                        INSERT INTO derived_metrics (game_id, metric_name, metric_value, metric_window, inputs, calculated_at)
                        VALUES (?, ?, ?, 'latest', ?::jsonb, now())
                        """,
                gameId,
                metricName,
                metricValue,
                toJson(inputs));
    }

    private String toJson(Map<String, Object> values) {
        StringBuilder builder = new StringBuilder("{");
        boolean first = true;
        for (Map.Entry<String, Object> entry : values.entrySet()) {
            if (!first) {
                builder.append(',');
            }
            first = false;
            builder.append('"').append(entry.getKey()).append('"').append(':');
            Object value = entry.getValue();
            if (value == null) {
                builder.append("null");
            } else if (value instanceof Number || value instanceof Boolean) {
                builder.append(value);
            } else {
                builder.append('"').append(String.valueOf(value).replace("\\", "\\\\").replace("\"", "\\\"")).append('"');
            }
        }
        builder.append('}');
        return builder.toString();
    }

    private Double nullableDouble(java.sql.ResultSet rs, String column) throws java.sql.SQLException {
        double value = rs.getDouble(column);
        return rs.wasNull() ? null : value;
    }

    private record MetricInputs(
            int currentPlayers,
            int totalReviews,
            int positiveReviews,
            int negativeReviews,
            Double positiveRatio,
            Double igdbRating,
            Double igdbAggregatedRating,
            Double igdbTotalRating) {
    }
}
