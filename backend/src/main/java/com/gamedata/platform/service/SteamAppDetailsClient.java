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
public class SteamAppDetailsClient {

    private static final String APP_DETAILS_URL = "https://store.steampowered.com/api/appdetails";

    private final HttpClient httpClient;
    private final ObjectMapper objectMapper;
    private final ExternalApiRateLimiter rateLimiter;
    private final Duration minInterval;
    private final String country;
    private final String language;

    public SteamAppDetailsClient(
            ExternalApiRateLimiter rateLimiter,
            @Value("${platform.steam.country:KR}") String country,
            @Value("${platform.steam.language:koreana}") String language,
            @Value("${platform.ingestion.steam-appdetails-min-interval-ms:1000}") long minIntervalMs) {
        this.objectMapper = new ObjectMapper();
        this.rateLimiter = rateLimiter;
        this.minInterval = Duration.ofMillis(Math.max(0, minIntervalMs));
        this.country = country;
        this.language = language;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(10))
                .build();
    }

    public SteamAppDetailsResult fetch(long appid) {
        rateLimiter.throttle("steam:appdetails", minInterval);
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
                throw new SteamAppDetailsException(
                        "Steam appdetails HTTP " + statusCode,
                        uri.toString(),
                        statusCode,
                        durationMs);
            }

            JsonNode root = objectMapper.readTree(response.body());
            JsonNode appNode = root.path(String.valueOf(appid));
            if (appNode.isMissingNode() || appNode.isNull()) {
                throw new SteamAppDetailsException(
                        "Steam appdetails response did not contain appid " + appid,
                        uri.toString(),
                        statusCode,
                        durationMs);
            }

            if (!appNode.path("success").asBoolean(false)) {
                throw new SteamAppDetailsException(
                        "Steam appdetails returned success=false for appid " + appid,
                        uri.toString(),
                        statusCode,
                        durationMs);
            }

            JsonNode data = appNode.path("data");
            if (!data.isObject()) {
                throw new SteamAppDetailsException(
                        "Steam appdetails response did not contain a data object for appid " + appid,
                        uri.toString(),
                        statusCode,
                        durationMs);
            }

            return new SteamAppDetailsResult(appid, uri.toString(), statusCode, durationMs, response.body(), appNode, data);
        } catch (IOException exception) {
            throw new SteamAppDetailsException(
                    "Steam appdetails request failed: " + exception.getMessage(),
                    uri.toString(),
                    statusCode,
                    elapsedMillis(startedAt),
                    exception);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new SteamAppDetailsException(
                    "Steam appdetails request was interrupted",
                    uri.toString(),
                    statusCode,
                    elapsedMillis(startedAt),
                    exception);
        }
    }

    private URI buildUri(long appid) {
        String query = "appids=" + appid
                + "&cc=" + encode(country)
                + "&l=" + encode(language);
        return URI.create(APP_DETAILS_URL + "?" + query);
    }

    private String encode(String value) {
        return URLEncoder.encode(value == null ? "" : value, StandardCharsets.UTF_8);
    }

    private int elapsedMillis(long startedAt) {
        return (int) Duration.ofNanos(System.nanoTime() - startedAt).toMillis();
    }

    public record SteamAppDetailsResult(
            long appid,
            String endpoint,
            int statusCode,
            int durationMs,
            String responseBody,
            JsonNode appNode,
            JsonNode data) {
    }

    public static class SteamAppDetailsException extends RuntimeException {
        private final String endpoint;
        private final int statusCode;
        private final int durationMs;

        public SteamAppDetailsException(String message, String endpoint, int statusCode, int durationMs) {
            super(message);
            this.endpoint = endpoint;
            this.statusCode = statusCode;
            this.durationMs = durationMs;
        }

        public SteamAppDetailsException(String message, String endpoint, int statusCode, int durationMs, Throwable cause) {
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
