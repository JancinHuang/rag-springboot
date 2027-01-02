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

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ragkb.dto.AuditLogResponse;
import com.ragkb.dto.PageResponse;
import com.ragkb.repository.AuditLogRepository;
import com.ragkb.security.AuthenticatedUser;

@ExtendWith(MockitoExtension.class)
class AuditLogServiceTest {

    @Mock
    private AuditLogRepository auditLogRepository;

    private AuditLogService auditLogService;

    @BeforeEach
    void setUp() {
        auditLogService = new AuditLogService(auditLogRepository, new ObjectMapper());
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    private void authenticateAs(String username) {
        AuthenticatedUser principal = new AuthenticatedUser("u1", username, "ADMIN");
        SecurityContextHolder.getContext().setAuthentication(
                UsernamePasswordAuthenticationToken.authenticated(principal, null, List.of()));
    }

    @Test
    void recordUsesAuthenticatedUsernameAsOperator() {
        authenticateAs("alice");

        auditLogService.record("KNOWLEDGE_BASE", "kb1", "KB 1", "UPDATE",
                Map.of("name", "old"), Map.of("name", "new"));

        verify(auditLogRepository).insert(eq("KNOWLEDGE_BASE"), eq("kb1"), eq("KB 1"), eq("UPDATE"),
                eq("alice"), eq("{\"name\":\"old\"}"), eq("{\"name\":\"new\"}"));
    }

    @Test
    void recordWithoutAuthenticationFallsBackToSystemOperator() {
        auditLogService.record("DOCUMENT", "d1", "a.pdf", "DELETE", Map.of("id", "d1"), null);

        verify(auditLogRepository).insert(eq("DOCUMENT"), eq("d1"), eq("a.pdf"), eq("DELETE"),
                eq("system"), any(), eq(null));
    }

    @Test
    void recordAsUsesExplicitOperatorForAsyncPaths() {
        authenticateAs("alice");

        auditLogService.recordAs("nightly-job", "USER", "u2", "bob", "UPDATE",
                Map.of("role", "USER"), Map.of("role", "ADMIN"));

        verify(auditLogRepository).insert(eq("USER"), eq("u2"), eq("bob"), eq("UPDATE"),
                eq("nightly-job"), eq("{\"role\":\"USER\"}"), eq("{\"role\":\"ADMIN\"}"));
    }

    @Test
    void recordAsBlankOperatorFallsBackToSystem() {
        auditLogService.recordAs("  ", "USER", "u2", "bob", "UPDATE", null, Map.of("id", "u2"));

        verify(auditLogRepository).insert(eq("USER"), eq("u2"), eq("bob"), eq("UPDATE"),
                eq("system"), eq(null), eq("{\"id\":\"u2\"}"));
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

    @Test
    void listAcceptsUserBizType() {
        PageResponse<AuditLogResponse> page = new PageResponse<>(1, 20, 0, List.of());
        when(auditLogRepository.findPage(1, 20, "USER", "UPDATE")).thenReturn(page);

        PageResponse<AuditLogResponse> result = auditLogService.list(1, 20, "USER", "UPDATE");

        verify(auditLogRepository).findPage(1, 20, "USER", "UPDATE");
        org.junit.jupiter.api.Assertions.assertEquals(page, result);
    }
}
