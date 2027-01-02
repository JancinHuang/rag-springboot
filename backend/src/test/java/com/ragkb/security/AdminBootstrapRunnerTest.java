package com.ragkb.security;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.crypto.password.PasswordEncoder;

import com.ragkb.config.AdminProperties;
import com.ragkb.repository.UserRepository;

@ExtendWith(MockitoExtension.class)
class AdminBootstrapRunnerTest {

    @Mock
    private UserRepository userRepository;

    @Mock
    private PasswordEncoder passwordEncoder;

    private AdminProperties properties;

    @BeforeEach
    void setUp() {
        properties = new AdminProperties();
        properties.setUsername("admin");
        properties.setPassword("secret123");
        properties.setBootstrapRetryAttempts(3);
        properties.setBootstrapRetryDelayMs(0);
    }

    private AdminBootstrapRunner runner() {
        return new AdminBootstrapRunner(properties, userRepository, passwordEncoder);
    }

    @Test
    void createsAdminWithHashedPasswordWhenAbsent() {
        when(userRepository.existsByUsername("admin")).thenReturn(false);
        when(passwordEncoder.encode("secret123")).thenReturn("$2a$10$hash");

        runner().run(null);

        ArgumentCaptor<String> idCaptor = ArgumentCaptor.forClass(String.class);
        verify(userRepository).insert(idCaptor.capture(), eq("admin"), eq("$2a$10$hash"), eq("ADMIN"), eq(true));
        UUID.fromString(idCaptor.getValue());
    }

    @Test
    void skipsWithWarningWhenPasswordIsEmpty() {
        properties.setPassword("");

        assertDoesNotThrow(() -> runner().run(null));
        verifyNoInteractions(userRepository, passwordEncoder);
    }

    @Test
    void leavesExistingUserUnchanged() {
        when(userRepository.existsByUsername("admin")).thenReturn(true);

        runner().run(null);

        verify(userRepository, never()).insert(any(), any(), any(), any(), anyBoolean());
        verify(passwordEncoder, never()).encode(anyString());
    }

    @Test
    void weakPasswordFailsStartup() {
        properties.setPassword("short");

        assertThrows(IllegalArgumentException.class, () -> runner().run(null));
        verifyNoInteractions(userRepository);
    }

    @Test
    void invalidUsernameFailsStartup() {
        properties.setUsername("bad name");

        assertThrows(IllegalArgumentException.class, () -> runner().run(null));
        verifyNoInteractions(userRepository);
    }

    @Test
    void retriesDatabaseFailureThenSucceeds() {
        when(userRepository.existsByUsername("admin"))
                .thenThrow(new RuntimeException("db down"))
                .thenReturn(false);
        when(passwordEncoder.encode("secret123")).thenReturn("$2a$10$hash");

        assertDoesNotThrow(() -> runner().run(null));

        verify(userRepository, times(2)).existsByUsername("admin");
        verify(userRepository).insert(anyString(), eq("admin"), eq("$2a$10$hash"), eq("ADMIN"), eq(true));
    }

    @Test
    void failsStartupAfterExhaustingRetries() {
        when(userRepository.existsByUsername("admin")).thenThrow(new RuntimeException("db down"));

        IllegalStateException ex = assertThrows(IllegalStateException.class, () -> runner().run(null));
        org.junit.jupiter.api.Assertions.assertTrue(ex.getMessage().contains("3 attempt"));
        verify(userRepository, times(3)).existsByUsername("admin");
        verify(userRepository, never()).insert(any(), any(), any(), any(), anyBoolean());
    }

    @Test
    void duplicateKeyDuringInsertIsTreatedAsExisting() {
        when(userRepository.existsByUsername("admin")).thenReturn(false);
        when(passwordEncoder.encode("secret123")).thenReturn("$2a$10$hash");
        when(userRepository.insert(anyString(), eq("admin"), eq("$2a$10$hash"), eq("ADMIN"), eq(true)))
                .thenThrow(new DuplicateKeyException("duplicate"));

        assertDoesNotThrow(() -> runner().run(null));
        verify(userRepository, times(1)).insert(anyString(), eq("admin"), eq("$2a$10$hash"), eq("ADMIN"), eq(true));
    }
}
