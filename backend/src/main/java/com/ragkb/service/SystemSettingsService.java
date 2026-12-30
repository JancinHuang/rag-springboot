package com.ragkb.service;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import com.ragkb.chat.LlmClient;
import com.ragkb.common.RetrievalMode;
import com.ragkb.config.Bm25IndexProperties;
import com.ragkb.config.ChatProperties;
import com.ragkb.config.EmbeddingProperties;
import com.ragkb.config.LlmProperties;
import com.ragkb.config.RerankerProperties;
import com.ragkb.config.RrfProperties;
import com.ragkb.config.StorageProperties;
import com.ragkb.dto.SystemSettingsResponse;
import com.ragkb.dto.SystemSettingsResponse.ChatSettings;
import com.ragkb.dto.SystemSettingsResponse.DatasourceSettings;
import com.ragkb.dto.SystemSettingsResponse.EmbeddingSettings;
import com.ragkb.dto.SystemSettingsResponse.LlmSettings;
import com.ragkb.dto.SystemSettingsResponse.RerankerSettings;
import com.ragkb.dto.SystemSettingsResponse.RetrievalSettings;
import com.ragkb.dto.SystemSettingsResponse.ServerSettings;
import com.ragkb.dto.SystemSettingsResponse.StorageSettings;

/**
 * Assembles the sanitized read-only system settings view (GET /api/v1/system/settings).
 * Credentials and API keys are never returned; only boolean "configured" flags.
 */
@Service
public class SystemSettingsService {

    private static final int VECTOR_DIMENSION = 1024;

    private final ChatProperties chatProperties;
    private final LlmProperties llmProperties;
    private final EmbeddingProperties embeddingProperties;
    private final RerankerProperties rerankerProperties;
    private final RrfProperties rrfProperties;
    private final Bm25IndexProperties bm25IndexProperties;
    private final StorageProperties storageProperties;
    private final LlmClient llmClient;
    private final JdbcTemplate mysqlJdbcTemplate;
    private final JdbcTemplate postgresJdbcTemplate;

    private final int serverPort;
    private final String maxFileSize;
    private final String maxRequestSize;
    private final String llmModel;
    private final String llmBaseUrl;
    private final String llmApiKey;
    private final String embeddingProvider;
    private final String embeddingModel;
    private final String embeddingBaseUrl;
    private final String embeddingApiKey;
    private final String rerankerUrl;
    private final String rerankerApiKey;
    private final String mysqlHost;
    private final String mysqlPort;
    private final String mysqlDb;
    private final String pgHost;
    private final String pgPort;
    private final String pgDb;

    public SystemSettingsService(
            ChatProperties chatProperties,
            LlmProperties llmProperties,
            EmbeddingProperties embeddingProperties,
            RerankerProperties rerankerProperties,
            RrfProperties rrfProperties,
            Bm25IndexProperties bm25IndexProperties,
            StorageProperties storageProperties,
            LlmClient llmClient,
            @Qualifier("mysqlJdbcTemplate") JdbcTemplate mysqlJdbcTemplate,
            @Qualifier("postgresJdbcTemplate") JdbcTemplate postgresJdbcTemplate,
            @Value("${server.port:8080}") int serverPort,
            @Value("${spring.servlet.multipart.max-file-size:100MB}") String maxFileSize,
            @Value("${spring.servlet.multipart.max-request-size:120MB}") String maxRequestSize,
            @Value("${LLM_MODEL:}") String llmModel,
            @Value("${LLM_BASE_URL:}") String llmBaseUrl,
            @Value("${LLM_API_KEY:}") String llmApiKey,
            @Value("${EMBEDDING_PROVIDER:placeholder}") String embeddingProvider,
            @Value("${EMBEDDING_MODEL:}") String embeddingModel,
            @Value("${EMBEDDING_BASE_URL:}") String embeddingBaseUrl,
            @Value("${EMBEDDING_API_KEY:}") String embeddingApiKey,
            @Value("${RERANKER_URL:}") String rerankerUrl,
            @Value("${RERANKER_API_KEY:}") String rerankerApiKey,
            @Value("${MYSQL_HOST:127.0.0.1}") String mysqlHost,
            @Value("${MYSQL_PORT:3306}") String mysqlPort,
            @Value("${MYSQL_DB:rag_meta}") String mysqlDb,
            @Value("${DB_HOST:127.0.0.1}") String pgHost,
            @Value("${DB_PORT:5432}") String pgPort,
            @Value("${DB_NAME:rag_kb}") String pgDb) {
        this.chatProperties = chatProperties;
        this.llmProperties = llmProperties;
        this.embeddingProperties = embeddingProperties;
        this.rerankerProperties = rerankerProperties;
        this.rrfProperties = rrfProperties;
        this.bm25IndexProperties = bm25IndexProperties;
        this.storageProperties = storageProperties;
        this.llmClient = llmClient;
        this.mysqlJdbcTemplate = mysqlJdbcTemplate;
        this.postgresJdbcTemplate = postgresJdbcTemplate;
        this.serverPort = serverPort;
        this.maxFileSize = maxFileSize;
        this.maxRequestSize = maxRequestSize;
        this.llmModel = trim(llmModel);
        this.llmBaseUrl = trim(llmBaseUrl);
        this.llmApiKey = trim(llmApiKey);
        this.embeddingProvider = trim(embeddingProvider).isEmpty() ? "placeholder" : trim(embeddingProvider);
        this.embeddingModel = trim(embeddingModel);
        this.embeddingBaseUrl = trim(embeddingBaseUrl);
        this.embeddingApiKey = trim(embeddingApiKey);
        this.rerankerUrl = trim(rerankerUrl);
        this.rerankerApiKey = trim(rerankerApiKey);
        this.mysqlHost = trim(mysqlHost);
        this.mysqlPort = trim(mysqlPort);
        this.mysqlDb = trim(mysqlDb);
        this.pgHost = trim(pgHost);
        this.pgPort = trim(pgPort);
        this.pgDb = trim(pgDb);
    }

