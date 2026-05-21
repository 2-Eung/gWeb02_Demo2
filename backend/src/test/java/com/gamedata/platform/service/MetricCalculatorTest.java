package com.gamedata.platform.service;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class MetricCalculatorTest {

    private final MetricCalculator calculator = new MetricCalculator();

    @Test
    void popularityScoreUsesPlayersAndReviewVolume() {
        double score = calculator.popularityScore(250_000, 1_000_000);

        assertThat(score).isBetween(85.0, 100.0);
    }

    @Test
    void satisfactionScoreDoesNotOverrateTinyReviewCounts() {
        double tinySampleScore = calculator.satisfactionScore(10, 10, 100.0, null, null, null);
        double largeSampleScore = calculator.satisfactionScore(10_000, 10_000, 100.0, null, null, null);

        assertThat(tinySampleScore).isLessThan(largeSampleScore);
        assertThat(tinySampleScore).isLessThan(90.0);
    }

    @Test
    void satisfactionScoreHandlesMissingInputs() {
        double score = calculator.satisfactionScore(0, 0, null, null, null, null);

        assertThat(score).isBetween(0.0, 100.0);
    }

    @Test
    void satisfactionScorePrefersIgdbTotalRatingWhenPresent() {
        double withoutIgdb = calculator.satisfactionScore(800, 1_000, 80.0, null, null, null);
        double withIgdbTotal = calculator.satisfactionScore(800, 1_000, 80.0, 60.0, 65.0, 90.0);

        assertThat(withIgdbTotal).isGreaterThan(withoutIgdb);
    }
}
