package com.ragkb.security;

import java.io.IOException;
import java.util.List;

import org.springframework.http.HttpHeaders;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

import io.jsonwebtoken.JwtException;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Reads {@code Authorization: Bearer <token>}, verifies it and, if valid, puts an
 * authenticated {@link AuthenticatedUser} into the SecurityContext. It never rejects a
 * request itself: authorization rules in SecurityConfig decide and the entry point produces
 * the 401. No database lookup is performed per request (disabled/role changes take effect
 * on the next login; see docs/architecture.md).
 *
 * Not a Spring bean on purpose: a @Component/@Bean Filter would also be registered as a
 * servlet filter outside the security chain.
 */
public class JwtAuthenticationFilter extends OncePerRequestFilter {

    /** Request attribute telling the entry point that a token was present but invalid. */
    public static final String INVALID_TOKEN_ATTRIBUTE = JwtAuthenticationFilter.class.getName() + ".INVALID_TOKEN";
    private static final String BEARER_PREFIX = "Bearer ";

    private final JwtService jwtService;

    public JwtAuthenticationFilter(JwtService jwtService) {
        this.jwtService = jwtService;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        // Public routes ignore tokens entirely, so a stale token never breaks login or health.
        String path = request.getServletPath();
        return path.startsWith("/api/v1/auth/")
                || "/api/v1/health".equals(path)
                || "/error".equals(path);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String header = request.getHeader(HttpHeaders.AUTHORIZATION);
        if (header != null && header.regionMatches(true, 0, BEARER_PREFIX, 0, BEARER_PREFIX.length())) {
            String token = header.substring(BEARER_PREFIX.length()).trim();
            if (token.isEmpty()) {
                SecurityContextHolder.clearContext();
                request.setAttribute(INVALID_TOKEN_ATTRIBUTE, Boolean.TRUE);
            } else {
                try {
                    AuthenticatedUser user = jwtService.verify(token);
                    var authority = new SimpleGrantedAuthority("ROLE_" + user.role());
                    var authentication = UsernamePasswordAuthenticationToken.authenticated(
                            user, null, List.of(authority));
                    SecurityContext context = SecurityContextHolder.createEmptyContext();
                    context.setAuthentication(authentication);
                    SecurityContextHolder.setContext(context);
                } catch (JwtException | IllegalArgumentException ex) {
                    SecurityContextHolder.clearContext();
                    request.setAttribute(INVALID_TOKEN_ATTRIBUTE, Boolean.TRUE);
                }
            }
        }
        chain.doFilter(request, response);
    }
}
