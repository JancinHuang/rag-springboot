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
                "placeholder", "", "", "");
        Map<String, Object> data = data(controller);

        assertEquals("UP", data.get("status"));
        assertEquals("CONFIGURED", ((Map<String, Object>) data.get("llm")).get("status"));
        assertEquals("SKIPPED", ((Map<String, Object>) data.get("embedding")).get("status"));
        assertEquals("SKIPPED", ((Map<String, Object>) data.get("reranker")).get("status"));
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
                "ollama", "http://user:embed-secret@127.0.0.1:1/v1?token=x", "bge-m3",
                "http://127.0.0.1:1/v1/rerank");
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
}
