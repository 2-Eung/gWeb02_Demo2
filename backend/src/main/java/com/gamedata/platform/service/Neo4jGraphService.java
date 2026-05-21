package com.gamedata.platform.service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import com.gamedata.platform.service.DemoDataService.GameRelations;
import com.gamedata.platform.service.DemoDataService.RelationEdge;
import com.gamedata.platform.service.DemoDataService.RelationNode;

import org.neo4j.driver.AuthTokens;
import org.neo4j.driver.Driver;
import org.neo4j.driver.GraphDatabase;
import org.neo4j.driver.SessionConfig;
import org.neo4j.driver.exceptions.Neo4jException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

@Service
public class Neo4jGraphService {

    private final JdbcTemplate jdbcTemplate;
    private final String neo4jUri;
    private final String neo4jUser;
    private final String neo4jPassword;
    private final String neo4jDatabase;

    public Neo4jGraphService(
            JdbcTemplate jdbcTemplate,
            @Value("${spring.neo4j.uri}") String neo4jUri,
            @Value("${spring.neo4j.authentication.username}") String neo4jUser,
            @Value("${spring.neo4j.authentication.password}") String neo4jPassword,
            @Value("${NEO4J_DATABASE:neo4j}") String neo4jDatabase) {
        this.jdbcTemplate = jdbcTemplate;
        this.neo4jUri = neo4jUri;
        this.neo4jUser = neo4jUser;
        this.neo4jPassword = neo4jPassword;
        this.neo4jDatabase = neo4jDatabase;
    }

    public void syncGame(long gameId) {
        Optional<Map<String, Object>> game = gameForSync(gameId);
        if (game.isEmpty()) {
            return;
        }

        try (Driver driver = GraphDatabase.driver(neo4jUri, AuthTokens.basic(neo4jUser, neo4jPassword));
             var session = driver.session(sessionConfig())) {
            session.executeWrite(tx -> {
                tx.run("""
                                MERGE (g:Game {id: $id})
                                SET g.name = $name,
                                    g.steamAppid = $steamAppid,
                                    g.igdbId = $igdbId,
                                    g.releaseYear = $releaseYear,
                                    g.isFree = $isFree,
                                    g.popularityScore = $popularityScore,
                                    g.satisfactionScore = $satisfactionScore
                                """,
                        game.get());

                syncNamedRelations(tx, gameId, "Genre", "HAS_GENRE", genres(gameId));
                syncNamedRelations(tx, gameId, "Tag", "HAS_TAG", tags(gameId));
                syncNamedRelations(tx, gameId, "Platform", "RELEASED_ON", platforms(gameId));
                syncNamedRelations(tx, gameId, "Engine", "USES_ENGINE", engines(gameId));
                syncCompanies(tx, gameId, companies(gameId));
                syncSimilarGames(tx, gameId, similarGames(gameId));
                return null;
            });
        } catch (Neo4jException | IllegalArgumentException exception) {
            // Graph sync is best-effort during ingestion; health endpoint exposes connectivity.
        }
    }

    public Optional<GameRelations> relations(long gameId) {
        try (Driver driver = GraphDatabase.driver(neo4jUri, AuthTokens.basic(neo4jUser, neo4jPassword));
             var session = driver.session(sessionConfig())) {
            List<RelationNode> nodes = new ArrayList<>();
            List<RelationEdge> edges = new ArrayList<>();
            Map<String, RelationNode> uniqueNodes = new LinkedHashMap<>();

            session.executeRead(tx -> {
                var result = tx.run("""
                        MATCH (g:Game {id: $gameId})
                        OPTIONAL MATCH (g)-[r]->(n)
                        RETURN g, collect({rel: type(r), node: n}) AS relations
                        """, Map.of("gameId", gameId));
                if (!result.hasNext()) {
                    return null;
                }

                var record = result.next();
                var gameNode = record.get("g").asNode();
                putNode(uniqueNodes, new RelationNode(
                        "game-" + gameNode.get("id").asLong(),
                        gameNode.get("name").asString("Game " + gameId),
                        "Game"));

                for (var value : record.get("relations").values()) {
                    if (value.get("node").isNull() || value.get("rel").isNull()) {
                        continue;
                    }

                    var target = value.get("node").asNode();
                    String rel = value.get("rel").asString();
                    String type = target.labels().iterator().next();
                    String nodeId = type.toLowerCase() + "-" + nodePropertyId(target);
                    putNode(uniqueNodes, new RelationNode(nodeId, target.get("name").asString(), type));
                    edges.add(new RelationEdge("game-" + gameId, nodeId, rel));
                }
                return null;
            });

            nodes.addAll(uniqueNodes.values());
            return nodes.isEmpty() ? Optional.empty() : Optional.of(new GameRelations(nodes, edges));
        } catch (Neo4jException | IllegalArgumentException exception) {
            return Optional.empty();
        }
    }

