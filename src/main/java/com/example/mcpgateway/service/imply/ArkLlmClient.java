package com.example.mcpgateway.service.imply;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Component
@RequiredArgsConstructor
public class ArkLlmClient {

    private final ObjectMapper objectMapper;
    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .build();

    @Value("${app.llm.ark.api-key:${ARK_API_KEY:${VOLCENGINE_API_KEY:}}}")
    private String apiKey;

    @Value("${app.llm.ark.model:${ARK_MODEL_ID:${ARK_DEFAULT_MODEL:}}}")
    private String model;

    @Value("${app.llm.ark.endpoint:https://ark.cn-beijing.volces.com/api/v3/responses}")
    private String endpoint;

    @Value("${app.llm.ark.timeout-seconds:${ARK_HTTP_TIMEOUT_SEC:60}}")
    private long timeoutSeconds;

    @Value("${app.llm.ark.max-output-tokens:${ARK_MAX_OUTPUT_TOKENS:1200}}")
    private int maxOutputTokens;

    @Value("${app.llm.ark.seed-env-path:${app.seed-projects.source-path:src/main/resources/vibecoding-seed-works}/MyGame-main/.env.local}")
    private String seedEnvPath;

    public boolean isConfigured() {
        return !effectiveApiKey().isBlank() && !effectiveModel().isBlank();
    }

    public String model() {
        return effectiveModel();
    }