    public SystemSettingsResponse settings() {
        SystemSettingsResponse response = new SystemSettingsResponse();
        response.setServer(buildServer());
        response.setEngine(buildEngine());
        response.setChat(buildChat());
        response.setRetrieval(buildRetrieval());
        response.setLlm(buildLlm());
        response.setEmbedding(buildEmbedding());
        response.setReranker(buildReranker());
        response.setStorage(buildStorage());
        response.setMysql(buildDatasource(mysqlJdbcTemplate, mysqlHost, mysqlPort, mysqlDb));
        response.setPostgres(buildDatasource(postgresJdbcTemplate, pgHost, pgPort, pgDb));
        return response;
    }

    private ServerSettings buildServer() {
        ServerSettings server = new ServerSettings();
        server.setPort(serverPort);
        server.setMaxFileSize(maxFileSize);
        server.setMaxRequestSize(maxRequestSize);
        return server;
    }

    private Map<String, String> buildEngine() {
        Map<String, String> engine = new LinkedHashMap<>();
        engine.put("metadataStore", "MySQL 8.0 · rag_meta");
        engine.put("vectorStore", "PostgreSQL + pgvector · rag_kb");
        engine.put("keywordIndex", "Lucene BM25（本地索引）");
        engine.put("fusion", "RRF（k = " + rrfProperties.getK() + "）");
        engine.put("reranker", "Cross-encoder 精排（失败自动降级 HYBRID_RRF）");
        engine.put("chat", "SSE 流式问答 · 推荐追问 · 回答反馈");
        return engine;
    }

    private ChatSettings buildChat() {
        ChatSettings chat = new ChatSettings();
        chat.setSseTimeoutMs(chatProperties.getSseTimeoutMs());
        chat.setHistoryMessages(chatProperties.getHistoryMessages());
        chat.setQueryRewriteEnabled(chatProperties.isQueryRewriteEnabled());
        return chat;
    }

    private RetrievalSettings buildRetrieval() {
        RetrievalSettings retrieval = new RetrievalSettings();
        retrieval.setDefaultTopK(RetrievalService.DEFAULT_TOP_K);
        retrieval.setMaxTopK(RetrievalService.MAX_TOP_K);
        retrieval.setDefaultRerankTopN(RetrievalService.DEFAULT_RERANK_TOP_N);
        retrieval.setMaxRerankTopN(RetrievalService.MAX_RERANK_TOP_N);
        retrieval.setMaxQueryLength(RetrievalService.MAX_QUERY_LENGTH);
        retrieval.setRrfK(rrfProperties.getK());
        List<String> modes = Arrays.stream(RetrievalMode.values()).map(Enum::name).toList();
        retrieval.setModes(modes);
        Map<String, Boolean> features = new LinkedHashMap<>();
        features.put("queryRewrite", chatProperties.isQueryRewriteEnabled());
        features.put("rerank", isRerankerConfigured());
        features.put("citation", true);
        features.put("suggestedQuestions", true);
        features.put("feedback", true);
        retrieval.setFeatures(features);
        return retrieval;
    }

