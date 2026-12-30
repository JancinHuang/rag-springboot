package com.ragkb.dto;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Read-only view of the current process configuration for GET /api/v1/system/settings.
 * Secrets (passwords, API keys) are never included; only "configured" booleans.
 */
public class SystemSettingsResponse {

    private ServerSettings server = new ServerSettings();
    private Map<String, String> engine = new LinkedHashMap<>();
    private ChatSettings chat = new ChatSettings();
    private RetrievalSettings retrieval = new RetrievalSettings();
    private LlmSettings llm = new LlmSettings();
    private EmbeddingSettings embedding = new EmbeddingSettings();
    private RerankerSettings reranker = new RerankerSettings();
    private StorageSettings storage = new StorageSettings();
    private DatasourceSettings mysql = new DatasourceSettings();
    private DatasourceSettings postgres = new DatasourceSettings();

    public ServerSettings getServer() {
        return server;
    }

    public void setServer(ServerSettings server) {
        this.server = server;
    }

    public Map<String, String> getEngine() {
        return engine;
    }

    public void setEngine(Map<String, String> engine) {
        this.engine = engine;
    }

    public ChatSettings getChat() {
        return chat;
    }

    public void setChat(ChatSettings chat) {
        this.chat = chat;
    }

    public RetrievalSettings getRetrieval() {
        return retrieval;
    }

    public void setRetrieval(RetrievalSettings retrieval) {
        this.retrieval = retrieval;
    }

    public LlmSettings getLlm() {
        return llm;
    }

    public void setLlm(LlmSettings llm) {
        this.llm = llm;
    }

    public EmbeddingSettings getEmbedding() {
        return embedding;
    }

    public void setEmbedding(EmbeddingSettings embedding) {
        this.embedding = embedding;
    }

    public RerankerSettings getReranker() {
        return reranker;
    }

    public void setReranker(RerankerSettings reranker) {
        this.reranker = reranker;
    }

    public StorageSettings getStorage() {
        return storage;
    }

    public void setStorage(StorageSettings storage) {
        this.storage = storage;
    }

    public DatasourceSettings getMysql() {
        return mysql;
    }

    public void setMysql(DatasourceSettings mysql) {
        this.mysql = mysql;
    }

    public DatasourceSettings getPostgres() {
        return postgres;
    }

    public void setPostgres(DatasourceSettings postgres) {
        this.postgres = postgres;
    }

    public static class ServerSettings {
        private int port;
        private String maxFileSize;
        private String maxRequestSize;

        public int getPort() {
            return port;
        }

        public void setPort(int port) {
            this.port = port;
        }

        public String getMaxFileSize() {
            return maxFileSize;
        }

        public void setMaxFileSize(String maxFileSize) {
            this.maxFileSize = maxFileSize;
        }

        public String getMaxRequestSize() {
            return maxRequestSize;
        }

        public void setMaxRequestSize(String maxRequestSize) {
            this.maxRequestSize = maxRequestSize;
        }
    }

    public static class ChatSettings {
        private long sseTimeoutMs;
        private int historyMessages;
        private boolean queryRewriteEnabled;

        public long getSseTimeoutMs() {
            return sseTimeoutMs;
        }

        public void setSseTimeoutMs(long sseTimeoutMs) {
            this.sseTimeoutMs = sseTimeoutMs;
        }

        public int getHistoryMessages() {
            return historyMessages;
        }

        public void setHistoryMessages(int historyMessages) {
            this.historyMessages = historyMessages;
        }

        public boolean isQueryRewriteEnabled() {
            return queryRewriteEnabled;
        }

        public void setQueryRewriteEnabled(boolean queryRewriteEnabled) {
            this.queryRewriteEnabled = queryRewriteEnabled;
        }
    }

    public static class RetrievalSettings {
        private int defaultTopK;
        private int maxTopK;
        private int defaultRerankTopN;
        private int maxRerankTopN;
        private int maxQueryLength;
        private int rrfK;
        private List<String> modes = new ArrayList<>();
        private Map<String, Boolean> features = new LinkedHashMap<>();

        public int getDefaultTopK() {
            return defaultTopK;
        }

        public void setDefaultTopK(int defaultTopK) {
            this.defaultTopK = defaultTopK;
        }

        public int getMaxTopK() {
            return maxTopK;
        }

        public void setMaxTopK(int maxTopK) {
            this.maxTopK = maxTopK;
        }

        public int getDefaultRerankTopN() {
            return defaultRerankTopN;
        }

        public void setDefaultRerankTopN(int defaultRerankTopN) {
            this.defaultRerankTopN = defaultRerankTopN;
        }

        public int getMaxRerankTopN() {
            return maxRerankTopN;
        }

        public void setMaxRerankTopN(int maxRerankTopN) {
            this.maxRerankTopN = maxRerankTopN;
        }

        public int getMaxQueryLength() {
            return maxQueryLength;
        }

        public void setMaxQueryLength(int maxQueryLength) {
            this.maxQueryLength = maxQueryLength;
        }

        public int getRrfK() {
            return rrfK;
        }

        public void setRrfK(int rrfK) {
            this.rrfK = rrfK;
        }

        public List<String> getModes() {
            return modes;
        }

        public void setModes(List<String> modes) {
            this.modes = modes;
        }

        public Map<String, Boolean> getFeatures() {
            return features;
        }

        public void setFeatures(Map<String, Boolean> features) {
            this.features = features;
        }
    }

    public static class LlmSettings {
        private boolean configured;
        private String model;
        private String baseUrl;
        private boolean apiKeyConfigured;
        private double temperature;
        private int connectTimeoutMs;
        private int responseTimeoutMs;
        private int streamTimeoutMs;

        public boolean isConfigured() {
            return configured;
        }

