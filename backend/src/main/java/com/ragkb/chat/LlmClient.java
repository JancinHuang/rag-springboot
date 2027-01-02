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
 * POST {LLM_BASE_URL}/chat/completions with stream=true and enable_thinking taken from
 * app.llm.enable-thinking (default false). Emits choices[0].delta.content fragments to the
 * callback.
 *
 * Transient IO failures (typically "Connection reset" when a pooled keep-alive socket was
 * closed by the upstream gateway) are retried up to app.llm.max-retries times with
 * exponential backoff. A streaming retry only happens while no content fragment has been
 * emitted yet, so the client never sees duplicated answer text.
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

        int maxAttempts = Math.max(1, properties.getMaxRetries() + 1);
        LlmException lastFailure = null;
        for (int attempt = 0; attempt < maxAttempts; attempt++) {
            boolean[] anyDelta = {false};
            boolean streamStarted = false;
            try {
                HttpResponse<InputStream> response =
                        httpClient.send(request, HttpResponse.BodyHandlers.ofInputStream());
                int status = response.statusCode();
                if (status < 200 || status >= 300) {
                    String errorBody = readBodyQuietly(response.body());
                    LlmException failure = new LlmException(status,
                            "LLM request failed: status=" + status + ", body=" + abbreviate(errorBody));
                    if (isRetryableStatus(status) && attempt < maxAttempts - 1) {
                        lastFailure = failure;
                        log.warn("LLM request failed with retryable status {} (attempt {}/{}); retrying",
                                status, attempt + 1, maxAttempts);
                        sleepBeforeRetry(attempt);
                        continue;
                    }
                    throw failure;
                }
                streamStarted = true;
                long startNanos = System.nanoTime();
                try (InputStream in = response.body();
                     BufferedReader reader = new BufferedReader(
                             new InputStreamReader(in, StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = reader.readLine()) != null) {
                        if (Duration.ofNanos(System.nanoTime() - startNanos).toMillis()
                                > properties.getStreamTimeoutMs()) {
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
                        handleChunk(payload, text -> {
                            anyDelta[0] = true;
                            onDelta.accept(text);
                        });
                    }
                }
                return;
            } catch (HttpTimeoutException ex) {
                throw new LlmException(504, "LLM request timed out: " + describe(ex), ex);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                throw new LlmException(500, "LLM request interrupted", ex);
            } catch (IOException ex) {
                lastFailure = new LlmException(502,
                        (streamStarted ? "LLM stream IO error: " : "LLM request IO error: ")
                                + describe(ex), ex);
                if (!anyDelta[0] && attempt < maxAttempts - 1) {
                    log.warn("LLM {} IO error (attempt {}/{}): {}; retrying",
                            streamStarted ? "stream" : "request", attempt + 1, maxAttempts, describe(ex));
                    sleepBeforeRetry(attempt);
                    continue;
                }
                throw lastFailure;
            } catch (LlmException ex) {
                throw ex;
            }
        }
        throw lastFailure != null ? lastFailure : new LlmException(502, "LLM request failed");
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

        int maxAttempts = Math.max(1, properties.getMaxRetries() + 1);
        LlmException lastFailure = null;
        for (int attempt = 0; attempt < maxAttempts; attempt++) {
            try {
                HttpResponse<String> response = httpClient.send(request,
                        HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
                int status = response.statusCode();
                String responseBody = response.body() == null ? "" : response.body();
                if (status < 200 || status >= 300) {
                    LlmException failure = new LlmException(status, "LLM request failed: status=" + status
                            + ", body=" + abbreviate(responseBody));
                    if (isRetryableStatus(status) && attempt < maxAttempts - 1) {
                        lastFailure = failure;
                        log.warn("LLM request failed with retryable status {} (attempt {}/{}); retrying",
                                status, attempt + 1, maxAttempts);
                        sleepBeforeRetry(attempt);
                        continue;
                    }
                    throw failure;
                }
                JsonNode root;
                try {
                    root = objectMapper.readTree(responseBody);
                } catch (Exception ex) {
                    throw new LlmException(502, "LLM response is not valid JSON: "
                            + abbreviate(responseBody), ex);
                }
                JsonNode error = root.path("error");
                if (error.isObject()) {
                    throw new LlmException(502, "LLM response error: " + abbreviate(error.toString()));
                }
                JsonNode contentNode = root.path("choices").path(0).path("message").path("content");
                return contentNode.isTextual() ? contentNode.asText() : "";
            } catch (HttpTimeoutException ex) {
                throw new LlmException(504, "LLM request timed out: " + describe(ex), ex);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                throw new LlmException(500, "LLM request interrupted", ex);
            } catch (IOException ex) {
                lastFailure = new LlmException(502, "LLM request IO error: " + describe(ex), ex);
                if (attempt < maxAttempts - 1) {
                    log.warn("LLM request IO error (attempt {}/{}): {}; retrying",
                            attempt + 1, maxAttempts, describe(ex));
                    sleepBeforeRetry(attempt);
                    continue;
                }
                throw lastFailure;
            }
        }
        throw lastFailure != null ? lastFailure : new LlmException(502, "LLM request failed");
    }

    /** Retries only transient upstream statuses; 4xx client/auth errors fail immediately. */
    private boolean isRetryableStatus(int status) {
        return status == 429 || status >= 500;
    }

    /** Exponential backoff; interruption aborts the retry loop. */
    private void sleepBeforeRetry(int attempt) {
        long delay = properties.getRetryBackoffMs() * (1L << attempt);
        if (delay <= 0) {
            return;
        }
        try {
            Thread.sleep(delay);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new LlmException(500, "LLM retry backoff interrupted", ex);
        }
    }

    private String readBodyQuietly(InputStream in) {
        if (in == null) {
            return "";
        }
        try (InputStream body = in) {
            return new String(body.readNBytes(2048), StandardCharsets.UTF_8);
        } catch (IOException ex) {
            return "";
        }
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
        root.put("enable_thinking", properties.isEnableThinking());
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
