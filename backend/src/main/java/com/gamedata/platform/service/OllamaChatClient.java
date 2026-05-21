package com.gamedata.platform.service;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.gamedata.platform.service.DemoDataService.Evidence;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

@Service
public class OllamaChatClient {

    private final HttpClient httpClient;
    private final ObjectMapper objectMapper;
    private final String baseUrl;
    private final String modelName;

    public OllamaChatClient(
            @Value("${platform.ollama.base-url:http://localhost:11434}") String baseUrl,
            @Value("${platform.ollama.chat-model:gemma4:e2b}") String modelName) {
        this.baseUrl = stripTrailingSlash(baseUrl);
        this.modelName = modelName == null || modelName.isBlank() ? "gemma4:e2b" : modelName.trim();
        this.objectMapper = new ObjectMapper();
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(5))
                .build();
    }

    public String answer(String question, String audience, List<Evidence> evidence, String fallbackAnswer) {
        String prompt = prompt(question, audience, evidence, fallbackAnswer);
        URI uri = URI.create(baseUrl + "/api/chat");

        try {
            HttpRequest request = HttpRequest.newBuilder(uri)
                    .timeout(Duration.ofSeconds(90))
                    .header("Accept", "application/json")
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(payload(prompt), StandardCharsets.UTF_8))
                    .build();
            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                throw new OllamaChatException("Ollama chat HTTP " + response.statusCode() + ": " + response.body());
            }

            JsonNode root = objectMapper.readTree(response.body());
            String content = root.path("message").path("content").asText("");
            if (content.isBlank()) {
                content = root.path("response").asText("");
            }
            if (content.isBlank()) {
                throw new OllamaChatException("Ollama response did not contain answer text");
            }
            return content.strip();
        } catch (IOException exception) {
            throw new OllamaChatException("Ollama chat request failed: " + exception.getMessage(), exception);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new OllamaChatException("Ollama chat request was interrupted", exception);
        }
    }

    private String payload(String prompt) throws IOException {
        ObjectNode root = objectMapper.createObjectNode();
        root.put("model", modelName);
        root.put("stream", false);

        ArrayNode messages = root.putArray("messages");
        ObjectNode system = messages.addObject();
        system.put("role", "system");
        system.put("content", """
                너는 게임 데이터 플랫폼의 근거 기반 분석 어시스턴트다.
                제공된 근거 안에 있는 사실만 사용하고, 없는 값은 데이터 없음이라고 말한다.
                답변은 한국어로 자연스럽게 작성하고, 먼저 결론을 말한 뒤 근거를 문장으로 이어 설명한다.
                근거를 그대로 나열하지 말고 질문자의 의도에 맞춰 해석하되, 수치가 있으면 그대로 인용한다.
                """);

        ObjectNode user = messages.addObject();
        user.put("role", "user");
        user.put("content", prompt);
        return objectMapper.writeValueAsString(root);
    }

    private String prompt(String question, String audience, List<Evidence> evidence, String fallbackAnswer) {
        StringBuilder builder = new StringBuilder();
        builder.append("질문: ").append(question == null ? "" : question).append("\n");
        builder.append("대상: ").append(audience == null || audience.isBlank() ? "common" : audience).append("\n\n");
        builder.append("근거:\n");
        for (int i = 0; i < evidence.size(); i++) {
            Evidence item = evidence.get(i);
            builder.append(i + 1)
                    .append(". [")
                    .append(item.source())
                    .append(" / ")
                    .append(item.dataset())
                    .append("] ")
                    .append(item.summary())
                    .append("\n");
        }
        builder.append("\n기본 답변 초안:\n").append(fallbackAnswer);
        builder.append("""

                위 근거만 사용해서 최종 답변을 작성해라.
                형식은 짧은 분석 메모처럼 2~4개 문단으로 구성하고, 꼭 필요한 경우에만 짧은 bullet을 사용해라.
                첫 문장은 사용자의 질문에 대한 직접 답변이어야 한다.
                """);
        return builder.toString();
    }

    private String stripTrailingSlash(String value) {
        if (value == null || value.isBlank()) {
            return "http://localhost:11434";
        }
        return value.endsWith("/") ? value.substring(0, value.length() - 1) : value;
    }

    public static class OllamaChatException extends RuntimeException {
        public OllamaChatException(String message) {
            super(message);
        }

        public OllamaChatException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
