package com.gamedata.platform.service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.StringJoiner;

import com.gamedata.platform.service.SteamTopGamesClient.SteamTopGame;
import com.gamedata.platform.service.SteamTopGamesClient.SteamTopGamesException;
import com.gamedata.platform.service.SteamTopGamesClient.SteamTopGamesResult;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

@Service
public class SteamTopGamesIngestionService {

    public static final String RANKING_NAME = "steam_top_concurrent";

    private final JdbcTemplate jdbcTemplate;
    private final SteamTopGamesClient steamTopGamesClient;

    public SteamTopGamesIngestionService(JdbcTemplate jdbcTemplate, SteamTopGamesClient steamTopGamesClient) {
        this.jdbcTemplate = jdbcTemplate;
        this.steamTopGamesClient = steamTopGamesClient;
    }

    public SteamTopGamesCollection collectTopConcurrentGames() {
        ensureChartTables();
        long sourceId = ensureSteamChartsSource();
        long runId = insertRun(sourceId);

        try {
            SteamTopGamesResult result = steamTopGamesClient.fetchTopConcurrentGames();
            logApiRequest(runId, sourceId, result.endpoint(), result.statusCode(), null, result.durationMs());
            saveRawPayload(sourceId, result);

            List<SteamTopGame> games = result.games();
            String listHash = listHash(games);
            boolean unchanged = latestListHash()
                    .map(previousHash -> previousHash.equals(listHash))
                    .orElse(false);
            long snapshotId = insertSnapshot(
                    sourceId,
                    games.size(),
                    listHash,
                    unchanged ? "UNCHANGED" : "CHANGED",
                    unchanged ? "Top concurrent list order is unchanged; only player counts were refreshed." : "Top concurrent list changed.");

            int queuedCount = 0;
            int trackedCount = 0;
            for (SteamTopGame game : games) {
                Optional<Long> gameId = findGameIdForSteamApp(game.appid());
                if (gameId.isPresent()) {
                    trackedCount++;
                    if (game.currentPlayers() != null) {
                        insertCurrentPlayerSnapshot(gameId.get(), game.currentPlayers());
                    }
                } else if (shouldQueueCandidate(game.appid())) {
                    insertCandidate(game.appid());
                    queuedCount++;
                }
                insertChartEntry(snapshotId, game, gameId.orElse(null));
            }

            String message = "Steam top concurrent collection finished: "
                    + games.size() + " entries, "
                    + trackedCount + " already tracked, "
                    + queuedCount + " queued.";
            finishRun(runId, "COMPLETED", games.size(), queuedCount + trackedCount, 0, message);
            return new SteamTopGamesCollection(snapshotId, games.size(), queuedCount, trackedCount, unchanged, message);
        } catch (SteamTopGamesException exception) {
            logApiRequest(
                    runId,
                    sourceId,
                    exception.endpoint(),
                    exception.statusCode() == 0 ? null : exception.statusCode(),
                    exception.getMessage(),
                    exception.durationMs());
            finishRun(runId, "FAILED", 0, 0, 1, exception.getMessage());
            throw exception;
        } catch (RuntimeException exception) {
            finishRun(runId, "FAILED", 0, 0, 1, exception.getMessage());
            throw exception;
        }
    }

