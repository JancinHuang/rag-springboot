package com.ragkb.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.Date;
import java.util.UUID;

import javax.crypto.SecretKey;

import org.junit.jupiter.api.Test;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;

class JwtServiceTest {

    private static final String SECRET = Base64.getEncoder()
            .encodeToString("test-only-signing-key-for-jwt-tests-0123456789ab".getBytes());
    private static final String OTHER_SECRET = Base64.getEncoder()
            .encodeToString("another-signing-key-for-jwt-tests-9876543210zy".getBytes());
    private static final Instant NOW = Instant.parse("2027-01-02T10:00:00Z");
    private static final String USER_ID = UUID.randomUUID().toString();

    private JwtService service() {
        return new JwtService(new JwtProperties(SECRET, Duration.ofMinutes(30)), Clock.fixed(NOW, ZoneOffset.UTC));
    }

    private SecretKey key(String secret) {
        return Keys.hmacShaKeyFor(Base64.getDecoder().decode(secret));
    }

    private String sign(String secret, String subject, String username, String role, String jti, Instant iat, Instant exp) {
        return sign(secret, "rag-kb", subject, username, role, jti, iat, exp);
    }

    private String sign(String secret, String issuer, String subject, String username, String role,
                        String jti, Instant iat, Instant exp) {
        var builder = Jwts.builder()
                .subject(subject)
                .issuedAt(Date.from(iat))
                .expiration(Date.from(exp));
        if (issuer != null) {
            builder.issuer(issuer);
        }
        if (jti != null) {
            builder.id(jti);
        }
        if (username != null) {
            builder.claim("username", username);
        }
        if (role != null) {
            builder.claim("role", role);
        }
        return builder.signWith(key(secret), Jwts.SIG.HS256).compact();
    }

    @Test
    void issueIncludesRequiredClaimsAndLifetime() {
        JwtService service = service();
        JwtService.IssuedToken issued = service.issue(USER_ID, "alice", "USER");

        assertEquals(1800L, issued.expiresInSeconds());
        // Verify claims against the same fixed clock used for issuing; otherwise this inspection
        // parser uses the real system clock and the token "expires" 30 minutes after NOW.
        Claims claims = Jwts.parser().verifyWith(key(SECRET))
                .clock(() -> Date.from(NOW))
                .build()
                .parseSignedClaims(issued.token()).getPayload();
        assertEquals(USER_ID, claims.getSubject());
        assertEquals("rag-kb", claims.getIssuer());
        assertEquals("alice", claims.get("username", String.class));
        assertEquals("USER", claims.get("role", String.class));
        assertNotNull(claims.getId());
        assertNotNull(UUID.fromString(claims.getId()));
        assertEquals(NOW.getEpochSecond(), claims.getIssuedAt().toInstant().getEpochSecond());
        assertEquals(NOW.plus(Duration.ofMinutes(30)).getEpochSecond(), claims.getExpiration().toInstant().getEpochSecond());
    }

    @Test
    void verifyReturnsPrincipalForValidToken() {
        JwtService service = service();
        String token = service.issue(USER_ID, "alice", "ADMIN").token();

        AuthenticatedUser user = service.verify(token);

        assertEquals(USER_ID, user.id());
        assertEquals("alice", user.username());
        assertEquals("ADMIN", user.role());
        assertTrue(user.isAdmin());
    }

    @Test
    void verifyRejectsExpiredToken() {
        JwtService service = service();
        String token = sign(SECRET, USER_ID, "alice", "USER", UUID.randomUUID().toString(),
                NOW.minus(Duration.ofMinutes(60)), NOW.minus(Duration.ofSeconds(1)));

        assertThrows(JwtException.class, () -> service.verify(token));
    }

    @Test
    void verifyRejectsTamperedPayload() {
        JwtService service = service();
        String token = service.issue(USER_ID, "alice", "USER").token();
        String[] parts = token.split("\\.");
        String tamperedPayload = Base64.getUrlEncoder().withoutPadding().encodeToString(
                new String(Base64.getUrlDecoder().decode(parts[1])).replace("alice", "eve").getBytes());
        String tampered = parts[0] + "." + tamperedPayload + "." + parts[2];

        assertThrows(JwtException.class, () -> service.verify(tampered));
    }

    @Test
    void verifyRejectsTokenSignedWithAnotherKey() {
        JwtService service = service();
        String token = sign(OTHER_SECRET, USER_ID, "alice", "USER", UUID.randomUUID().toString(),
                NOW.minusSeconds(10), NOW.plusSeconds(600));

        assertThrows(JwtException.class, () -> service.verify(token));
    }

    @Test
    void verifyRejectsMissingJti() {
        JwtService service = service();
        String token = sign(SECRET, USER_ID, "alice", "USER", null,
                NOW.minusSeconds(10), NOW.plusSeconds(600));

        assertThrows(JwtException.class, () -> service.verify(token));
    }

    @Test
    void verifyRejectsInvalidRole() {
        JwtService service = service();
        String token = sign(SECRET, USER_ID, "alice", "SUPERUSER", UUID.randomUUID().toString(),
                NOW.minusSeconds(10), NOW.plusSeconds(600));

        assertThrows(JwtException.class, () -> service.verify(token));
    }

    @Test
    void verifyRejectsNonUuidSubject() {
        JwtService service = service();
        String token = sign(SECRET, "42", "alice", "USER", UUID.randomUUID().toString(),
                NOW.minusSeconds(10), NOW.plusSeconds(600));

        assertThrows(JwtException.class, () -> service.verify(token));
    }

    @Test
    void verifyRejectsMalformedToken() {
        JwtService service = service();
        assertThrows(JwtException.class, () -> service.verify("not-a-jwt"));
    }

    @Test
    void verifyRejectsMissingOrForeignIssuer() {
        JwtService service = service();
        String missingIssuer = sign(SECRET, null, USER_ID, "alice", "USER", UUID.randomUUID().toString(),
                NOW.minusSeconds(10), NOW.plusSeconds(600));
        String foreignIssuer = sign(SECRET, "another-service", USER_ID, "alice", "USER", UUID.randomUUID().toString(),
                NOW.minusSeconds(10), NOW.plusSeconds(600));

        assertThrows(JwtException.class, () -> service.verify(missingIssuer));
        assertThrows(JwtException.class, () -> service.verify(foreignIssuer));
    }
}
