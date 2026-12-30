package com.ragkb.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ragkb.chat.LlmClient;
import com.ragkb.config.Bm25IndexProperties;
import com.ragkb.config.ChatProperties;
import com.ragkb.config.EmbeddingProperties;
import com.ragkb.config.LlmProperties;
import com.ragkb.config.RerankerProperties;
import com.ragkb.config.RrfProperties;
import com.ragkb.config.StorageProperties;
import com.ragkb.dto.SystemSettingsResponse;

class SystemSettingsServiceTest {

    @Test
    void settingsAreSanitizedAndNeverExposeSecrets() throws Exception {
        ChatProperties chat = new ChatProperties();
        chat.setQueryRewriteEnabled(true);
        LlmProperties llm = new LlmProperties();
        llm.setTemperature(0.25);
        EmbeddingProperties embedding = new EmbeddingProperties();
        embedding.setBatchSize(10);
        RerankerProperties reranker = new RerankerProperties();
        reranker.setModel("qllama/bge-reranker-v2-m3");
        RrfProperties rrf = new RrfProperties();
        rrf.setK(60);
        Bm25IndexProperties bm25 = new Bm25IndexProperties();
        StorageProperties storage = new StorageProperties();

        LlmClient llmClient = mock(LlmClient.class);
        when(llmClient.isConfigured()).thenReturn(true);
        JdbcTemplate mysql = mock(JdbcTemplate.class);
        JdbcTemplate postgres = mock(JdbcTemplate.class);
        when(mysql.queryForObject(anyString(), eq(Integer.class))).thenReturn(1);
        when(postgres.queryForObject(anyString(), eq(Integer.class))).thenReturn(1);

        SystemSettingsService service = new SystemSettingsService(
                chat, llm, embedding, reranker, rrf, bm25, storage, llmClient, mysql, postgres,
                8080, "100MB", "120MB",
                "qwen-max", "https://user:llm-secret@llm.example.com/v1?token=abc", "sk-llm-secret",
                "ollama", "bge-m3", "http://user:emb-secret@127.0.0.1:11434/v1?x=1", "sk-emb-secret",
                "http://user:rerank-secret@127.0.0.1:11435/v1/rerank?key=1", "",
                "127.0.0.1", "3306", "rag_meta", "127.0.0.1", "5432", "rag_kb");

        SystemSettingsResponse settings = service.settings();

        assertTrue(settings.getLlm().isConfigured());
        assertTrue(settings.getLlm().isApiKeyConfigured());
        assertEquals("https://llm.example.com/v1", settings.getLlm().getBaseUrl());
        assertEquals(0.25, settings.getLlm().getTemperature());

        assertEquals("ollama", settings.getEmbedding().getProvider());
        assertTrue(settings.getEmbedding().isConfigured());
        assertTrue(settings.getEmbedding().isApiKeyConfigured());
        assertEquals(1024, settings.getEmbedding().getDimension());
        assertEquals("http://127.0.0.1:11434/v1", settings.getEmbedding().getBaseUrl());

        assertTrue(settings.getReranker().isConfigured());
        assertEquals("local", settings.getReranker().getProvider());
        assertEquals("qllama/bge-reranker-v2-m3", settings.getReranker().getModel());
        assertEquals("http://127.0.0.1:11435/v1/rerank", settings.getReranker().getUrl());
        // RERANKER_API_KEY is empty here, so apiKeyConfigured reflects the EMBEDDING_API_KEY fallback.
        assertTrue(settings.getReranker().isApiKeyConfigured());

        assertTrue(settings.getChat().isQueryRewriteEnabled());
        assertTrue(settings.getRetrieval().getFeatures().get("queryRewrite"));
        assertTrue(settings.getRetrieval().getFeatures().get("rerank"));
        assertEquals(4, settings.getRetrieval().getModes().size());
        assertEquals("UP", settings.getMysql().getStatus());
        assertEquals("UP", settings.getPostgres().getStatus());

        String json = new ObjectMapper().writeValueAsString(settings);
        assertFalse(json.contains("llm-secret"));
        assertFalse(json.contains("emb-secret"));
        assertFalse(json.contains("rerank-secret"));
        assertFalse(json.contains("sk-llm-secret"));
        assertFalse(json.contains("sk-emb-secret"));
        assertFalse(json.contains("token=abc"));
    }

