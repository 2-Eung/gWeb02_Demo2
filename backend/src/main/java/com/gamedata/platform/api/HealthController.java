package com.gamedata.platform.api;

import java.sql.Connection;
import java.sql.SQLException;
import java.time.Instant;
import java.util.Map;

import javax.sql.DataSource;

import org.neo4j.driver.AuthTokens;
import org.neo4j.driver.GraphDatabase;
import org.neo4j.driver.exceptions.Neo4jException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api")
public class HealthController {

    private final DataSource dataSource;
    private final String neo4jUri;
    private final String neo4jUser;
    private final String neo4jPassword;

    public HealthController(
            DataSource dataSource,
            @Value("${spring.neo4j.uri}") String neo4jUri,
            @Value("${spring.neo4j.authentication.username}") String neo4jUser,
            @Value("${spring.neo4j.authentication.password}") String neo4jPassword) {
        this.dataSource = dataSource;
        this.neo4jUri = neo4jUri;
        this.neo4jUser = neo4jUser;
        this.neo4jPassword = neo4jPassword;
    }

    @GetMapping("/health")
    public Map<String, Object> health() {
        return Map.of(
                "status", "UP",
                "service", "game-data-platform",
                "time", Instant.now());
    }

    @GetMapping("/health/dependencies")
    public Map<String, Object> dependencies() {
        DependencyStatus postgres = checkPostgres();
        DependencyStatus neo4j = checkNeo4j();

        String status = postgres.up() && neo4j.up() ? "UP" : "DEGRADED";
        return Map.of(
                "status", status,
                "time", Instant.now(),
                "postgres", postgres,
                "neo4j", neo4j);
    }

    private DependencyStatus checkPostgres() {
        try (Connection connection = dataSource.getConnection()) {
            return new DependencyStatus(true, connection.getMetaData().getURL(), "connected");
        } catch (SQLException exception) {
            return new DependencyStatus(false, "datasource", exception.getMessage());
        }
    }

    private DependencyStatus checkNeo4j() {
        try (var driver = GraphDatabase.driver(neo4jUri, AuthTokens.basic(neo4jUser, neo4jPassword))) {
            driver.verifyConnectivity();
            return new DependencyStatus(true, neo4jUri, "connected");
        } catch (Neo4jException | IllegalArgumentException exception) {
            return new DependencyStatus(false, neo4jUri, exception.getMessage());
        }
    }

    public record DependencyStatus(boolean up, String target, String message) {
    }
}
