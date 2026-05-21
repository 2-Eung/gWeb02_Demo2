package com.gamedata.platform.service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Optional;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.gamedata.platform.service.IgdbClient.IgdbClientException;
import com.gamedata.platform.service.IgdbClient.IgdbGameResult;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

@Service
public class IgdbMetadataIngestionService {

    private final JdbcTemplate jdbcTemplate;
    private final IgdbClient igdbClient;
    private final IgdbMetadataParser parser;
    private final ObjectMapper objectMapper;
    private final boolean enabled;

    public IgdbMetadataIngestionService(
            JdbcTemplate jdbcTemplate,
            IgdbClient igdbClient,
            IgdbMetadataParser parser,
            @Value("${platform.ingestion.igdb-enabled:true}") boolean enabled) {
        this.jdbcTemplate = jdbcTemplate;
        this.igdbClient = igdbClient;
        this.parser = parser;
        this.objectMapper = new ObjectMapper();
        this.enabled = enabled;
    }

    public int collectForSteamApp(long runId, long steamAppid, long gameId) {
        long igdbSourceId = ensureIgdbSource();
        if (!enabled || !igdbClient.configured()) {
            return 0;
        }

        try {
            Optional<IgdbGameResult> result = igdbClient.fetchGameBySteamAppid(steamAppid);
            if (result.isEmpty()) {
                logApiRequest(runId, igdbSourceId, "igdb:external_games/games", steamAppid, null, "No IGDB match for Steam appid", 0);
                return 0;
            }

            IgdbGameResult gameResult = result.get();
            logApiRequest(runId, igdbSourceId, gameResult.externalGameEndpoint(), steamAppid, gameResult.externalGameStatusCode(), null, gameResult.durationMs());
            logApiRequest(runId, igdbSourceId, gameResult.gameEndpoint(), steamAppid, gameResult.gameStatusCode(), null, gameResult.durationMs());
            saveIgdbMetadata(igdbSourceId, gameId, gameResult);
            return 0;
        } catch (IgdbClientException exception) {
            logApiRequest(
                    runId,
                    igdbSourceId,
                    exception.endpoint(),
                    steamAppid,
                    exception.statusCode() == 0 ? null : exception.statusCode(),
                    exception.getMessage(),
                    exception.durationMs());
            return 1;
        } catch (RuntimeException exception) {
            logApiRequest(runId, igdbSourceId, "igdb:unknown", steamAppid, null, exception.getMessage(), 0);
            return 1;
        }
    }

    private void saveIgdbMetadata(long igdbSourceId, long gameId, IgdbGameResult result) {
        JsonNode game = result.game();
        saveRawPayload(igdbSourceId, result);
        updateGame(gameId, game);
        upsertExternalId(gameId, igdbSourceId, result);
        replaceDescriptions(gameId, igdbSourceId, game);
        replaceCompanies(gameId, igdbSourceId, game.path("involved_companies"));
        upsertGenres(gameId, igdbSourceId, game.path("genres"));
        upsertTags(gameId, igdbSourceId, game.path("themes"));
        upsertTags(gameId, igdbSourceId, game.path("keywords"));
        upsertPlatforms(gameId, igdbSourceId, game.path("platforms"));
        upsertEngines(gameId, igdbSourceId, game.path("game_engines"));
        upsertSimilarGameRelations(gameId, igdbSourceId, game.path("similar_games"));
        upsertIgdbDerivedMetrics(gameId, game);
    }

    private long ensureIgdbSource() {
        jdbcTemplate.update("""
                INSERT INTO data_sources (code, display_name, source_type, official_documentation_url, risk_level)
                VALUES ('igdb', 'IGDB', 'metadata_api', 'https://api-docs.igdb.com/', 'normal')
                ON CONFLICT (code) DO NOTHING
                """);

        return jdbcTemplate.queryForObject(
                "SELECT id FROM data_sources WHERE code = 'igdb'",
                Long.class);
    }

    private void saveRawPayload(long igdbSourceId, IgdbGameResult result) {
        String payload;
        try {
            payload = objectMapper.writeValueAsString(result.combinedPayload());
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Could not serialize IGDB payload", exception);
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
                igdbSourceId,
                String.valueOf(result.igdbId()),
                sha256(payload),
                payload.getBytes(StandardCharsets.UTF_8).length,
                payload);
    }

    private void updateGame(long gameId, JsonNode game) {
        Integer releaseYear = parser.releaseYear(game);
        String title = game.path("name").asText("").trim();
        if (title.isBlank() && releaseYear == null) {
            return;
        }

        jdbcTemplate.update("""
                        UPDATE games
                        SET canonical_title = COALESCE(NULLIF(?, ''), canonical_title),
                            release_year = COALESCE(?, release_year),
                            updated_at = now()
                        WHERE id = ?
                        """,
                title,
                releaseYear,
                gameId);
    }

