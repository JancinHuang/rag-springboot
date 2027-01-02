package com.ragkb.security;

import java.time.Duration;
import java.util.Base64;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * JWT settings bound from app.auth.jwt.* (JWT_SECRET / JWT_EXPIRATION). The secret is a
 * base64 value that must decode to at least 32 bytes (HS256 needs a 256-bit key) and there
 * is no development default: missing or invalid values fail application startup.
 */
@ConfigurationProperties(prefix = "app.auth.jwt")
public record JwtProperties(String secret, Duration expiration) {

    public static final Duration DEFAULT_EXPIRATION = Duration.ofMinutes(30);

    public JwtProperties {
        if (secret == null || secret.isBlank()) {
            throw new IllegalArgumentException(
                    "JWT_SECRET is required: set a base64 value of at least 32 bytes (e.g. openssl rand -base64 48)");
        }
        byte[] decoded;
        try {
            decoded = Base64.getDecoder().decode(secret.trim());
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException("JWT_SECRET must be valid base64", ex);
        }
        if (decoded.length < 32) {
            throw new IllegalArgumentException("JWT_SECRET must decode to at least 32 bytes");
        }
        if (expiration == null) {
            expiration = DEFAULT_EXPIRATION;
        }
        if (expiration.isZero() || expiration.isNegative()) {
            throw new IllegalArgumentException("JWT expiration must be positive");
        }
    }

    public byte[] secretBytes() {
        return Base64.getDecoder().decode(secret.trim());
    }
}
