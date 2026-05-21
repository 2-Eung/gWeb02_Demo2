package com.gamedata.platform.service;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

@Service
public class OllamaEmbeddingClient {

    private final HttpClient httpClient;
    private final ObjectMapper objectMapper;
    private final String baseUrl;
    private final String modelName;

    public OllamaEmbeddingClient(
            @Value("${platform.ollama.base-url:http://localhost:11434}") String baseUrl,
            @Value("${platform.ollama.embedding-model:bge-m3}") String modelName) {
        this.baseUrl = stripTrailingSlash(baseUrl);
        this.modelName = modelName == null || modelName.isBlank() ? "bge-m3" : modelName.trim();
        this.objectMapper = new ObjectMapper();
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(5))
                .build();
    }

    public String modelName() {
        return modelName;
    }

    public List<Float> embed(String text) {
        String payload = embeddingsPayload(text);
        URI uri = URI.create(baseUrl + "/api/embeddings");
        HttpResponse<String> response = post(uri, payload);
        if (response.statusCode() == 404) {
            response = post(URI.create(baseUrl + "/api/embed"), embedPayload(text));
        }

        if (response.statusCode() < 200 || response.statusCode() >= 300) {
            throw new OllamaEmbeddingException("Ollama embedding HTTP " + response.statusCode() + ": " + response.body());
        }

        try {
            return parseEmbedding(objectMapper.readTree(response.body()));
        } catch (IOException exception) {
            throw new OllamaEmbeddingException("Could not parse Ollama embedding response", exception);
        }
    }

    private HttpResponse<String> post(URI uri, String payload) {
        try {
            HttpRequest request = HttpRequest.newBuilder(uri)
                    .timeout(Duration.ofSeconds(60))
                    .header("Accept", "application/json")
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(payload, StandardCharsets.UTF_8))
                    .build();
            return httpClient.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        } catch (IOException exception) {
            throw new OllamaEmbeddingException("Ollama embedding request failed: " + exception.getMessage(), exception);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new OllamaEmbeddingException("Ollama embedding request was interrupted", exception);
        }
    }

    private String embeddingsPayload(String text) {
        try {
            ObjectNode node = objectMapper.createObjectNode();
            node.put("model", modelName);
            node.put("prompt", text == null ? "" : text);
            return objectMapper.writeValueAsString(node);
        } catch (IOException exception) {
            throw new OllamaEmbeddingException("Could not build Ollama embedding payload", exception);
        }
    }

    private String embedPayload(String text) {
        try {
            ObjectNode node = objectMapper.createObjectNode();
            node.put("model", modelName);
            node.put("input", text == null ? "" : text);
            return objectMapper.writeValueAsString(node);
        } catch (IOException exception) {
            throw new OllamaEmbeddingException("Could not build Ollama embed payload", exception);
        }
    }

    private List<Float> parseEmbedding(JsonNode root) {
        JsonNode embeddingNode = root.path("embedding");
        if (embeddingNode.isMissingNode()) {
            embeddingNode = root.path("embeddings").path(0);
        }
        if (!embeddingNode.isArray() || embeddingNode.isEmpty()) {
            throw new OllamaEmbeddingException("Ollama response did not contain an embedding vector");
        }

        List<Float> vector = new ArrayList<>();
        for (JsonNode value : embeddingNode) {
            vector.add((float) value.asDouble());
        }
        return vector;
    }

    private String stripTrailingSlash(String value) {
        if (value == null || value.isBlank()) {
            return "http://localhost:11434";
        }
        return value.endsWith("/") ? value.substring(0, value.length() - 1) : value;
    }

    public static class OllamaEmbeddingException extends RuntimeException {
        public OllamaEmbeddingException(String message) {
            super(message);
        }

        public OllamaEmbeddingException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
