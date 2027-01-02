package com.ragkb.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ragkb.common.ConflictException;
import com.ragkb.common.NotFoundException;
import com.ragkb.dto.AdminUserCreateRequest;
import com.ragkb.dto.AdminUserPasswordResetRequest;
import com.ragkb.dto.AdminUserResponse;
import com.ragkb.dto.AdminUserUpdateRequest;
import com.ragkb.dto.PageResponse;
import com.ragkb.dto.UserRecord;
import com.ragkb.repository.UserRepository;

@ExtendWith(MockitoExtension.class)
class AdminUserServiceTest {

    @Mock
    private UserRepository userRepository;

    @Mock
    private PasswordEncoder passwordEncoder;

    @Mock
    private TransactionTemplate transactionTemplate;

    @Mock
    private AuditLogService auditLogService;

    private AdminUserService service;

    @BeforeEach
    void setUp() {
        service = new AdminUserService(userRepository, passwordEncoder, transactionTemplate, auditLogService);
        lenient().doAnswer(invocation -> {
            Consumer<TransactionStatus> action = invocation.getArgument(0);
            action.accept(mock(TransactionStatus.class));
            return null;
        }).when(transactionTemplate).executeWithoutResult(any());
    }

    private UserRecord user(String id, String username, String role, boolean enabled) {
        UserRecord user = new UserRecord();
        user.setId(id);
        user.setUsername(username);
        user.setPasswordHash("$2a$10$existing-hash");
        user.setRole(role);
        user.setEnabled(enabled);
        user.setCreatedAt(LocalDateTime.of(2027, 1, 1, 12, 0));
        return user;
    }

    private AdminUserUpdateRequest update(String role, Boolean enabled) {
        AdminUserUpdateRequest request = new AdminUserUpdateRequest();
        request.setRole(role);
        request.setEnabled(enabled);
        return request;
    }

    @Test
    void listValidatesPagingAndNormalizesFilters() {
        assertThrows(IllegalArgumentException.class, () -> service.list(0, 20, null, null, null));
        assertThrows(IllegalArgumentException.class, () -> service.list(1, 101, null, null, null));
        assertThrows(IllegalArgumentException.class, () -> service.list(1, 20, null, "ROOT", null));

        UserRecord row = user("u1", "alice", "ADMIN", true);
        when(userRepository.count(null, "ADMIN", true)).thenReturn(1L);
        when(userRepository.findPage(null, "ADMIN", true, 20, 0)).thenReturn(List.of(row));

        PageResponse<AdminUserResponse> page = service.list(1, 20, "   ", " ADMIN ", true);

        assertEquals(1L, page.getTotal());
        assertEquals(1, page.getItems().size());
        AdminUserResponse item = page.getItems().get(0);
        assertEquals("u1", item.getId());
        assertEquals("alice", item.getUsername());
        assertEquals("ADMIN", item.getRole());
        assertTrue(item.isEnabled());
        assertEquals(LocalDateTime.of(2027, 1, 1, 12, 0), item.getCreatedAt());
        verify(userRepository).count(null, "ADMIN", true);
        verify(userRepository).findPage(null, "ADMIN", true, 20, 0);
    }

    @Test
    void createHashesPasswordInsertsUserAndAuditsWithoutSecrets() throws Exception {
        AdminUserCreateRequest request = new AdminUserCreateRequest();
        request.setUsername("bob");
        request.setPassword("secret123");
        request.setRole("ADMIN");
        when(userRepository.existsByUsername("bob")).thenReturn(false);
        when(passwordEncoder.encode("secret123")).thenReturn("$2a$10$new-hash");
        when(userRepository.findById(anyString())).thenAnswer(inv ->
                Optional.of(user(inv.getArgument(0), "bob", "ADMIN", true)));

        AdminUserResponse response = service.create(request);

        ArgumentCaptor<String> idCaptor = ArgumentCaptor.forClass(String.class);
        verify(userRepository).insert(idCaptor.capture(), eq("bob"), eq("$2a$10$new-hash"), eq("ADMIN"), eq(true));
        String createdId = idCaptor.getValue();
        assertNotNull(UUID.fromString(createdId));
        assertEquals("bob", response.getUsername());
        assertEquals("ADMIN", response.getRole());
        assertTrue(response.isEnabled());

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, Object>> afterCaptor = ArgumentCaptor.forClass(Map.class);
        verify(auditLogService).record(eq("USER"), eq(createdId), eq("bob"), eq("CREATE"),
                isNull(), afterCaptor.capture());
        Map<String, Object> after = afterCaptor.getValue();
        assertEquals("bob", after.get("username"));
        assertEquals("ADMIN", after.get("role"));
        assertEquals(true, after.get("enabled"));
        assertFalse(after.containsKey("password"));
        assertFalse(after.containsKey("passwordHash"));

        String json = new ObjectMapper().findAndRegisterModules().writeValueAsString(response);
        assertFalse(json.contains("secret123"));
        assertFalse(json.contains("$2a$10$new-hash"));
        assertFalse(json.contains("passwordHash"));
    }

