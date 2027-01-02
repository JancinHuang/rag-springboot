package com.ragkb.service;

import java.nio.charset.StandardCharsets;
import java.util.Optional;
import java.util.UUID;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import com.ragkb.common.ConflictException;
import com.ragkb.common.ForbiddenException;
import com.ragkb.common.UnauthorizedException;
import com.ragkb.common.UserRole;
import com.ragkb.common.UserRules;
import com.ragkb.dto.AuthResponse;
import com.ragkb.dto.LoginRequest;
import com.ragkb.dto.RegisterRequest;
import com.ragkb.dto.UserRecord;
import com.ragkb.repository.UserRepository;
import com.ragkb.security.JwtService;

/**
 * Registration and login. Registration always creates a USER (enabled) and returns a token
 * (register-as-login). Login runs one BCrypt comparison on both the unknown-user and
 * wrong-password paths so the two cases are indistinguishable (same 401 message).
 * A disabled account with a correct password gets 403.
 */
@Service
public class AuthService {

    private static final String INVALID_CREDENTIALS = "Invalid username or password";
    private static final int BCRYPT_MAX_BYTES = 72;

    // Fixed valid BCrypt hash used for the dummy comparison when the username does not exist.
    private static final String DUMMY_HASH =
            new BCryptPasswordEncoder(10).encode("dummy-password-not-used-for-login");

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;

    public AuthService(UserRepository userRepository, PasswordEncoder passwordEncoder, JwtService jwtService) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
    }

    public AuthResponse register(RegisterRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("Request body is required");
        }
        String username = UserRules.normalizeUsername(request.getUsername());
        String password = UserRules.validatePassword(request.getPassword());
        if (userRepository.existsByUsername(username)) {
            throw new ConflictException("Username already exists: " + username);
        }
        String id = UUID.randomUUID().toString();
        String hash = passwordEncoder.encode(password);
        try {
            userRepository.insert(id, username, hash, UserRole.USER.name(), true);
        } catch (DuplicateKeyException ex) {
            throw new ConflictException("Username already exists: " + username);
        }
        return buildAuthResponse(id, username, UserRole.USER.name());
    }

    public AuthResponse login(LoginRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("Request body is required");
        }
        String username = request.getUsername() == null ? "" : request.getUsername().trim();
        String password = request.getPassword() == null ? "" : request.getPassword();
        if (username.isEmpty() || password.isEmpty()) {
            throw new IllegalArgumentException("username and password are required");
        }
        Optional<UserRecord> maybeUser = userRepository.findByUsername(username);
        if (maybeUser.isEmpty()) {
            // Keep timing similar to the wrong-password path; never reveal whether the user exists.
            passwordEncoder.matches(password, DUMMY_HASH);
            throw new UnauthorizedException(INVALID_CREDENTIALS);
        }
        UserRecord user = maybeUser.get();
        if (password.getBytes(StandardCharsets.UTF_8).length > BCRYPT_MAX_BYTES) {
            throw new UnauthorizedException(INVALID_CREDENTIALS);
        }
        if (!passwordEncoder.matches(password, user.getPasswordHash())) {
            throw new UnauthorizedException(INVALID_CREDENTIALS);
        }
        if (!user.isEnabled()) {
            throw new ForbiddenException("Account is disabled");
        }
        return buildAuthResponse(user.getId(), user.getUsername(), user.getRole());
    }

    private AuthResponse buildAuthResponse(String id, String username, String role) {
        JwtService.IssuedToken issued = jwtService.issue(id, username, role);
        return new AuthResponse(issued.token(), "Bearer", issued.expiresInSeconds(),
                new AuthResponse.UserInfo(id, username, role));
    }
}
