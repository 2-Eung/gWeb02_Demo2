package com.gamedata.platform.service;

import org.springframework.stereotype.Component;

@Component
public class MetricCalculator {

    public double popularityScore(int currentPlayers, int totalReviews) {
        double currentPlayersScore = logScore(currentPlayers, 1_000_000);
        double totalReviewsScore = logScore(totalReviews, 1_000_000);
        return clamp((currentPlayersScore * 0.65) + (totalReviewsScore * 0.35));
    }

    public double satisfactionScore(
            int positiveReviews,
            int totalReviews,
            Double positiveRatio,
            Double igdbRating,
            Double igdbAggregatedRating,
            Double igdbTotalRating) {
        double resolvedPositiveRatio = positiveRatio == null
                ? ratio(positiveReviews, totalReviews)
                : positiveRatio;
        double bayesianPositiveReviewScore = bayesianPositiveRatio(
                positiveReviews,
                totalReviews,
                72.0,
                250.0);
        double igdbScore = firstNonNull(igdbTotalRating, igdbAggregatedRating, igdbRating, resolvedPositiveRatio);
        double reviewVolumeConfidence = reviewVolumeConfidence(totalReviews);

        return clamp(
                bayesianPositiveReviewScore * 0.45
                        + resolvedPositiveRatio * 0.25
                        + igdbScore * 0.20
                        + reviewVolumeConfidence * 0.10);
    }

    private double bayesianPositiveRatio(int positiveReviews, int totalReviews, double priorScore, double priorWeight) {
        if (totalReviews <= 0) {
            return priorScore;
        }
        return ((positiveReviews * 100.0) + (priorScore * priorWeight)) / (totalReviews + priorWeight);
    }

    private double ratio(int positiveReviews, int totalReviews) {
        if (totalReviews <= 0) {
            return 0;
        }
        return (positiveReviews * 100.0) / totalReviews;
    }

    private double reviewVolumeConfidence(int totalReviews) {
        return logScore(totalReviews, 50_000);
    }

    private double logScore(int value, int maxReference) {
        if (value <= 0) {
            return 0;
        }
        double score = Math.log10(value + 1.0) / Math.log10(maxReference + 1.0) * 100.0;
        return clamp(score);
    }

    private double firstNonNull(Double first, Double second, Double third, double fallback) {
        if (first != null) {
            return first;
        }
        if (second != null) {
            return second;
        }
        if (third != null) {
            return third;
        }
        return fallback;
    }

    private double clamp(double value) {
        return Math.max(0.0, Math.min(100.0, value));
    }
}
