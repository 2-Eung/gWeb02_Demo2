package com.gamedata.platform.service;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

@Service
public class SteamTopGamesClient {

    private static final String TOP_CONCURRENT_URL =
            "https://api.steampowered.com/ISteamChartsService/GetGamesByConcurrentPlayers/v1/";

    private final HttpClient httpClient;
    private final ObjectMapper objectMapper;
    private final ExternalApiRateLimiter rateLimiter;
    private final Duration minInterval;
    private final String apiKey;
    private final String language;
    private final String countryCode;

    public SteamTopGamesClient(
            ExternalApiRateLimiter rateLimiter,
            @Value("${platform.steam.api-key:}") String apiKey,
            @Value("${platform.steam.language:koreana}") String language,
            @Value("${platform.steam.country:KR}") String countryCode,
            @Value("${platform.ingestion.steam-charts-min-interval-ms:5000}") long minIntervalMs) {
        this.objectMapper = new ObjectMapper();
        this.rateLimiter = rateLimiter;
        this.minInterval = Duration.ofMillis(Math.max(0, minIntervalMs));
        this.apiKey = apiKey == null ? "" : apiKey.trim();
        this.language = language == null || language.isBlank() ? "koreana" : language.trim();
        this.countryCode = countryCode == null || countryCode.isBlank() ? "KR" : countryCode.trim();
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(10))
                .build();
    }

    public SteamTopGamesResult fetchTopConcurrentGames() {
        rateLimiter.throttle("steam:charts", minInterval);
        URI uri = buildUri();
        long startedAt = System.nanoTime();
        int statusCode = 0;

        try {
            HttpRequest request = HttpRequest.newBuilder(uri)
                    .timeout(Duration.ofSeconds(30))
                    .header("Accept", "application/json")
                    .GET()
                    .build();

            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            statusCode = response.statusCode();
            int durationMs = elapsedMillis(startedAt);

            if (statusCode < 200 || statusCode >= 300) {
                throw new SteamTopGamesException(
                        "Steam charts HTTP " + statusCode,
                        uri.toString(),
                        statusCode,
                        durationMs);
            }

            JsonNode root = objectMapper.readTree(response.body());
            List<SteamTopGame> games = parseGames(root);
            return new SteamTopGamesResult(uri.toString(), statusCode, durationMs, response.body(), games);
        } catch (IOException exception) {
            throw new SteamTopGamesException(
                    "Steam charts request failed: " + exception.getMessage(),
                    uri.toString(),
                    statusCode,
                    elapsedMillis(startedAt),
                    exception);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new SteamTopGamesException(
                    "Steam charts request was interrupted",
                    uri.toString(),
                    statusCode,
                    elapsedMillis(startedAt),
                    exception);
        }
    }

    private URI buildUri() {
        ObjectNode input = objectMapper.createObjectNode();
        ObjectNode context = input.putObject("context");
        context.put("language", language);
        context.put("country_code", countryCode);

        ObjectNode dataRequest = input.putObject("data_request");
        dataRequest.put("include_basic_info", true);
        dataRequest.put("include_assets", true);

        String inputJson;
        try {
            inputJson = objectMapper.writeValueAsString(input);
        } catch (IOException exception) {
            throw new IllegalStateException("Could not build Steam charts input_json", exception);
        }

        StringBuilder uri = new StringBuilder(TOP_CONCURRENT_URL)
                .append("?input_json=")
                .append(encode(inputJson));
        if (!apiKey.isBlank()) {
            uri.append("&key=").append(encode(apiKey));
        }
        return URI.create(uri.toString());
    }

    private List<SteamTopGame> parseGames(JsonNode root) {
        JsonNode ranks = root.path("response").path("ranks");
        if (!ranks.isArray()) {
            ranks = root.path("response").path("items");
        }
        if (!ranks.isArray()) {
            ranks = root.path("ranks");
        }

        List<SteamTopGame> games = new ArrayList<>();
        if (!ranks.isArray()) {
            return games;
        }

        int fallbackRank = 1;
        for (JsonNode item : ranks) {
            Optional<Long> appid = longValue(item, "appid")
                    .or(() -> longValue(item.path("item"), "appid"))
                    .or(() -> longValue(item.path("item"), "id"));
            if (appid.isEmpty()) {
                continue;
            }

            int rank = intValue(item, "rank").orElse(fallbackRank);
            Integer currentPlayers = intValue(item, "concurrent_in_game")
                    .or(() -> intValue(item, "current_players"))
                    .or(() -> intValue(item, "player_count"))
                    .orElse(null);
            Integer peakPlayers = intValue(item, "peak_in_game")
                    .or(() -> intValue(item, "peak_players"))
                    .orElse(null);
            String title = textValue(item, "name")
                    .or(() -> textValue(item, "title"))
                    .or(() -> textValue(item.path("item"), "name"))
                    .orElse("");
            String headerImage = textValue(item, "header_image")
                    .or(() -> textValue(item.path("item"), "header_image"))
                    .or(() -> textValue(item.path("item").path("assets"), "header"))
                    .orElse("");

            games.add(new SteamTopGame(appid.get(), rank, title, currentPlayers, peakPlayers, headerImage));
            fallbackRank++;
        }
        return games;
    }

    private Optional<Long> longValue(JsonNode node, String fieldName) {
        JsonNode value = node.path(fieldName);
        if (value.isIntegralNumber()) {
            return Optional.of(value.asLong());
        }
        if (value.isTextual()) {
            try {
                return Optional.of(Long.parseLong(value.asText()));
            } catch (NumberFormatException ignored) {
                return Optional.empty();
            }
        }
        return Optional.empty();
    }

    private Optional<Integer> intValue(JsonNode node, String fieldName) {
        JsonNode value = node.path(fieldName);
        if (value.isIntegralNumber()) {
            return Optional.of(value.asInt());
        }
        if (value.isTextual()) {
            try {
                return Optional.of(Integer.parseInt(value.asText()));
            } catch (NumberFormatException ignored) {
                return Optional.empty();
            }
        }
        return Optional.empty();
    }

    private Optional<String> textValue(JsonNode node, String fieldName) {
        JsonNode value = node.path(fieldName);
        if (value.isMissingNode() || value.isNull()) {
            return Optional.empty();
        }
        String text = value.asText("").trim();
        return text.isBlank() ? Optional.empty() : Optional.of(text);
    }

    private String encode(String value) {
        return URLEncoder.encode(value == null ? "" : value, StandardCharsets.UTF_8);
    }

    private int elapsedMillis(long startedAt) {
        return (int) Duration.ofNanos(System.nanoTime() - startedAt).toMillis();
    }

    public record SteamTopGamesResult(
            String endpoint,
            int statusCode,
            int durationMs,
            String responseBody,
            List<SteamTopGame> games) {
    }

    public record SteamTopGame(
            long appid,
            int rank,
            String title,
            Integer currentPlayers,
            Integer peakPlayers,
            String headerImage) {
    }

    public static class SteamTopGamesException extends RuntimeException {
        private final String endpoint;
        private final int statusCode;
        private final int durationMs;

        public SteamTopGamesException(String message, String endpoint, int statusCode, int durationMs) {
            super(message);
            this.endpoint = endpoint;
            this.statusCode = statusCode;
            this.durationMs = durationMs;
        }

        public SteamTopGamesException(String message, String endpoint, int statusCode, int durationMs, Throwable cause) {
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
