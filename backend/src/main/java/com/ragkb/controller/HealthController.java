package com.ragkb.controller;

import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URI;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.ragkb.chat.LlmClient;
import com.ragkb.common.ApiResponse;
import com.ragkb.config.RerankerProperties;

/**
 * Connectivity probe for the two local databases plus lightweight dependency checks
 * (LLM configured flag, local embedding/reranker TCP reachability). The top-level status
 * keeps its original meaning (both databases UP) so existing scripts and the eval runner
 * stay compatible; dependency issues are exposed as separate statuses and warnings.
 */
@RestController
@RequestMapping("/api/v1")
public class HealthController {

    private static final int PROBE_TIMEOUT_MS = 1500;

    private final JdbcTemplate mysqlJdbcTemplate;
    private final JdbcTemplate postgresJdbcTemplate;
    private final LlmClient llmClient;
    private final String embeddingProvider;
    private final String embeddingBaseUrl;
    private final String embeddingModel;
    private final String embeddingApiKey;
    private final RerankerProperties rerankerProperties;
    private final String rerankerUrl;
    private final String rerankerApiKey;

    public HealthController(@Qualifier("mysqlJdbcTemplate") JdbcTemplate mysqlJdbcTemplate,
                            @Qualifier("postgresJdbcTemplate") JdbcTemplate postgresJdbcTemplate,
                            LlmClient llmClient,
                            @Value("${EMBEDDING_PROVIDER:placeholder}") String embeddingProvider,
                            @Value("${EMBEDDING_BASE_URL:}") String embeddingBaseUrl,
                            @Value("${EMBEDDING_MODEL:}") String embeddingModel,
                            @Value("${EMBEDDING_API_KEY:}") String embeddingApiKey,
                            RerankerProperties rerankerProperties,
                            @Value("${RERANKER_URL:}") String rerankerUrl,
                            @Value("${RERANKER_API_KEY:}") String rerankerApiKey) {
        this.mysqlJdbcTemplate = mysqlJdbcTemplate;
        this.postgresJdbcTemplate = postgresJdbcTemplate;
        this.llmClient = llmClient;
        this.embeddingProvider = embeddingProvider;
        this.embeddingBaseUrl = embeddingBaseUrl;
        this.embeddingModel = embeddingModel;
        this.embeddingApiKey = embeddingApiKey;
        this.rerankerProperties = rerankerProperties == null ? new RerankerProperties() : rerankerProperties;
        this.rerankerUrl = rerankerUrl;
        this.rerankerApiKey = rerankerApiKey;
    }