    public String generate(String systemText, String userText, int maxTokens) {
        if (!isConfigured()) {
            throw new RuntimeException("missing_api_key_or_model");
        }
        try {
            String effectiveModel = effectiveModel();
            Map<String, Object> payload = Map.of(
                    "model", effectiveModel,
                    "input", List.of(
                            message("system", systemText),
                            message("user", userText)
                    ),
                    "temperature", 0.2,
                    "max_output_tokens", Math.min(Math.max(maxTokens, 128), maxOutputTokens)
            );
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(endpoint))
                    .timeout(Duration.ofSeconds(timeoutSeconds))
                    .header("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                    .header("Authorization", "Bearer " + effectiveApiKey())
                    .POST(HttpRequest.BodyPublishers.ofString(objectMapper.writeValueAsString(payload)))
                    .build();
            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            JsonNode json = objectMapper.readTree(response.body());
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                String error = extractError(json);
                throw new RuntimeException("ARK_HTTP_" + response.statusCode() + (error.isBlank() ? "" : ":" + error));
            }
            String text = extractText(json);
            if (text.isBlank()) {
                throw new RuntimeException("unexpected_response:" + responseShape(json));
            }
            return text;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new RuntimeException("llm_interrupted", e);
        } catch (Exception e) {
            throw new RuntimeException("llm_call_failed:" + e.getMessage(), e);
        }
    }

    public Map<String, String> env() {
        if (!isConfigured()) {
            return Map.of();
        }
        String effectiveApiKey = effectiveApiKey();
        String effectiveModel = effectiveModel();
        return Map.of(
                "ARK_API_KEY", effectiveApiKey,
                "VOLCENGINE_API_KEY", effectiveApiKey,
                "ARK_MODEL_ID", effectiveModel,
                "ARK_DEFAULT_MODEL", effectiveModel,
                "ARK_MODEL", effectiveModel,
                "LLM_PROVIDER", "ark",
                "LIAR_BOT_LLM", "1",
                "ARK_HTTP_TIMEOUT_SEC", String.valueOf(timeoutSeconds),
                "ARK_MAX_OUTPUT_TOKENS", String.valueOf(maxOutputTokens)
        );
    }

    private String effectiveApiKey() {
        return firstNonBlank(apiKey, seedEnv().get("ARK_API_KEY"), seedEnv().get("VOLCENGINE_API_KEY"));
    }

    private String effectiveModel() {
        return firstNonBlank(model, seedEnv().get("ARK_MODEL_ID"), seedEnv().get("ARK_DEFAULT_MODEL"),
                seedEnv().get("ARK_MODEL"), "doubao-seed-2-0-pro-260215");
    }

    private Map<String, String> seedEnv() {
        if (seedEnvPath == null || seedEnvPath.isBlank()) {
            return Map.of();
        }
        Path path = Path.of(seedEnvPath).toAbsolutePath().normalize();
        if (!Files.exists(path)) {
            return Map.of();
        }
        try {
            Map<String, String> values = new LinkedHashMap<>();
            for (String line : Files.readAllLines(path)) {
                String trimmed = line.trim();
                if (trimmed.isBlank() || trimmed.startsWith("#") || !trimmed.contains("=")) {
                    continue;
                }
                int index = trimmed.indexOf('=');
                String key = trimmed.substring(0, index).trim();
                String value = unquote(trimmed.substring(index + 1).trim());
                if (!key.isBlank()) {
                    values.put(key, value);
                }
            }
            return values;
        } catch (Exception e) {
            return Map.of();
        }
    }

    private String firstNonBlank(String... values) {
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                return value;
            }
        }
        return "";
    }

    private String unquote(String value) {
        if (value.length() >= 2
                && (value.startsWith("\"") && value.endsWith("\"")
                || value.startsWith("'") && value.endsWith("'"))) {
            return value.substring(1, value.length() - 1);
        }
        return value;
    }

    private Map<String, Object> message(String role, String text) {
        return Map.of(
                "role", role,
                "content", List.of(Map.of("type", "input_text", "text", text))
        );
    }

    private String extractText(JsonNode data) {
        if (data == null || data.isNull()) {
            return "";
        }
        if (data.hasNonNull("output_text")) {
            return data.get("output_text").asText("");
        }
        List<String> choiceTexts = new ArrayList<>();
        JsonNode choices = data.get("choices");
        if (choices != null && choices.isArray()) {
            for (JsonNode choice : choices) {
                JsonNode message = choice.get("message");
                if (message != null) {
                    appendTextValue(choiceTexts, message.get("content"));
                }
                appendTextValue(choiceTexts, choice.get("text"));
                JsonNode delta = choice.get("delta");
                if (delta != null) {
                    appendTextValue(choiceTexts, delta.get("content"));
                }
            }
        }
        if (!choiceTexts.isEmpty()) {
            return String.join("\n", choiceTexts).trim();
        }
        List<String> texts = new ArrayList<>();
        List<String> fallbackTexts = new ArrayList<>();
        JsonNode output = data.get("output");
        if (output != null && output.isArray()) {
            for (JsonNode item : output) {
                appendSummaryText(fallbackTexts, item.get("summary"));
                JsonNode content = item.get("content");
                if (content == null || !content.isArray()) {
                    appendTextValue(texts, item.get("text"));
                    continue;
                }
                for (JsonNode block : content) {
                    appendTextValue(texts, block.get("text"));
                    appendTextValue(texts, block.get("output_text"));
                    appendTextValue(texts, block.get("content"));
                }
            }
        }
        if (!texts.isEmpty()) {
            return String.join("\n", texts).trim();
        }
        if (!fallbackTexts.isEmpty()) {
            return String.join("\n", fallbackTexts).trim();
        }
        List<String> recursive = new ArrayList<>();
        collectTextFields(data, recursive, 0);
        return String.join("\n", recursive).trim();
    }

    private void appendSummaryText(List<String> target, JsonNode summary) {
        if (summary == null || !summary.isArray()) {
            return;
        }
        for (JsonNode block : summary) {
            appendTextValue(target, block.get("text"));
        }
    }

    private void appendTextValue(List<String> target, JsonNode node) {
        if (node == null || node.isNull()) {
            return;
        }
        if (node.isTextual()) {
            String value = node.asText("");
            if (!value.isBlank()) {
                target.add(value);
            }
            return;
        }
        if (node.isArray()) {
            for (JsonNode item : node) {
                appendTextValue(target, item);
            }
            return;
        }
        if (node.isObject()) {
            appendTextValue(target, node.get("text"));
            appendTextValue(target, node.get("output_text"));
            appendTextValue(target, node.get("content"));
        }
    }

    private void collectTextFields(JsonNode node, List<String> target, int depth) {
        if (node == null || node.isNull() || depth > 5 || target.size() >= 12) {
            return;
        }
        if (node.isObject()) {
            appendTextValue(target, node.get("output_text"));
            appendTextValue(target, node.get("text"));
            appendTextValue(target, node.get("content"));
            node.fields().forEachRemaining(entry -> collectTextFields(entry.getValue(), target, depth + 1));
        } else if (node.isArray()) {
            for (JsonNode item : node) {
                collectTextFields(item, target, depth + 1);
            }
        }
    }

    private String responseShape(JsonNode data) {
        if (data == null || data.isNull()) {
            return "null";
        }
        String raw = data.toString();
        return raw.length() <= 800 ? raw : raw.substring(0, 800) + "...<truncated>";
    }

    private String extractError(JsonNode data) {
        JsonNode error = data.get("error");
        if (error == null) {
            return "";
        }
        if (error.isTextual()) {
            return error.asText();
        }
        if (error.hasNonNull("message")) {
            return error.get("message").asText();
        }
        return error.toString();
    }
}
