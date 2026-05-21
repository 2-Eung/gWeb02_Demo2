package com.gamedata.platform.service;

import java.time.Instant;
import java.time.LocalDate;
import java.sql.Array;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

@Service
public class DemoDataService {

    private final JdbcTemplate jdbcTemplate;
    private final SteamAppDetailsIngestionService steamAppDetailsIngestionService;
    private final SteamTopGamesIngestionService steamTopGamesIngestionService;
    private final Neo4jGraphService neo4jGraphService;
    private final RagAnswerService ragAnswerService;
    private final DerivedMetricService derivedMetricService;
    private final Map<Long, GameSummary> games = new LinkedHashMap<>();

    public DemoDataService(
            JdbcTemplate jdbcTemplate,
            SteamAppDetailsIngestionService steamAppDetailsIngestionService,
            SteamTopGamesIngestionService steamTopGamesIngestionService,
            Neo4jGraphService neo4jGraphService,
            RagAnswerService ragAnswerService,
            DerivedMetricService derivedMetricService) {
        this.jdbcTemplate = jdbcTemplate;
        this.steamAppDetailsIngestionService = steamAppDetailsIngestionService;
        this.steamTopGamesIngestionService = steamTopGamesIngestionService;
        this.neo4jGraphService = neo4jGraphService;
        this.ragAnswerService = ragAnswerService;
        this.derivedMetricService = derivedMetricService;
        seedGames();
    }

    public List<GameSummary> findGames(
            String query,
            String tag,
            String genre,
            String platform,
            Boolean free,
            Boolean discounted,
            Double minSatisfaction,
            String engine,
            String company) {
        List<GameSummary> databaseGames = findDatabaseGames(query, tag, genre, platform, free, discounted, minSatisfaction, engine, company);
        if (!databaseGames.isEmpty()) {
            return databaseGames;
        }

        String normalizedQuery = normalize(query);
        String normalizedTag = normalize(tag);
        String normalizedGenre = normalize(genre);
        String normalizedPlatform = normalize(platform);
        String normalizedEngine = normalize(engine);
        String normalizedCompany = normalize(company);

        return games.values().stream()
                .filter(game -> normalizedQuery.isBlank()
                        || normalize(game.name()).contains(normalizedQuery)
                        || normalize(game.shortDescription()).contains(normalizedQuery))
                .filter(game -> normalizedTag.isBlank()
                        || game.tags().stream().map(this::normalize).anyMatch(value -> value.contains(normalizedTag)))
                .filter(game -> normalizedGenre.isBlank()
                        || game.genres().stream().map(this::normalize).anyMatch(value -> value.contains(normalizedGenre)))
                .filter(game -> normalizedPlatform.isBlank()
                        || game.platforms().stream().map(this::normalize).anyMatch(value -> value.contains(normalizedPlatform)))
                .filter(game -> free == null || game.free() == free)
                .filter(game -> discounted == null || (game.discountPercent() > 0) == discounted)
                .filter(game -> minSatisfaction == null || game.satisfactionScore() >= minSatisfaction)
                .filter(game -> normalizedEngine.isBlank())
                .filter(game -> normalizedCompany.isBlank())
                .sorted(Comparator.comparing(GameSummary::popularityScore).reversed())
                .toList();
    }

    public Optional<GameDetail> findGame(long id) {
        Optional<GameSummary> databaseGame = findDatabaseGame(id);
        if (databaseGame.isPresent()) {
            GameSummary game = databaseGame.get();
            return Optional.of(new GameDetail(
                    game,
                    findDatabaseDescription(game.id())
                            .orElse("PostgreSQL에 저장된 정규화 데이터와 지표를 기반으로 구성한 게임 상세입니다."),
                    findDatabaseCompanies(game.id(), "developer"),
                    findDatabaseCompanies(game.id(), "publisher"),
                    findDatabaseEngines(game.id()),
                    findDatabaseLanguages(game.id()),
                    List.of(),
                    List.of("PostgreSQL", "Steam", "IGDB")));
        }

        return Optional.ofNullable(games.get(id)).map(game -> new GameDetail(
                game,
                "Steam appdetails와 IGDB summary를 정규화해 만든 설명 요약입니다. 가격, 리뷰, 플레이어 수, 관계 그래프가 함께 연결됩니다.",
                List.of("FromSoftware, Inc."),
                List.of("FromSoftware, Inc.", "Bandai Namco Entertainment"),
                List.of("Proprietary engine"),
                List.of("한국어", "영어", "일본어", "중국어 간체"),
                List.of(
                        new Requirement("minimum", "Windows 10", "Intel Core i5-8400 / Ryzen 3 3300X", "12 GB RAM", "GTX 1060 3GB / RX 580 4GB", "60 GB"),
                        new Requirement("recommended", "Windows 10/11", "Intel Core i7-8700K / Ryzen 5 3600X", "16 GB RAM", "GTX 1070 8GB / RX Vega 56 8GB", "60 GB")),
                List.of("Steam", "IGDB")));
    }

    public List<MetricPoint> metrics(long gameId) {
        List<MetricPoint> databaseMetrics = findDatabaseMetrics(gameId);
        if (!databaseMetrics.isEmpty()) {
            return databaseMetrics;
        }

        if (games.containsKey(gameId)) {
            return List.of(
                new MetricPoint(LocalDate.now().minusDays(6), 82, 91, 422_000, 0),
                new MetricPoint(LocalDate.now().minusDays(5), 84, 91, 438_000, 0),
                new MetricPoint(LocalDate.now().minusDays(4), 86, 92, 455_000, 0),
                new MetricPoint(LocalDate.now().minusDays(3), 88, 92, 471_000, 0),
                new MetricPoint(LocalDate.now().minusDays(2), 89, 92, 486_000, 0),
                new MetricPoint(LocalDate.now().minusDays(1), 91, 93, 510_000, 0),
                new MetricPoint(LocalDate.now(), 92, 93, 528_000, 0));
        }

        return List.of();
    }

    public GameRelations relations(long gameId) {
        Optional<GameRelations> graphRelations = neo4jGraphService.relations(gameId);
        if (graphRelations.isPresent()) {
            return graphRelations.get();
        }

        GameSummary source = games.get(gameId);
        if (source == null) {
            return new GameRelations(List.of(), List.of());
        }

        List<RelationNode> nodes = new ArrayList<>();
        nodes.add(new RelationNode("game-" + source.id(), source.name(), "Game"));
        source.tags().forEach(tag -> nodes.add(new RelationNode("tag-" + tag, tag, "Tag")));
        source.genres().forEach(genre -> nodes.add(new RelationNode("genre-" + genre, genre, "Genre")));
        nodes.add(new RelationNode("company-fromsoftware", "FromSoftware", "Company"));
        nodes.add(new RelationNode("platform-steam", "Steam", "Store"));

        List<RelationEdge> edges = new ArrayList<>();
        source.tags().forEach(tag -> edges.add(new RelationEdge("game-" + source.id(), "tag-" + tag, "HAS_TAG")));
        source.genres().forEach(genre -> edges.add(new RelationEdge("game-" + source.id(), "genre-" + genre, "HAS_GENRE")));
        edges.add(new RelationEdge("game-" + source.id(), "company-fromsoftware", "DEVELOPED_BY"));
        edges.add(new RelationEdge("game-" + source.id(), "platform-steam", "LISTED_ON"));

        return new GameRelations(nodes, edges);
    }

    public List<GameSummary> popularRanking() {
        List<GameSummary> databaseGames = findAllDatabaseGames();
        if (!databaseGames.isEmpty()) {
            return databaseGames.stream()
                    .sorted(Comparator.comparing(GameSummary::popularityScore).reversed())
                    .toList();
        }

        return games.values().stream()
                .sorted(Comparator.comparing(GameSummary::popularityScore).reversed())
                .toList();
    }

