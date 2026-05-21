package com.gamedata.platform.service;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

@Service
public class SteamReviewSummaryClient {

    private static final String REVIEWS_URL = "https://store.steampowered.com/appreviews/";

    private final HttpClient httpClient;
    private final ObjectMapper objectMapper;
    private final ExternalApiRateLimiter rateLimiter;
    private final Duration minInterval;

    public SteamReviewSummaryClient(
            ExternalApiRateLimiter rateLimiter,
            @Value("${platform.ingestion.steam-reviews-min-interval-ms:1000}") long minIntervalMs) {
        this.objectMapper = new ObjectMapper();
        this.rateLimiter = rateLimiter;
        this.minInterval = Duration.ofMillis(Math.max(0, minIntervalMs));
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(10))
                .build();
    }

    public SteamReviewSummaryResult fetch(long appid) {
        rateLimiter.throttle("steam:reviews", minInterval);
        URI uri = buildUri(appid);
        long startedAt = System.nanoTime();
        int statusCode = 0;

        try {
            HttpRequest request = HttpRequest.newBuilder(uri)
                    .timeout(Duration.ofSeconds(25))
                    .header("Accept", "application/json")
                    .GET()
                    .build();

            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            statusCode = response.statusCode();
            int durationMs = elapsedMillis(startedAt);

            if (statusCode < 200 || statusCode >= 300) {
                throw new SteamReviewSummaryException(
                        "Steam reviews HTTP " + statusCode,
                        uri.toString(),
                        statusCode,
                        durationMs);
            }

            JsonNode root = objectMapper.readTree(response.body());
            int success = root.path("success").asInt(0);
            if (success != 1) {
                throw new SteamReviewSummaryException(
                        "Steam reviews returned success=" + success + " for appid " + appid,
                        uri.toString(),
                        statusCode,
                        durationMs);
            }

            JsonNode summary = root.path("query_summary");
            if (!summary.isObject()) {
                throw new SteamReviewSummaryException(
                        "Steam reviews response did not contain query_summary for appid " + appid,
                        uri.toString(),
                        statusCode,
                        durationMs);
            }

            return new SteamReviewSummaryResult(
                    appid,
                    uri.toString(),
                    statusCode,
                    durationMs,
                    response.body(),
                    root,
                    summary.path("total_reviews").asInt(0),
                    summary.path("total_positive").asInt(0),
                    summary.path("total_negative").asInt(0));
        } catch (IOException exception) {
            throw new SteamReviewSummaryException(
                    "Steam reviews request failed: " + exception.getMessage(),
                    uri.toString(),
                    statusCode,
                    elapsedMillis(startedAt),
                    exception);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new SteamReviewSummaryException(
                    "Steam reviews request was interrupted",
                    uri.toString(),
                    statusCode,
                    elapsedMillis(startedAt),
                    exception);
        }
    }

    private URI buildUri(long appid) {
        String query = "json=1"
                + "&filter=all"
                + "&language=all"
                + "&review_type=all"
                + "&purchase_type=all"
                + "&num_per_page=1"
                + "&cursor=" + encode("*");
        return URI.create(REVIEWS_URL + appid + "?" + query);
    }

    private String encode(String value) {
        return URLEncoder.encode(value == null ? "" : value, StandardCharsets.UTF_8);
    }

    private int elapsedMillis(long startedAt) {
        return (int) Duration.ofNanos(System.nanoTime() - startedAt).toMillis();
    }

    public record SteamReviewSummaryResult(
            long appid,
            String endpoint,
            int statusCode,
            int durationMs,
            String responseBody,
            JsonNode root,
            int totalReviews,
            int positiveReviews,
            int negativeReviews) {
    }

    public static class SteamReviewSummaryException extends RuntimeException {
        private final String endpoint;
        private final int statusCode;
        private final int durationMs;

        public SteamReviewSummaryException(String message, String endpoint, int statusCode, int durationMs) {
            super(message);
            this.endpoint = endpoint;
            this.statusCode = statusCode;
            this.durationMs = durationMs;
        }

        public SteamReviewSummaryException(String message, String endpoint, int statusCode, int durationMs, Throwable cause) {
            super(message, cause);
            this.endpoint = endpoint;
            this.statusCode = statusCode;
            this.durationMs = durationMs;
        }

        public String endpoint() {
            return endpoint;
        }

        public int statusCode() {
            return statusCode;
        }

        public int durationMs() {
            return durationMs;
        }
    }
}
