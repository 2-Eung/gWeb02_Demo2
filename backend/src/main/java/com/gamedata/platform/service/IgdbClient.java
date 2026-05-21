package com.gamedata.platform.service;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

@Service
public class IgdbClient {

    private final HttpClient httpClient;
    private final ObjectMapper objectMapper;
    private final String clientId;
    private final String clientSecret;
    private final String baseUrl;
    private final String tokenUrl;
    private final ExternalApiRateLimiter rateLimiter;
    private final Duration minInterval;
    private final Duration tokenMinInterval;

    private String accessToken;
    private Instant accessTokenExpiresAt = Instant.EPOCH;

    public IgdbClient(
            ExternalApiRateLimiter rateLimiter,
            @Value("${platform.igdb.client-id:}") String clientId,
            @Value("${platform.igdb.client-secret:}") String clientSecret,
            @Value("${platform.igdb.base-url:https://api.igdb.com/v4}") String baseUrl,
            @Value("${platform.igdb.twitch-token-url:https://id.twitch.tv/oauth2/token}") String tokenUrl,
            @Value("${platform.ingestion.igdb-min-interval-ms:250}") long minIntervalMs,
            @Value("${platform.ingestion.twitch-token-min-interval-ms:1000}") long tokenMinIntervalMs) {
        this.rateLimiter = rateLimiter;
        this.clientId = clientId == null ? "" : clientId.trim();
        this.clientSecret = clientSecret == null ? "" : clientSecret.trim();
        this.baseUrl = stripTrailingSlash(baseUrl);
        this.tokenUrl = tokenUrl;
        this.minInterval = Duration.ofMillis(Math.max(0, minIntervalMs));
        this.tokenMinInterval = Duration.ofMillis(Math.max(0, tokenMinIntervalMs));
        this.objectMapper = new ObjectMapper();
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(10))
                .build();
    }

    public boolean configured() {
        return !clientId.isBlank()
                && !clientSecret.isBlank()
                && !"change_me".equalsIgnoreCase(clientId)
                && !"change_me".equalsIgnoreCase(clientSecret);
    }

    public Optional<IgdbGameResult> fetchGameBySteamAppid(long steamAppid) {
        if (!configured()) {
            return Optional.empty();
        }

        String externalQuery = """
                fields game,uid,url,external_game_source,category,checksum,updated_at;
                where uid = "%s" & external_game_source = 1;
                limit 1;
                """.formatted(steamAppid);
        IgdbApiResult externalGames = postApi("external_games", externalQuery);
        JsonNode externalRoot = externalGames.root();

        if (!externalRoot.isArray() || externalRoot.isEmpty()) {
            return Optional.empty();
        }

        JsonNode externalGame = externalRoot.get(0);
        long igdbId = externalGame.path("game").asLong(0);
        if (igdbId <= 0) {
            return Optional.empty();
        }

        String gameQuery = """
                fields
                  id,name,slug,summary,storyline,url,checksum,first_release_date,
                  rating,rating_count,aggregated_rating,aggregated_rating_count,total_rating,total_rating_count,
                  genres.name,themes.name,keywords.name,platforms.name,game_engines.name,
                  involved_companies.developer,involved_companies.publisher,involved_companies.company.name,
                  similar_games.id,similar_games.name,similar_games.url;
                where id = %d;
                limit 1;
                """.formatted(igdbId);
        IgdbApiResult games = postApi("games", gameQuery);
        JsonNode gamesRoot = games.root();

        if (!gamesRoot.isArray() || gamesRoot.isEmpty()) {
            return Optional.empty();
        }

        ObjectNode combinedPayload = objectMapper.createObjectNode();
        combinedPayload.set("external_game", externalGame);
        combinedPayload.set("game", gamesRoot.get(0));

        return Optional.of(new IgdbGameResult(
                steamAppid,
                igdbId,
                externalGames.endpoint(),
                games.endpoint(),
                externalGames.statusCode(),
                games.statusCode(),
                externalGames.durationMs() + games.durationMs(),
                combinedPayload,
                gamesRoot.get(0)));
    }

    private IgdbApiResult postApi(String path, String body) {
        String token = accessToken();
        URI uri = URI.create(baseUrl + "/" + path);
        rateLimiter.throttle("igdb:" + path, minInterval);
        long startedAt = System.nanoTime();
        int statusCode = 0;

        try {
            HttpRequest request = HttpRequest.newBuilder(uri)
                    .timeout(Duration.ofSeconds(30))
                    .header("Accept", "application/json")
                    .header("Client-ID", clientId)
                    .header("Authorization", "Bearer " + token)
                    .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                    .build();

            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            statusCode = response.statusCode();
            int durationMs = elapsedMillis(startedAt);

            if (statusCode < 200 || statusCode >= 300) {
                throw new IgdbClientException("IGDB " + path + " HTTP " + statusCode, uri.toString(), statusCode, durationMs);
            }

            return new IgdbApiResult(uri.toString(), statusCode, durationMs, response.body(), objectMapper.readTree(response.body()));
        } catch (IOException exception) {
            throw new IgdbClientException(
                    "IGDB " + path + " request failed: " + exception.getMessage(),
                    uri.toString(),
                    statusCode,
                    elapsedMillis(startedAt),
                    exception);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IgdbClientException(
                    "IGDB " + path + " request was interrupted",
                    uri.toString(),
                    statusCode,
                    elapsedMillis(startedAt),
                    exception);
        }
    }

    private synchronized String accessToken() {
        if (accessToken != null && Instant.now().isBefore(accessTokenExpiresAt)) {
            return accessToken;
        }

        URI uri = URI.create(tokenUrl
                + "?client_id=" + encode(clientId)
                + "&client_secret=" + encode(clientSecret)
                + "&grant_type=client_credentials");
        rateLimiter.throttle("igdb:twitch-token", tokenMinInterval);
        long startedAt = System.nanoTime();
        int statusCode = 0;

        try {
            HttpRequest request = HttpRequest.newBuilder(uri)
                    .timeout(Duration.ofSeconds(20))
                    .header("Accept", "application/json")
                    .POST(HttpRequest.BodyPublishers.noBody())
                    .build();
            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            statusCode = response.statusCode();

            if (statusCode < 200 || statusCode >= 300) {
                throw new IgdbClientException("Twitch token HTTP " + statusCode, tokenUrl, statusCode, elapsedMillis(startedAt));
            }

            JsonNode tokenRoot = objectMapper.readTree(response.body());
            accessToken = tokenRoot.path("access_token").asText("");
            long expiresIn = tokenRoot.path("expires_in").asLong(3600);
            accessTokenExpiresAt = Instant.now().plusSeconds(Math.max(60, expiresIn - 60));

            if (accessToken.isBlank()) {
                throw new IgdbClientException("Twitch token response did not contain access_token", tokenUrl, statusCode, elapsedMillis(startedAt));
            }

            return accessToken;
        } catch (IOException exception) {
            throw new IgdbClientException(
                    "Twitch token request failed: " + exception.getMessage(),
                    tokenUrl,
                    statusCode,
                    elapsedMillis(startedAt),
                    exception);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IgdbClientException(
                    "Twitch token request was interrupted",
                    tokenUrl,
                    statusCode,
                    elapsedMillis(startedAt),
                    exception);
        }
    }

    private String encode(String value) {
        return URLEncoder.encode(value == null ? "" : value, StandardCharsets.UTF_8);
    }

    private String stripTrailingSlash(String value) {
        if (value == null || value.isBlank()) {
            return "https://api.igdb.com/v4";
        }
        return value.endsWith("/") ? value.substring(0, value.length() - 1) : value;
    }

    private int elapsedMillis(long startedAt) {
        return (int) Duration.ofNanos(System.nanoTime() - startedAt).toMillis();
    }

    private record IgdbApiResult(String endpoint, int statusCode, int durationMs, String responseBody, JsonNode root) {
    }

    public record IgdbGameResult(
            long steamAppid,
            long igdbId,
            String externalGameEndpoint,
            String gameEndpoint,
            int externalGameStatusCode,
            int gameStatusCode,
            int durationMs,
            JsonNode combinedPayload,
            JsonNode game) {
    }

    public static class IgdbClientException extends RuntimeException {
        private final String endpoint;
        private final int statusCode;
        private final int durationMs;

        public IgdbClientException(String message, String endpoint, int statusCode, int durationMs) {
            super(message);
            this.endpoint = endpoint;
            this.statusCode = statusCode;
            this.durationMs = durationMs;
        }

        public IgdbClientException(String message, String endpoint, int statusCode, int durationMs, Throwable cause) {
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
