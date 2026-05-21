package com.gamedata.platform.service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.gamedata.platform.service.SteamAppDetailsClient.SteamAppDetailsException;
import com.gamedata.platform.service.SteamAppDetailsClient.SteamAppDetailsResult;
import com.gamedata.platform.service.SteamCurrentPlayersClient.SteamCurrentPlayersException;
import com.gamedata.platform.service.SteamCurrentPlayersClient.SteamCurrentPlayersResult;
import com.gamedata.platform.service.SteamReviewSummaryClient.SteamReviewSummaryException;
import com.gamedata.platform.service.SteamReviewSummaryClient.SteamReviewSummaryResult;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

@Service
public class SteamAppDetailsIngestionService {

    private static final int MAX_CANDIDATES_PER_RUN = 25;
    private final JdbcTemplate jdbcTemplate;
    private final SteamAppDetailsClient steamAppDetailsClient;
    private final SteamReviewSummaryClient steamReviewSummaryClient;
    private final SteamCurrentPlayersClient steamCurrentPlayersClient;
    private final IgdbMetadataIngestionService igdbMetadataIngestionService;
    private final DerivedMetricService derivedMetricService;
    private final RagDocumentService ragDocumentService;
    private final EmbeddingService embeddingService;
    private final Neo4jGraphService neo4jGraphService;
    private final SteamAppDetailsParser parser;
    private final ObjectMapper objectMapper;
    private final String configuredCurrency;

    public SteamAppDetailsIngestionService(
            JdbcTemplate jdbcTemplate,
            SteamAppDetailsClient steamAppDetailsClient,
            SteamReviewSummaryClient steamReviewSummaryClient,
            SteamCurrentPlayersClient steamCurrentPlayersClient,
            IgdbMetadataIngestionService igdbMetadataIngestionService,
            DerivedMetricService derivedMetricService,
            RagDocumentService ragDocumentService,
            EmbeddingService embeddingService,
            Neo4jGraphService neo4jGraphService,
            SteamAppDetailsParser parser,
            @Value("${platform.steam.currency:KRW}") String configuredCurrency) {
        this.jdbcTemplate = jdbcTemplate;
        this.steamAppDetailsClient = steamAppDetailsClient;
        this.steamReviewSummaryClient = steamReviewSummaryClient;
        this.steamCurrentPlayersClient = steamCurrentPlayersClient;
        this.igdbMetadataIngestionService = igdbMetadataIngestionService;
        this.derivedMetricService = derivedMetricService;
        this.ragDocumentService = ragDocumentService;
        this.embeddingService = embeddingService;
        this.neo4jGraphService = neo4jGraphService;
        this.parser = parser;
        this.objectMapper = new ObjectMapper();
        this.configuredCurrency = configuredCurrency;
    }

    public long runPendingCandidates() {
        long steamSourceId = ensureSteamSource();
        List<CandidateWorkItem> candidates = pendingCandidates();

        long runId = jdbcTemplate.queryForObject("""
                        INSERT INTO ingestion_runs (
                            source_id,
                            status,
                            requested_count,
                            success_count,
                            failure_count,
                            started_at,
                            message
                        )
                        VALUES (?, 'RUNNING', ?, 0, 0, now(), ?)
                        RETURNING id
                        """,
                Long.class,
                steamSourceId,
                candidates.size(),
                candidates.isEmpty()
                        ? "No pending Steam appids."
                        : "Steam App Details ingestion started.");

        int successCount = 0;
        int failureCount = 0;
        int optionalFailureCount = 0;

        for (CandidateWorkItem candidate : candidates) {
            markCandidateProcessing(candidate.id());
            try {
                SteamAppDetailsResult result = steamAppDetailsClient.fetch(candidate.appid());
                logApiRequest(runId, steamSourceId, result.endpoint(), candidate.appid(), result.statusCode(), null, result.durationMs());
                long gameId = saveAppDetails(steamSourceId, result);

                optionalFailureCount += collectReviewSummary(runId, steamSourceId, gameId, candidate.appid());
                optionalFailureCount += collectCurrentPlayers(runId, steamSourceId, gameId, candidate.appid());
                optionalFailureCount += igdbMetadataIngestionService.collectForSteamApp(runId, candidate.appid(), gameId);
                derivedMetricService.recalculateGameMetrics(gameId);
                ragDocumentService.generateForGame(gameId);
                optionalFailureCount += createEmbeddings(gameId);
                neo4jGraphService.syncGame(gameId);

                markCandidateProcessed(candidate.id());
                successCount++;
            } catch (SteamAppDetailsException exception) {
                logApiRequest(
                        runId,
                        steamSourceId,
                        exception.endpoint(),
                        candidate.appid(),
                        exception.statusCode() == 0 ? null : exception.statusCode(),
                        exception.getMessage(),
                        exception.durationMs());
                markCandidateFailed(candidate.id(), exception.getMessage());
                failureCount++;
            } catch (RuntimeException exception) {
                markCandidateFailed(candidate.id(), exception.getMessage());
                failureCount++;
            }
        }

        String finalStatus = failureCount == 0 && optionalFailureCount == 0
                ? "COMPLETED"
                : (successCount == 0 ? "FAILED" : "PARTIAL");
        String message = "Steam App Details ingestion finished: "
                + successCount + " candidates processed, "
                + failureCount + " candidates failed, "
                + optionalFailureCount + " optional collectors failed.";

        jdbcTemplate.update("""
                        UPDATE ingestion_runs
                        SET status = ?,
                            success_count = ?,
                            failure_count = ?,
                            finished_at = now(),
                            message = ?
                        WHERE id = ?
                        """,
                finalStatus,
                successCount,
                failureCount + optionalFailureCount,
                message,
                runId);

        return runId;
    }