    public List<GameSummary> satisfactionRanking() {
        List<GameSummary> databaseGames = findAllDatabaseGames();
        if (!databaseGames.isEmpty()) {
            return databaseGames.stream()
                    .sorted(Comparator.comparing(GameSummary::satisfactionScore).reversed())
                    .toList();
        }

        return games.values().stream()
                .sorted(Comparator.comparing(GameSummary::satisfactionScore).reversed())
                .toList();
    }

    public SteamTopGamesResponse steamTopGames() {
        try {
            Optional<SteamChartSnapshotSummary> latestSnapshot = latestSteamChartSnapshot();
            if (latestSnapshot.isEmpty()) {
                return fallbackSteamTopGames();
            }

            SteamChartSnapshotSummary snapshot = latestSnapshot.get();
            List<SteamTopGameEntry> entries = jdbcTemplate.query("""
                            SELECT
                                e.rank,
                                e.steam_appid,
                                e.game_id,
                                COALESCE(g.canonical_title, e.title, 'Steam app ' || e.steam_appid) AS title,
                                COALESCE(media.url, e.header_image, '') AS header_image,
                                e.current_players,
                                e.peak_players,
                                e.store_url,
                                e.collected_at,
                                c.status AS candidate_status
                            FROM steam_chart_entries e
                            LEFT JOIN games g ON g.id = e.game_id
                            LEFT JOIN LATERAL (
                                SELECT gma.url
                                FROM game_media_assets gma
                                WHERE gma.game_id = g.id AND gma.asset_type = 'header'
                                ORDER BY gma.id DESC
                                LIMIT 1
                            ) media ON true
                            LEFT JOIN LATERAL (
                                SELECT ic.status
                                FROM ingestion_candidates ic
                                WHERE ic.steam_appid = e.steam_appid
                                ORDER BY ic.created_at DESC, ic.id DESC
                                LIMIT 1
                            ) c ON true
                            WHERE e.snapshot_id = ?
                            ORDER BY e.rank ASC
                            LIMIT 100
                            """,
                    (rs, rowNum) -> new SteamTopGameEntry(
                            rs.getInt("rank"),
                            rs.getLong("steam_appid"),
                            getNullableLong(rs, "game_id"),
                            rs.getString("title"),
                            rs.getString("header_image"),
                            getNullableInteger(rs, "current_players"),
                            getNullableInteger(rs, "peak_players"),
                            rs.getString("store_url"),
                            rs.getTimestamp("collected_at").toInstant(),
                            getNullableLong(rs, "game_id") != null,
                            rs.getString("candidate_status")),
                    snapshot.id());

            return new SteamTopGamesResponse(
                    snapshot.id(),
                    snapshot.observedAt(),
                    snapshot.status(),
                    snapshot.message(),
                    entries);
        } catch (DataAccessException exception) {
            return fallbackSteamTopGames();
        }
    }

    public List<GameSummary> recommendations(long gameId) {
        List<GameSummary> databaseRecommendations = findDatabaseRecommendations(gameId);
        if (!databaseRecommendations.isEmpty()) {
            return databaseRecommendations;
        }

        GameSummary source = games.get(gameId);
        if (source == null) {
            return satisfactionRanking();
        }

        return games.values().stream()
                .filter(game -> game.id() != gameId)
                .sorted(Comparator
                        .comparingInt((GameSummary game) -> sharedCount(source.tags(), game.tags()) * 2
                                + sharedCount(source.genres(), game.genres()) * 5
                                + sharedCount(source.platforms(), game.platforms()))
                        .thenComparing(GameSummary::satisfactionScore)
                        .thenComparing(GameSummary::popularityScore)
                        .reversed())
                .toList();
    }

    public List<RagDocumentSummary> ragDocuments(long gameId) {
        try {
            return jdbcTemplate.query("""
                            SELECT
                                rd.id,
                                rd.document_type,
                                rd.title,
                                left(regexp_replace(rd.content, '\\s+', ' ', 'g'), 420) AS excerpt,
                                rd.created_at,
                                COUNT(DISTINCT rc.id) AS chunk_count,
                                COUNT(DISTINCT e.id) AS embedding_count
                            FROM rag_documents rd
                            LEFT JOIN rag_chunks rc ON rc.document_id = rd.id
                            LEFT JOIN embeddings e ON e.chunk_id = rc.id
                            WHERE rd.game_id = ?
                            GROUP BY rd.id, rd.document_type, rd.title, rd.content, rd.created_at
                            ORDER BY rd.document_type
                            """,
                    (rs, rowNum) -> new RagDocumentSummary(
                            rs.getLong("id"),
                            rs.getString("document_type"),
                            rs.getString("title"),
                            rs.getString("excerpt"),
                            rs.getInt("chunk_count"),
                            rs.getInt("embedding_count"),
                            rs.getTimestamp("created_at").toInstant()),
                    gameId);
        } catch (DataAccessException exception) {
            return List.of();
        }
    }

    private Optional<SteamChartSnapshotSummary> latestSteamChartSnapshot() {
        return jdbcTemplate.query("""
                        SELECT id, observed_at, status, message
                        FROM steam_chart_snapshots
                        WHERE ranking_name = ?
                        ORDER BY observed_at DESC, id DESC
                        LIMIT 1
                        """,
                (rs, rowNum) -> new SteamChartSnapshotSummary(
                        rs.getLong("id"),
                        rs.getTimestamp("observed_at").toInstant(),
                        rs.getString("status"),
                        rs.getString("message")),
                SteamTopGamesIngestionService.RANKING_NAME).stream().findFirst();
    }

    private SteamTopGamesResponse fallbackSteamTopGames() {
        List<GameSummary> rankedGames = popularRanking().stream().limit(10).toList();
        List<SteamTopGameEntry> entries = new ArrayList<>();
        for (int index = 0; index < rankedGames.size(); index++) {
            GameSummary game = rankedGames.get(index);
            entries.add(new SteamTopGameEntry(
                    index + 1,
                    game.steamAppid() == null ? 0 : game.steamAppid(),
                    game.id(),
                    game.name(),
                    game.headerImage(),
                    null,
                    null,
                    game.steamAppid() == null ? "" : "https://store.steampowered.com/app/" + game.steamAppid(),
                    Instant.now(),
                    true,
                    null));
        }

        return new SteamTopGamesResponse(
                null,
                null,
                "DEMO",
                "아직 Steam 상위 접속자 스냅샷이 없어 인기 게임 목록을 임시로 표시합니다.",
                entries);
    }

    private int sharedCount(List<String> left, List<String> right) {
        return (int) left.stream()
                .map(this::normalize)
                .filter(value -> right.stream().map(this::normalize).anyMatch(value::equals))
                .count();
    }

    public TrendResponse trends() {
        TrendResponse databaseTrends = databaseTrends();
        if (!databaseTrends.tags().isEmpty()
                || !databaseTrends.genres().isEmpty()
                || !databaseTrends.engines().isEmpty()
                || !databaseTrends.platforms().isEmpty()
                || !databaseTrends.companies().isEmpty()) {
            return databaseTrends;
        }

        return new TrendResponse(
                List.of(
                        new TrendItem("Open World", 31, 87.2, "up"),
                        new TrendItem("Co-op", 24, 82.6, "up"),
                        new TrendItem("Souls-like", 18, 90.1, "stable"),
                        new TrendItem("Survival Craft", 29, 78.4, "up"),
                        new TrendItem("VR", 9, 75.1, "down")),
                List.of(
                        new TrendItem("RPG", 38, 85.8, "up"),
                        new TrendItem("Strategy", 22, 81.2, "stable"),
                        new TrendItem("Action", 51, 79.4, "stable")),
                List.of(
                        new TrendItem("Unreal Engine", 43, 81.4, "up"),
                        new TrendItem("Unity", 38, 76.8, "stable"),
                        new TrendItem("Proprietary", 21, 88.3, "stable")),
                List.of(
                        new TrendItem("Windows", 92, 82.1, "stable"),
                        new TrendItem("Steam Deck", 18, 84.3, "up"),
                        new TrendItem("macOS", 12, 78.4, "stable")),
                List.of(
                        new TrendItem("Valve", 4, 82.1, "stable"),
                        new TrendItem("FromSoftware", 2, 91.4, "up")),
                Instant.now());
    }