    private void syncNamedRelations(org.neo4j.driver.TransactionContext tx, long gameId, String label, String relation, List<Map<String, Object>> items) {
        String cypher = switch (label + ":" + relation) {
            case "Genre:HAS_GENRE" -> """
                    MATCH (g:Game {id: $gameId})
                    UNWIND $items AS item
                    MERGE (n:Genre {id: item.id})
                    SET n.name = item.name
                    MERGE (g)-[:HAS_GENRE]->(n)
                    """;
            case "Tag:HAS_TAG" -> """
                    MATCH (g:Game {id: $gameId})
                    UNWIND $items AS item
                    MERGE (n:Tag {id: item.id})
                    SET n.name = item.name
                    MERGE (g)-[:HAS_TAG]->(n)
                    """;
            case "Platform:RELEASED_ON" -> """
                    MATCH (g:Game {id: $gameId})
                    UNWIND $items AS item
                    MERGE (n:Platform {id: item.id})
                    SET n.name = item.name
                    MERGE (g)-[:RELEASED_ON]->(n)
                    """;
            case "Engine:USES_ENGINE" -> """
                    MATCH (g:Game {id: $gameId})
                    UNWIND $items AS item
                    MERGE (n:Engine {id: item.id})
                    SET n.name = item.name
                    MERGE (g)-[:USES_ENGINE]->(n)
                    """;
            default -> throw new IllegalArgumentException("Unsupported graph relation: " + label + ":" + relation);
        };
        tx.run(cypher, Map.of("gameId", gameId, "items", items));
    }

    private void syncCompanies(org.neo4j.driver.TransactionContext tx, long gameId, List<Map<String, Object>> companies) {
        tx.run("""
                        MATCH (g:Game {id: $gameId})
                        UNWIND $companies AS company
                        MERGE (c:Company {id: company.id})
                        SET c.name = company.name
                        FOREACH (_ IN CASE WHEN company.role = 'developer' THEN [1] ELSE [] END |
                            MERGE (g)-[:DEVELOPED_BY]->(c)
                        )
                        FOREACH (_ IN CASE WHEN company.role = 'publisher' THEN [1] ELSE [] END |
                            MERGE (g)-[:PUBLISHED_BY]->(c)
                        )
                        """,
                Map.of("gameId", gameId, "companies", companies));
    }

    private void syncSimilarGames(org.neo4j.driver.TransactionContext tx, long gameId, List<Map<String, Object>> similarGames) {
        tx.run("""
                        MATCH (g:Game {id: $gameId})
                        UNWIND $similarGames AS similar
                        MERGE (s:Game {id: similar.id})
                        SET s.name = similar.name,
                            s.igdbId = similar.igdbId
                        MERGE (g)-[:SIMILAR_TO]->(s)
                        """,
                Map.of("gameId", gameId, "similarGames", similarGames));
    }

    private Optional<Map<String, Object>> gameForSync(long gameId) {
        return jdbcTemplate.query("""
                        SELECT
                            g.id,
                            g.canonical_title,
                            g.release_year,
                            g.is_free,
                            steam.external_id::bigint AS steam_appid,
                            igdb.external_id::bigint AS igdb_id,
                            COALESCE(pop.metric_value, 0) AS popularity_score,
                            COALESCE(sat.metric_value, 0) AS satisfaction_score
                        FROM games g
                        LEFT JOIN data_sources steam_source ON steam_source.code = 'steam'
                        LEFT JOIN external_game_ids steam ON steam.game_id = g.id AND steam.source_id = steam_source.id
                        LEFT JOIN data_sources igdb_source ON igdb_source.code = 'igdb'
                        LEFT JOIN external_game_ids igdb ON igdb.game_id = g.id AND igdb.source_id = igdb_source.id
                        LEFT JOIN LATERAL (
                            SELECT dm.metric_value
                            FROM derived_metrics dm
                            WHERE dm.game_id = g.id AND dm.metric_name = 'popularity_score'
                            ORDER BY dm.calculated_at DESC
                            LIMIT 1
                        ) pop ON true
                        LEFT JOIN LATERAL (
                            SELECT dm.metric_value
                            FROM derived_metrics dm
                            WHERE dm.game_id = g.id AND dm.metric_name = 'satisfaction_score'
                            ORDER BY dm.calculated_at DESC
                            LIMIT 1
                        ) sat ON true
                        WHERE g.id = ?
                        """,
                (rs, rowNum) -> {
                    Map<String, Object> values = new LinkedHashMap<>();
                    values.put("id", rs.getLong("id"));
                    values.put("name", rs.getString("canonical_title"));
                    values.put("steamAppid", nullableLong(rs, "steam_appid"));
                    values.put("igdbId", nullableLong(rs, "igdb_id"));
                    values.put("releaseYear", nullableInteger(rs, "release_year"));
                    values.put("isFree", rs.getBoolean("is_free"));
                    values.put("popularityScore", rs.getDouble("popularity_score"));
                    values.put("satisfactionScore", rs.getDouble("satisfaction_score"));
                    return values;
                },
                gameId).stream().findFirst();
    }

