package com.gamedata.platform.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import java.util.Optional;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

class DemoDataServiceAdminTest {

    private JdbcTemplate jdbcTemplate;
    private DemoDataService service;
    private Neo4jGraphService neo4jGraphService;
    private DerivedMetricService derivedMetricService;

    @BeforeEach
    void setUp() {
        DriverManagerDataSource dataSource = new DriverManagerDataSource(
                "jdbc:h2:mem:demo_admin_test;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
                "sa",
                "");
        jdbcTemplate = new JdbcTemplate(dataSource);
        jdbcTemplate.execute("DROP ALL OBJECTS");
        createSchema();

        neo4jGraphService = mock(Neo4jGraphService.class);
        derivedMetricService = mock(DerivedMetricService.class);
        service = new DemoDataService(
                jdbcTemplate,
                mock(SteamAppDetailsIngestionService.class),
                mock(SteamTopGamesIngestionService.class),
                neo4jGraphService,
                mock(RagAnswerService.class),
                derivedMetricService);
    }

    @Test
    void retryCandidateResetsFailureState() {
        jdbcTemplate.update("""
                        INSERT INTO ingestion_candidates (id, steam_appid, status, source, error_message, processed_at)
                        VALUES (1, 570, 'FAILED', 'test', 'boom', CURRENT_TIMESTAMP)
                        """);

        Optional<DemoDataService.IngestionCandidate> retried = service.retryCandidate(1);

        assertThat(retried).isPresent();
        assertThat(retried.get().status()).isEqualTo("PENDING");
        assertThat(retried.get().errorMessage()).isNull();
        assertThat(retried.get().processedAt()).isNull();
    }

    @Test
    void retryCandidateReturnsEmptyForMissingCandidate() {
        assertThat(service.retryCandidate(999)).isEmpty();
    }

    @Test
    void addCandidatesReusesActiveCandidateForSameAppid() {
        jdbcTemplate.update("""
                        INSERT INTO ingestion_candidates (id, steam_appid, status, source)
                        VALUES (1, 570, 'PENDING', 'manual')
                        """);

        List<DemoDataService.IngestionCandidate> candidates = service.addCandidates(
                new DemoDataService.AddCandidatesRequest(List.of(570L, 570L), "manual"));

        assertThat(candidates).hasSize(1);
        assertThat(candidates.get(0).id()).isEqualTo(1);
        assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM ingestion_candidates", Long.class)).isEqualTo(1L);
    }

    @Test
    void ragPipelineStatusCountsDocumentsChunksAndMissingEmbeddings() {
        jdbcTemplate.update("INSERT INTO games (id, canonical_title) VALUES (5, 'Dota 2')");
        jdbcTemplate.update("""
                        INSERT INTO rag_documents (id, game_id, document_type, title, content)
                        VALUES (10, 5, 'market_metrics', 'Dota 2 metrics', 'content')
                        """);
        jdbcTemplate.update("""
                        INSERT INTO rag_chunks (id, document_id, chunk_index, content)
                        VALUES (20, 10, 0, 'chunk 1'), (21, 10, 1, 'chunk 2')
                        """);
        jdbcTemplate.update("""
                        INSERT INTO embeddings (id, chunk_id, model_name, embedding)
                        VALUES (30, 20, 'bge-m3', ARRAY[0.1, 0.2])
                        """);

        DemoDataService.RagPipelineStatus status = service.ragPipelineStatus();

        assertThat(status.gameCount()).isEqualTo(1);
        assertThat(status.gamesWithDocuments()).isEqualTo(1);
        assertThat(status.documentCount()).isEqualTo(1);
        assertThat(status.chunkCount()).isEqualTo(2);
        assertThat(status.embeddingCount()).isEqualTo(1);
        assertThat(status.missingEmbeddingCount()).isEqualTo(1);
        assertThat(status.models()).hasSize(1);
        assertThat(status.models().get(0).modelName()).isEqualTo("bge-m3");
    }

    @Test
    void apiRequestLogsAreReturnedNewestFirst() {
        jdbcTemplate.update("""
                        INSERT INTO data_sources (id, code, display_name, source_type)
                        VALUES (1, 'steam', 'Steam', 'store_api')
                        """);
        jdbcTemplate.update("""
                        INSERT INTO api_request_logs (id, source_id, endpoint, status_code, error_message, duration_ms, requested_at)
                        VALUES
                          (1, 1, 'old', 500, 'failed', 10, TIMESTAMP '2026-01-01 00:00:00'),
                          (2, 1, 'new', 200, NULL, 20, TIMESTAMP '2026-01-02 00:00:00')
                        """);

        var logs = service.apiRequestLogs();

        assertThat(logs).hasSize(2);
        assertThat(logs.get(0).endpoint()).isEqualTo("new");
        assertThat(logs.get(1).errorMessage()).isEqualTo("failed");
    }