    private TrendResponse databaseTrends() {
        try {
            return new TrendResponse(
                    trendItems("""
                            SELECT t.display_name AS name,
                                   COUNT(DISTINCT gt.game_id) AS game_count,
                                   AVG(COALESCE(sat.metric_value, reviews.positive_ratio, 0)) AS average_satisfaction,
                                   AVG(COALESCE(pop.metric_value, 0)) AS average_popularity
                            FROM game_tags gt
                            JOIN tags t ON t.id = gt.tag_id
                            JOIN games g ON g.id = gt.game_id
                            LEFT JOIN LATERAL (
                                SELECT dm.metric_value
                                FROM derived_metrics dm
                                WHERE dm.game_id = g.id AND dm.metric_name = 'satisfaction_score'
                                ORDER BY dm.calculated_at DESC
                                LIMIT 1
                            ) sat ON true
                            LEFT JOIN LATERAL (
                                SELECT dm.metric_value
                                FROM derived_metrics dm
                                WHERE dm.game_id = g.id AND dm.metric_name = 'popularity_score'
                                ORDER BY dm.calculated_at DESC
                                LIMIT 1
                            ) pop ON true
                            LEFT JOIN LATERAL (
                                SELECT rs.positive_ratio
                                FROM review_snapshots rs
                                WHERE rs.game_id = g.id
                                ORDER BY rs.collected_at DESC
                                LIMIT 1
                            ) reviews ON true
                            GROUP BY t.display_name
                            ORDER BY game_count DESC, average_popularity DESC, average_satisfaction DESC, t.display_name
                            LIMIT 12
                            """),
                    trendItems("""
                            SELECT ge.display_name AS name,
                                   COUNT(DISTINCT gg.game_id) AS game_count,
                                   AVG(COALESCE(sat.metric_value, reviews.positive_ratio, 0)) AS average_satisfaction,
                                   AVG(COALESCE(pop.metric_value, 0)) AS average_popularity
                            FROM game_genres gg
                            JOIN genres ge ON ge.id = gg.genre_id
                            JOIN games g ON g.id = gg.game_id
                            LEFT JOIN LATERAL (
                                SELECT dm.metric_value
                                FROM derived_metrics dm
                                WHERE dm.game_id = g.id AND dm.metric_name = 'satisfaction_score'
                                ORDER BY dm.calculated_at DESC
                                LIMIT 1
                            ) sat ON true
                            LEFT JOIN LATERAL (
                                SELECT dm.metric_value
                                FROM derived_metrics dm
                                WHERE dm.game_id = g.id AND dm.metric_name = 'popularity_score'
                                ORDER BY dm.calculated_at DESC
                                LIMIT 1
                            ) pop ON true
                            LEFT JOIN LATERAL (
                                SELECT rs.positive_ratio
                                FROM review_snapshots rs
                                WHERE rs.game_id = g.id
                                ORDER BY rs.collected_at DESC
                                LIMIT 1
                            ) reviews ON true
                            GROUP BY ge.display_name
                            ORDER BY game_count DESC, average_popularity DESC, average_satisfaction DESC, ge.display_name
                            LIMIT 12
                            """),
                    trendItems("""
                            SELECT e.display_name AS name,
                                   COUNT(DISTINCT ge.game_id) AS game_count,
                                   AVG(COALESCE(sat.metric_value, reviews.positive_ratio, 0)) AS average_satisfaction,
                                   AVG(COALESCE(pop.metric_value, 0)) AS average_popularity
                            FROM game_engines ge
                            JOIN engines e ON e.id = ge.engine_id
                            JOIN games g ON g.id = ge.game_id
                            LEFT JOIN LATERAL (
                                SELECT dm.metric_value
                                FROM derived_metrics dm
                                WHERE dm.game_id = g.id AND dm.metric_name = 'satisfaction_score'
                                ORDER BY dm.calculated_at DESC
                                LIMIT 1
                            ) sat ON true
                            LEFT JOIN LATERAL (
                                SELECT dm.metric_value
                                FROM derived_metrics dm
                                WHERE dm.game_id = g.id AND dm.metric_name = 'popularity_score'
                                ORDER BY dm.calculated_at DESC
                                LIMIT 1
                            ) pop ON true
                            LEFT JOIN LATERAL (
                                SELECT rs.positive_ratio
                                FROM review_snapshots rs
                                WHERE rs.game_id = g.id
                                ORDER BY rs.collected_at DESC
                                LIMIT 1
                            ) reviews ON true
                            GROUP BY e.display_name
                            ORDER BY game_count DESC, average_popularity DESC, average_satisfaction DESC, e.display_name
                            LIMIT 12
                            """),
                    trendItems("""
                            SELECT p.display_name AS name,
                                   COUNT(DISTINCT gp.game_id) AS game_count,
                                   AVG(COALESCE(sat.metric_value, reviews.positive_ratio, 0)) AS average_satisfaction,
                                   AVG(COALESCE(pop.metric_value, 0)) AS average_popularity
                            FROM game_platforms gp
                            JOIN platforms p ON p.id = gp.platform_id
                            JOIN games g ON g.id = gp.game_id
                            LEFT JOIN LATERAL (
                                SELECT dm.metric_value
                                FROM derived_metrics dm
                                WHERE dm.game_id = g.id AND dm.metric_name = 'satisfaction_score'
                                ORDER BY dm.calculated_at DESC
                                LIMIT 1
                            ) sat ON true
                            LEFT JOIN LATERAL (
                                SELECT dm.metric_value
                                FROM derived_metrics dm
                                WHERE dm.game_id = g.id AND dm.metric_name = 'popularity_score'
                                ORDER BY dm.calculated_at DESC
                                LIMIT 1
                            ) pop ON true
                            LEFT JOIN LATERAL (
                                SELECT rs.positive_ratio
                                FROM review_snapshots rs
                                WHERE rs.game_id = g.id
                                ORDER BY rs.collected_at DESC
                                LIMIT 1
                            ) reviews ON true
                            GROUP BY p.display_name
                            ORDER BY game_count DESC, average_popularity DESC, average_satisfaction DESC, p.display_name
                            LIMIT 12
                            """),
                    trendItems("""
                            SELECT c.display_name AS name,
                                   COUNT(DISTINCT gc.game_id) AS game_count,
                                   AVG(COALESCE(sat.metric_value, reviews.positive_ratio, 0)) AS average_satisfaction,
                                   AVG(COALESCE(pop.metric_value, 0)) AS average_popularity
                            FROM game_companies gc
                            JOIN companies c ON c.id = gc.company_id
                            JOIN games g ON g.id = gc.game_id
                            LEFT JOIN LATERAL (
                                SELECT dm.metric_value
                                FROM derived_metrics dm
                                WHERE dm.game_id = g.id AND dm.metric_name = 'satisfaction_score'
                                ORDER BY dm.calculated_at DESC
                                LIMIT 1
                            ) sat ON true
                            LEFT JOIN LATERAL (
                                SELECT dm.metric_value
                                FROM derived_metrics dm
                                WHERE dm.game_id = g.id AND dm.metric_name = 'popularity_score'
                                ORDER BY dm.calculated_at DESC
                                LIMIT 1
                            ) pop ON true
                            LEFT JOIN LATERAL (
                                SELECT rs.positive_ratio
                                FROM review_snapshots rs
                                WHERE rs.game_id = g.id
                                ORDER BY rs.collected_at DESC
                                LIMIT 1
                            ) reviews ON true
                            GROUP BY c.display_name
                            ORDER BY game_count DESC, average_popularity DESC, average_satisfaction DESC, c.display_name
                            LIMIT 12
                            """),
                    Instant.now());
        } catch (DataAccessException exception) {
            return new TrendResponse(List.of(), List.of(), List.of(), List.of(), List.of(), Instant.now());
        }
    }

