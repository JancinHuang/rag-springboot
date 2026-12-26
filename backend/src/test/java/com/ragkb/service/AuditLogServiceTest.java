package com.ragkb.service;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ragkb.dto.AuditLogResponse;
import com.ragkb.dto.PageResponse;
import com.ragkb.repository.AuditLogRepository;

@ExtendWith(MockitoExtension.class)
class AuditLogServiceTest {

    @Mock
    private AuditLogRepository auditLogRepository;

    private AuditLogService auditLogService;

    @BeforeEach
    void setUp() {
        auditLogService = new AuditLogService(auditLogRepository, new ObjectMapper());
    }

    @Test
    void recordSerializesSnapshotsAndInserts() {
        auditLogService.record("KNOWLEDGE_BASE", "kb1", "KB 1", "UPDATE",
                Map.of("name", "old"), Map.of("name", "new"));

        verify(auditLogRepository).insert(eq("KNOWLEDGE_BASE"), eq("kb1"), eq("KB 1"), eq("UPDATE"),
                eq("admin"), eq("{\"name\":\"old\"}"), eq("{\"name\":\"new\"}"));
    }

    @Test
    void recordSwallowsRepositoryFailures() {
        doThrow(new RuntimeException("db down")).when(auditLogRepository)
                .insert(any(), any(), any(), any(), any(), any(), any());

        assertDoesNotThrow(() -> auditLogService.record("DOCUMENT", "d1", "a.pdf", "DELETE",
                Map.of("id", "d1"), null));
    }

    @Test
    void listValidatesPageSizeAndFilters() {
        assertThrows(IllegalArgumentException.class, () -> auditLogService.list(0, 20, null, null));
        assertThrows(IllegalArgumentException.class, () -> auditLogService.list(1, 101, null, null));
        assertThrows(IllegalArgumentException.class,
                () -> auditLogService.list(1, 20, "UNKNOWN", null));
        assertThrows(IllegalArgumentException.class,
                () -> auditLogService.list(1, 20, null, "PATCH"));
    }

    @Test
    void listNormalizesFiltersAndDelegates() {
        PageResponse<AuditLogResponse> page = new PageResponse<>(1, 20, 0, List.of());
        when(auditLogRepository.findPage(1, 20, "DOCUMENT", "CREATE")).thenReturn(page);

        PageResponse<AuditLogResponse> result =
                auditLogService.list(1, 20, " DOCUMENT ", " CREATE ");

        verify(auditLogRepository).findPage(1, 20, "DOCUMENT", "CREATE");
        org.junit.jupiter.api.Assertions.assertEquals(page, result);
    }
}
