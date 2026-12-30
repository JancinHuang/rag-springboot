package com.ragkb.controller;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import com.ragkb.chat.LlmClient;
import com.ragkb.config.RerankerProperties;

class HealthControllerTest {

    @SuppressWarnings("unchecked")
    private Map<String, Object> data(HealthController controller) {
        return (Map<String, Object>) controller.health().getData();
    }

    @Test
    void reportsDatabasesAndDependencyStatuses() {
        JdbcTemplate mysql = mock(JdbcTemplate.class);
        JdbcTemplate postgres = mock(JdbcTemplate.class);
        when(mysql.queryForObject(anyString(), eq(Integer.class))).thenReturn(1);
        when(postgres.queryForObject(anyString(), eq(Integer.class))).thenReturn(1);
        LlmClient llmClient = mock(LlmClient.class);
        when(llmClient.isConfigured()).thenReturn(true);

        HealthController controller = new HealthController(mysql, postgres, llmClient,
                "placeholder", "", "", "", new RerankerProperties(), "", "");
        Map<String, Object> data = data(controller);

        assertEquals("UP", data.get("status"));
        assertEquals("CONFIGURED", ((Map<String, Object>) data.get("llm")).get("status"));
        assertEquals("SKIPPED", ((Map<String, Object>) data.get("embedding")).get("status"));
        assertEquals("SKIPPED", ((Map<String, Object>) data.get("reranker")).get("status"));
        assertEquals("local", ((Map<String, Object>) data.get("reranker")).get("provider"));
        assertTrue(((List<?>) data.get("warnings")).isEmpty());
    }

    @Test
    void degradesWhenDatabaseOrLocalDependenciesAreUnavailable() {
        JdbcTemplate mysql = mock(JdbcTemplate.class);
        JdbcTemplate postgres = mock(JdbcTemplate.class);
        when(mysql.queryForObject(anyString(), eq(Integer.class)))
                .thenThrow(new RuntimeException("mysql down"));
        when(postgres.queryForObject(anyString(), eq(Integer.class))).thenReturn(1);
        LlmClient llmClient = mock(LlmClient.class);
        when(llmClient.isConfigured()).thenReturn(false);

        HealthController controller = new HealthController(mysql, postgres, llmClient,
                "ollama", "http://user:embed-secret@127.0.0.1:1/v1?token=x", "bge-m3", "",
                new RerankerProperties(),
                "http://127.0.0.1:1/v1/rerank", "");
        Map<String, Object> data = data(controller);

        assertEquals("DEGRADED", data.get("status"));
        assertEquals("DOWN", ((Map<String, Object>) data.get("mysql")).get("status"));
        assertEquals("DOWN", ((Map<String, Object>) data.get("embedding")).get("status"));
        assertEquals("DOWN", ((Map<String, Object>) data.get("reranker")).get("status"));
        List<String> warnings = (List<String>) data.get("warnings");
        assertEquals(3, warnings.size());
        String allWarnings = String.join(" | ", warnings);
        assertFalse(allWarnings.contains("embed-secret"));
        assertFalse(allWarnings.contains("token=x"));
    }

    @Test
    void cloudRerankerReportsConfiguredWithoutTcpProbe() {
        JdbcTemplate mysql = mock(JdbcTemplate.class);
        JdbcTemplate postgres = mock(JdbcTemplate.class);
        when(mysql.queryForObject(anyString(), eq(Integer.class))).thenReturn(1);
        when(postgres.queryForObject(anyString(), eq(Integer.class))).thenReturn(1);
        LlmClient llmClient = mock(LlmClient.class);
        when(llmClient.isConfigured()).thenReturn(true);

        RerankerProperties dash = new RerankerProperties();
        dash.setProvider("dashscope");

        // Unreachable URL must not be TCP-probed for cloud providers: status is CONFIGURED.
        HealthController controller = new HealthController(mysql, postgres, llmClient,
                "openai", "https://user:embed-secret@dashscope.example.com/v1", "text-embedding-v3",
                "sk-embed-secret", dash, "https://dashscope.example.com/api/v1/services/rerank/text-rerank/text-rerank",
                "");
        Map<String, Object> data = data(controller);

        Map<String, Object> reranker = (Map<String, Object>) data.get("reranker");
        assertTrue((Boolean) reranker.get("configured"));
        assertEquals("CONFIGURED", reranker.get("status"));
        assertEquals("dashscope", reranker.get("provider"));
        assertEquals("qwen3-rerank", reranker.get("model"));
        // EMEDDING_API_KEY fallback counts as configured.
        assertTrue((Boolean) reranker.get("apiKeyConfigured"));
        List<String> warnings = (List<String>) data.get("warnings");
        assertTrue(warnings.isEmpty());
        assertFalse(String.join(" | ", warnings).contains("embed-secret"));
    }

    @Test
    void cloudRerankerMissingKeyOrModelIsSkippedWithWarning() {
        JdbcTemplate mysql = mock(JdbcTemplate.class);
        JdbcTemplate postgres = mock(JdbcTemplate.class);
        when(mysql.queryForObject(anyString(), eq(Integer.class))).thenReturn(1);
        when(postgres.queryForObject(anyString(), eq(Integer.class))).thenReturn(1);
        LlmClient llmClient = mock(LlmClient.class);
        when(llmClient.isConfigured()).thenReturn(true);

        RerankerProperties openai = new RerankerProperties();
        openai.setProvider("openai");

        HealthController controller = new HealthController(mysql, postgres, llmClient,
                "openai", "https://dashscope.example.com/v1", "text-embedding-v3", "",
                openai, "https://rerank.example.com/v1/rerank", "");
        Map<String, Object> data = data(controller);

        Map<String, Object> reranker = (Map<String, Object>) data.get("reranker");
        assertFalse((Boolean) reranker.get("configured"));
        assertEquals("SKIPPED", reranker.get("status"));
        assertEquals("openai", reranker.get("provider"));
        assertFalse((Boolean) reranker.get("apiKeyConfigured"));
        List<String> warnings = (List<String>) data.get("warnings");
        assertTrue(warnings.stream().anyMatch(w -> w.contains("Reranker is not fully configured")));
    }
}