    private long ensureSteamSource() {
        jdbcTemplate.update("""
                INSERT INTO data_sources (code, display_name, source_type, official_documentation_url, risk_level)
                VALUES ('steam', 'Steam', 'store_api', 'https://partner.steamgames.com/doc/webapi_overview', 'normal')
                ON CONFLICT (code) DO NOTHING
                """);

        return jdbcTemplate.queryForObject(
                "SELECT id FROM data_sources WHERE code = 'steam'",
                Long.class);
    }

    private List<CandidateWorkItem> pendingCandidates() {
        return jdbcTemplate.query("""
                        SELECT id, steam_appid
                        FROM ingestion_candidates
                        WHERE status = 'PENDING'
                        ORDER BY priority DESC, created_at ASC, id ASC
                        LIMIT ?
                        """,
                (rs, rowNum) -> new CandidateWorkItem(rs.getLong("id"), rs.getLong("steam_appid")),
                MAX_CANDIDATES_PER_RUN);
    }

    private long saveAppDetails(long steamSourceId, SteamAppDetailsResult result) {
        JsonNode data = result.data();
        String title = text(data, "name").orElse("Steam app " + result.appid()).trim();
        String slug = parser.slugify(title, result.appid());
        Integer releaseYear = parser.releaseYear(data);
        boolean isFree = data.path("is_free").asBoolean(false);
        String gameType = text(data, "type").orElse("game");

        saveRawPayload(steamSourceId, result);

        long gameId = findGameIdForSteamApp(steamSourceId, result.appid())
                .map(existingId -> updateExistingGame(existingId, title, releaseYear, gameType, isFree))
                .orElseGet(() -> upsertGame(title, slug, releaseYear, gameType, isFree));

        upsertExternalId(gameId, steamSourceId, result.appid());
        replaceDescriptions(gameId, steamSourceId, data);
        replaceMediaAssets(gameId, steamSourceId, data);
        replaceCompanies(gameId, steamSourceId, "developer", textArray(data.path("developers")));
        replaceCompanies(gameId, steamSourceId, "publisher", textArray(data.path("publishers")));
        upsertGenres(gameId, steamSourceId, data.path("genres"));
        upsertCategoryTags(gameId, steamSourceId, data.path("categories"));
        upsertPlatforms(gameId, steamSourceId, data.path("platforms"));
        upsertLanguages(gameId, steamSourceId, data.path("supported_languages").asText(""));
        insertPriceSnapshot(gameId, data);
        return gameId;
    }

    private int collectReviewSummary(long runId, long steamSourceId, long gameId, long appid) {
        try {
            SteamReviewSummaryResult result = steamReviewSummaryClient.fetch(appid);
            logApiRequest(runId, steamSourceId, result.endpoint(), appid, result.statusCode(), null, result.durationMs());
            saveReviewRawPayload(steamSourceId, result);
            insertReviewSnapshot(gameId, steamSourceId, result);
            return 0;
        } catch (SteamReviewSummaryException exception) {
            logApiRequest(
                    runId,
                    steamSourceId,
                    exception.endpoint(),
                    appid,
                    exception.statusCode() == 0 ? null : exception.statusCode(),
                    exception.getMessage(),
                    exception.durationMs());
            return 1;
        }
    }

