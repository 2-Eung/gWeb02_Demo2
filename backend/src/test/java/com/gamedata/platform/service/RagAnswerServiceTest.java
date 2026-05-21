package com.gamedata.platform.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import com.gamedata.platform.service.DemoDataService.ChatRequest;
import com.gamedata.platform.service.DemoDataService.ChatResponse;
import com.gamedata.platform.service.DemoDataService.GameRelations;
import com.gamedata.platform.service.DemoDataService.RelationEdge;
import com.gamedata.platform.service.DemoDataService.RelationNode;
import com.gamedata.platform.service.RagDocumentService.RagSearchResult;

import org.junit.jupiter.api.Test;

class RagAnswerServiceTest {

    private final RagDocumentService ragDocumentService = mock(RagDocumentService.class);
    private final EmbeddingSearchService embeddingSearchService = mock(EmbeddingSearchService.class);
    private final Neo4jGraphService neo4jGraphService = mock(Neo4jGraphService.class);
    private final OllamaChatClient ollamaChatClient = mock(OllamaChatClient.class);
    private final RagAnswerService service = new RagAnswerService(
            ragDocumentService,
            embeddingSearchService,
            neo4jGraphService,
            ollamaChatClient);

    @Test
    void returnsNoEvidenceAnswerWhenRagHasNoMatches() {
        when(embeddingSearchService.search("없는 게임 알려줘", 6)).thenReturn(List.of());
        when(ragDocumentService.search("없는 게임 알려줘", 6)).thenReturn(List.of());

        ChatResponse response = service.answer(new ChatRequest("없는 게임 알려줘", "mixed"));

        assertThat(response.evidence()).isEmpty();
        assertThat(response.relatedGameIds()).isEmpty();
        assertThat(response.answer()).contains("근거를 찾지 못했습니다");
    }

    @Test
    void buildsGroundedFallbackWithPostgresAndGraphEvidence() {
        String question = "이 게임의 만족도가 높은 이유를 데이터로 설명해줘";
        RagSearchResult result = new RagSearchResult(
                5,
                "market_metrics",
                "Dota 2 market metrics",
                "Dota 2 has high satisfaction, strong current players, and many reviews.",
                Instant.parse("2026-01-01T00:00:00Z"),
                1.0);
        GameRelations relations = new GameRelations(
                List.of(
                        new RelationNode("game-5", "Dota 2", "Game"),
                        new RelationNode("game-7", "Counter-Strike 2", "Game"),
                        new RelationNode("genre-MOBA", "MOBA", "Genre"),
                        new RelationNode("tag-Competitive", "Competitive", "Tag")),
                List.of(new RelationEdge("game-5", "game-7", "SIMILAR_TO")));

        when(embeddingSearchService.search(question, 6)).thenReturn(List.of(result));
        when(ragDocumentService.search(question, 6)).thenReturn(List.of());
        when(neo4jGraphService.relations(5)).thenReturn(Optional.of(relations));
        when(ollamaChatClient.answer(eq(question), eq("developer"), any(), any()))
                .thenThrow(new RuntimeException("ollama unavailable"));

        ChatResponse response = service.answer(new ChatRequest(question, "developer"));

        assertThat(response.answer()).contains("저장된 데이터 기준으로 보면");
        assertThat(response.evidence()).extracting("source").contains("PostgreSQL", "Neo4j");
        assertThat(response.relatedGameIds()).contains(5L, 7L);
    }

    @Test
    void expandsKoreanTitleAliasBeforeSearching() {
        String question = "엘든링 만족도 알려줘";
        RagSearchResult result = new RagSearchResult(
                1,
                "market_metrics",
                "ELDEN RING market metrics",
                "ELDEN RING has high satisfaction and many current players.",
                Instant.parse("2026-01-01T00:00:00Z"),
                1.0);

        when(embeddingSearchService.search("엘든링 만족도 알려줘 ELDEN RING Elden Ring", 6)).thenReturn(List.of());
        when(ragDocumentService.search("엘든링 만족도 알려줘 ELDEN RING Elden Ring", 6)).thenReturn(List.of(result));
        when(neo4jGraphService.relations(1)).thenReturn(Optional.empty());
        when(ollamaChatClient.answer(eq(question), eq("mixed"), any(), any()))
                .thenThrow(new RuntimeException("ollama unavailable"));

        ChatResponse response = service.answer(new ChatRequest(question, "mixed"));

        assertThat(response.evidence()).extracting("summary").anyMatch(summary -> summary.toString().contains("ELDEN RING"));
        assertThat(response.relatedGameIds()).containsExactly(1L);
    }
}
