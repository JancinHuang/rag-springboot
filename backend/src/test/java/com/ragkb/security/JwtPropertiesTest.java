package com.ragkb.security;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.Duration;
import java.util.Base64;

import org.junit.jupiter.api.Test;

class JwtPropertiesTest {

    private static final String VALID_SECRET = Base64.getEncoder()
            .encodeToString("test-only-signing-key-for-jwt-tests-0123456789ab".getBytes());

    @Test
    void acceptsValidBase64SecretOfAtLeast32Bytes() {
        assertDoesNotThrow(() -> new JwtProperties(VALID_SECRET, Duration.ofMinutes(30)));
        assertDoesNotThrow(() -> new JwtProperties("  " + VALID_SECRET + "  ", Duration.ofMinutes(30)));
    }

    @Test
    void rejectsBlankSecret() {
        assertThrows(IllegalArgumentException.class, () -> new JwtProperties(null, Duration.ofMinutes(30)));
        assertThrows(IllegalArgumentException.class, () -> new JwtProperties("   ", Duration.ofMinutes(30)));
    }

    @Test
    void rejectsNonBase64Secret() {
        assertThrows(IllegalArgumentException.class, () -> new JwtProperties("not base64!!!", Duration.ofMinutes(30)));
    }

    @Test
    void rejectsSecretShorterThan32Bytes() {
        String shortSecret = Base64.getEncoder().encodeToString("short-secret".getBytes());
        assertThrows(IllegalArgumentException.class, () -> new JwtProperties(shortSecret, Duration.ofMinutes(30)));
    }

    @Test
    void rejectsNonPositiveExpiration() {
        assertThrows(IllegalArgumentException.class, () -> new JwtProperties(VALID_SECRET, Duration.ZERO));
        assertThrows(IllegalArgumentException.class, () -> new JwtProperties(VALID_SECRET, Duration.ofMinutes(-1)));
    }

    @Test
    void defaultsNullExpirationTo30Minutes() {
        JwtProperties properties = new JwtProperties(VALID_SECRET, null);
        org.junit.jupiter.api.Assertions.assertEquals(Duration.ofMinutes(30), properties.expiration());
    }
}