    private List<TrendItem> trendItems(String sql) {
        return jdbcTemplate.query(sql,
                (rs, rowNum) -> {
                    double averageSatisfaction = rs.getDouble("average_satisfaction");
                    double averagePopularity = rs.getDouble("average_popularity");
                    return new TrendItem(
                            rs.getString("name"),
                            rs.getInt("game_count"),
                            Math.round(averageSatisfaction * 10.0) / 10.0,
                            trendDirection(averagePopularity, averageSatisfaction, rs.getInt("game_count")));
                });
    }

    private String trendDirection(double averagePopularity, double averageSatisfaction, int gameCount) {
        if (averagePopularity >= 80 || averageSatisfaction >= 85) {
            return "up";
        }
        if (gameCount >= 2 || averageSatisfaction >= 70) {
            return "stable";
        }
        return "down";
    }

    public ChatResponse answer(ChatRequest request) {
        return ragAnswerService.answer(request);
    }

    public List<IngestionCandidate> addCandidates(AddCandidatesRequest request) {
        List<Long> appids = request.appids() == null ? List.of() : request.appids();
        String source = request.source() == null || request.source().isBlank() ? "manual" : request.source();

        return appids.stream()
                .distinct()
                .filter(appid -> appid != null && appid > 0)
                .map(appid -> findActiveCandidateByAppid(appid).orElseGet(() -> insertCandidate(appid, source)))
                .toList();
    }

    public IngestionRun runIngestion() {
        long runId = steamAppDetailsIngestionService.runPendingCandidates();
        return findIngestionRun(runId)
                .orElseThrow(() -> new IllegalStateException("Ingestion run was not created: " + runId));
    }

    public AdminOperationResult collectSteamTopGames() {
        SteamTopGamesIngestionService.SteamTopGamesCollection collection =
                steamTopGamesIngestionService.collectTopConcurrentGames();
        return new AdminOperationResult(true, collection.message());
    }

    public List<IngestionCandidate> candidates() {
        return jdbcTemplate.query("""
                        SELECT id, steam_appid, status, source, error_message, created_at, processed_at
                        FROM ingestion_candidates
                        ORDER BY created_at DESC, id DESC
                        LIMIT 200
                        """,
                this::mapIngestionCandidate);
    }

    public List<IngestionRun> runs() {
        return jdbcTemplate.query("""
                        SELECT id, status, requested_count, success_count, failure_count, started_at, finished_at, message
                        FROM ingestion_runs
                        ORDER BY started_at DESC, id DESC
                        LIMIT 50
                        """,
                this::mapIngestionRun);
    }

    public Optional<IngestionCandidate> retryCandidate(long candidateId) {
        int updated = jdbcTemplate.update("""
                        UPDATE ingestion_candidates
                        SET status = 'PENDING',
                            error_message = NULL,
                            processed_at = NULL
                        WHERE id = ?
                        """,
                candidateId);
        if (updated == 0) {
            return Optional.empty();
        }
        return findCandidate(candidateId);
    }

    public Optional<ExternalGameIdMatch> manualMatch(ManualMatchRequest request) {
        if (request == null || request.gameId() <= 0 || isBlank(request.source()) || isBlank(request.externalId())) {
            return Optional.empty();
        }

        if (!gameExists(request.gameId())) {
            return Optional.empty();
        }

        String sourceCode = normalizeSourceCode(request.source());
        long sourceId = ensureDataSource(sourceCode);
        int updated = jdbcTemplate.update("""
                        UPDATE external_game_ids
                        SET game_id = ?,
                            url = NULLIF(?, ''),
                            checksum = NULLIF(?, ''),
                            last_seen_at = CURRENT_TIMESTAMP
                        WHERE source_id = ?
                          AND external_id = ?
                        """,
                request.gameId(),
                nullToEmpty(request.url()),
                nullToEmpty(request.checksum()),
                sourceId,
                request.externalId().trim());

        if (updated == 0) {
            jdbcTemplate.update("""
                            INSERT INTO external_game_ids (game_id, source_id, external_id, url, checksum, last_seen_at)
                            VALUES (?, ?, ?, NULLIF(?, ''), NULLIF(?, ''), CURRENT_TIMESTAMP)
                            """,
                    request.gameId(),
                    sourceId,
                    request.externalId().trim(),
                    nullToEmpty(request.url()),
                    nullToEmpty(request.checksum()));
        }

        return findExternalGameIdMatch(sourceId, request.externalId().trim());
    }

    public AdminOperationResult recalculateMetrics(long gameId) {
        if (!gameExists(gameId)) {
            return new AdminOperationResult(false, "Game not found: " + gameId);
        }
        derivedMetricService.recalculateGameMetrics(gameId);
        return new AdminOperationResult(true, "Metrics recalculated for game " + gameId);
    }

    public AdminOperationResult syncGraph(long gameId) {
        if (!gameExists(gameId)) {
            return new AdminOperationResult(false, "Game not found: " + gameId);
        }
        neo4jGraphService.syncGame(gameId);
        return new AdminOperationResult(true, "Graph synced for game " + gameId);
    }

    public RagPipelineStatus ragPipelineStatus() {
        try {
            long gameCount = queryLong("SELECT COUNT(*) FROM games");
            long gamesWithDocuments = queryLong("SELECT COUNT(DISTINCT game_id) FROM rag_documents");
            long documentCount = queryLong("SELECT COUNT(*) FROM rag_documents");
            long chunkCount = queryLong("SELECT COUNT(*) FROM rag_chunks");
            long embeddingCount = queryLong("SELECT COUNT(*) FROM embeddings");
            long missingEmbeddingCount = queryLong("""
                    SELECT COUNT(*)
                    FROM rag_chunks rc
                    WHERE NOT EXISTS (
                        SELECT 1
                        FROM embeddings e
                        WHERE e.chunk_id = rc.id
                    )
                    """);
            Instant latestDocumentAt = queryInstant("SELECT MAX(created_at) FROM rag_documents");
            Instant latestEmbeddingAt = queryInstant("SELECT MAX(created_at) FROM embeddings");
            List<EmbeddingModelStatus> models = embeddingModelStatuses();

            return new RagPipelineStatus(
                    gameCount,
                    gamesWithDocuments,
                    documentCount,
                    chunkCount,
                    embeddingCount,
                    missingEmbeddingCount,
                    latestDocumentAt,
                    latestEmbeddingAt,
                    models);
        } catch (DataAccessException exception) {
            return new RagPipelineStatus(0, 0, 0, 0, 0, 0, null, null, List.of());
        }
    }