    @Test
    void datasourceDownIsReportedWithoutFailing() {
        LlmClient llmClient = mock(LlmClient.class);
        when(llmClient.isConfigured()).thenReturn(false);
        JdbcTemplate mysql = mock(JdbcTemplate.class);
        JdbcTemplate postgres = mock(JdbcTemplate.class);
        when(mysql.queryForObject(anyString(), eq(Integer.class))).thenReturn(1);
        when(postgres.queryForObject(anyString(), eq(Integer.class)))
                .thenThrow(new RuntimeException("connection refused"));

        SystemSettingsService service = new SystemSettingsService(
                new ChatProperties(), new LlmProperties(), new EmbeddingProperties(),
                new RerankerProperties(), new RrfProperties(), new Bm25IndexProperties(),
                new StorageProperties(), llmClient, mysql, postgres,
                8080, "100MB", "120MB", "", "", "",
                "placeholder", "", "", "",
                "", "", "127.0.0.1", "3306", "rag_meta", "127.0.0.1", "5432", "rag_kb");

        SystemSettingsResponse settings = service.settings();

        assertEquals("UP", settings.getMysql().getStatus());
        assertEquals("DOWN", settings.getPostgres().getStatus());
        assertFalse(settings.getLlm().isConfigured());
        assertFalse(settings.getEmbedding().isConfigured());
        assertFalse(settings.getReranker().isConfigured());
        assertFalse(settings.getRetrieval().getFeatures().get("rerank"));
    }

    @Test
    void cloudRerankerReportsProviderModelAndFallbackKey() {
        LlmClient llmClient = mock(LlmClient.class);
        when(llmClient.isConfigured()).thenReturn(true);
        JdbcTemplate mysql = mock(JdbcTemplate.class);
        JdbcTemplate postgres = mock(JdbcTemplate.class);
        when(mysql.queryForObject(anyString(), eq(Integer.class))).thenReturn(1);
        when(postgres.queryForObject(anyString(), eq(Integer.class))).thenReturn(1);

        RerankerProperties reranker = new RerankerProperties();
        reranker.setProvider("dashscope");

        SystemSettingsService service = new SystemSettingsService(
                new ChatProperties(), new LlmProperties(), new EmbeddingProperties(),
                reranker, new RrfProperties(), new Bm25IndexProperties(),
                new StorageProperties(), llmClient, mysql, postgres,
                8080, "100MB", "120MB", "", "", "",
                "openai", "text-embedding-v3", "https://dashscope.aliyuncs.com/compatible-mode/v1", "sk-embed",
                "https://dashscope.aliyuncs.com/api/v1/services/rerank/text-rerank/text-rerank?token=x",
                "sk-rerank",
                "127.0.0.1", "3306", "rag_meta", "127.0.0.1", "5432", "rag_kb");

        SystemSettingsResponse settings = service.settings();

        assertEquals("dashscope", settings.getReranker().getProvider());
        assertEquals("qwen3-rerank", settings.getReranker().getModel());
        assertTrue(settings.getReranker().isConfigured());
        assertTrue(settings.getReranker().isApiKeyConfigured());
        assertEquals("https://dashscope.aliyuncs.com/api/v1/services/rerank/text-rerank/text-rerank",
                settings.getReranker().getUrl());
        assertTrue(settings.getRetrieval().getFeatures().get("rerank"));
        assertEquals("openai", settings.getEmbedding().getProvider());
        assertTrue(settings.getEmbedding().isConfigured());
    }

    @Test
    void cloudRerankerWithoutKeyIsNotConfigured() {
        LlmClient llmClient = mock(LlmClient.class);
        when(llmClient.isConfigured()).thenReturn(true);
        JdbcTemplate mysql = mock(JdbcTemplate.class);
        JdbcTemplate postgres = mock(JdbcTemplate.class);
        when(mysql.queryForObject(anyString(), eq(Integer.class))).thenReturn(1);
        when(postgres.queryForObject(anyString(), eq(Integer.class))).thenReturn(1);

        RerankerProperties reranker = new RerankerProperties();
        reranker.setProvider("dashscope");

        SystemSettingsService service = new SystemSettingsService(
                new ChatProperties(), new LlmProperties(), new EmbeddingProperties(),
                reranker, new RrfProperties(), new Bm25IndexProperties(),
                new StorageProperties(), llmClient, mysql, postgres,
                8080, "100MB", "120MB", "", "", "",
                "ollama", "bge-m3", "http://127.0.0.1:11434", "",
                "https://dashscope.aliyuncs.com/api/v1/services/rerank/text-rerank/text-rerank", "",
                "127.0.0.1", "3306", "rag_meta", "127.0.0.1", "5432", "rag_kb");

        SystemSettingsResponse settings = service.settings();

        assertEquals("dashscope", settings.getReranker().getProvider());
        assertFalse(settings.getReranker().isConfigured());
        assertFalse(settings.getReranker().isApiKeyConfigured());
        assertFalse(settings.getRetrieval().getFeatures().get("rerank"));
    }
}
