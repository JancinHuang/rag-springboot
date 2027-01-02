package com.ragkb.common;

import java.nio.charset.StandardCharsets;
import java.util.regex.Pattern;

/**
 * Shared validation rules for usernames and passwords (registration and admin user management).
 * Usernames are ASCII-only for slice 1 (3-64 chars of letters, digits, '_', '.', '-');
 * passwords are at least 8 characters and at most 72 UTF-8 bytes (BCrypt input limit).
 */
public final class UserRules {

    private static final Pattern USERNAME_PATTERN = Pattern.compile("^[A-Za-z0-9_.-]{3,64}$");
    private static final int PASSWORD_MIN_LENGTH = 8;
    private static final int PASSWORD_MAX_BYTES = 72;

    private UserRules() {
    }

    public static String normalizeUsername(String raw) {
        if (raw == null) {
            throw new IllegalArgumentException("username is required");
        }
        String username = raw.trim();
        if (username.isEmpty()) {
            throw new IllegalArgumentException("username is required");
        }
        if (!USERNAME_PATTERN.matcher(username).matches()) {
            throw new IllegalArgumentException(
                    "username must be 3-64 characters using letters, digits, '_', '.' or '-'");
        }
        return username;
    }

    public static String validatePassword(String raw) {
        if (raw == null || raw.length() < PASSWORD_MIN_LENGTH) {
            throw new IllegalArgumentException("password must be at least 8 characters");
        }
        if (raw.getBytes(StandardCharsets.UTF_8).length > PASSWORD_MAX_BYTES) {
            throw new IllegalArgumentException("password must be at most 72 bytes");
        }
        return raw;
    }

    public static String validateRole(String raw) {
        if (raw == null) {
            throw new IllegalArgumentException("role is required");
        }
        String role = raw.trim();
        if (!UserRole.isValid(role)) {
            throw new IllegalArgumentException("role must be USER or ADMIN");
        }
        return role;
    }
}