    @Test
    void manualMatchCreatesExternalGameIdWithoutDuplicateInsert() {
        jdbcTemplate.update("INSERT INTO games (id, canonical_title) VALUES (5, 'Dota 2')");

        DemoDataService.ManualMatchRequest request = new DemoDataService.ManualMatchRequest(
                5,
                "igdb",
                "119133",
                "https://www.igdb.com/games/dota-2",
                "abc");

        Optional<DemoDataService.ExternalGameIdMatch> created = service.manualMatch(request);
        Optional<DemoDataService.ExternalGameIdMatch> updated = service.manualMatch(new DemoDataService.ManualMatchRequest(
                5,
                "IGDB",
                "119133",
                "https://www.igdb.com/games/dota-2-updated",
                "def"));

        assertThat(created).isPresent();
        assertThat(updated).isPresent();
        assertThat(updated.get().source()).isEqualTo("igdb");
        assertThat(updated.get().externalId()).isEqualTo("119133");
        assertThat(updated.get().url()).endsWith("updated");
        assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM external_game_ids", Long.class)).isEqualTo(1L);
    }

    @Test
    void adminOperationsTriggerMetricsAndGraphSync() {
        jdbcTemplate.update("INSERT INTO games (id, canonical_title) VALUES (5, 'Dota 2')");

        assertThat(service.recalculateMetrics(5).success()).isTrue();
        assertThat(service.syncGraph(5).success()).isTrue();

        verify(derivedMetricService).recalculateGameMetrics(5);
        verify(neo4jGraphService).syncGame(5);
    }

    private void createSchema() {
        jdbcTemplate.execute("""
                CREATE TABLE games (
                    id BIGINT PRIMARY KEY,
                    canonical_title VARCHAR(512),
                    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
                )
                """);
        jdbcTemplate.execute("""
                CREATE TABLE ingestion_candidates (
                    id BIGINT GENERATED BY DEFAULT AS IDENTITY PRIMARY KEY,
                    steam_appid BIGINT NOT NULL,
                    status VARCHAR(32) NOT NULL,
                    source VARCHAR(64) NOT NULL,
                    priority INTEGER DEFAULT 100,
                    error_message TEXT,
                    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
                    processed_at TIMESTAMP
                )
                """);
        jdbcTemplate.execute("""
                CREATE TABLE data_sources (
                    id BIGINT GENERATED BY DEFAULT AS IDENTITY PRIMARY KEY,
                    code VARCHAR(64),
                    display_name VARCHAR(128),
                    source_type VARCHAR(64)
                )
                """);
        jdbcTemplate.execute("CREATE UNIQUE INDEX ux_data_sources_code ON data_sources(code)");
        jdbcTemplate.execute("""
                CREATE TABLE external_game_ids (
                    id BIGINT GENERATED BY DEFAULT AS IDENTITY PRIMARY KEY,
                    game_id BIGINT,
                    source_id BIGINT,
                    external_id VARCHAR(128),
                    url TEXT,
                    checksum VARCHAR(128),
                    last_seen_at TIMESTAMP
                )
                """);
        jdbcTemplate.execute("""
                CREATE TABLE api_request_logs (
                    id BIGINT PRIMARY KEY,
                    ingestion_run_id BIGINT,
                    source_id BIGINT,
                    endpoint TEXT,
                    request_params TEXT DEFAULT '{}',
                    status_code INTEGER,
                    error_message TEXT,
                    requested_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
                    duration_ms INTEGER
                )
                """);
        jdbcTemplate.execute("""
                CREATE TABLE rag_documents (
                    id BIGINT PRIMARY KEY,
                    game_id BIGINT,
                    document_type VARCHAR(64),
                    title TEXT,
                    content TEXT,
                    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
                )
                """);
        jdbcTemplate.execute("""
                CREATE TABLE rag_chunks (
                    id BIGINT PRIMARY KEY,
                    document_id BIGINT,
                    chunk_index INTEGER,
                    content TEXT
                )
                """);
        jdbcTemplate.execute("""
                CREATE TABLE embeddings (
                    id BIGINT PRIMARY KEY,
                    chunk_id BIGINT,
                    model_name VARCHAR(128),
                    embedding REAL ARRAY,
                    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
                )
                """);
    }
}
