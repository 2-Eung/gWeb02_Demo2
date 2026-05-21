package com.gamedata.platform.service;

import java.util.ArrayList;
import java.util.Comparator;
import java.time.Instant;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.UUID;

import com.gamedata.platform.service.DemoDataService.ChatRequest;
import com.gamedata.platform.service.DemoDataService.ChatResponse;
import com.gamedata.platform.service.DemoDataService.Evidence;
import com.gamedata.platform.service.DemoDataService.GameRelations;
import com.gamedata.platform.service.DemoDataService.RelationEdge;
import com.gamedata.platform.service.DemoDataService.RelationNode;
import com.gamedata.platform.service.RagDocumentService.RagSearchResult;

import org.springframework.stereotype.Service;

@Service
public class RagAnswerService {

    private final RagDocumentService ragDocumentService;
    private final EmbeddingSearchService embeddingSearchService;
    private final Neo4jGraphService neo4jGraphService;
    private final OllamaChatClient ollamaChatClient;

    public RagAnswerService(
            RagDocumentService ragDocumentService,
            EmbeddingSearchService embeddingSearchService,
            Neo4jGraphService neo4jGraphService,
            OllamaChatClient ollamaChatClient) {
        this.ragDocumentService = ragDocumentService;
        this.embeddingSearchService = embeddingSearchService;
        this.neo4jGraphService = neo4jGraphService;
        this.ollamaChatClient = ollamaChatClient;
    }

    public ChatResponse answer(ChatRequest request) {
        String question = request.question() == null ? "" : request.question().trim();
        String searchQuery = expandSearchQuery(question);
        List<RagSearchResult> textResults = ragDocumentService.search(searchQuery, 6);
        List<RagSearchResult> vectorResults = textResults.size() >= 4
                ? List.of()
                : embeddingSearchService.search(searchQuery, 6);
        List<RagSearchResult> results = rankForQuestion(
                question,
                mergeResults(textResults, vectorResults));

        if (results.isEmpty()) {
            return new ChatResponse(
                    UUID.randomUUID().toString(),
                    question,
                    "현재 저장된 RAG 문서에서는 이 질문에 바로 답할 근거를 찾지 못했습니다. 관련 appid를 먼저 수집하거나, Steam 원문 타이틀까지 함께 넣어 다시 질문해 주세요.",
                    List.of(),
                    List.of());
        }

        List<Evidence> evidence = new ArrayList<>(results.stream()
                .limit(4)
                .map(result -> new Evidence(
                        "PostgreSQL",
                        "rag_documents." + result.documentType(),
                        summarize(result.content()),
                        result.createdAt()))
                .toList());

        LinkedHashSet<Long> relatedGameIds = results.stream()
                .map(RagSearchResult::gameId)
                .collect(LinkedHashSet<Long>::new, LinkedHashSet::add, LinkedHashSet::addAll);
        List<Evidence> graphEvidence = graphEvidence(relatedGameIds.stream().toList(), relatedGameIds);
        evidence.addAll(graphEvidence);

        String fallbackAnswer = buildGroundedAnswer(question, results, graphEvidence);
        String answer = generateAnswer(question, request.audience(), evidence, fallbackAnswer);
        return new ChatResponse(UUID.randomUUID().toString(), question, answer, evidence, relatedGameIds.stream().toList());
    }