    private int collectCurrentPlayers(long runId, long steamSourceId, long gameId, long appid) {
        try {
            SteamCurrentPlayersResult result = steamCurrentPlayersClient.fetch(appid);
            logApiRequest(runId, steamSourceId, result.endpoint(), appid, result.statusCode(), null, result.durationMs());
            insertCurrentPlayerSnapshot(gameId, result);
            return 0;
        } catch (SteamCurrentPlayersException exception) {
            logApiRequest(
                    runId,
                    steamSourceId,
                    exception.endpoint(),
                    appid,
                    exception.statusCode() == 0 ? null : exception.statusCode(),
                    exception.getMessage(),
                    exception.durationMs());
            return 1;
        }
    }

    private int createEmbeddings(long gameId) {
        try {
            embeddingService.embedMissingChunksForGame(gameId);
            return 0;
        } catch (RuntimeException exception) {
            return 1;
        }
    }

    private void saveRawPayload(long steamSourceId, SteamAppDetailsResult result) {
        String payload;
        try {
            payload = objectMapper.writeValueAsString(result.appNode());
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Could not serialize Steam appdetails payload", exception);
        }

        jdbcTemplate.update("""
                        INSERT INTO raw_payloads (
                            source_id,
                            external_id,
                            payload_hash,
                            payload_size_bytes,
                            keep_payload,
                            payload_jsonb,
                            collected_at
                        )
                        VALUES (?, ?, ?, ?, true, ?::jsonb, now())
                        ON CONFLICT (source_id, external_id, payload_hash) DO NOTHING
                        """,
                steamSourceId,
                String.valueOf(result.appid()),
                sha256(payload),
                payload.getBytes(StandardCharsets.UTF_8).length,
                payload);
    }

    private void saveReviewRawPayload(long steamSourceId, SteamReviewSummaryResult result) {
        jdbcTemplate.update("""
                        INSERT INTO raw_payloads (
                            source_id,
                            external_id,
                            payload_hash,
                            payload_size_bytes,
                            keep_payload,
                            payload_jsonb,
                            collected_at
                        )
                        VALUES (?, ?, ?, ?, true, ?::jsonb, now())
                        ON CONFLICT (source_id, external_id, payload_hash) DO NOTHING
                        """,
                steamSourceId,
                String.valueOf(result.appid()),
                sha256(result.responseBody()),
                result.responseBody().getBytes(StandardCharsets.UTF_8).length,
                result.responseBody());
    }

    private Optional<Long> findGameIdForSteamApp(long steamSourceId, long appid) {
        return jdbcTemplate.query("""
                        SELECT game_id
                        FROM external_game_ids
                        WHERE source_id = ? AND external_id = ?
                        """,
                (rs, rowNum) -> rs.getLong("game_id"),
                steamSourceId,
                String.valueOf(appid)).stream().findFirst();
    }

    private long updateExistingGame(long gameId, String title, Integer releaseYear, String gameType, boolean isFree) {
        jdbcTemplate.update("""
                        UPDATE games
                        SET canonical_title = ?,
                            release_year = COALESCE(?, release_year),
                            game_type = ?,
                            is_free = ?,
                            updated_at = now()
                        WHERE id = ?
                        """,
                title,
                releaseYear,
                gameType,
                isFree,
                gameId);
        return gameId;
    }

    private long upsertGame(String title, String slug, Integer releaseYear, String gameType, boolean isFree) {
        return jdbcTemplate.queryForObject("""
                        INSERT INTO games (canonical_title, slug, release_year, game_type, is_free, updated_at)
                        VALUES (?, ?, ?, ?, ?, now())
                        ON CONFLICT (slug) DO UPDATE
                        SET canonical_title = EXCLUDED.canonical_title,
                            release_year = COALESCE(EXCLUDED.release_year, games.release_year),
                            game_type = EXCLUDED.game_type,
                            is_free = EXCLUDED.is_free,
                            updated_at = now()
                        RETURNING id
                        """,
                Long.class,
                title,
                slug,
                releaseYear,
                gameType,
                isFree);
    }