    public List<ApiRequestLog> apiRequestLogs() {
        try {
            return jdbcTemplate.query("""
                            SELECT
                                arl.id,
                                COALESCE(ds.code, 'unknown') AS source,
                                arl.endpoint,
                                arl.status_code,
                                arl.error_message,
                                arl.requested_at,
                                arl.duration_ms
                            FROM api_request_logs arl
                            LEFT JOIN data_sources ds ON ds.id = arl.source_id
                            ORDER BY arl.requested_at DESC, arl.id DESC
                            LIMIT 100
                            """,
                    (rs, rowNum) -> new ApiRequestLog(
                            rs.getLong("id"),
                            rs.getString("source"),
                            rs.getString("endpoint"),
                            getNullableInteger(rs, "status_code"),
                            rs.getString("error_message"),
                            rs.getTimestamp("requested_at").toInstant(),
                            getNullableInteger(rs, "duration_ms")));
        } catch (DataAccessException exception) {
            return List.of();
        }
    }

    private void seedGames() {
        games.put(1L, new GameSummary(
                1L,
                1245620L,
                119133L,
                "ELDEN RING",
                "본격적인 다크 판타지 세계를 무대로 한 액션 RPG입니다.",
                "https://shared.akamai.steamstatic.com/store_item_assets/steam/apps/1245620/header.jpg",
                List.of("Action", "RPG"),
                List.of("Open World", "Souls-like", "Fantasy", "Co-op"),
                List.of("Windows", "PlayStation", "Xbox"),
                2022,
                false,
                "premium",
                92.0,
                93.0,
                64_800,
                0,
                "up"));
        games.put(2L, new GameSummary(
                2L,
                1086940L,
                119171L,
                "Baldur's Gate 3",
                "파티 기반 선택과 전술 전투가 강한 CRPG입니다.",
                "https://shared.akamai.steamstatic.com/store_item_assets/steam/apps/1086940/header.jpg",
                List.of("RPG", "Strategy"),
                List.of("CRPG", "Turn-Based", "Co-op", "Story Rich"),
                List.of("Windows", "macOS", "PlayStation", "Xbox"),
                2023,
                false,
                "premium",
                89.0,
                95.0,
                66_000,
                0,
                "stable"));
        games.put(3L, new GameSummary(
                3L,
                730L,
                637L,
                "Counter-Strike 2",
                "경쟁전 중심의 팀 기반 전술 FPS입니다.",
                "https://shared.akamai.steamstatic.com/store_item_assets/steam/apps/730/header.jpg",
                List.of("Action"),
                List.of("FPS", "Competitive", "Multiplayer", "Esports"),
                List.of("Windows", "Linux"),
                2023,
                true,
                "free",
                96.0,
                81.0,
                0,
                0,
                "up"));
    }

    private List<GameSummary> findDatabaseGames(
            String query,
            String tag,
            String genre,
            String platform,
            Boolean free,
            Boolean discounted,
            Double minSatisfaction,
            String engine,
            String company) {
        String queryValue = query == null ? "" : query;
        String tagValue = tag == null ? "" : tag;
        String genreValue = genre == null ? "" : genre;
        String platformValue = platform == null ? "" : platform;
        String engineValue = engine == null ? "" : engine;
        String companyValue = company == null ? "" : company;

        String sql = """
                SELECT
                    g.id,
                    steam.external_id::bigint AS steam_appid,
                    igdb.external_id::bigint AS igdb_id,
                    g.canonical_title,
                    COALESCE(descs.content, '') AS short_description,
                    COALESCE(media.url, '') AS header_image,
                    COALESCE(genres.items, ARRAY[]::text[]) AS genres,
                    COALESCE(tags.items, ARRAY[]::text[]) AS tags,
                    COALESCE(platforms.items, ARRAY[]::text[]) AS platforms,
                    COALESCE(g.release_year, 0) AS release_year,
                    g.is_free,
                    CASE
                        WHEN g.is_free THEN 'free'
                        WHEN COALESCE(price.final_price_minor, 0) >= 6000000 THEN 'premium'
                        ELSE 'standard'
                    END AS price_band,
                    COALESCE(pop.metric_value, 0) AS popularity_score,
                    COALESCE(sat.metric_value, 0) AS satisfaction_score,
                    COALESCE(price.final_price_minor, 0) / 100 AS current_price_krw,
                    COALESCE(price.discount_percent, 0) AS discount_percent,
                    'stable' AS trend_30d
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
                ) descs ON true
                LEFT JOIN LATERAL (
                    SELECT gm.url
                    FROM game_media_assets gm
                    WHERE gm.game_id = g.id AND gm.asset_type = 'header'
                    ORDER BY gm.id DESC
                    LIMIT 1
                ) media ON true
                LEFT JOIN LATERAL (
                    SELECT array_agg(ge.display_name ORDER BY ge.display_name) AS items
                    FROM game_genres gg
                    JOIN genres ge ON ge.id = gg.genre_id
                    WHERE gg.game_id = g.id
                ) genres ON true
                LEFT JOIN LATERAL (
                    SELECT array_agg(t.display_name ORDER BY t.display_name) AS items
                    FROM game_tags gt
                    JOIN tags t ON t.id = gt.tag_id
                    WHERE gt.game_id = g.id
                ) tags ON true
                LEFT JOIN LATERAL (
                    SELECT array_agg(p.display_name ORDER BY p.display_name) AS items
                    FROM game_platforms gp
                    JOIN platforms p ON p.id = gp.platform_id
                    WHERE gp.game_id = g.id
                ) platforms ON true
                LEFT JOIN LATERAL (
                    SELECT ps.final_price_minor, ps.discount_percent
                    FROM price_snapshots ps
                    WHERE ps.game_id = g.id
                    ORDER BY ps.collected_at DESC
                    LIMIT 1
                ) price ON true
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
                WHERE (CAST(? AS text) IS NULL OR CAST(? AS text) = ''
                    OR lower(g.canonical_title) LIKE lower(concat('%', ?, '%'))
                    OR lower(COALESCE(descs.content, '')) LIKE lower(concat('%', ?, '%'))
                    OR EXISTS (
                        SELECT 1
                        FROM game_tags gt
                        JOIN tags t ON t.id = gt.tag_id
                        WHERE gt.game_id = g.id
                          AND lower(t.display_name) LIKE lower(concat('%', ?, '%'))
                    )
                    OR EXISTS (
                        SELECT 1
                        FROM game_genres gg
                        JOIN genres ge ON ge.id = gg.genre_id
                        WHERE gg.game_id = g.id
                          AND lower(ge.display_name) LIKE lower(concat('%', ?, '%'))
                    ))
                  AND (CAST(? AS text) IS NULL OR CAST(? AS text) = ''
                    OR EXISTS (
                        SELECT 1
                        FROM game_tags gt
                        JOIN tags t ON t.id = gt.tag_id
                        WHERE gt.game_id = g.id
                          AND lower(t.display_name) LIKE lower(concat('%', ?, '%'))
                    ))
                  AND (CAST(? AS text) IS NULL OR CAST(? AS text) = ''
                    OR EXISTS (
                        SELECT 1
                        FROM game_genres gg
                        JOIN genres ge ON ge.id = gg.genre_id
                        WHERE gg.game_id = g.id
                          AND lower(ge.display_name) LIKE lower(concat('%', ?, '%'))
                    ))
                  AND (CAST(? AS text) IS NULL OR CAST(? AS text) = ''
                    OR EXISTS (
                        SELECT 1
                        FROM game_platforms gp
                        JOIN platforms p ON p.id = gp.platform_id
                        WHERE gp.game_id = g.id
                          AND lower(p.display_name) LIKE lower(concat('%', ?, '%'))
                    ))
                  AND (CAST(? AS boolean) IS NULL OR g.is_free = CAST(? AS boolean))
                  AND (CAST(? AS boolean) IS NULL OR (COALESCE(price.discount_percent, 0) > 0) = CAST(? AS boolean))
                  AND (CAST(? AS numeric) IS NULL OR COALESCE(sat.metric_value, 0) >= CAST(? AS numeric))
                  AND (CAST(? AS text) IS NULL OR CAST(? AS text) = ''
                    OR EXISTS (
                        SELECT 1
                        FROM game_engines ge
                        JOIN engines e ON e.id = ge.engine_id
                        WHERE ge.game_id = g.id
                          AND lower(e.display_name) LIKE lower(concat('%', ?, '%'))
                    ))
                  AND (CAST(? AS text) IS NULL OR CAST(? AS text) = ''
                    OR EXISTS (
                        SELECT 1
                        FROM game_companies gc
                        JOIN companies c ON c.id = gc.company_id
                        WHERE gc.game_id = g.id
                          AND lower(c.display_name) LIKE lower(concat('%', ?, '%'))
                    ))
                ORDER BY COALESCE(pop.metric_value, 0) DESC, g.canonical_title
                """;

        try {
            return jdbcTemplate.query(sql, this::mapGameSummary,
                    queryValue, queryValue, queryValue, queryValue, queryValue, queryValue,
                    tagValue, tagValue, tagValue,
                    genreValue, genreValue, genreValue,
                    platformValue, platformValue, platformValue,
                    free, free,
                    discounted, discounted,
                    minSatisfaction, minSatisfaction,
                    engineValue, engineValue, engineValue,
                    companyValue, companyValue, companyValue);
        } catch (DataAccessException exception) {
            return List.of();
        }
    }