    @GetMapping("/health")
    public ApiResponse<Map<String, Object>> health() {
        Map<String, Object> data = new LinkedHashMap<>();
        List<String> warnings = new ArrayList<>();

        Map<String, Object> mysql = probe(mysqlJdbcTemplate);
        Map<String, Object> postgres = probe(postgresJdbcTemplate);
        boolean mysqlUp = "UP".equals(mysql.get("status"));
        boolean postgresUp = "UP".equals(postgres.get("status"));

        Map<String, Object> llm = new LinkedHashMap<>();
        boolean llmConfigured = llmClient.isConfigured();
        llm.put("configured", llmConfigured);
        llm.put("status", llmConfigured ? "CONFIGURED" : "NOT_CONFIGURED");
        if (!llmConfigured) {
            warnings.add("LLM is not configured (set LLM_MODEL, LLM_BASE_URL and LLM_API_KEY)");
        }

        String provider = trim(embeddingProvider);
        if (provider.isEmpty()) {
            provider = "placeholder";
        }
        Map<String, Object> embedding = new LinkedHashMap<>();
        embedding.put("provider", provider);
        boolean embeddingConfigured = !"placeholder".equalsIgnoreCase(provider)
                && !trim(embeddingModel).isEmpty()
                && !trim(embeddingBaseUrl).isEmpty();
        embedding.put("configured", embeddingConfigured);
        String embeddingStatus;
        if (embeddingConfigured && "ollama".equalsIgnoreCase(provider)) {
            embeddingStatus = probeTcp(embeddingBaseUrl) ? "UP" : "DOWN";
            if ("DOWN".equals(embeddingStatus)) {
                warnings.add("Embedding service is unreachable: " + provider + " at "
                        + sanitizeUrl(embeddingBaseUrl));
            }
        } else if (embeddingConfigured) {
            embeddingStatus = "CONFIGURED";
        } else {
            embeddingStatus = "SKIPPED";
            if (!"placeholder".equalsIgnoreCase(provider)) {
                warnings.add("Embedding is not fully configured (provider=" + provider + ")");
            }
        }
        embedding.put("status", embeddingStatus);

        String rerankerProvider = rerankerProperties.getProvider();
        boolean rerankerLocal = rerankerProperties.isLocal();
        String rerankerModel = rerankerProperties.resolvedModel();
        String rerankerKey = RerankerProperties.resolveApiKey(rerankerApiKey, embeddingApiKey);
        boolean rerankerApiKeyConfigured = !trim(rerankerKey).isEmpty();
        Map<String, Object> reranker = new LinkedHashMap<>();
        boolean rerankerConfigured;
        if (rerankerLocal) {
            rerankerConfigured = !trim(rerankerUrl).isEmpty();
        } else {
            rerankerConfigured = !trim(rerankerUrl).isEmpty()
                    && !trim(rerankerModel).isEmpty()
                    && rerankerApiKeyConfigured;
        }
        reranker.put("configured", rerankerConfigured);
        reranker.put("provider", rerankerProvider);
        reranker.put("model", rerankerModel);
        reranker.put("apiKeyConfigured", rerankerApiKeyConfigured);
        String rerankerStatus;
        if (rerankerConfigured && rerankerLocal) {
            // Local service: lightweight TCP reachability probe.
            rerankerStatus = probeTcp(rerankerUrl) ? "UP" : "DOWN";
            if ("DOWN".equals(rerankerStatus)) {
                warnings.add("Reranker is unreachable at " + sanitizeUrl(rerankerUrl));
            }
        } else if (rerankerConfigured) {
            // Cloud provider: no TCP probe, report CONFIGURED once url/model/key are present.
            rerankerStatus = "CONFIGURED";
        } else {
            rerankerStatus = "SKIPPED";
            if (!rerankerLocal) {
                warnings.add("Reranker is not fully configured (provider=" + rerankerProvider
                        + "; set RERANKER_URL, RERANKER_MODEL and RERANKER_API_KEY or EMBEDDING_API_KEY)");
            }
        }
        reranker.put("status", rerankerStatus);

        data.put("status", mysqlUp && postgresUp ? "UP" : "DEGRADED");
        data.put("mysql", mysql);
        data.put("postgres", postgres);
        data.put("llm", llm);
        data.put("embedding", embedding);
        data.put("reranker", reranker);
        data.put("warnings", warnings);
        return ApiResponse.ok(data);
    }

    private Map<String, Object> probe(JdbcTemplate jdbcTemplate) {
        Map<String, Object> result = new LinkedHashMap<>();
        try {
            jdbcTemplate.queryForObject("SELECT 1", Integer.class);
            result.put("status", "UP");
        } catch (Exception ex) {
            result.put("status", "DOWN");
            // Public endpoint: do not expose JDBC/SQL error details to anonymous callers.
            result.put("error", "Database is unreachable");
        }
        return result;
    }

    /** Lightweight TCP reachability check (no HTTP request / model invocation). */
    private boolean probeTcp(String rawUrl) {
        try {
            URI uri = URI.create(rawUrl.trim());
            String host = uri.getHost();
            if (host == null || host.isEmpty()) {
                return false;
            }
            int port = uri.getPort();
            if (port < 0) {
                port = "https".equalsIgnoreCase(uri.getScheme()) ? 443 : 80;
            }
            try (Socket socket = new Socket()) {
                socket.connect(new InetSocketAddress(host, port), PROBE_TIMEOUT_MS);
                return true;
            }
        } catch (Exception ex) {
            return false;
        }
    }

    private String sanitizeUrl(String raw) {
        if (raw == null) {
            return "";
        }
        String url = raw.trim().replaceAll("(?i)(://)[^/@]+@", "$1");
        int query = url.indexOf('?');
        return query >= 0 ? url.substring(0, query) : url;
    }

    private String trim(String value) {
        return value == null ? "" : value.trim();
    }
}
