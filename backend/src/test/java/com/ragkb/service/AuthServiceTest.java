package com.ragkb.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.nio.charset.StandardCharsets;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ragkb.common.ConflictException;
import com.ragkb.common.ForbiddenException;
import com.ragkb.common.UnauthorizedException;
import com.ragkb.dto.AuthResponse;
import com.ragkb.dto.LoginRequest;
import com.ragkb.dto.RegisterRequest;
import com.ragkb.dto.UserRecord;
import com.ragkb.repository.UserRepository;
import com.ragkb.security.JwtService;

@ExtendWith(MockitoExtension.class)
class AuthServiceTest {

    @Mock
    private UserRepository userRepository;

    @Mock
    private JwtService jwtService;

    private PasswordEncoder encoder;

    @BeforeEach
    void setUp() {
        encoder = mock(PasswordEncoder.class);
        lenient().when(jwtService.issue(anyString(), anyString(), anyString()))
                .thenAnswer(inv -> new JwtService.IssuedToken("jwt-token", 1800));
    }

    private AuthService service() {
        return new AuthService(userRepository, encoder, jwtService);
    }

    private RegisterRequest register(String username, String password) {
        RegisterRequest request = new RegisterRequest();
        request.setUsername(username);
        request.setPassword(password);
        return request;
    }

    private LoginRequest login(String username, String password) {
        LoginRequest request = new LoginRequest();
        request.setUsername(username);
        request.setPassword(password);
        return request;
    }

    private UserRecord user(String id, String username, String hash, String role, boolean enabled) {
        UserRecord user = new UserRecord();
        user.setId(id);
        user.setUsername(username);
        user.setPasswordHash(hash);
        user.setRole(role);
        user.setEnabled(enabled);
        return user;
    }

    @Test
    void registerCreatesUserRoleWithBcryptHashAndReturnsToken() throws Exception {
        PasswordEncoder realEncoder = new BCryptPasswordEncoder(10);
        AuthService authService = new AuthService(userRepository, realEncoder, jwtService);
        when(userRepository.existsByUsername("alice")).thenReturn(false);

        AuthResponse response = authService.register(register("alice", "password123"));

        ArgumentCaptor<String> idCaptor = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<String> hashCaptor = ArgumentCaptor.forClass(String.class);
        verify(userRepository).insert(idCaptor.capture(), eq("alice"), hashCaptor.capture(), eq("USER"), eq(true));
        String id = idCaptor.getValue();
        assertNotNull(UUID.fromString(id));
        String hash = hashCaptor.getValue();
        assertTrue(hash.startsWith("$2a$10$"));
        assertNotEquals("password123", hash);
        assertTrue(realEncoder.matches("password123", hash));

        assertEquals("jwt-token", response.getToken());
        assertEquals("Bearer", response.getTokenType());
        assertEquals(1800L, response.getExpiresIn());
        assertEquals(id, response.getUser().getId());
        assertEquals("alice", response.getUser().getUsername());
        assertEquals("USER", response.getUser().getRole());

        String json = new ObjectMapper().writeValueAsString(response);
        assertFalse(json.contains("password123"));
        assertFalse(json.contains("passwordHash"));
        assertFalse(json.contains("password_hash"));
    }

    @Test
    void registerRejectsDuplicateUsername() {
        when(userRepository.existsByUsername("alice")).thenReturn(true);

        assertThrows(ConflictException.class, () -> service().register(register("alice", "password123")));
        verify(userRepository, never()).insert(any(), any(), any(), any(), anyBoolean());
    }

    @Test
    void registerRejectsInvalidUsernameAndPassword() {
        AuthService authService = service();

        assertThrows(IllegalArgumentException.class, () -> authService.register(register("ab", "password123")));
        assertThrows(IllegalArgumentException.class, () -> authService.register(register("bad name", "password123")));
        assertThrows(IllegalArgumentException.class, () -> authService.register(register("alice", "short")));
        assertThrows(IllegalArgumentException.class,
                () -> authService.register(register("alice", "密".repeat(25)))); // 75 UTF-8 bytes
        assertThrows(IllegalArgumentException.class, () -> authService.register(null));
        verify(userRepository, never()).insert(any(), any(), any(), any(), anyBoolean());
    }

    @Test
    void loginReturnsTokenForValidCredentials() {
        UserRecord alice = user("u1", "alice", "hash", "USER", true);
        when(userRepository.findByUsername("alice")).thenReturn(Optional.of(alice));
        when(encoder.matches("password123", "hash")).thenReturn(true);
        when(jwtService.issue("u1", "alice", "USER")).thenReturn(new JwtService.IssuedToken("jwt-token", 1800));

        AuthResponse response = service().login(login("alice", "password123"));

        assertEquals("jwt-token", response.getToken());
        assertEquals("Bearer", response.getTokenType());
        assertEquals(1800L, response.getExpiresIn());
        assertEquals("u1", response.getUser().getId());
        assertEquals("alice", response.getUser().getUsername());
        assertEquals("USER", response.getUser().getRole());
    }

    @Test
    void loginUnknownUserAndWrongPasswordShareTheSame401Message() {
        when(userRepository.findByUsername("nobody")).thenReturn(Optional.empty());
        when(userRepository.findByUsername("alice")).thenReturn(Optional.of(user("u1", "alice", "hash", "USER", true)));
        lenient().when(encoder.matches("wrong-password", "hash")).thenReturn(false);

        UnauthorizedException unknown = assertThrows(UnauthorizedException.class,
                () -> service().login(login("nobody", "password123")));
        UnauthorizedException wrong = assertThrows(UnauthorizedException.class,
                () -> service().login(login("alice", "wrong-password")));

        assertEquals("Invalid username or password", unknown.getMessage());
        assertEquals(unknown.getMessage(), wrong.getMessage());
        // The unknown-user path still performs one BCrypt comparison (against the dummy hash).
        verify(encoder).matches(eq("password123"), anyString());
    }

    @Test
    void loginDisabledUserWithCorrectPasswordReturns403() {
        UserRecord alice = user("u1", "alice", "hash", "USER", false);
        when(userRepository.findByUsername("alice")).thenReturn(Optional.of(alice));
        when(encoder.matches("password123", "hash")).thenReturn(true);

        ForbiddenException ex = assertThrows(ForbiddenException.class,
                () -> service().login(login("alice", "password123")));
        assertEquals("Account is disabled", ex.getMessage());
        verify(jwtService, never()).issue(anyString(), anyString(), anyString());
    }

    @Test
    void loginRejectsBlankCredentialsAndOverlongPasswords() {
        AuthService authService = service();
        assertThrows(IllegalArgumentException.class, () -> authService.login(login("", "password123")));
        assertThrows(IllegalArgumentException.class, () -> authService.login(login("alice", "")));
        assertThrows(IllegalArgumentException.class, () -> authService.login(null));

        when(userRepository.findByUsername("alice")).thenReturn(Optional.of(user("u1", "alice", "hash", "USER", true)));
        String tooLong = "a".repeat(73);
        assertThrows(UnauthorizedException.class, () -> authService.login(login("alice", tooLong)));
        verify(encoder, never()).matches(eq(tooLong), anyString());
    }
}