    private List<GameSummary> findDatabaseRecommendations(long gameId) {
        try {
            return jdbcTemplate.query("""
                            WITH source_profile AS (
                                SELECT
                                    ARRAY(SELECT genre_id FROM game_genres WHERE game_id = ?) AS genre_ids,
                                    ARRAY(SELECT tag_id FROM game_tags WHERE game_id = ?) AS tag_ids,
                                    ARRAY(SELECT platform_id FROM game_platforms WHERE game_id = ?) AS platform_ids
                            )
                            SELECT
                                g.id,
                                steam.external_id::bigint AS steam_appid,
                                igdb.external_id::bigint AS igdb_id,
                                g.canonical_title,
                                COALESCE(descs.content, '') AS short_description,
                                COALESCE(media.url, '') AS header_image,
                                COALESCE(genres.items, ARRAY[]::text[]) AS genres,
                                COALESCE(tags.items, ARRAY[]::text[]) AS tags,
                                COALESCE(platforms.items, ARRAY[]::text[]) AS platforms,
                                COALESCE(g.release_year, 0) AS release_year,
                                g.is_free,
                                CASE
                                    WHEN g.is_free THEN 'free'
                                    WHEN COALESCE(price.final_price_minor, 0) >= 6000000 THEN 'premium'
                                    ELSE 'standard'
                                END AS price_band,
                                COALESCE(pop.metric_value, 0) AS popularity_score,
                                COALESCE(sat.metric_value, 0) AS satisfaction_score,
                                COALESCE(price.final_price_minor, 0) / 100 AS current_price_krw,
                                COALESCE(price.discount_percent, 0) AS discount_percent,
                                'stable' AS trend_30d
                            FROM games g
                            CROSS JOIN source_profile sp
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
                            ) descs ON true
                            LEFT JOIN LATERAL (
                                SELECT gm.url
                                FROM game_media_assets gm
                                WHERE gm.game_id = g.id AND gm.asset_type = 'header'
                                ORDER BY gm.id DESC
                                LIMIT 1
                            ) media ON true
                            LEFT JOIN LATERAL (
                                SELECT array_agg(ge.display_name ORDER BY ge.display_name) AS items
                                FROM game_genres gg
                                JOIN genres ge ON ge.id = gg.genre_id
                                WHERE gg.game_id = g.id
                            ) genres ON true
                            LEFT JOIN LATERAL (
                                SELECT array_agg(t.display_name ORDER BY t.display_name) AS items
                                FROM game_tags gt
                                JOIN tags t ON t.id = gt.tag_id
                                WHERE gt.game_id = g.id
                            ) tags ON true
                            LEFT JOIN LATERAL (
                                SELECT array_agg(p.display_name ORDER BY p.display_name) AS items
                                FROM game_platforms gp
                                JOIN platforms p ON p.id = gp.platform_id
                                WHERE gp.game_id = g.id
                            ) platforms ON true
                            LEFT JOIN LATERAL (
                                SELECT ps.final_price_minor, ps.discount_percent
                                FROM price_snapshots ps
                                WHERE ps.game_id = g.id
                                ORDER BY ps.collected_at DESC
                                LIMIT 1
                            ) price ON true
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
                            WHERE g.id <> ?
                            ORDER BY (
                                CASE WHEN EXISTS (
                                    SELECT 1
                                    FROM game_relations gr
                                    WHERE gr.source_game_id = ?
                                      AND gr.target_game_id = g.id
                                      AND gr.relation_type = 'SIMILAR_TO'
                                ) THEN 50 ELSE 0 END
                                + 10 * (
                                    SELECT COUNT(*)
                                    FROM game_genres gg
                                    WHERE gg.game_id = g.id AND gg.genre_id = ANY(sp.genre_ids)
                                )
                                + 2 * (
                                    SELECT COUNT(*)
                                    FROM game_tags gt
                                    WHERE gt.game_id = g.id AND gt.tag_id = ANY(sp.tag_ids)
                                )
                                + (
                                    SELECT COUNT(*)
                                    FROM game_platforms gp
                                    WHERE gp.game_id = g.id AND gp.platform_id = ANY(sp.platform_ids)
                                )
                                + COALESCE(pop.metric_value, 0) * 0.20
                                + COALESCE(sat.metric_value, 0) * 0.20
                            ) DESC,
                            g.canonical_title
                            LIMIT 12
                            """,
                    this::mapGameSummary,
                    gameId,
                    gameId,
                    gameId,
                    gameId,
                    gameId);
        } catch (DataAccessException exception) {
            return List.of();
        }
    }

    private List<MetricPoint> findDatabaseMetrics(long gameId) {
        try {
            return jdbcTemplate.query("""
                            SELECT
                                day,
                                COALESCE(MAX(current_players), 0) AS current_players,
                                COALESCE(MAX(popularity_score), 0) AS popularity_score,
                                COALESCE(MAX(satisfaction_score), 0) AS satisfaction_score,
                                COALESCE(MAX(discount_percent), 0) AS discount_percent
                            FROM (
                                SELECT
                                    collected_at::date AS day,
                                    player_count AS current_players,
                                    NULL::numeric AS popularity_score,
                                    NULL::numeric AS satisfaction_score,
                                    NULL::integer AS discount_percent
                                FROM current_player_snapshots
                                WHERE game_id = ?
                                UNION ALL
                                SELECT
                                    collected_at::date AS day,
                                    NULL::integer AS current_players,
                                    NULL::numeric AS popularity_score,
                                    positive_ratio AS satisfaction_score,
                                    NULL::integer AS discount_percent
                                FROM review_snapshots
                                WHERE game_id = ?
                                UNION ALL
                                SELECT
                                    calculated_at::date AS day,
                                    NULL::integer AS current_players,
                                    metric_value AS popularity_score,
                                    NULL::numeric AS satisfaction_score,
                                    NULL::integer AS discount_percent
                                FROM derived_metrics
                                WHERE game_id = ? AND metric_name = 'popularity_score'
                                UNION ALL
                                SELECT
                                    calculated_at::date AS day,
                                    NULL::integer AS current_players,
                                    NULL::numeric AS popularity_score,
                                    metric_value AS satisfaction_score,
                                    NULL::integer AS discount_percent
                                FROM derived_metrics
                                WHERE game_id = ? AND metric_name = 'satisfaction_score'
                                UNION ALL
                                SELECT
                                    collected_at::date AS day,
                                    NULL::integer AS current_players,
                                    NULL::numeric AS popularity_score,
                                    NULL::numeric AS satisfaction_score,
                                    discount_percent AS discount_percent
                                FROM price_snapshots
                                WHERE game_id = ?
                            ) points
                            GROUP BY day
                            ORDER BY day DESC
                            LIMIT 30
                            """,
                    (rs, rowNum) -> {
                        int currentPlayers = rs.getInt("current_players");
                        return new MetricPoint(
                                rs.getDate("day").toLocalDate(),
                                rs.getDouble("popularity_score"),
                                rs.getDouble("satisfaction_score"),
                                currentPlayers,
                                rs.getInt("discount_percent"));
                    },
                    gameId,
                    gameId,
                    gameId,
                    gameId,
                    gameId).stream()
                    .sorted(Comparator.comparing(MetricPoint::date))
                    .toList();
        } catch (DataAccessException exception) {
            return List.of();
        }
    }