    @Test
    void createRejectsInvalidRoleAndDuplicateUsername() {
        AdminUserCreateRequest badRole = new AdminUserCreateRequest();
        badRole.setUsername("bob");
        badRole.setPassword("secret123");
        badRole.setRole("ROOT");
        assertThrows(IllegalArgumentException.class, () -> service.create(badRole));

        AdminUserCreateRequest duplicate = new AdminUserCreateRequest();
        duplicate.setUsername("bob");
        duplicate.setPassword("secret123");
        duplicate.setRole("USER");
        when(userRepository.existsByUsername("bob")).thenReturn(true);
        assertThrows(ConflictException.class, () -> service.create(duplicate));
        verify(userRepository, never()).insert(any(), any(), any(), any(), anyBoolean());
    }

    @Test
    void updateChangesRoleAndEnabledAndAuditsBeforeAfter() {
        UserRecord before = user("u2", "bob", "USER", true);
        UserRecord after = user("u2", "bob", "ADMIN", false);
        when(userRepository.findById("u2")).thenReturn(Optional.of(before), Optional.of(after));
        when(userRepository.updateRoleAndEnabled("u2", "ADMIN", false)).thenReturn(1);

        AdminUserResponse response = service.update("u1", "u2", update("ADMIN", false));

        verify(userRepository).updateRoleAndEnabled("u2", "ADMIN", false);
        assertEquals("ADMIN", response.getRole());
        assertFalse(response.isEnabled());
        verify(userRepository, never()).findEnabledAdminIdsForUpdate();

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, Object>> beforeCaptor = ArgumentCaptor.forClass(Map.class);
        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, Object>> afterCaptor = ArgumentCaptor.forClass(Map.class);
        verify(auditLogService).record(eq("USER"), eq("u2"), eq("bob"), eq("UPDATE"),
                beforeCaptor.capture(), afterCaptor.capture());
        assertEquals("USER", beforeCaptor.getValue().get("role"));
        assertEquals(true, beforeCaptor.getValue().get("enabled"));
        assertEquals("ADMIN", afterCaptor.getValue().get("role"));
        assertEquals(false, afterCaptor.getValue().get("enabled"));
    }

    @Test
    void updateCannotDisableOwnAccount() {
        UserRecord self = user("u1", "root", "ADMIN", true);
        when(userRepository.findById("u1")).thenReturn(Optional.of(self));

        ConflictException ex = assertThrows(ConflictException.class,
                () -> service.update("u1", "u1", update(null, false)));
        assertEquals("You cannot disable your own account", ex.getMessage());
        verify(userRepository, never()).updateRoleAndEnabled(anyString(), anyString(), anyBoolean());
        verify(auditLogService, never()).record(anyString(), anyString(), anyString(), anyString(), any(), any());
    }

    @Test
    void updateCannotDisableOrDemoteLastEnabledAdmin() {
        UserRecord lastAdmin = user("u1", "root", "ADMIN", true);
        when(userRepository.findById("u1")).thenReturn(Optional.of(lastAdmin));
        when(userRepository.findEnabledAdminIdsForUpdate()).thenReturn(List.of("u1"));

        ConflictException disable = assertThrows(ConflictException.class,
                () -> service.update("u2", "u1", update(null, false)));
        assertEquals("Cannot disable or demote the last administrator", disable.getMessage());
        verify(userRepository, never()).updateRoleAndEnabled(anyString(), anyString(), anyBoolean());

        ConflictException demote = assertThrows(ConflictException.class,
                () -> service.update("u2", "u1", update("USER", null)));
        assertEquals("Cannot disable or demote the last administrator", demote.getMessage());
        verify(userRepository, never()).updateRoleAndEnabled(anyString(), anyString(), anyBoolean());
        verify(auditLogService, never()).record(anyString(), anyString(), anyString(), anyString(), any(), any());
    }