    private void upsertExternalId(long gameId, long steamSourceId, long appid) {
        jdbcTemplate.update("""
                        INSERT INTO external_game_ids (game_id, source_id, external_id, url, last_seen_at)
                        VALUES (?, ?, ?, ?, now())
                        ON CONFLICT (source_id, external_id) DO UPDATE
                        SET game_id = EXCLUDED.game_id,
                            url = EXCLUDED.url,
                            last_seen_at = now()
                        """,
                gameId,
                steamSourceId,
                String.valueOf(appid),
                "https://store.steampowered.com/app/" + appid);
    }

    private void replaceDescriptions(long gameId, long steamSourceId, JsonNode data) {
        jdbcTemplate.update("""
                        DELETE FROM game_descriptions
                        WHERE game_id = ?
                          AND source_id = ?
                          AND description_type IN ('short', 'about', 'detailed')
                        """,
                gameId,
                steamSourceId);

        insertDescription(gameId, steamSourceId, "short", text(data, "short_description").map(parser::cleanText).orElse(""));
        insertDescription(gameId, steamSourceId, "about", text(data, "about_the_game").map(parser::cleanText).orElse(""));
        insertDescription(gameId, steamSourceId, "detailed", text(data, "detailed_description").map(parser::cleanText).orElse(""));
    }

    private void insertDescription(long gameId, long steamSourceId, String type, String content) {
        if (content.isBlank()) {
            return;
        }

        jdbcTemplate.update("""
                        INSERT INTO game_descriptions (game_id, description_type, language_code, content, source_id, updated_at)
                        VALUES (?, ?, 'ko', ?, ?, now())
                        """,
                gameId,
                type,
                content,
                steamSourceId);
    }

    private void replaceMediaAssets(long gameId, long steamSourceId, JsonNode data) {
        jdbcTemplate.update("""
                        DELETE FROM game_media_assets
                        WHERE game_id = ?
                          AND source_id = ?
                          AND asset_type IN ('header', 'capsule', 'capsule_v5', 'background', 'background_raw')
                        """,
                gameId,
                steamSourceId);

        insertMediaAsset(gameId, steamSourceId, "header", text(data, "header_image").orElse(""));
        insertMediaAsset(gameId, steamSourceId, "capsule", text(data, "capsule_image").orElse(""));
        insertMediaAsset(gameId, steamSourceId, "capsule_v5", text(data, "capsule_imagev5").orElse(""));
        insertMediaAsset(gameId, steamSourceId, "background", text(data, "background").orElse(""));
        insertMediaAsset(gameId, steamSourceId, "background_raw", text(data, "background_raw").orElse(""));
    }

    private void insertMediaAsset(long gameId, long steamSourceId, String type, String url) {
        if (url.isBlank()) {
            return;
        }

        jdbcTemplate.update("""
                        INSERT INTO game_media_assets (game_id, asset_type, url, source_id)
                        VALUES (?, ?, ?, ?)
                        """,
                gameId,
                type,
                url,
                steamSourceId);
    }

    private void replaceCompanies(long gameId, long steamSourceId, String role, List<String> companies) {
        jdbcTemplate.update("""
                        DELETE FROM game_companies
                        WHERE game_id = ? AND source_id = ? AND role = ?
                        """,
                gameId,
                steamSourceId,
                role);

        for (String company : companies) {
            long companyId = upsertCompany(company, steamSourceId);
            jdbcTemplate.update("""
                            INSERT INTO game_companies (game_id, company_id, role, source_id)
                            VALUES (?, ?, ?, ?)
                            ON CONFLICT (game_id, company_id, role) DO UPDATE
                            SET source_id = EXCLUDED.source_id
                            """,
                    gameId,
                    companyId,
                    role,
                    steamSourceId);
        }
    }

    private void upsertGenres(long gameId, long steamSourceId, JsonNode genres) {
        if (!genres.isArray()) {
            return;
        }

        for (JsonNode genre : genres) {
            String displayName = genre.path("description").asText("").trim();
            if (displayName.isBlank()) {
                continue;
            }
            long genreId = jdbcTemplate.queryForObject("""
                            INSERT INTO genres (normalized_name, display_name)
                            VALUES (?, ?)
                            ON CONFLICT (normalized_name) DO UPDATE
                            SET display_name = EXCLUDED.display_name
                            RETURNING id
                            """,
                    Long.class,
                    parser.normalizeName(displayName),
                    displayName);

            jdbcTemplate.update("""
                            INSERT INTO game_genres (game_id, genre_id, source_id)
                            VALUES (?, ?, ?)
                            ON CONFLICT (game_id, genre_id) DO UPDATE
                            SET source_id = EXCLUDED.source_id
                            """,
                    gameId,
                    genreId,
                    steamSourceId);
        }
    }