    private Optional<GameSummary> findDatabaseGame(long id) {
        return findAllDatabaseGames().stream()
                .filter(game -> game.id() == id)
                .findFirst();
    }

    private List<GameSummary> findAllDatabaseGames() {
        return findDatabaseGames(null, null, null, null, null, null, null, null, null);
    }

    private Optional<String> findDatabaseDescription(long gameId) {
        try {
            return jdbcTemplate.query("""
                            SELECT content
                            FROM game_descriptions
                            WHERE game_id = ? AND description_type = 'short'
                            ORDER BY updated_at DESC
                            LIMIT 1
                            """,
                    (rs, rowNum) -> rs.getString("content"),
                    gameId).stream().findFirst();
        } catch (DataAccessException exception) {
            return Optional.empty();
        }
    }

    private List<String> findDatabaseCompanies(long gameId, String role) {
        try {
            return jdbcTemplate.query("""
                            SELECT c.display_name
                            FROM game_companies gc
                            JOIN companies c ON c.id = gc.company_id
                            WHERE gc.game_id = ? AND gc.role = ?
                            ORDER BY c.display_name
                            """,
                    (rs, rowNum) -> rs.getString("display_name"),
                    gameId, role);
        } catch (DataAccessException exception) {
            return List.of();
        }
    }

    private List<String> findDatabaseEngines(long gameId) {
        try {
            return jdbcTemplate.query("""
                            SELECT e.display_name
                            FROM game_engines ge
                            JOIN engines e ON e.id = ge.engine_id
                            WHERE ge.game_id = ?
                            ORDER BY e.display_name
                            """,
                    (rs, rowNum) -> rs.getString("display_name"),
                    gameId);
        } catch (DataAccessException exception) {
            return List.of();
        }
    }

    private List<String> findDatabaseLanguages(long gameId) {
        try {
            return jdbcTemplate.query("""
                            SELECT l.display_name
                            FROM game_languages gl
                            JOIN languages l ON l.id = gl.language_id
                            WHERE gl.game_id = ?
                            ORDER BY l.display_name
                            """,
                    (rs, rowNum) -> rs.getString("display_name"),
                    gameId);
        } catch (DataAccessException exception) {
            return List.of();
        }
    }

    private GameSummary mapGameSummary(java.sql.ResultSet rs, int rowNum) throws SQLException {
        return new GameSummary(
                rs.getLong("id"),
                getNullableLong(rs, "steam_appid"),
                getNullableLong(rs, "igdb_id"),
                rs.getString("canonical_title"),
                rs.getString("short_description"),
                rs.getString("header_image"),
                sqlArrayToList(rs.getArray("genres")),
                sqlArrayToList(rs.getArray("tags")),
                sqlArrayToList(rs.getArray("platforms")),
                rs.getInt("release_year"),
                rs.getBoolean("is_free"),
                rs.getString("price_band"),
                rs.getDouble("popularity_score"),
                rs.getDouble("satisfaction_score"),
                rs.getInt("current_price_krw"),
                rs.getInt("discount_percent"),
                rs.getString("trend_30d"));
    }

    private Long getNullableLong(java.sql.ResultSet rs, String column) throws SQLException {
        long value = rs.getLong(column);
        return rs.wasNull() ? null : value;
    }

    private Integer getNullableInteger(java.sql.ResultSet rs, String column) throws SQLException {
        int value = rs.getInt(column);
        return rs.wasNull() ? null : value;
    }

    private long queryLong(String sql) {
        Number value = jdbcTemplate.queryForObject(sql, Number.class);
        return value == null ? 0 : value.longValue();
    }

    private Instant queryInstant(String sql) {
        java.sql.Timestamp timestamp = jdbcTemplate.queryForObject(sql, java.sql.Timestamp.class);
        return timestamp == null ? null : timestamp.toInstant();
    }

    private List<String> sqlArrayToList(Array array) throws SQLException {
        if (array == null) {
            return List.of();
        }

        Object raw = array.getArray();
        if (raw instanceof String[] values) {
            return Arrays.stream(values).toList();
        }

        if (raw instanceof Object[] values) {
            return Arrays.stream(values).map(String::valueOf).toList();
        }

        return List.of();
    }

    private Optional<IngestionRun> findIngestionRun(long runId) {
        return jdbcTemplate.query("""
                        SELECT id, status, requested_count, success_count, failure_count, started_at, finished_at, message
                        FROM ingestion_runs
                        WHERE id = ?
                        """,
                this::mapIngestionRun,
                runId).stream().findFirst();
    }

    private boolean gameExists(long gameId) {
        return queryLong("SELECT COUNT(*) FROM games WHERE id = " + gameId) > 0;
    }

    private long ensureDataSource(String sourceCode) {
        Optional<Long> existingId = jdbcTemplate.query("""
                        SELECT id
                        FROM data_sources
                        WHERE code = ?
                        """,
                (rs, rowNum) -> rs.getLong("id"),
                sourceCode).stream().findFirst();
        if (existingId.isPresent()) {
            return existingId.get();
        }

        jdbcTemplate.update("""
                        INSERT INTO data_sources (code, display_name, source_type)
                        VALUES (?, ?, ?)
                        """,
                sourceCode,
                sourceCode.toUpperCase(Locale.ROOT),
                "manual");

        return jdbcTemplate.queryForObject(
                "SELECT id FROM data_sources WHERE code = ?",
                Long.class,
                sourceCode);
    }

    private Optional<ExternalGameIdMatch> findExternalGameIdMatch(long sourceId, String externalId) {
        return jdbcTemplate.query("""
                        SELECT
                            egi.id,
                            egi.game_id,
                            ds.code AS source,
                            egi.external_id,
                            egi.url,
                            egi.checksum,
                            egi.last_seen_at
                        FROM external_game_ids egi
                        JOIN data_sources ds ON ds.id = egi.source_id
                        WHERE egi.source_id = ?
                          AND egi.external_id = ?
                        """,
                (rs, rowNum) -> new ExternalGameIdMatch(
                        rs.getLong("id"),
                        rs.getLong("game_id"),
                        rs.getString("source"),
                        rs.getString("external_id"),
                        rs.getString("url"),
                        rs.getString("checksum"),
                        rs.getTimestamp("last_seen_at") == null ? null : rs.getTimestamp("last_seen_at").toInstant()),
                sourceId,
                externalId).stream().findFirst();
    }

    private String normalizeSourceCode(String value) {
        String normalized = normalize(value).replaceAll("[^a-z0-9_-]+", "-").replaceAll("(^-|-$)", "");
        return normalized.isBlank() ? "manual" : normalized;
    }

    private boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    private String nullToEmpty(String value) {
        return value == null ? "" : value.trim();
    }