    @Test
    void updateAllowsDemotingAdminWhenAnotherEnabledAdminExists() {
        UserRecord admin = user("u1", "root", "ADMIN", true);
        UserRecord demoted = user("u1", "root", "USER", true);
        when(userRepository.findById("u1")).thenReturn(Optional.of(admin), Optional.of(demoted));
        when(userRepository.findEnabledAdminIdsForUpdate()).thenReturn(List.of("u1", "u2"));
        when(userRepository.updateRoleAndEnabled("u1", "USER", true)).thenReturn(1);

        AdminUserResponse response = service.update("u2", "u1", update("USER", null));

        assertEquals("USER", response.getRole());
        verify(userRepository).updateRoleAndEnabled("u1", "USER", true);
        verify(auditLogService).record(eq("USER"), eq("u1"), eq("root"), eq("UPDATE"), any(), any());
    }

    @Test
    void updateWithoutAuthenticatedActorIsRejected() {
        assertThrows(com.ragkb.common.UnauthorizedException.class,
                () -> service.update(null, "u2", update("USER", true)));
        assertThrows(com.ragkb.common.UnauthorizedException.class,
                () -> service.update("  ", "u2", update("USER", true)));
        verify(userRepository, never()).findById(anyString());
    }

    @Test
    void updateUnknownUserThrowsNotFound() {
        when(userRepository.findById("missing")).thenReturn(Optional.empty());

        assertThrows(NotFoundException.class, () -> service.update("u1", "missing", update("USER", null)));
        verify(userRepository, never()).updateRoleAndEnabled(anyString(), anyString(), anyBoolean());
    }

    @Test
    void resetPasswordHashesUpdatesAndAuditsWithoutSecrets() throws Exception {
        UserRecord target = user("u2", "bob", "USER", true);
        when(userRepository.findById("u2")).thenReturn(Optional.of(target));
        when(passwordEncoder.encode("new-secret")).thenReturn("$2a$10$new-hash");
        when(userRepository.updatePasswordHash("u2", "$2a$10$new-hash")).thenReturn(1);
        AdminUserPasswordResetRequest request = new AdminUserPasswordResetRequest();
        request.setPassword("new-secret");

        service.resetPassword("u2", request);

        verify(userRepository).updatePasswordHash("u2", "$2a$10$new-hash");
        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, Object>> beforeCaptor = ArgumentCaptor.forClass(Map.class);
        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, Object>> afterCaptor = ArgumentCaptor.forClass(Map.class);
        verify(auditLogService).record(eq("USER"), eq("u2"), eq("bob"), eq("UPDATE"),
                beforeCaptor.capture(), afterCaptor.capture());
        Map<String, Object> before = beforeCaptor.getValue();
        Map<String, Object> after = afterCaptor.getValue();
        assertEquals("u2", before.get("id"));
        assertEquals("bob", before.get("username"));
        assertEquals(true, after.get("passwordReset"));
        assertFalse(after.containsKey("password"));
        assertFalse(after.containsKey("passwordHash"));
        String json = new ObjectMapper().writeValueAsString(Map.of("before", before, "after", after));
        assertFalse(json.contains("new-secret"));
        assertFalse(json.contains("$2a$10$new-hash"));
        assertFalse(json.contains("existing-hash"));
    }

    @Test
    void resetPasswordRejectsWeakPasswordAndUnknownUser() {
        AdminUserPasswordResetRequest weak = new AdminUserPasswordResetRequest();
        weak.setPassword("short");
        assertThrows(IllegalArgumentException.class, () -> service.resetPassword("u2", weak));

        AdminUserPasswordResetRequest valid = new AdminUserPasswordResetRequest();
        valid.setPassword("new-secret");
        when(userRepository.findById("missing")).thenReturn(Optional.empty());
        assertThrows(NotFoundException.class, () -> service.resetPassword("missing", valid));
        verify(userRepository, never()).updatePasswordHash(anyString(), anyString());
    }
}