    private void ensureChartTables() {
        jdbcTemplate.execute("""
                CREATE TABLE IF NOT EXISTS steam_chart_snapshots (
                    id BIGSERIAL PRIMARY KEY,
                    source_id BIGINT,
                    ranking_name VARCHAR(128) NOT NULL,
                    observed_at TIMESTAMPTZ NOT NULL DEFAULT now(),
                    top_n INTEGER NOT NULL,
                    list_hash VARCHAR(128) NOT NULL,
                    status VARCHAR(32) NOT NULL DEFAULT 'CHANGED',
                    message TEXT
                )
                """);
        jdbcTemplate.execute("""
                CREATE TABLE IF NOT EXISTS steam_chart_entries (
                    id BIGSERIAL PRIMARY KEY,
                    snapshot_id BIGINT NOT NULL,
                    steam_appid BIGINT NOT NULL,
                    game_id BIGINT,
                    rank INTEGER NOT NULL,
                    title VARCHAR(512),
                    current_players INTEGER,
                    peak_players INTEGER,
                    header_image TEXT,
                    store_url TEXT,
                    collected_at TIMESTAMPTZ NOT NULL DEFAULT now()
                )
                """);
        jdbcTemplate.execute("""
                CREATE UNIQUE INDEX IF NOT EXISTS ux_steam_chart_entries_snapshot_appid
                ON steam_chart_entries(snapshot_id, steam_appid)
                """);
        jdbcTemplate.execute("""
                CREATE INDEX IF NOT EXISTS idx_steam_chart_snapshots_latest
                ON steam_chart_snapshots(ranking_name, observed_at DESC)
                """);
        jdbcTemplate.execute("""
                CREATE INDEX IF NOT EXISTS idx_steam_chart_entries_snapshot_rank
                ON steam_chart_entries(snapshot_id, rank)
                """);
    }

    private long ensureSteamChartsSource() {
        jdbcTemplate.update("""
                INSERT INTO data_sources (code, display_name, source_type, official_documentation_url, risk_level)
                VALUES ('steam_charts', 'Steam Charts', 'charts_api', 'https://store.steampowered.com/charts/mostplayed', 'undocumented')
                ON CONFLICT (code) DO NOTHING
                """);

        return jdbcTemplate.queryForObject(
                "SELECT id FROM data_sources WHERE code = 'steam_charts'",
                Long.class);
    }

    private long insertRun(long sourceId) {
        return jdbcTemplate.queryForObject("""
                        INSERT INTO ingestion_runs (
                            source_id,
                            status,
                            requested_count,
                            success_count,
                            failure_count,
                            started_at,
                            message
                        )
                        VALUES (?, 'RUNNING', 1, 0, 0, now(), 'Steam top concurrent collection started.')
                        RETURNING id
                        """,
                Long.class,
                sourceId);
    }

    private void finishRun(long runId, String status, int requestedCount, int successCount, int failureCount, String message) {
        jdbcTemplate.update("""
                        UPDATE ingestion_runs
                        SET status = ?,
                            requested_count = ?,
                            success_count = ?,
                            failure_count = ?,
                            finished_at = now(),
                            message = ?
                        WHERE id = ?
                        """,
                status,
                requestedCount,
                successCount,
                failureCount,
                truncate(message, 2000),
                runId);
    }

    private Optional<String> latestListHash() {
        return jdbcTemplate.query("""
                        SELECT list_hash
                        FROM steam_chart_snapshots
                        WHERE ranking_name = ?
                        ORDER BY observed_at DESC, id DESC
                        LIMIT 1
                        """,
                (rs, rowNum) -> rs.getString("list_hash"),
                RANKING_NAME).stream().findFirst();
    }

    private long insertSnapshot(long sourceId, int topN, String listHash, String status, String message) {
        return jdbcTemplate.queryForObject("""
                        INSERT INTO steam_chart_snapshots (
                            source_id,
                            ranking_name,
                            observed_at,
                            top_n,
                            list_hash,
                            status,
                            message
                        )
                        VALUES (?, ?, now(), ?, ?, ?, ?)
                        RETURNING id
                        """,
                Long.class,
                sourceId,
                RANKING_NAME,
                topN,
                listHash,
                status,
                message);
    }

