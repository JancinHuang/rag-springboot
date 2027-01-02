package com.ragkb.security;

import java.io.IOException;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.stereotype.Component;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * 401 for unauthenticated requests to protected routes: ApiResponse envelope plus a
 * WWW-Authenticate header (RFC 6750: {@code Bearer error="invalid_token"} when a token was
 * sent but rejected, plain {@code Bearer} when no token was sent).
 */
@Component
public class RestAuthenticationEntryPoint implements AuthenticationEntryPoint {

    private final SecurityResponseWriter writer;

    public RestAuthenticationEntryPoint(SecurityResponseWriter writer) {
        this.writer = writer;
    }

    @Override
    public void commence(HttpServletRequest request, HttpServletResponse response,
                         AuthenticationException authException) throws IOException {
        boolean invalidToken = request.getAttribute(JwtAuthenticationFilter.INVALID_TOKEN_ATTRIBUTE) != null;
        response.setHeader(HttpHeaders.WWW_AUTHENTICATE,
                invalidToken ? "Bearer error=\"invalid_token\"" : "Bearer");
        writer.write(response, HttpStatus.UNAUTHORIZED,
                invalidToken ? "The access token is invalid or expired" : "Authentication is required");
    }
}