    private void upsertExternalId(long gameId, long igdbSourceId, IgdbGameResult result) {
        String checksum = result.game().path("checksum").asText(null);
        String url = result.game().path("url").asText("https://www.igdb.com/games/" + result.igdbId());
        jdbcTemplate.update("""
                        INSERT INTO external_game_ids (game_id, source_id, external_id, url, checksum, last_seen_at)
                        VALUES (?, ?, ?, ?, ?, now())
                        ON CONFLICT (source_id, external_id) DO UPDATE
                        SET game_id = EXCLUDED.game_id,
                            url = EXCLUDED.url,
                            checksum = EXCLUDED.checksum,
                            last_seen_at = now()
                        """,
                gameId,
                igdbSourceId,
                String.valueOf(result.igdbId()),
                url,
                checksum);
    }

    private void replaceDescriptions(long gameId, long igdbSourceId, JsonNode game) {
        jdbcTemplate.update("""
                        DELETE FROM game_descriptions
                        WHERE game_id = ?
                          AND source_id = ?
                          AND description_type IN ('igdb_summary', 'igdb_storyline')
                        """,
                gameId,
                igdbSourceId);
        insertDescription(gameId, igdbSourceId, "igdb_summary", game.path("summary").asText(""));
        insertDescription(gameId, igdbSourceId, "igdb_storyline", game.path("storyline").asText(""));
    }

    private void insertDescription(long gameId, long sourceId, String type, String content) {
        if (content == null || content.isBlank()) {
            return;
        }

        jdbcTemplate.update("""
                        INSERT INTO game_descriptions (game_id, description_type, language_code, content, source_id, updated_at)
                        VALUES (?, ?, 'en', ?, ?, now())
                        """,
                gameId,
                type,
                content.trim(),
                sourceId);
    }

