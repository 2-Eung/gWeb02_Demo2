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
public class SteamCurrentPlayersClient {

    private static final String CURRENT_PLAYERS_URL =
            "https://api.steampowered.com/ISteamUserStats/GetNumberOfCurrentPlayers/v1/";

    private final HttpClient httpClient;
    private final ObjectMapper objectMapper;
    private final ExternalApiRateLimiter rateLimiter;
    private final Duration minInterval;

    public SteamCurrentPlayersClient(
            ExternalApiRateLimiter rateLimiter,
            @Value("${platform.ingestion.steam-current-players-min-interval-ms:1000}") long minIntervalMs) {
        this.objectMapper = new ObjectMapper();
        this.rateLimiter = rateLimiter;
        this.minInterval = Duration.ofMillis(Math.max(0, minIntervalMs));
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(10))
                .build();
    }

    public SteamCurrentPlayersResult fetch(long appid) {
        rateLimiter.throttle("steam:current-players", minInterval);
        URI uri = buildUri(appid);
        long startedAt = System.nanoTime();
        int statusCode = 0;

        try {
            HttpRequest request = HttpRequest.newBuilder(uri)
                    .timeout(Duration.ofSeconds(20))
                    .header("Accept", "application/json")
                    .GET()
                    .build();

            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            statusCode = response.statusCode();
            int durationMs = elapsedMillis(startedAt);

            if (statusCode < 200 || statusCode >= 300) {
                throw new SteamCurrentPlayersException(
                        "Steam current players HTTP " + statusCode,
                        uri.toString(),
                        statusCode,
                        durationMs);
            }

            JsonNode root = objectMapper.readTree(response.body());
            JsonNode responseNode = root.path("response");
            int result = responseNode.path("result").asInt(0);
            if (result != 1) {
                throw new SteamCurrentPlayersException(
                        "Steam current players returned result=" + result + " for appid " + appid,
                        uri.toString(),
                        statusCode,
                        durationMs);
            }

            return new SteamCurrentPlayersResult(
                    appid,
                    uri.toString(),
                    statusCode,
                    durationMs,
                    responseNode.path("player_count").asInt(0));
        } catch (IOException exception) {
            throw new SteamCurrentPlayersException(
                    "Steam current players request failed: " + exception.getMessage(),
                    uri.toString(),
                    statusCode,
                    elapsedMillis(startedAt),
                    exception);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new SteamCurrentPlayersException(
                    "Steam current players request was interrupted",
                    uri.toString(),
                    statusCode,
                    elapsedMillis(startedAt),
                    exception);
        }
    }

    private URI buildUri(long appid) {
        return URI.create(CURRENT_PLAYERS_URL + "?appid=" + encode(String.valueOf(appid)));
    }

    private String encode(String value) {
        return URLEncoder.encode(value == null ? "" : value, StandardCharsets.UTF_8);
    }

    private int elapsedMillis(long startedAt) {
        return (int) Duration.ofNanos(System.nanoTime() - startedAt).toMillis();
    }

    public record SteamCurrentPlayersResult(
            long appid,
            String endpoint,
            int statusCode,
            int durationMs,
            int playerCount) {
    }

    public static class SteamCurrentPlayersException extends RuntimeException {
        private final String endpoint;
        private final int statusCode;
        private final int durationMs;

        public SteamCurrentPlayersException(String message, String endpoint, int statusCode, int durationMs) {
            super(message);
            this.endpoint = endpoint;
            this.statusCode = statusCode;
            this.durationMs = durationMs;
        }

        public SteamCurrentPlayersException(String message, String endpoint, int statusCode, int durationMs, Throwable cause) {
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
