package com.ragkb.chat;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Collections;
import java.util.List;
import java.util.function.Consumer;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.ragkb.config.LlmProperties;

/**
 * OpenAI-compatible streaming chat client:
 * POST {LLM_BASE_URL}/chat/completions with stream=true and enable_thinking=false.
 * Emits choices[0].delta.content fragments to the callback.
 */
@Component
public class LlmClient {

    private static final Logger log = LoggerFactory.getLogger(LlmClient.class);

    private final LlmProperties properties;
    private final String baseUrl;
    private final String apiKey;
    private final String model;
    private final ObjectMapper objectMapper = new ObjectMapper();
    private final HttpClient httpClient;

    public LlmClient(LlmProperties properties,
                     @Value("${LLM_BASE_URL:}") String baseUrl,
                     @Value("${LLM_API_KEY:}") String apiKey,
                     @Value("${LLM_MODEL:}") String model) {
        this.properties = properties;
        this.baseUrl = baseUrl == null ? "" : baseUrl.trim();
        this.apiKey = apiKey == null ? "" : apiKey.trim();
        this.model = model == null ? "" : model.trim();
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofMillis(properties.getConnectTimeoutMs()))
                .build();
    }

    public boolean isConfigured() {
        return !baseUrl.isEmpty() && !apiKey.isEmpty() && !model.isEmpty();
    }

    /**
     * Streams a chat completion without prior history.
     */
    public void streamCompletion(String systemPrompt, String userPrompt, Consumer<String> onDelta) {
        streamCompletion(systemPrompt, Collections.emptyList(), userPrompt, onDelta);
    }

    /**
     * Streams a chat completion (system prompt, prior history messages, current user prompt)
     * and invokes onDelta for every non-empty content fragment.
     * Throws LlmException on configuration/HTTP/timeout/IO failures.
     */
    public void streamCompletion(String systemPrompt, List<LlmMessage> history, String userPrompt,
                                 Consumer<String> onDelta) {
        if (!isConfigured()) {
            throw new LlmException(503, "LLM is not configured: set LLM_MODEL, LLM_BASE_URL and LLM_API_KEY");
        }
        String endpoint = baseUrl.replaceAll("/+$", "") + "/chat/completions";
        String body = buildRequestJson(systemPrompt, history, userPrompt, true);
        HttpRequest request = HttpRequest.newBuilder(URI.create(endpoint))
                .timeout(Duration.ofMillis(properties.getResponseTimeoutMs()))
                .header("Content-Type", "application/json")
                .header("Accept", "text/event-stream")
                .header("Authorization", "Bearer " + apiKey)
                .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                .build();

        HttpResponse<InputStream> response;
        try {
            response = httpClient.send(request, HttpResponse.BodyHandlers.ofInputStream());
        } catch (HttpTimeoutException ex) {
            throw new LlmException(504, "LLM request timed out: " + describe(ex), ex);
        } catch (IOException ex) {
            throw new LlmException(502, "LLM request IO error: " + describe(ex), ex);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new LlmException(500, "LLM request interrupted", ex);
        }

        int status = response.statusCode();
        if (status < 200 || status >= 300) {
            String errorBody;
            try (InputStream in = response.body()) {
                errorBody = abbreviate(new String(in.readNBytes(2048), StandardCharsets.UTF_8));
            } catch (IOException ignored) {
                errorBody = "";
            }
            throw new LlmException(status, "LLM request failed: status=" + status + ", body=" + errorBody);
        }

        long startNanos = System.nanoTime();
        try (InputStream in = response.body();
             BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (Duration.ofNanos(System.nanoTime() - startNanos).toMillis() > properties.getStreamTimeoutMs()) {
                    throw new LlmException(504, "LLM stream timed out");
                }
                String trimmed = line.trim();
                if (trimmed.isEmpty() || trimmed.startsWith(":")) {
                    continue;
                }
                if (!trimmed.startsWith("data:")) {
                    continue;
                }
                String payload = trimmed.substring(5).trim();
                if (payload.isEmpty()) {
                    continue;
                }
                if ("[DONE]".equals(payload)) {
                    break;
                }
                handleChunk(payload, onDelta);
            }
        } catch (LlmException ex) {
            throw ex;
        } catch (IOException ex) {
            throw new LlmException(502, "LLM stream IO error: " + describe(ex), ex);
        }
    }

    /**
     * Non-streaming chat completion (stream=false) without history: returns
     * choices[0].message.content. Used for auxiliary calls such as query rewriting and
     * suggested follow-up questions. Throws LlmException on configuration/HTTP/timeout/IO
     * or response parsing failures.
     */
    public String complete(String systemPrompt, String userPrompt) {
        if (!isConfigured()) {
            throw new LlmException(503, "LLM is not configured: set LLM_MODEL, LLM_BASE_URL and LLM_API_KEY");
        }
        String endpoint = baseUrl.replaceAll("/+$", "") + "/chat/completions";
        String body = buildRequestJson(systemPrompt, Collections.emptyList(), userPrompt, false);
        HttpRequest request = HttpRequest.newBuilder(URI.create(endpoint))
                .timeout(Duration.ofMillis(properties.getResponseTimeoutMs()))
                .header("Content-Type", "application/json")
                .header("Accept", "application/json")
                .header("Authorization", "Bearer " + apiKey)
                .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                .build();

        HttpResponse<String> response;
        try {
            response = httpClient.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        } catch (HttpTimeoutException ex) {
            throw new LlmException(504, "LLM request timed out: " + describe(ex), ex);
        } catch (IOException ex) {
            throw new LlmException(502, "LLM request IO error: " + describe(ex), ex);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new LlmException(500, "LLM request interrupted", ex);
        }

        int status = response.statusCode();
        String responseBody = response.body() == null ? "" : response.body();
        if (status < 200 || status >= 300) {
            throw new LlmException(status, "LLM request failed: status=" + status
                    + ", body=" + abbreviate(responseBody));
        }
        JsonNode root;
        try {
            root = objectMapper.readTree(responseBody);
        } catch (Exception ex) {
            throw new LlmException(502, "LLM response is not valid JSON: " + abbreviate(responseBody), ex);
        }
        JsonNode error = root.path("error");
        if (error.isObject()) {
            throw new LlmException(502, "LLM response error: " + abbreviate(error.toString()));
        }
        JsonNode contentNode = root.path("choices").path(0).path("message").path("content");
        return contentNode.isTextual() ? contentNode.asText() : "";
    }

    private void handleChunk(String payload, Consumer<String> onDelta) {
        JsonNode root;
        try {
            root = objectMapper.readTree(payload);
        } catch (Exception ex) {
            log.warn("Skipping unparseable LLM stream chunk: {}", abbreviate(payload));
            return;
        }
        JsonNode error = root.path("error");
        if (error.isObject()) {
            throw new LlmException(502, "LLM stream error: " + abbreviate(error.toString()));
        }
        JsonNode choices = root.path("choices");
        if (!choices.isArray() || choices.isEmpty()) {
            return;
        }
        JsonNode contentNode = choices.get(0).path("delta").path("content");
        if (contentNode.isTextual()) {
            String text = contentNode.asText();
            if (!text.isEmpty()) {
                onDelta.accept(text);
            }
        }
    }

    private String buildRequestJson(String systemPrompt, List<LlmMessage> history, String userPrompt,
                                    boolean stream) {
        ObjectNode root = objectMapper.createObjectNode();
        root.put("model", model);
        root.put("stream", stream);
        root.put("enable_thinking", false);
        root.put("temperature", properties.getTemperature());
        ArrayNode messages = root.putArray("messages");
        ObjectNode system = messages.addObject();
        system.put("role", "system");
        system.put("content", systemPrompt == null ? "" : systemPrompt);
        if (history != null) {
            for (LlmMessage message : history) {
                if (message == null) {
                    continue;
                }
                ObjectNode historyNode = messages.addObject();
                historyNode.put("role", message.getRole() == null ? "user" : message.getRole());
                historyNode.put("content", message.getContent() == null ? "" : message.getContent());
            }
        }
        ObjectNode user = messages.addObject();
        user.put("role", "user");
        user.put("content", userPrompt == null ? "" : userPrompt);
        try {
            return objectMapper.writeValueAsString(root);
        } catch (IOException ex) {
            throw new LlmException(500, "Failed to serialize LLM request", ex);
        }
    }

    private String describe(Throwable ex) {
        String message = ex.getMessage();
        return message == null || message.isBlank() ? ex.getClass().getSimpleName() : message;
    }

    private String abbreviate(String value) {
        if (value == null) {
            return "";
        }
        String trimmed = value.trim();
        return trimmed.length() <= 300 ? trimmed : trimmed.substring(0, 300) + "...";
    }
}
