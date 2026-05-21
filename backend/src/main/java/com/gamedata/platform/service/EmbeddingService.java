package com.gamedata.platform.service;

import java.sql.Array;
import java.util.List;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

@Service
public class EmbeddingService {

    private final JdbcTemplate jdbcTemplate;
    private final OllamaEmbeddingClient ollamaEmbeddingClient;

    public EmbeddingService(JdbcTemplate jdbcTemplate, OllamaEmbeddingClient ollamaEmbeddingClient) {
        this.jdbcTemplate = jdbcTemplate;
        this.ollamaEmbeddingClient = ollamaEmbeddingClient;
    }

    public int embedMissingChunksForGame(long gameId) {
        List<RagChunk> chunks = jdbcTemplate.query("""
                        SELECT rc.id, rc.content
                        FROM rag_chunks rc
                        JOIN rag_documents rd ON rd.id = rc.document_id
                        LEFT JOIN embeddings e ON e.chunk_id = rc.id AND e.model_name = ?
                        WHERE rd.game_id = ? AND e.id IS NULL
                        ORDER BY rd.document_type, rc.chunk_index
                        """,
                (rs, rowNum) -> new RagChunk(rs.getLong("id"), rs.getString("content")),
                ollamaEmbeddingClient.modelName(),
                gameId);

        int created = 0;
        for (RagChunk chunk : chunks) {
            List<Float> vector = ollamaEmbeddingClient.embed(chunk.content());
            upsertEmbedding(chunk.id(), vector);
            created++;
        }
        return created;
    }

    private void upsertEmbedding(long chunkId, List<Float> vector) {
        jdbcTemplate.update(connection -> {
            var statement = connection.prepareStatement("""
                    INSERT INTO embeddings (chunk_id, model_name, embedding, created_at)
                    VALUES (?, ?, ?, now())
                    ON CONFLICT (chunk_id, model_name) DO UPDATE
                    SET embedding = EXCLUDED.embedding,
                        created_at = now()
                    """);
            statement.setLong(1, chunkId);
            statement.setString(2, ollamaEmbeddingClient.modelName());
            Array embeddingArray = connection.createArrayOf("real", vector.toArray(Float[]::new));
            statement.setArray(3, embeddingArray);
            return statement;
        });
    }

    private record RagChunk(long id, String content) {
    }
}
