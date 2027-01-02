package com.ragkb.security;

import java.time.Clock;
import java.time.Instant;
import java.util.Date;
import java.util.UUID;

import javax.crypto.SecretKey;

import org.springframework.stereotype.Service;

import com.ragkb.common.UserRole;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.JwtParser;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;

/**
 * Issues and verifies HS256-signed JWTs. Never logs token values.
 *
 * Claims: iss ("rag-kb"), sub (user id, UUID), username, role (USER|ADMIN), jti (UUID,
 * reserved for a future Redis deny-list), iat, exp. token_version is NOT checked here
 * (slice 1 boundary).
 */
@Service
public class JwtService {

    static final String ISSUER = "rag-kb";
    static final String USERNAME_CLAIM = "username";
    static final String ROLE_CLAIM = "role";

    private final JwtProperties properties;
    private final Clock clock;
    private final SecretKey key;
    private final JwtParser parser;

    public JwtService(JwtProperties properties, Clock clock) {
        this.properties = properties;
        this.clock = clock;
        this.key = Keys.hmacShaKeyFor(properties.secretBytes());
        this.parser = Jwts.parser()
                .verifyWith(key)
                .requireIssuer(ISSUER)
                .clock(() -> Date.from(clock.instant()))
                .build();
    }

    /** A signed token plus its lifetime in seconds. */
    public record IssuedToken(String token, long expiresInSeconds) {
    }

    public IssuedToken issue(String userId, String username, String role) {
        Instant now = clock.instant();
        Instant expiresAt = now.plus(properties.expiration());
        String token = Jwts.builder()
                .issuer(ISSUER)
                .subject(userId)
                .id(UUID.randomUUID().toString())
                .claim(USERNAME_CLAIM, username)
                .claim(ROLE_CLAIM, role)
                .issuedAt(Date.from(now))
                .expiration(Date.from(expiresAt))
                .signWith(key, Jwts.SIG.HS256)
                .compact();
        return new IssuedToken(token, properties.expiration().toSeconds());
    }

    /**
     * Verifies signature and expiry and returns the principal.
     *
     * @throws JwtException if the token is malformed, tampered with, expired, not signed
     *                      with our key, or missing a required claim (jti/username/role)
     */
    public AuthenticatedUser verify(String token) {
        Claims claims = parser.parseSignedClaims(token).getPayload();
        String subject = claims.getSubject();
        if (subject == null || subject.isBlank()) {
            throw new JwtException("Token subject is missing");
        }
        try {
            UUID.fromString(subject);
        } catch (IllegalArgumentException ex) {
            throw new JwtException("Token subject is not a user id", ex);
        }
        String jti = claims.getId();
        if (jti == null || jti.isBlank()) {
            throw new JwtException("Token id (jti) is missing");
        }
        String username = claims.get(USERNAME_CLAIM, String.class);
        if (username == null || username.isBlank()) {
            throw new JwtException("Token username is missing");
        }
        String role = claims.get(ROLE_CLAIM, String.class);
        if (!UserRole.isValid(role)) {
            throw new JwtException("Token role is invalid");
        }
        return new AuthenticatedUser(subject, username, role);
    }
}
