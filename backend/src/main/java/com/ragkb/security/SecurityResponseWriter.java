package com.ragkb.security;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ragkb.common.ApiResponse;

import jakarta.servlet.http.HttpServletResponse;

/**
 * Writes security errors (401/403) as the project's unified ApiResponse envelope. Security
 * errors happen in the filter chain, before Spring MVC, so @RestControllerAdvice never
 * sees them; this writer keeps the response shape consistent with GlobalExceptionHandler.
 */
@Component
public class SecurityResponseWriter {

    private final ObjectMapper objectMapper;

    public SecurityResponseWriter(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    public void write(HttpServletResponse response, HttpStatus status, String message) throws IOException {
        response.setStatus(status.value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        objectMapper.writeValue(response.getWriter(), ApiResponse.error(status.value(), message));
    }
}
