package com.ragkb.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

class JwtAuthenticationFilterTest {

    private static final String SECRET = Base64.getEncoder()
            .encodeToString("test-only-signing-key-for-jwt-tests-0123456789ab".getBytes());
    private static final Instant NOW = Instant.parse("2027-01-02T10:00:00Z");

    private JwtService jwtService;
    private JwtAuthenticationFilter filter;

    @BeforeEach
    void setUp() {
        jwtService = new JwtService(new JwtProperties(SECRET, Duration.ofMinutes(30)), Clock.fixed(NOW, ZoneOffset.UTC));
        filter = new JwtAuthenticationFilter(jwtService);
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    private MockHttpServletRequest request(String path, String authorization) {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", path);
        request.setServletPath(path);
        if (authorization != null) {
            request.addHeader("Authorization", authorization);
        }
        return request;
    }

    @Test
    void validUserTokenSetsAuthenticatedPrincipalWithRoleUser() throws Exception {
        String userId = UUID.randomUUID().toString();
        String token = jwtService.issue(userId, "alice", "USER").token();
        MockHttpServletRequest request = request("/api/v1/conversations", "Bearer " + token);

        filter.doFilter(request, new MockHttpServletResponse(), new MockFilterChain());

        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        assertNotNull(authentication);
        assertTrue(authentication.isAuthenticated());
        AuthenticatedUser principal = (AuthenticatedUser) authentication.getPrincipal();
        assertEquals(userId, principal.id());
        assertEquals("alice", principal.username());
        assertEquals("USER", principal.role());
        assertEquals("ROLE_USER", authentication.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority).findFirst().orElse(null));
        assertNull(request.getAttribute(JwtAuthenticationFilter.INVALID_TOKEN_ATTRIBUTE));
    }

    @Test
    void validAdminTokenGetsRoleAdminAuthority() throws Exception {
        String token = jwtService.issue(UUID.randomUUID().toString(), "root", "ADMIN").token();
        MockHttpServletRequest request = request("/api/v1/admin/users", "Bearer " + token);

        filter.doFilter(request, new MockHttpServletResponse(), new MockFilterChain());

        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        assertEquals("ROLE_ADMIN", authentication.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority).findFirst().orElse(null));
    }

    @Test
    void invalidTokenClearsContextAndMarksInvalidTokenAttribute() throws Exception {
        MockHttpServletRequest request = request("/api/v1/conversations", "Bearer not-a-valid-token");

        filter.doFilter(request, new MockHttpServletResponse(), new MockFilterChain());

        assertNull(SecurityContextHolder.getContext().getAuthentication());
        assertEquals(Boolean.TRUE, request.getAttribute(JwtAuthenticationFilter.INVALID_TOKEN_ATTRIBUTE));
    }

    @Test
    void emptyBearerTokenIsMarkedInvalid() throws Exception {
        MockHttpServletRequest request = request("/api/v1/conversations", "Bearer   ");

        filter.doFilter(request, new MockHttpServletResponse(), new MockFilterChain());

        assertNull(SecurityContextHolder.getContext().getAuthentication());
        assertEquals(Boolean.TRUE, request.getAttribute(JwtAuthenticationFilter.INVALID_TOKEN_ATTRIBUTE));
    }

    @Test
    void missingAuthorizationHeaderPassesThroughUnauthenticated() throws Exception {
        MockHttpServletRequest request = request("/api/v1/conversations", null);

        filter.doFilter(request, new MockHttpServletResponse(), new MockFilterChain());

        assertNull(SecurityContextHolder.getContext().getAuthentication());
        assertNull(request.getAttribute(JwtAuthenticationFilter.INVALID_TOKEN_ATTRIBUTE));
    }

    @Test
    void publicRoutesIgnoreTokens() throws Exception {
        JwtService mocked = mock(JwtService.class);
        JwtAuthenticationFilter publicFilter = new JwtAuthenticationFilter(mocked);

        publicFilter.doFilter(request("/api/v1/auth/login", "Bearer garbage"),
                new MockHttpServletResponse(), new MockFilterChain());
        publicFilter.doFilter(request("/api/v1/health", "Bearer garbage"),
                new MockHttpServletResponse(), new MockFilterChain());
        publicFilter.doFilter(request("/error", "Bearer garbage"),
                new MockHttpServletResponse(), new MockFilterChain());

        verify(mocked, never()).verify("garbage");
        assertNull(SecurityContextHolder.getContext().getAuthentication());
    }

    @Test
    void bearerSchemeIsCaseInsensitive() throws Exception {
        String token = jwtService.issue(UUID.randomUUID().toString(), "alice", "USER").token();
        MockHttpServletRequest request = request("/api/v1/conversations", "bearer " + token);

        filter.doFilter(request, new MockHttpServletResponse(), new MockFilterChain());

        assertNotNull(SecurityContextHolder.getContext().getAuthentication());
    }
}