    private void upsertCategoryTags(long gameId, long steamSourceId, JsonNode categories) {
        if (!categories.isArray()) {
            return;
        }

        for (JsonNode category : categories) {
            String displayName = category.path("description").asText("").trim();
            if (displayName.isBlank()) {
                continue;
            }
            long tagId = jdbcTemplate.queryForObject("""
                            INSERT INTO tags (normalized_name, display_name, source_id)
                            VALUES (?, ?, ?)
                            ON CONFLICT (normalized_name) DO UPDATE
                            SET display_name = EXCLUDED.display_name,
                                source_id = EXCLUDED.source_id
                            RETURNING id
                            """,
                    Long.class,
                    parser.normalizeName(displayName),
                    displayName,
                    steamSourceId);

            jdbcTemplate.update("""
                            INSERT INTO game_tags (game_id, tag_id, confidence, source_id)
                            VALUES (?, ?, 1.0, ?)
                            ON CONFLICT (game_id, tag_id) DO UPDATE
                            SET confidence = EXCLUDED.confidence,
                                source_id = EXCLUDED.source_id
                            """,
                    gameId,
                    tagId,
                    steamSourceId);
        }
    }

    private void upsertPlatforms(long gameId, long steamSourceId, JsonNode platforms) {
        if (!platforms.isObject()) {
            return;
        }

        upsertPlatformIfSupported(gameId, steamSourceId, platforms, "windows", "Windows");
        upsertPlatformIfSupported(gameId, steamSourceId, platforms, "mac", "macOS");
        upsertPlatformIfSupported(gameId, steamSourceId, platforms, "linux", "Linux");
    }

    private void upsertPlatformIfSupported(long gameId, long steamSourceId, JsonNode platforms, String key, String displayName) {
        if (!platforms.path(key).asBoolean(false)) {
            return;
        }

        long platformId = jdbcTemplate.queryForObject("""
                        INSERT INTO platforms (normalized_name, display_name)
                        VALUES (?, ?)
                        ON CONFLICT (normalized_name) DO UPDATE
                        SET display_name = EXCLUDED.display_name
                        RETURNING id
                        """,
                Long.class,
                parser.normalizeName(displayName),
                displayName);

        jdbcTemplate.update("""
                        INSERT INTO game_platforms (game_id, platform_id, source_id)
                        VALUES (?, ?, ?)
                        ON CONFLICT (game_id, platform_id) DO UPDATE
                        SET source_id = EXCLUDED.source_id
                        """,
                gameId,
                platformId,
                steamSourceId);
    }

    private void upsertLanguages(long gameId, long steamSourceId, String supportedLanguages) {
        for (String language : parser.parseSupportedLanguages(supportedLanguages)) {
            long languageId = jdbcTemplate.queryForObject("""
                            INSERT INTO languages (code, normalized_name, display_name)
                            VALUES (NULL, ?, ?)
                            ON CONFLICT (normalized_name) DO UPDATE
                            SET display_name = EXCLUDED.display_name
                            RETURNING id
                            """,
                    Long.class,
                    parser.normalizeName(language),
                    language);

            jdbcTemplate.update("""
                            INSERT INTO game_languages (
                                game_id,
                                language_id,
                                interface_supported,
                                audio_supported,
                                subtitles_supported,
                                source_id
                            )
                            VALUES (?, ?, true, false, false, ?)
                            ON CONFLICT (game_id, language_id) DO UPDATE
                            SET interface_supported = EXCLUDED.interface_supported,
                                source_id = EXCLUDED.source_id
                            """,
                    gameId,
                    languageId,
                    steamSourceId);
        }
    }

    private void insertPriceSnapshot(long gameId, JsonNode data) {
        Optional<SteamAppDetailsParser.PriceSnapshot> parsedPrice = parser.priceSnapshot(data, configuredCurrency);
        if (parsedPrice.isEmpty()) {
            return;
        }
        SteamAppDetailsParser.PriceSnapshot price = parsedPrice.get();

        jdbcTemplate.update("""
                        INSERT INTO price_snapshots (
                            game_id,
                            store,
                            currency,
                            initial_price_minor,
                            final_price_minor,
                            discount_percent,
                            collected_at
                        )
                        VALUES (?, 'steam', ?, ?, ?, ?, now())
                        """,
                gameId,
                price.currency(),
                price.initialPriceMinor(),
                price.finalPriceMinor(),
                price.discountPercent());
    }