    private List<Map<String, Object>> genres(long gameId) {
        return namedItems("""
                SELECT ge.id, ge.display_name AS name
                FROM game_genres gg
                JOIN genres ge ON ge.id = gg.genre_id
                WHERE gg.game_id = ?
                """, gameId);
    }

    private List<Map<String, Object>> tags(long gameId) {
        return namedItems("""
                SELECT t.id, t.display_name AS name
                FROM game_tags gt
                JOIN tags t ON t.id = gt.tag_id
                WHERE gt.game_id = ?
                """, gameId);
    }

    private List<Map<String, Object>> platforms(long gameId) {
        return namedItems("""
                SELECT p.id, p.display_name AS name
                FROM game_platforms gp
                JOIN platforms p ON p.id = gp.platform_id
                WHERE gp.game_id = ?
                """, gameId);
    }

    private List<Map<String, Object>> engines(long gameId) {
        return namedItems("""
                SELECT e.id, e.display_name AS name
                FROM game_engines ge
                JOIN engines e ON e.id = ge.engine_id
                WHERE ge.game_id = ?
                """, gameId);
    }

    private List<Map<String, Object>> companies(long gameId) {
        return jdbcTemplate.query("""
                        SELECT c.id, c.display_name AS name, gc.role
                        FROM game_companies gc
                        JOIN companies c ON c.id = gc.company_id
                        WHERE gc.game_id = ?
                        """,
                (rs, rowNum) -> Map.of(
                        "id", String.valueOf(rs.getLong("id")),
                        "name", rs.getString("name"),
                        "role", rs.getString("role")),
                gameId);
    }

    private List<Map<String, Object>> similarGames(long gameId) {
        return jdbcTemplate.query("""
                        SELECT target.id, target.canonical_title AS name, igdb.external_id AS igdb_id
                        FROM game_relations gr
                        JOIN games target ON target.id = gr.target_game_id
                        LEFT JOIN data_sources igdb_source ON igdb_source.code = 'igdb'
                        LEFT JOIN external_game_ids igdb ON igdb.game_id = target.id AND igdb.source_id = igdb_source.id
                        WHERE gr.source_game_id = ? AND gr.relation_type = 'SIMILAR_TO'
                        """,
                (rs, rowNum) -> Map.of(
                        "id", rs.getLong("id"),
                        "name", rs.getString("name"),
                        "igdbId", rs.getString("igdb_id") == null ? "" : rs.getString("igdb_id")),
                gameId);
    }

    private List<Map<String, Object>> namedItems(String sql, long gameId) {
        return jdbcTemplate.query(sql,
                (rs, rowNum) -> Map.of(
                        "id", String.valueOf(rs.getLong("id")),
                        "name", rs.getString("name")),
                gameId);
    }

    private SessionConfig sessionConfig() {
        if (neo4jDatabase == null || neo4jDatabase.isBlank()) {
            return SessionConfig.defaultConfig();
        }
        return SessionConfig.forDatabase(neo4jDatabase);
    }

    private void putNode(Map<String, RelationNode> nodes, RelationNode node) {
        nodes.putIfAbsent(node.id(), node);
    }

    private String nodePropertyId(org.neo4j.driver.types.Node node) {
        var value = node.get("id");
        if (value.isNull()) {
            return String.valueOf(node.id());
        }
        if (value.hasType(org.neo4j.driver.types.TypeSystem.getDefault().INTEGER())) {
            return String.valueOf(value.asLong());
        }
        return value.asString();
    }

    private Long nullableLong(java.sql.ResultSet rs, String column) throws java.sql.SQLException {
        long value = rs.getLong(column);
        return rs.wasNull() ? null : value;
    }

    private Integer nullableInteger(java.sql.ResultSet rs, String column) throws java.sql.SQLException {
        int value = rs.getInt(column);
        return rs.wasNull() ? null : value;
    }
}