    private void insertChartEntry(long snapshotId, SteamTopGame game, Long gameId) {
        jdbcTemplate.update("""
                        INSERT INTO steam_chart_entries (
                            snapshot_id,
                            steam_appid,
                            game_id,
                            rank,
                            title,
                            current_players,
                            peak_players,
                            header_image,
                            store_url,
                            collected_at
                        )
                        VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, now())
                        ON CONFLICT (snapshot_id, steam_appid) DO UPDATE
                        SET game_id = EXCLUDED.game_id,
                            rank = EXCLUDED.rank,
                            title = EXCLUDED.title,
                            current_players = EXCLUDED.current_players,
                            peak_players = EXCLUDED.peak_players,
                            header_image = EXCLUDED.header_image,
                            store_url = EXCLUDED.store_url
                        """,
                snapshotId,
                game.appid(),
                gameId,
                game.rank(),
                truncate(blankToNull(game.title()), 512),
                game.currentPlayers(),
                game.peakPlayers(),
                blankToNull(game.headerImage()),
                "https://store.steampowered.com/app/" + game.appid());
    }

    private Optional<Long> findGameIdForSteamApp(long appid) {
        return jdbcTemplate.query("""
                        SELECT egi.game_id
                        FROM external_game_ids egi
                        JOIN data_sources ds ON ds.id = egi.source_id
                        WHERE ds.code = 'steam'
                          AND egi.external_id = ?
                        LIMIT 1
                        """,
                (rs, rowNum) -> rs.getLong("game_id"),
                String.valueOf(appid)).stream().findFirst();
    }

    private boolean shouldQueueCandidate(long appid) {
        Long existingGameCount = jdbcTemplate.queryForObject("""
                        SELECT COUNT(*)
                        FROM external_game_ids egi
                        JOIN data_sources ds ON ds.id = egi.source_id
                        WHERE ds.code = 'steam'
                          AND egi.external_id = ?
                        """,
                Long.class,
                String.valueOf(appid));
        if (existingGameCount != null && existingGameCount > 0) {
            return false;
        }

        Long recentCandidateCount = jdbcTemplate.queryForObject("""
                        SELECT COUNT(*)
                        FROM ingestion_candidates
                        WHERE steam_appid = ?
                          AND (
                              status IN ('PENDING', 'PROCESSING', 'PROCESSED')
                              OR created_at > now() - INTERVAL '1 day'
                          )
                        """,
                Long.class,
                appid);
        return recentCandidateCount == null || recentCandidateCount == 0;
    }

    private void insertCandidate(long appid) {
        jdbcTemplate.update("""
                        INSERT INTO ingestion_candidates (steam_appid, status, source, priority)
                        VALUES (?, 'PENDING', 'steam_charts', 80)
                        """,
                appid);
    }

    private void insertCurrentPlayerSnapshot(long gameId, int playerCount) {
        jdbcTemplate.update("""
                        INSERT INTO current_player_snapshots (game_id, player_count, collected_at)
                        VALUES (?, ?, now())
                        """,
                gameId,
                playerCount);
    }

    private void saveRawPayload(long sourceId, SteamTopGamesResult result) {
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
                sourceId,
                RANKING_NAME,
                sha256(result.responseBody()),
                result.responseBody().getBytes(StandardCharsets.UTF_8).length,
                result.responseBody());
    }

    private void logApiRequest(long runId, long sourceId, String endpoint, Integer statusCode, String errorMessage, int durationMs) {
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
                "{\"ranking\":\"" + RANKING_NAME + "\"}",
                statusCode,
                truncate(errorMessage, 2000),
                durationMs);
    }

    private String listHash(List<SteamTopGame> games) {
        StringJoiner joiner = new StringJoiner("|");
        games.stream()
                .sorted(java.util.Comparator.comparingInt(SteamTopGame::rank))
                .forEach(game -> joiner.add(game.rank() + ":" + game.appid()));
        return sha256(joiner.toString());
    }

    private String sha256(String payload) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(payload.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is not available", exception);
        }
    }

    private String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private String truncate(String value, int maxLength) {
        if (value == null || value.length() <= maxLength) {
            return value;
        }
        return value.substring(0, maxLength);
    }

    public record SteamTopGamesCollection(
            long snapshotId,
            int entryCount,
            int queuedCount,
            int trackedCount,
            boolean unchanged,
            String message) {
    }
}