    private LlmSettings buildLlm() {
        LlmSettings llm = new LlmSettings();
        llm.setConfigured(llmClient.isConfigured());
        llm.setModel(llmModel);
        llm.setBaseUrl(sanitizeUrl(llmBaseUrl));
        llm.setApiKeyConfigured(!llmApiKey.isEmpty());
        llm.setTemperature(llmProperties.getTemperature());
        llm.setConnectTimeoutMs(llmProperties.getConnectTimeoutMs());
        llm.setResponseTimeoutMs(llmProperties.getResponseTimeoutMs());
        llm.setStreamTimeoutMs(llmProperties.getStreamTimeoutMs());
        return llm;
    }

    private EmbeddingSettings buildEmbedding() {
        EmbeddingSettings embedding = new EmbeddingSettings();
        embedding.setProvider(embeddingProvider);
        boolean placeholder = "placeholder".equalsIgnoreCase(embeddingProvider);
        embedding.setConfigured(!placeholder && !embeddingModel.isEmpty() && !embeddingBaseUrl.isEmpty());
        embedding.setModel(embeddingModel);
        embedding.setBaseUrl(sanitizeUrl(embeddingBaseUrl));
        embedding.setApiKeyConfigured(!embeddingApiKey.isEmpty());
        embedding.setDimension(VECTOR_DIMENSION);
        embedding.setBatchSize(embeddingProperties.getBatchSize());
        embedding.setConnectTimeoutMs(embeddingProperties.getConnectTimeoutMs());
        embedding.setReadTimeoutMs(embeddingProperties.getReadTimeoutMs());
        embedding.setMaxRetries(embeddingProperties.getMaxRetries());
        embedding.setRetryBackoffMs(embeddingProperties.getRetryBackoffMs());
        return embedding;
    }

    private boolean isRerankerConfigured() {
        if (rerankerUrl.isEmpty()) {
            return false;
        }
        if (rerankerProperties.isLocal()) {
            return true;
        }
        return !rerankerProperties.resolvedModel().isEmpty()
                && !RerankerProperties.resolveApiKey(rerankerApiKey, embeddingApiKey).isEmpty();
    }

    private RerankerSettings buildReranker() {
        RerankerSettings reranker = new RerankerSettings();
        reranker.setConfigured(isRerankerConfigured());
        reranker.setProvider(rerankerProperties.getProvider());
        reranker.setModel(rerankerProperties.resolvedModel());
        reranker.setUrl(sanitizeUrl(rerankerUrl));
        reranker.setApiKeyConfigured(!RerankerProperties.resolveApiKey(rerankerApiKey, embeddingApiKey).isEmpty());
        reranker.setConnectTimeoutMs(rerankerProperties.getConnectTimeoutMs());
        reranker.setReadTimeoutMs(rerankerProperties.getReadTimeoutMs());
        return reranker;
    }

    private StorageSettings buildStorage() {
        StorageSettings storage = new StorageSettings();
        storage.setUploadRoot(storageProperties.getRoot());
        storage.setBm25IndexPath(bm25IndexProperties.getIndexPath());
        return storage;
    }

    private DatasourceSettings buildDatasource(JdbcTemplate jdbcTemplate, String host, String port,
                                               String database) {
        DatasourceSettings settings = new DatasourceSettings();
        settings.setHost(host);
        settings.setPort(port);
        settings.setDatabase(database);
        settings.setStatus(probe(jdbcTemplate));
        return settings;
    }

    private String probe(JdbcTemplate jdbcTemplate) {
        try {
            jdbcTemplate.queryForObject("SELECT 1", Integer.class);
            return "UP";
        } catch (Exception ex) {
            return "DOWN";
        }
    }

    /** Drops any userinfo/query string so credentials embedded in URLs never leak. */
    private String sanitizeUrl(String raw) {
        if (raw == null) {
            return "";
        }
        String url = raw.trim();
        if (url.isEmpty()) {
            return "";
        }
        url = url.replaceAll("(?i)(://)[^/@]+@", "$1");
        int query = url.indexOf('?');
        if (query >= 0) {
            url = url.substring(0, query);
        }
        return url;
    }

    private String trim(String value) {
        return value == null ? "" : value.trim();
    }
}