    private void replaceCompanies(long gameId, long igdbSourceId, JsonNode involvedCompanies) {
        if (!involvedCompanies.isArray()) {
            return;
        }

        jdbcTemplate.update("DELETE FROM game_companies WHERE game_id = ? AND source_id = ?", gameId, igdbSourceId);

        for (JsonNode involvedCompany : involvedCompanies) {
            String displayName = involvedCompany.path("company").path("name").asText("").trim();
            if (displayName.isBlank()) {
                continue;
            }

            long companyId = jdbcTemplate.queryForObject("""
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
                    igdbSourceId);

            if (involvedCompany.path("developer").asBoolean(false)) {
                upsertGameCompany(gameId, companyId, "developer", igdbSourceId);
            }
            if (involvedCompany.path("publisher").asBoolean(false)) {
                upsertGameCompany(gameId, companyId, "publisher", igdbSourceId);
            }
        }
    }

    private void upsertGameCompany(long gameId, long companyId, String role, long sourceId) {
        jdbcTemplate.update("""
                        INSERT INTO game_companies (game_id, company_id, role, source_id)
                        VALUES (?, ?, ?, ?)
                        ON CONFLICT (game_id, company_id, role) DO UPDATE
                        SET source_id = EXCLUDED.source_id
                        """,
                gameId,
                companyId,
                role,
                sourceId);
    }

    private void upsertGenres(long gameId, long igdbSourceId, JsonNode genres) {
        if (!genres.isArray()) {
            return;
        }

        for (JsonNode genre : genres) {
            String displayName = genre.path("name").asText("").trim();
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
                    igdbSourceId);
        }
    }

    private void upsertTags(long gameId, long igdbSourceId, JsonNode values) {
        if (!values.isArray()) {
            return;
        }

        for (JsonNode value : values) {
            String displayName = value.path("name").asText("").trim();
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
                    igdbSourceId);

            jdbcTemplate.update("""
                            INSERT INTO game_tags (game_id, tag_id, confidence, source_id)
                            VALUES (?, ?, 1.0, ?)
                            ON CONFLICT (game_id, tag_id) DO UPDATE
                            SET confidence = EXCLUDED.confidence,
                                source_id = EXCLUDED.source_id
                            """,
                    gameId,
                    tagId,
                    igdbSourceId);
        }
    }

    private void upsertPlatforms(long gameId, long igdbSourceId, JsonNode platforms) {
        if (!platforms.isArray()) {
            return;
        }

        for (JsonNode platform : platforms) {
            String displayName = platform.path("name").asText("").trim();
            if (displayName.isBlank()) {
                continue;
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
                    igdbSourceId);
        }
    }

    private void upsertEngines(long gameId, long igdbSourceId, JsonNode engines) {
        if (!engines.isArray()) {
            return;
        }

        for (JsonNode engine : engines) {
            String displayName = engine.path("name").asText("").trim();
            if (displayName.isBlank()) {
                continue;
            }

            long engineId = jdbcTemplate.queryForObject("""
                            INSERT INTO engines (normalized_name, display_name, source_id)
                            VALUES (?, ?, ?)
                            ON CONFLICT (normalized_name) DO UPDATE
                            SET display_name = EXCLUDED.display_name,
                                source_id = EXCLUDED.source_id
                            RETURNING id
                            """,
                    Long.class,
                    parser.normalizeName(displayName),
                    displayName,
                    igdbSourceId);

            jdbcTemplate.update("""
                            INSERT INTO game_engines (game_id, engine_id, source_id)
                            VALUES (?, ?, ?)
                            ON CONFLICT (game_id, engine_id) DO UPDATE
                            SET source_id = EXCLUDED.source_id
                            """,
                    gameId,
                    engineId,
                    igdbSourceId);
        }
    }

    private void upsertSimilarGameRelations(long gameId, long igdbSourceId, JsonNode similarGames) {
        if (!similarGames.isArray()) {
            return;
        }

        for (JsonNode similarGame : similarGames) {
            long similarIgdbId = similarGame.path("id").asLong(0);
            String name = similarGame.path("name").asText("").trim();
            if (similarIgdbId <= 0 || name.isBlank()) {
                continue;
            }

            long targetGameId = findGameIdByIgdbId(igdbSourceId, similarIgdbId)
                    .orElseGet(() -> createPlaceholderGameForSimilarIgdb(igdbSourceId, similarIgdbId, name, similarGame.path("url").asText("")));

            jdbcTemplate.update("""
                            INSERT INTO game_relations (source_game_id, target_game_id, relation_type, source_id)
                            VALUES (?, ?, 'SIMILAR_TO', ?)
                            ON CONFLICT (source_game_id, target_game_id, relation_type) DO UPDATE
                            SET source_id = EXCLUDED.source_id
                            """,
                    gameId,
                    targetGameId,
                    igdbSourceId);
        }
    }

    private Optional<Long> findGameIdByIgdbId(long igdbSourceId, long igdbId) {
        return jdbcTemplate.query("""
                        SELECT game_id
                        FROM external_game_ids
                        WHERE source_id = ? AND external_id = ?
                        """,
                (rs, rowNum) -> rs.getLong("game_id"),
                igdbSourceId,
                String.valueOf(igdbId)).stream().findFirst();
    }

    private long createPlaceholderGameForSimilarIgdb(long igdbSourceId, long igdbId, String name, String url) {
        String slug = parser.normalizeName(name) + "-igdb-" + igdbId;
        long gameId = jdbcTemplate.queryForObject("""
                        INSERT INTO games (canonical_title, slug, game_type, is_free, updated_at)
                        VALUES (?, ?, 'game', false, now())
                        ON CONFLICT (slug) DO UPDATE
                        SET canonical_title = EXCLUDED.canonical_title,
                            updated_at = now()
                        RETURNING id
                        """,
                Long.class,
                name,
                slug);

        jdbcTemplate.update("""
                        INSERT INTO external_game_ids (game_id, source_id, external_id, url, last_seen_at)
                        VALUES (?, ?, ?, ?, now())
                        ON CONFLICT (source_id, external_id) DO UPDATE
                        SET game_id = EXCLUDED.game_id,
                            url = EXCLUDED.url,
                            last_seen_at = now()
                        """,
                gameId,
                igdbSourceId,
                String.valueOf(igdbId),
                url);

        return gameId;
    }

    private void upsertIgdbDerivedMetrics(long gameId, JsonNode game) {
        upsertDerivedMetric(gameId, "igdb_rating", game.path("rating"));
        upsertDerivedMetric(gameId, "igdb_aggregated_rating", game.path("aggregated_rating"));
        upsertDerivedMetric(gameId, "igdb_total_rating", game.path("total_rating"));
    }

    private void upsertDerivedMetric(long gameId, String metricName, JsonNode value) {
        if (!value.isNumber()) {
            return;
        }

        jdbcTemplate.update("""
                        INSERT INTO derived_metrics (game_id, metric_name, metric_value, metric_window, inputs, calculated_at)
                        VALUES (?, ?, ?, 'latest', '{}'::jsonb, now())
                        """,
                gameId,
                metricName,
                value.asDouble());
    }

    private void logApiRequest(
            long runId,
            long sourceId,
            String endpoint,
            long steamAppid,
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
                "{\"steam_appid\":" + steamAppid + "}",
                statusCode,
                truncate(errorMessage, 2000),
                durationMs);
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
}