        public void setConfigured(boolean configured) {
            this.configured = configured;
        }

        public String getModel() {
            return model;
        }

        public void setModel(String model) {
            this.model = model;
        }

        public String getBaseUrl() {
            return baseUrl;
        }

        public void setBaseUrl(String baseUrl) {
            this.baseUrl = baseUrl;
        }

        public boolean isApiKeyConfigured() {
            return apiKeyConfigured;
        }

        public void setApiKeyConfigured(boolean apiKeyConfigured) {
            this.apiKeyConfigured = apiKeyConfigured;
        }

        public double getTemperature() {
            return temperature;
        }

        public void setTemperature(double temperature) {
            this.temperature = temperature;
        }

        public int getConnectTimeoutMs() {
            return connectTimeoutMs;
        }

        public void setConnectTimeoutMs(int connectTimeoutMs) {
            this.connectTimeoutMs = connectTimeoutMs;
        }

        public int getResponseTimeoutMs() {
            return responseTimeoutMs;
        }

        public void setResponseTimeoutMs(int responseTimeoutMs) {
            this.responseTimeoutMs = responseTimeoutMs;
        }

        public int getStreamTimeoutMs() {
            return streamTimeoutMs;
        }

        public void setStreamTimeoutMs(int streamTimeoutMs) {
            this.streamTimeoutMs = streamTimeoutMs;
        }
    }

    public static class EmbeddingSettings {
        private String provider;
        private boolean configured;
        private String model;
        private String baseUrl;
        private boolean apiKeyConfigured;
        private int dimension;
        private int batchSize;
        private int connectTimeoutMs;
        private int readTimeoutMs;
        private int maxRetries;
        private long retryBackoffMs;

        public String getProvider() {
            return provider;
        }

        public void setProvider(String provider) {
            this.provider = provider;
        }

        public boolean isConfigured() {
            return configured;
        }

        public void setConfigured(boolean configured) {
            this.configured = configured;
        }

        public String getModel() {
            return model;
        }

        public void setModel(String model) {
            this.model = model;
        }

        public String getBaseUrl() {
            return baseUrl;
        }

        public void setBaseUrl(String baseUrl) {
            this.baseUrl = baseUrl;
        }

        public boolean isApiKeyConfigured() {
            return apiKeyConfigured;
        }

        public void setApiKeyConfigured(boolean apiKeyConfigured) {
            this.apiKeyConfigured = apiKeyConfigured;
        }

        public int getDimension() {
            return dimension;
        }

        public void setDimension(int dimension) {
            this.dimension = dimension;
        }

        public int getBatchSize() {
            return batchSize;
        }

        public void setBatchSize(int batchSize) {
            this.batchSize = batchSize;
        }

        public int getConnectTimeoutMs() {
            return connectTimeoutMs;
        }

        public void setConnectTimeoutMs(int connectTimeoutMs) {
            this.connectTimeoutMs = connectTimeoutMs;
        }

        public int getReadTimeoutMs() {
            return readTimeoutMs;
        }

        public void setReadTimeoutMs(int readTimeoutMs) {
            this.readTimeoutMs = readTimeoutMs;
        }

        public int getMaxRetries() {
            return maxRetries;
        }

        public void setMaxRetries(int maxRetries) {
            this.maxRetries = maxRetries;
        }

        public long getRetryBackoffMs() {
            return retryBackoffMs;
        }

        public void setRetryBackoffMs(long retryBackoffMs) {
            this.retryBackoffMs = retryBackoffMs;
        }
    }

    public static class RerankerSettings {
        private boolean configured;
        private String provider;
        private String model;
        private String url;
        private boolean apiKeyConfigured;
        private int connectTimeoutMs;
        private int readTimeoutMs;

        public boolean isConfigured() {
            return configured;
        }

        public void setConfigured(boolean configured) {
            this.configured = configured;
        }

        public String getProvider() {
            return provider;
        }

        public void setProvider(String provider) {
            this.provider = provider;
        }

        public boolean isApiKeyConfigured() {
            return apiKeyConfigured;
        }

        public void setApiKeyConfigured(boolean apiKeyConfigured) {
            this.apiKeyConfigured = apiKeyConfigured;
        }

        public String getModel() {
            return model;
        }

        public void setModel(String model) {
            this.model = model;
        }

        public String getUrl() {
            return url;
        }

        public void setUrl(String url) {
            this.url = url;
        }

        public int getConnectTimeoutMs() {
            return connectTimeoutMs;
        }

        public void setConnectTimeoutMs(int connectTimeoutMs) {
            this.connectTimeoutMs = connectTimeoutMs;
        }

        public int getReadTimeoutMs() {
            return readTimeoutMs;
        }

        public void setReadTimeoutMs(int readTimeoutMs) {
            this.readTimeoutMs = readTimeoutMs;
        }
    }

    public static class StorageSettings {
        private String uploadRoot;
        private String bm25IndexPath;

        public String getUploadRoot() {
            return uploadRoot;
        }

        public void setUploadRoot(String uploadRoot) {
            this.uploadRoot = uploadRoot;
        }

        public String getBm25IndexPath() {
            return bm25IndexPath;
        }

        public void setBm25IndexPath(String bm25IndexPath) {
            this.bm25IndexPath = bm25IndexPath;
        }
    }

    public static class DatasourceSettings {
        private String host;
        private String port;
        private String database;
        private String status;

        public String getHost() {
            return host;
        }

        public void setHost(String host) {
            this.host = host;
        }

        public String getPort() {
            return port;
        }

        public void setPort(String port) {
            this.port = port;
        }

        public String getDatabase() {
            return database;
        }

        public void setDatabase(String database) {
            this.database = database;
        }

        public String getStatus() {
            return status;
        }

        public void setStatus(String status) {
            this.status = status;
        }
    }
}