    private Optional<IngestionCandidate> findCandidate(long candidateId) {
        return jdbcTemplate.query("""
                        SELECT id, steam_appid, status, source, error_message, created_at, processed_at
                        FROM ingestion_candidates
                        WHERE id = ?
                        """,
                this::mapIngestionCandidate,
                candidateId).stream().findFirst();
    }

    private Optional<IngestionCandidate> findActiveCandidateByAppid(long appid) {
        return jdbcTemplate.query("""
                        SELECT id, steam_appid, status, source, error_message, created_at, processed_at
                        FROM ingestion_candidates
                        WHERE steam_appid = ?
                          AND status IN ('PENDING', 'PROCESSING')
                        ORDER BY created_at ASC, id ASC
                        LIMIT 1
                        """,
                this::mapIngestionCandidate,
                appid).stream().findFirst();
    }

    private IngestionCandidate insertCandidate(long appid, String source) {
        jdbcTemplate.update("""
                        INSERT INTO ingestion_candidates (steam_appid, status, source, priority)
                        VALUES (?, 'PENDING', ?, 100)
                        """,
                appid,
                source);
        return jdbcTemplate.query("""
                        SELECT id, steam_appid, status, source, error_message, created_at, processed_at
                        FROM ingestion_candidates
                        WHERE steam_appid = ?
                        ORDER BY created_at DESC, id DESC
                        LIMIT 1
                        """,
                this::mapIngestionCandidate,
                appid).get(0);
    }

    private List<EmbeddingModelStatus> embeddingModelStatuses() {
        try {
            return jdbcTemplate.query("""
                            SELECT
                                model_name,
                                COUNT(*) AS embedding_count,
                                MAX(array_length(embedding, 1)) AS dimension,
                                MAX(created_at) AS latest_created_at
                            FROM embeddings
                            GROUP BY model_name
                            ORDER BY model_name
                            """,
                    (rs, rowNum) -> new EmbeddingModelStatus(
                            rs.getString("model_name"),
                            rs.getLong("embedding_count"),
                            getNullableInteger(rs, "dimension"),
                            rs.getTimestamp("latest_created_at") == null
                                    ? null
                                    : rs.getTimestamp("latest_created_at").toInstant()));
        } catch (DataAccessException exception) {
            return jdbcTemplate.query("""
                            SELECT
                                model_name,
                                COUNT(*) AS embedding_count,
                                MAX(created_at) AS latest_created_at
                            FROM embeddings
                            GROUP BY model_name
                            ORDER BY model_name
                            """,
                    (rs, rowNum) -> new EmbeddingModelStatus(
                            rs.getString("model_name"),
                            rs.getLong("embedding_count"),
                            null,
                            rs.getTimestamp("latest_created_at") == null
                                    ? null
                                    : rs.getTimestamp("latest_created_at").toInstant()));
        }
    }

    private IngestionCandidate mapIngestionCandidate(java.sql.ResultSet rs, int rowNum) throws SQLException {
        return new IngestionCandidate(
                rs.getLong("id"),
                rs.getLong("steam_appid"),
                rs.getString("status"),
                rs.getString("source"),
                rs.getString("error_message"),
                rs.getTimestamp("created_at").toInstant(),
                rs.getTimestamp("processed_at") == null ? null : rs.getTimestamp("processed_at").toInstant());
    }

    private IngestionRun mapIngestionRun(java.sql.ResultSet rs, int rowNum) throws SQLException {
        return new IngestionRun(
                rs.getLong("id"),
                rs.getString("status"),
                rs.getLong("requested_count"),
                rs.getLong("success_count"),
                rs.getLong("failure_count"),
                rs.getTimestamp("started_at").toInstant(),
                rs.getTimestamp("finished_at") == null ? null : rs.getTimestamp("finished_at").toInstant(),
                rs.getString("message"));
    }

    private String normalize(String value) {
        return value == null ? "" : value.toLowerCase(Locale.ROOT).trim();
    }

    public record GameSummary(
            long id,
            Long steamAppid,
            Long igdbId,
            String name,
            String shortDescription,
            String headerImage,
            List<String> genres,
            List<String> tags,
            List<String> platforms,
            int releaseYear,
            boolean free,
            String priceBand,
            double popularityScore,
            double satisfactionScore,
            int currentPriceKrw,
            int discountPercent,
            String trend30d) {
    }

    public record GameDetail(
            GameSummary game,
            String normalizedDescription,
            List<String> developers,
            List<String> publishers,
            List<String> engines,
            List<String> languages,
            List<Requirement> requirements,
            List<String> sources) {
    }

    public record Requirement(
            String tier,
            String os,
            String cpu,
            String memory,
            String gpu,
            String storage) {
    }

    public record MetricPoint(
            LocalDate date,
            double popularityScore,
            double satisfactionScore,
            int currentPlayers,
            int discountPercent) {
    }

    public record RelationNode(String id, String label, String type) {
    }

    public record RelationEdge(String source, String target, String type) {
    }

    public record GameRelations(List<RelationNode> nodes, List<RelationEdge> edges) {
    }

    public record TrendItem(String name, int gameCount, double averageSatisfaction, String direction) {
    }

    public record TrendResponse(
            List<TrendItem> tags,
            List<TrendItem> genres,
            List<TrendItem> engines,
            List<TrendItem> platforms,
            List<TrendItem> companies,
            Instant calculatedAt) {
    }

    private record SteamChartSnapshotSummary(long id, Instant observedAt, String status, String message) {
    }

    public record SteamTopGamesResponse(
            Long snapshotId,
            Instant observedAt,
            String status,
            String message,
            List<SteamTopGameEntry> entries) {
    }

    public record SteamTopGameEntry(
            int rank,
            long steamAppid,
            Long gameId,
            String title,
            String headerImage,
            Integer currentPlayers,
            Integer peakPlayers,
            String storeUrl,
            Instant collectedAt,
            boolean tracked,
            String candidateStatus) {
    }

    public record ChatRequest(String question, String audience) {
    }

    public record Evidence(String source, String dataset, String summary, Instant collectedAt) {
    }

    public record ChatResponse(String id, String question, String answer, List<Evidence> evidence, List<Long> relatedGameIds) {
    }

    public record AddCandidatesRequest(List<Long> appids, String source) {
    }

    public record IngestionCandidate(long id, long appid, String status, String source, String errorMessage, Instant createdAt, Instant processedAt) {
    }

    public record IngestionRun(
            long id,
            String status,
            long requestedCount,
            long successCount,
            long failureCount,
            Instant startedAt,
            Instant finishedAt,
            String message) {
    }

    public record RagPipelineStatus(
            long gameCount,
            long gamesWithDocuments,
            long documentCount,
            long chunkCount,
            long embeddingCount,
            long missingEmbeddingCount,
            Instant latestDocumentAt,
            Instant latestEmbeddingAt,
            List<EmbeddingModelStatus> models) {
    }

    public record EmbeddingModelStatus(
            String modelName,
            long embeddingCount,
            Integer dimension,
            Instant latestCreatedAt) {
    }

    public record ApiRequestLog(
            long id,
            String source,
            String endpoint,
            Integer statusCode,
            String errorMessage,
            Instant requestedAt,
            Integer durationMs) {
    }

    public record ManualMatchRequest(
            long gameId,
            String source,
            String externalId,
            String url,
            String checksum) {
    }

    public record ExternalGameIdMatch(
            long id,
            long gameId,
            String source,
            String externalId,
            String url,
            String checksum,
            Instant lastSeenAt) {
    }

    public record AdminOperationResult(boolean success, String message) {
    }

    public record RagDocumentSummary(
            long id,
            String documentType,
            String title,
            String excerpt,
            int chunkCount,
            int embeddingCount,
            Instant createdAt) {
    }
}
