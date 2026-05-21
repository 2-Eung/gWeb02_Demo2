package com.gamedata.platform.service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.StringJoiner;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;

@Service
public class RagDocumentService {

    private static final int CHUNK_SIZE = 1200;
    private static final int CHUNK_OVERLAP = 180;
    private static final Pattern SEARCH_TOKEN = Pattern.compile("[A-Za-z][A-Za-z0-9_]+|[0-9]+|[가-힣]{2,}");

    private final JdbcTemplate jdbcTemplate;

    public RagDocumentService(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public void generateForGame(long gameId) {
        Optional<RagGameSnapshot> snapshot = snapshot(gameId);
        if (snapshot.isEmpty()) {
            return;
        }

        RagGameSnapshot game = snapshot.get();
        replaceDocument(gameId, "game_profile", game.name() + " profile", gameProfile(game));
        replaceDocument(gameId, "market_metrics", game.name() + " market metrics", marketMetrics(game));
        replaceDocument(gameId, "developer_context", game.name() + " developer context", developerContext(game));
    }

    public List<RagSearchResult> search(String query, int limit) {
        String normalizedQuery = query == null ? "" : query.trim();
        if (normalizedQuery.isBlank()) {
            return jdbcTemplate.query("""
                            SELECT
                                rd.game_id,
                                rd.document_type,
                                rd.title,
                                rc.content,
                                rd.created_at,
                                0 AS rank_score
                            FROM rag_documents rd
                            JOIN rag_chunks rc ON rc.document_id = rd.id
                            ORDER BY rd.created_at DESC, rc.chunk_index ASC
                            LIMIT ?
                            """,
                    this::mapSearchResult,
                    limit);
        }

        try {
            List<RagSearchResult> fullTextResults = jdbcTemplate.query("""
                            SELECT
                                rd.game_id,
                                rd.document_type,
                                rd.title,
                                rc.content,
                                rd.created_at,
                                ts_rank_cd(
                                    to_tsvector('simple', rd.title || ' ' || rc.content),
                                    plainto_tsquery('simple', ?)
                                ) AS rank_score
                            FROM rag_documents rd
                            JOIN rag_chunks rc ON rc.document_id = rd.id
                            WHERE to_tsvector('simple', rd.title || ' ' || rc.content)
                                  @@ plainto_tsquery('simple', ?)
                               OR lower(rd.title || ' ' || rc.content) LIKE lower(concat('%', ?, '%'))
                            ORDER BY rank_score DESC, rd.created_at DESC
                            LIMIT ?
                            """,
                    this::mapSearchResult,
                    normalizedQuery,
                    normalizedQuery,
                    normalizedQuery,
                    limit);
            if (!fullTextResults.isEmpty()) {
                return fullTextResults;
            }
        } catch (DataAccessException exception) {
            // H2 and other non-PostgreSQL test databases do not provide PostgreSQL full-text functions.
        }

        return fallbackTokenSearch(normalizedQuery, limit);
    }

    private Optional<RagGameSnapshot> snapshot(long gameId) {
        return jdbcTemplate.query("""
                        SELECT
                            g.id,
                            g.canonical_title,
                            g.release_year,
                            g.is_free,
                            steam.external_id AS steam_appid,
                            igdb.external_id AS igdb_id,
                            COALESCE(short_desc.content, '') AS short_description,
                            COALESCE(about_desc.content, '') AS about_description,
                            COALESCE(igdb_desc.content, '') AS igdb_summary,
                            COALESCE(genres.items, '') AS genres,
                            COALESCE(tags.items, '') AS tags,
                            COALESCE(platforms.items, '') AS platforms,
                            COALESCE(developers.items, '') AS developers,
                            COALESCE(publishers.items, '') AS publishers,
                            COALESCE(engines.items, '') AS engines,
                            COALESCE(languages.items, '') AS languages,
                            COALESCE(metrics.popularity_score, 0) AS popularity_score,
                            COALESCE(metrics.satisfaction_score, 0) AS satisfaction_score,
                            COALESCE(players.player_count, 0) AS current_players,
                            COALESCE(reviews.total_reviews, 0) AS total_reviews,
                            COALESCE(reviews.positive_ratio, 0) AS positive_ratio,
                            COALESCE(price.currency, '') AS currency,
                            COALESCE(price.final_price_minor, 0) AS final_price_minor,
                            COALESCE(price.discount_percent, 0) AS discount_percent,
                            COALESCE(similar_titles.items, '') AS similar_games
                        FROM games g
                        LEFT JOIN data_sources steam_source ON steam_source.code = 'steam'
                        LEFT JOIN external_game_ids steam ON steam.game_id = g.id AND steam.source_id = steam_source.id
                        LEFT JOIN data_sources igdb_source ON igdb_source.code = 'igdb'
                        LEFT JOIN external_game_ids igdb ON igdb.game_id = g.id AND igdb.source_id = igdb_source.id
                        LEFT JOIN LATERAL (
                            SELECT gd.content
                            FROM game_descriptions gd
                            WHERE gd.game_id = g.id AND gd.description_type = 'short'
                            ORDER BY gd.updated_at DESC
                            LIMIT 1
                        ) short_desc ON true
                        LEFT JOIN LATERAL (
                            SELECT gd.content
                            FROM game_descriptions gd
                            WHERE gd.game_id = g.id AND gd.description_type IN ('about', 'detailed')
                            ORDER BY gd.updated_at DESC
                            LIMIT 1
                        ) about_desc ON true
                        LEFT JOIN LATERAL (
                            SELECT gd.content
                            FROM game_descriptions gd
                            WHERE gd.game_id = g.id AND gd.description_type = 'igdb_summary'
                            ORDER BY gd.updated_at DESC
                            LIMIT 1
                        ) igdb_desc ON true
                        LEFT JOIN LATERAL (
                            SELECT string_agg(ge.display_name, ', ' ORDER BY ge.display_name) AS items
                            FROM game_genres gg
                            JOIN genres ge ON ge.id = gg.genre_id
                            WHERE gg.game_id = g.id
                        ) genres ON true
                        LEFT JOIN LATERAL (
                            SELECT string_agg(t.display_name, ', ' ORDER BY t.display_name) AS items
                            FROM game_tags gt
                            JOIN tags t ON t.id = gt.tag_id
                            WHERE gt.game_id = g.id
                        ) tags ON true
                        LEFT JOIN LATERAL (
                            SELECT string_agg(p.display_name, ', ' ORDER BY p.display_name) AS items
                            FROM game_platforms gp
                            JOIN platforms p ON p.id = gp.platform_id
                            WHERE gp.game_id = g.id
                        ) platforms ON true
                        LEFT JOIN LATERAL (
                            SELECT string_agg(c.display_name, ', ' ORDER BY c.display_name) AS items
                            FROM game_companies gc
                            JOIN companies c ON c.id = gc.company_id
                            WHERE gc.game_id = g.id AND gc.role = 'developer'
                        ) developers ON true
                        LEFT JOIN LATERAL (
                            SELECT string_agg(c.display_name, ', ' ORDER BY c.display_name) AS items
                            FROM game_companies gc
                            JOIN companies c ON c.id = gc.company_id
                            WHERE gc.game_id = g.id AND gc.role = 'publisher'
                        ) publishers ON true
                        LEFT JOIN LATERAL (
                            SELECT string_agg(e.display_name, ', ' ORDER BY e.display_name) AS items
                            FROM game_engines ge
                            JOIN engines e ON e.id = ge.engine_id
                            WHERE ge.game_id = g.id
                        ) engines ON true
                        LEFT JOIN LATERAL (
                            SELECT string_agg(l.display_name, ', ' ORDER BY l.display_name) AS items
                            FROM game_languages gl
                            JOIN languages l ON l.id = gl.language_id
                            WHERE gl.game_id = g.id
                        ) languages ON true
                        LEFT JOIN LATERAL (
                            SELECT
                                MAX(CASE WHEN dm.metric_name = 'popularity_score' THEN dm.metric_value END) AS popularity_score,
                                MAX(CASE WHEN dm.metric_name = 'satisfaction_score' THEN dm.metric_value END) AS satisfaction_score
                            FROM (
                                SELECT DISTINCT ON (metric_name) metric_name, metric_value
                                FROM derived_metrics
                                WHERE game_id = g.id AND metric_name IN ('popularity_score', 'satisfaction_score')
                                ORDER BY metric_name, calculated_at DESC
                            ) dm
                        ) metrics ON true
                        LEFT JOIN LATERAL (
                            SELECT cps.player_count
                            FROM current_player_snapshots cps
                            WHERE cps.game_id = g.id
                            ORDER BY cps.collected_at DESC
                            LIMIT 1
                        ) players ON true
                        LEFT JOIN LATERAL (
                            SELECT rs.total_reviews, rs.positive_ratio
                            FROM review_snapshots rs
                            WHERE rs.game_id = g.id
                            ORDER BY rs.collected_at DESC
                            LIMIT 1
                        ) reviews ON true
                        LEFT JOIN LATERAL (
                            SELECT ps.currency, ps.final_price_minor, ps.discount_percent
                            FROM price_snapshots ps
                            WHERE ps.game_id = g.id
                            ORDER BY ps.collected_at DESC
                            LIMIT 1
                        ) price ON true
                        LEFT JOIN LATERAL (
                            SELECT string_agg(target.canonical_title, ', ' ORDER BY target.canonical_title) AS items
                            FROM game_relations gr
                            JOIN games target ON target.id = gr.target_game_id
                            WHERE gr.source_game_id = g.id AND gr.relation_type = 'SIMILAR_TO'
                        ) similar_titles ON true
                        WHERE g.id = ?
                        """,
                (rs, rowNum) -> new RagGameSnapshot(
                        rs.getLong("id"),
                        rs.getString("canonical_title"),
                        rs.getInt("release_year"),
                        rs.getBoolean("is_free"),
                        rs.getString("steam_appid"),
                        rs.getString("igdb_id"),
                        rs.getString("short_description"),
                        rs.getString("about_description"),
                        rs.getString("igdb_summary"),
                        rs.getString("genres"),
                        rs.getString("tags"),
                        rs.getString("platforms"),
                        rs.getString("developers"),
                        rs.getString("publishers"),
                        rs.getString("engines"),
                        rs.getString("languages"),
                        rs.getDouble("popularity_score"),
                        rs.getDouble("satisfaction_score"),
                        rs.getInt("current_players"),
                        rs.getInt("total_reviews"),
                        rs.getDouble("positive_ratio"),
                        rs.getString("currency"),
                        rs.getInt("final_price_minor"),
                        rs.getInt("discount_percent"),
                        rs.getString("similar_games")),
                gameId).stream().findFirst();
    }

    private String gameProfile(RagGameSnapshot game) {
        return joinSections(
                "문서 유형: game_profile",
                "게임: " + game.name(),
                "Steam appid: " + safe(game.steamAppid()),
                "IGDB id: " + safe(game.igdbId()),
                "출시연도: " + game.releaseYear(),
                "무료 여부: " + game.free(),
                "장르: " + safe(game.genres()),
                "플랫폼: " + safe(game.platforms()),
                "언어: " + safe(game.languages()),
                "Steam 설명: " + safe(game.shortDescription()),
                "상세 설명: " + safe(game.aboutDescription()),
                "IGDB 요약: " + safe(game.igdbSummary()));
    }

    private String marketMetrics(RagGameSnapshot game) {
        return joinSections(
                "문서 유형: market_metrics",
                "게임: " + game.name(),
                "인기도 점수: " + String.format(java.util.Locale.ROOT, "%.3f", game.popularityScore()),
                "만족도 점수: " + String.format(java.util.Locale.ROOT, "%.3f", game.satisfactionScore()),
                "현재 플레이어 수: " + game.currentPlayers(),
                "총 리뷰 수: " + game.totalReviews(),
                "긍정 리뷰 비율: " + String.format(java.util.Locale.ROOT, "%.3f", game.positiveRatio()),
                "가격: " + game.finalPriceMinor() + " " + safe(game.currency()),
                "할인율: " + game.discountPercent() + "%",
                "해석: 인기도는 현재 플레이어 수와 리뷰 규모를 조합하고, 만족도는 리뷰 비율, 리뷰 수 신뢰도, IGDB rating을 함께 반영합니다.");
    }

    private String developerContext(RagGameSnapshot game) {
        return joinSections(
                "문서 유형: developer_context",
                "게임: " + game.name(),
                "개발사: " + safe(game.developers()),
                "퍼블리셔: " + safe(game.publishers()),
                "엔진: " + safe(game.engines()),
                "장르: " + safe(game.genres()),
                "태그: " + safe(game.tags()),
                "유사 게임: " + safe(game.similarGames()),
                "개발자 관점 메모: 장르, 태그, 엔진, 플랫폼, 유사 게임 관계는 경쟁작 분석과 레퍼런스 탐색에 사용됩니다.");
    }

    private void replaceDocument(long gameId, String documentType, String title, String content) {
        if (content.isBlank()) {
            return;
        }

        jdbcTemplate.update("""
                        DELETE FROM rag_documents
                        WHERE game_id = ? AND document_type = ?
                        """,
                gameId,
                documentType);

        long documentId = jdbcTemplate.queryForObject("""
                        INSERT INTO rag_documents (game_id, document_type, language_code, title, content, source_hash, created_at)
                        VALUES (?, ?, 'ko', ?, ?, ?, now())
                        RETURNING id
                        """,
                Long.class,
                gameId,
                documentType,
                title,
                content,
                sha256(content));

        List<String> chunks = chunks(content);
        for (int index = 0; index < chunks.size(); index++) {
            String chunk = chunks.get(index);
            jdbcTemplate.update("""
                            INSERT INTO rag_chunks (document_id, chunk_index, content, token_count)
                            VALUES (?, ?, ?, ?)
                            """,
                    documentId,
                    index,
                    chunk,
                    estimateTokens(chunk));
        }
    }

    private List<String> chunks(String content) {
        String normalized = content.replaceAll("\\s+\\n", "\n").trim();
        if (normalized.length() <= CHUNK_SIZE) {
            return List.of(normalized);
        }

        List<String> chunks = new ArrayList<>();
        int start = 0;
        while (start < normalized.length()) {
            int end = Math.min(normalized.length(), start + CHUNK_SIZE);
            if (end < normalized.length()) {
                int paragraphBreak = normalized.lastIndexOf("\n", end);
                if (paragraphBreak > start + 300) {
                    end = paragraphBreak;
                }
            }
            chunks.add(normalized.substring(start, end).trim());
            if (end >= normalized.length()) {
                break;
            }
            start = Math.max(0, end - CHUNK_OVERLAP);
        }
        return chunks;
    }

    private RagSearchResult mapSearchResult(java.sql.ResultSet rs, int rowNum) throws java.sql.SQLException {
        return new RagSearchResult(
                rs.getLong("game_id"),
                rs.getString("document_type"),
                rs.getString("title"),
                rs.getString("content"),
                rs.getTimestamp("created_at").toInstant(),
                rs.getDouble("rank_score"));
    }

    private List<RagSearchResult> fallbackTokenSearch(String query, int limit) {
        List<String> tokens = searchTokens(query);
        if (tokens.isEmpty()) {
            return List.of();
        }

        Map<String, RagSearchResult> results = new LinkedHashMap<>();
        for (String token : tokens) {
            List<RagSearchResult> tokenResults = jdbcTemplate.query("""
                            SELECT
                                rd.game_id,
                                rd.document_type,
                                rd.title,
                                rc.content,
                                rd.created_at,
                                CASE
                                    WHEN lower(rd.title) LIKE lower(concat('%', ?, '%')) THEN 2
                                    ELSE 1
                                END AS rank_score
                            FROM rag_documents rd
                            JOIN rag_chunks rc ON rc.document_id = rd.id
                            WHERE lower(rd.title || ' ' || rc.content) LIKE lower(concat('%', ?, '%'))
                            ORDER BY rank_score DESC, rd.created_at DESC, rc.chunk_index ASC
                            LIMIT ?
                            """,
                    this::mapSearchResult,
                    token,
                    token,
                    limit);

            for (RagSearchResult result : tokenResults) {
                String key = result.gameId() + ":" + result.documentType() + ":" + result.content().hashCode();
                results.putIfAbsent(key, result);
                if (results.size() >= limit) {
                    return List.copyOf(results.values());
                }
            }
        }
        return List.copyOf(results.values());
    }

    private List<String> searchTokens(String query) {
        List<String> tokens = new ArrayList<>();
        Matcher matcher = SEARCH_TOKEN.matcher(query);
        while (matcher.find()) {
            String token = matcher.group();
            if (!tokens.contains(token)) {
                tokens.add(token);
            }
        }
        addTitleAliases(query, tokens);
        return tokens;
    }

    private void addTitleAliases(String query, List<String> tokens) {
        String compact = query == null
                ? ""
                : query.toLowerCase(java.util.Locale.ROOT).replaceAll("\\s+", "");

        if (compact.contains("엘든링") || compact.contains("eldenring")) {
            addToken(tokens, "ELDEN");
            addToken(tokens, "RING");
            addToken(tokens, "Elden Ring");
        }
        if (compact.contains("도타2") || compact.contains("dota2")) {
            addToken(tokens, "Dota");
            addToken(tokens, "Dota 2");
        }
        if (compact.contains("카운터스트라이크") || compact.contains("카스2") || compact.contains("counterstrike2")) {
            addToken(tokens, "Counter-Strike");
            addToken(tokens, "Counter-Strike 2");
        }
    }

    private void addToken(List<String> tokens, String token) {
        if (!tokens.contains(token)) {
            tokens.add(token);
        }
    }

    private String joinSections(String... sections) {
        StringJoiner joiner = new StringJoiner("\n\n");
        for (String section : sections) {
            if (section != null && !section.isBlank()) {
                joiner.add(section);
            }
        }
        return joiner.toString();
    }

    private String safe(String value) {
        return value == null || value.isBlank() ? "데이터 없음" : value;
    }

    private int estimateTokens(String value) {
        if (value == null || value.isBlank()) {
            return 0;
        }
        return Math.max(1, value.split("\\s+").length);
    }

    private String sha256(String payload) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(payload.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is not available", exception);
        }
    }

    public record RagSearchResult(
            long gameId,
            String documentType,
            String title,
            String content,
            java.time.Instant createdAt,
            double rankScore) {
    }

    private record RagGameSnapshot(
            long gameId,
            String name,
            int releaseYear,
            boolean free,
            String steamAppid,
            String igdbId,
            String shortDescription,
            String aboutDescription,
            String igdbSummary,
            String genres,
            String tags,
            String platforms,
            String developers,
            String publishers,
            String engines,
            String languages,
            double popularityScore,
            double satisfactionScore,
            int currentPlayers,
            int totalReviews,
            double positiveRatio,
            String currency,
            int finalPriceMinor,
            int discountPercent,
            String similarGames) {
    }
}