    private String buildGroundedAnswer(String question, List<RagSearchResult> results, List<Evidence> graphEvidence) {
        StringBuilder builder = new StringBuilder();
        builder.append("저장된 데이터 기준으로 보면, ");

        boolean asksRecommendation = containsAny(question, "추천", "비슷", "유사", "Top", "top", "인기");
        boolean asksDeveloper = containsAny(question, "개발", "엔진", "시장", "경쟁", "레퍼런스", "태그");

        if (asksRecommendation) {
            builder.append("추천 후보는 단순히 같은 장르만 보는 것보다 인기도, 만족도, 태그 겹침, Neo4j 유사 관계를 함께 보는 편이 더 안정적입니다. ");
        } else if (asksDeveloper) {
            builder.append("개발자 관점에서는 장르와 태그, 엔진, 플랫폼, 유사 게임 관계를 먼저 잡고 시장성은 인기도와 리뷰 규모로 보정하는 흐름이 적합합니다. ");
        } else {
            builder.append("질문과 가장 가까운 RAG 문서 조각을 중심으로 판단할 수 있습니다. ");
        }

        List<RagSearchResult> topResults = results.stream().limit(3).toList();
        builder.append("핵심 근거는 ");
        for (int i = 0; i < topResults.size(); i++) {
            RagSearchResult result = topResults.get(i);
            if (i > 0) {
                builder.append(i == topResults.size() - 1 ? ", 그리고 " : ", ");
            }
            builder.append(result.title()).append("의 ").append(result.documentType());
        }
        builder.append("입니다.\n\n");

        for (int i = 0; i < topResults.size(); i++) {
            RagSearchResult result = topResults.get(i);
            if (i == 0) {
                builder.append("가장 직접적인 근거는 ");
            } else if (i == 1) {
                builder.append("여기에 더해 ");
            } else {
                builder.append("마지막으로 ");
            }
            builder.append(result.title())
                    .append(" 문서입니다. ")
                    .append(summarize(result.content()))
                    .append("\n\n");
        }

        if (!graphEvidence.isEmpty()) {
            builder.append("관계 그래프에서는 ");
            for (Evidence evidence : graphEvidence) {
                builder.append(evidence.summary()).append(" ");
            }
            builder.append("\n");
        }

        builder.append("따라서 답변은 현재 PostgreSQL RAG 문서, 계산 지표, Neo4j 관계 그래프에 저장된 근거 안에서만 해석해야 합니다. 없는 값은 추정하지 않았습니다.");
        return builder.toString().strip();
    }

    private String expandSearchQuery(String question) {
        if (question == null || question.isBlank()) {
            return "";
        }

        String compact = question.toLowerCase(java.util.Locale.ROOT).replaceAll("\\s+", "");
        List<String> aliases = new ArrayList<>();
        if (compact.contains("엘든링") || compact.contains("eldenring")) {
            aliases.add("ELDEN RING");
            aliases.add("Elden Ring");
        }
        if (compact.contains("도타2") || compact.contains("dota2")) {
            aliases.add("Dota 2");
        }
        if (compact.contains("카운터스트라이크") || compact.contains("카스2") || compact.contains("counterstrike2")) {
            aliases.add("Counter-Strike 2");
        }

        if (aliases.isEmpty()) {
            return question;
        }
        return question + " " + String.join(" ", aliases);
    }

    private List<Evidence> graphEvidence(List<Long> gameIds, LinkedHashSet<Long> relatedGameIds) {
        List<Evidence> evidence = new ArrayList<>();
        for (Long gameId : gameIds.stream().limit(3).toList()) {
            neo4jGraphService.relations(gameId).ifPresent(relations -> {
                collectRelatedGameIds(relations, relatedGameIds);
                String summary = summarizeGraph(relations);
                if (!summary.isBlank()) {
                    evidence.add(new Evidence("Neo4j", "game_relations", summary, Instant.now()));
                }
            });
        }
        return evidence;
    }

    private void collectRelatedGameIds(GameRelations relations, LinkedHashSet<Long> relatedGameIds) {
        for (RelationNode node : relations.nodes()) {
            if ("Game".equals(node.type()) && node.id().startsWith("game-")) {
                try {
                    relatedGameIds.add(Long.parseLong(node.id().substring("game-".length())));
                } catch (NumberFormatException ignored) {
                    // Ignore graph nodes that do not use PostgreSQL game ids.
                }
            }
        }
    }