    private void insertReviewSnapshot(long gameId, long steamSourceId, SteamReviewSummaryResult result) {
        int totalReviews = result.totalReviews();
        int positiveReviews = result.positiveReviews();
        int negativeReviews = result.negativeReviews();
        Double positiveRatio = totalReviews == 0 ? null : (positiveReviews * 100.0) / totalReviews;

        jdbcTemplate.update("""
                        INSERT INTO review_snapshots (
                            game_id,
                            source_id,
                            total_reviews,
                            positive_reviews,
                            negative_reviews,
                            positive_ratio,
                            recent_positive_ratio,
                            collected_at
                        )
                        VALUES (?, ?, ?, ?, ?, ?, NULL, now())
                        """,
                gameId,
                steamSourceId,
                totalReviews,
                positiveReviews,
                negativeReviews,
                positiveRatio);
    }

    private void insertCurrentPlayerSnapshot(long gameId, SteamCurrentPlayersResult result) {
        jdbcTemplate.update("""
                        INSERT INTO current_player_snapshots (game_id, player_count, collected_at)
                        VALUES (?, ?, now())
                        """,
                gameId,
                result.playerCount());
    }

    private long upsertCompany(String displayName, long sourceId) {
        return jdbcTemplate.queryForObject("""
                        INSERT INTO companies (normalized_name, display_name, country, source_id)
                        VALUES (?, ?, NULL, ?)
                        ON CONFLICT (normalized_name) DO UPDATE
                        SET display_name = EXCLUDED.display_name,
                            source_id = EXCLUDED.source_id
                        RETURNING id
                        """,
                Long.class,
                parser.normalizeName(displayName),
                displayName,
                sourceId);
    }

    private void logApiRequest(
            long runId,
            long sourceId,
            String endpoint,
            long appid,
            Integer statusCode,
            String errorMessage,
            int durationMs) {
        jdbcTemplate.update("""
                        INSERT INTO api_request_logs (
                            ingestion_run_id,
                            source_id,
                            endpoint,
                            request_params,
                            status_code,
                            error_message,
                            duration_ms
                        )
                        VALUES (?, ?, ?, ?::jsonb, ?, ?, ?)
                        """,
                runId,
                sourceId,
                endpoint == null ? "" : endpoint,
                "{\"appid\":" + appid + "}",
                statusCode,
                truncate(errorMessage, 2000),
                durationMs);
    }

    private void markCandidateProcessing(long candidateId) {
        jdbcTemplate.update("""
                        UPDATE ingestion_candidates
                        SET status = 'PROCESSING',
                            error_message = NULL
                        WHERE id = ?
                        """,
                candidateId);
    }

    private void markCandidateProcessed(long candidateId) {
        jdbcTemplate.update("""
                        UPDATE ingestion_candidates
                        SET status = 'PROCESSED',
                            error_message = NULL,
                            processed_at = now()
                        WHERE id = ?
                        """,
                candidateId);
    }

    private void markCandidateFailed(long candidateId, String errorMessage) {
        jdbcTemplate.update("""
                        UPDATE ingestion_candidates
                        SET status = 'FAILED',
                            error_message = ?,
                            processed_at = now()
                        WHERE id = ?
                        """,
                truncate(errorMessage, 2000),
                candidateId);
    }

    private Optional<String> text(JsonNode node, String fieldName) {
        JsonNode value = node.path(fieldName);
        if (value.isMissingNode() || value.isNull()) {
            return Optional.empty();
        }

        String text = value.asText("").trim();
        return text.isBlank() ? Optional.empty() : Optional.of(text);
    }

    private List<String> textArray(JsonNode node) {
        if (!node.isArray()) {
            return List.of();
        }

        List<String> values = new ArrayList<>();
        for (JsonNode item : node) {
            String value = item.asText("").trim();
            if (!value.isBlank()) {
                values.add(value);
            }
        }
        return values;
    }

    private String sha256(String payload) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(payload.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is not available", exception);
        }
    }

    private String truncate(String value, int maxLength) {
        if (value == null || value.length() <= maxLength) {
            return value;
        }
        return value.substring(0, maxLength);
    }

    private record CandidateWorkItem(long id, long appid) {
    }
}
