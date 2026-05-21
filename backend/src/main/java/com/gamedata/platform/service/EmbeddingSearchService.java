package com.gamedata.platform.service;

import java.sql.Array;
import java.sql.SQLException;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;

import com.gamedata.platform.service.RagDocumentService.RagSearchResult;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

@Service
public class EmbeddingSearchService {

    private final JdbcTemplate jdbcTemplate;
    private final OllamaEmbeddingClient ollamaEmbeddingClient;

    public EmbeddingSearchService(JdbcTemplate jdbcTemplate, OllamaEmbeddingClient ollamaEmbeddingClient) {
        this.jdbcTemplate = jdbcTemplate;
        this.ollamaEmbeddingClient = ollamaEmbeddingClient;
    }

    public List<RagSearchResult> search(String query, int limit) {
        if (query == null || query.isBlank()) {
            return List.of();
        }

        try {
            List<Float> queryVector = ollamaEmbeddingClient.embed(query);
            return jdbcTemplate.query("""
                            SELECT
                                rd.game_id,
                                rd.document_type,
                                rd.title,
                                rc.content,
                                rd.created_at,
                                e.embedding
                            FROM embeddings e
                            JOIN rag_chunks rc ON rc.id = e.chunk_id
                            JOIN rag_documents rd ON rd.id = rc.document_id
                            WHERE e.model_name = ?
                            """,
                    (rs, rowNum) -> new VectorSearchRow(
                            rs.getLong("game_id"),
                            rs.getString("document_type"),
                            rs.getString("title"),
                            rs.getString("content"),
                            rs.getTimestamp("created_at").toInstant(),
                            vector(rs.getArray("embedding"))),
                    ollamaEmbeddingClient.modelName()).stream()
                    .map(row -> new RagSearchResult(
                            row.gameId(),
                            row.documentType(),
                            row.title(),
                            row.content(),
                            row.createdAt(),
                            cosine(queryVector, row.embedding())))
                    .filter(result -> result.rankScore() > 0)
                    .sorted(Comparator.comparing(RagSearchResult::rankScore).reversed())
                    .limit(limit)
                    .toList();
        } catch (RuntimeException exception) {
            return List.of();
        }
    }

    private List<Float> vector(Array array) throws SQLException {
        Object value = array.getArray();
        if (value instanceof Float[] floats) {
            return List.of(floats);
        }
        if (value instanceof Double[] doubles) {
            return java.util.Arrays.stream(doubles).map(Double::floatValue).toList();
        }
        if (value instanceof Number[] numbers) {
            return java.util.Arrays.stream(numbers).map(Number::floatValue).toList();
        }
        if (value instanceof Object[] objects) {
            return java.util.Arrays.stream(objects)
                    .filter(Number.class::isInstance)
                    .map(Number.class::cast)
                    .map(Number::floatValue)
                    .toList();
        }
        return List.of();
    }

    private double cosine(List<Float> left, List<Float> right) {
        int size = Math.min(left.size(), right.size());
        if (size == 0) {
            return 0;
        }

        double dot = 0;
        double leftNorm = 0;
        double rightNorm = 0;
        for (int i = 0; i < size; i++) {
            double leftValue = left.get(i);
            double rightValue = right.get(i);
            dot += leftValue * rightValue;
            leftNorm += leftValue * leftValue;
            rightNorm += rightValue * rightValue;
        }
        if (leftNorm == 0 || rightNorm == 0) {
            return 0;
        }
        return dot / (Math.sqrt(leftNorm) * Math.sqrt(rightNorm));
    }

    private record VectorSearchRow(
            long gameId,
            String documentType,
            String title,
            String content,
            Instant createdAt,
            List<Float> embedding) {
    }
}