    private String summarizeGraph(GameRelations relations) {
        List<String> genres = relationLabels(relations, "Genre", 4);
        List<String> tags = relationLabels(relations, "Tag", 5);
        List<String> platforms = relationLabels(relations, "Platform", 4);
        List<String> companies = relationLabels(relations, "Company", 3);
        List<String> similarGames = relationLabelsForEdges(relations, "SIMILAR_TO", "Game", 5);

        List<String> parts = new ArrayList<>();
        if (!genres.isEmpty()) {
            parts.add("장르 " + String.join(", ", genres));
        }
        if (!tags.isEmpty()) {
            parts.add("태그 " + String.join(", ", tags));
        }
        if (!platforms.isEmpty()) {
            parts.add("플랫폼 " + String.join(", ", platforms));
        }
        if (!companies.isEmpty()) {
            parts.add("회사 " + String.join(", ", companies));
        }
        if (!similarGames.isEmpty()) {
            parts.add("유사 게임 " + String.join(", ", similarGames));
        }
        return parts.isEmpty() ? "" : "Neo4j 관계 근거: " + String.join("; ", parts);
    }

    private List<String> relationLabels(GameRelations relations, String type, int limit) {
        return relations.nodes().stream()
                .filter(node -> type.equals(node.type()))
                .map(RelationNode::label)
                .distinct()
                .limit(limit)
                .toList();
    }

    private List<String> relationLabelsForEdges(GameRelations relations, String relationType, String targetType, int limit) {
        return relations.edges().stream()
                .filter(edge -> relationType.equals(edge.type()))
                .map(RelationEdge::target)
                .map(targetId -> relations.nodes().stream()
                        .filter(node -> targetId.equals(node.id()) && targetType.equals(node.type()))
                        .findFirst()
                        .map(RelationNode::label)
                        .orElse(""))
                .filter(label -> !label.isBlank())
                .distinct()
                .limit(limit)
                .toList();
    }

    private List<RagSearchResult> rankForQuestion(String question, List<RagSearchResult> results) {
        List<RagSearchResult> ranked = new ArrayList<>(results);
        ranked.sort(Comparator
                .comparingInt((RagSearchResult result) -> documentIntentScore(question, result.documentType()))
                .reversed()
                .thenComparing(RagSearchResult::rankScore, Comparator.reverseOrder())
                .thenComparing(RagSearchResult::createdAt, Comparator.reverseOrder()));
        return ranked;
    }

    private List<RagSearchResult> mergeResults(List<RagSearchResult> primaryResults, List<RagSearchResult> secondaryResults) {
        java.util.LinkedHashMap<String, RagSearchResult> merged = new java.util.LinkedHashMap<>();
        for (RagSearchResult result : primaryResults) {
            merged.put(resultKey(result), result);
        }
        for (RagSearchResult result : secondaryResults) {
            merged.putIfAbsent(resultKey(result), result);
        }
        return merged.values().stream().limit(8).toList();
    }

    private String resultKey(RagSearchResult result) {
        return result.gameId() + ":" + result.documentType() + ":" + result.content().hashCode();
    }

    private String generateAnswer(String question, String audience, List<Evidence> evidence, String fallbackAnswer) {
        try {
            return ollamaChatClient.answer(question, audience, evidence, fallbackAnswer);
        } catch (RuntimeException exception) {
            return fallbackAnswer;
        }
    }

    private int documentIntentScore(String question, String documentType) {
        if ("market_metrics".equals(documentType)
                && containsAny(question, "만족", "평점", "리뷰", "인기", "시장", "가격", "플레이어", "데이터")) {
            return 3;
        }
        if ("developer_context".equals(documentType)
                && containsAny(question, "개발", "엔진", "태그", "경쟁", "레퍼런스", "유사")) {
            return 2;
        }
        if ("game_profile".equals(documentType)
                && containsAny(question, "설명", "장르", "플랫폼", "언어", "출시")) {
            return 1;
        }
        return 0;
    }

    private boolean containsAny(String value, String... needles) {
        if (value == null) {
            return false;
        }
        for (String needle : needles) {
            if (value.contains(needle)) {
                return true;
            }
        }
        return false;
    }

    private String summarize(String content) {
        if (content == null || content.isBlank()) {
            return "내용 없음";
        }

        String normalized = content.replaceAll("\\s+", " ").trim();
        if (normalized.length() <= 260) {
            return normalized;
        }
        return normalized.substring(0, 260).trim() + "...";
    }
}
